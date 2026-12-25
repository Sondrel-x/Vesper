package vesper.engine.vulkan;

import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * vkterrain's renderer inside VkPresenter (M16 Vulkan V2): draws the terrain the game's producer publishes (through
 * TerrainFeed) into the Vulkan test window with a real graphics pipeline.
 *
 *   vertex input  one binding with the game's terrain vertex stride; position float3, color RGBA8 unorm, uv0 float2,
 *                 uv2 (lightmap) short2 read as R16G16_UNORM, at the offsets of the game's own vertex format.
 *   pipelines     opaque (SOLID and CUTOUT; cutout discards alpha < 0.5 via a push constant) and translucent (vanilla's
 *                 translucent blend: src alpha, one minus src alpha; one, one minus src alpha), both depth-tested
 *                 (LESS_OR_EQUAL) and depth-writing, back faces culled (counter-clockwise front, as vanilla's GL).
 *   depth         one D32_SFLOAT (else X8_D24, else D16) image at the swapchain extent.
 *   atlas         the game's block atlas, read back from GL with its mip chain, sampled as the game's shader does (Spirv),
 *                 with the filter setting that came with the camera; one descriptor set per frame in flight, rewritten only
 *                 once its frame completed. Animated parts are copied into the same image whenever the feed has newer ones.
 *   light         the frame's 16x16 lightmap, one image and staging buffer per frame in flight, copied again only when it
 *                 changed, sampled linearly in the vertex shader; the fog colour and distances are push constants. Both come
 *                 with the camera (TerrainFeed.Light); without the game's values they are an approximation without fog.
 *   camera        the game's culling-frustum matrix (camera-relative clip), converted to Vulkan clip space; the region
 *                 origin minus the camera goes in a push constant per region, so positions stay small floats.
 *   draws         TerrainPlan's per-region indirect commands: one vkCmdDrawIndexedIndirect per region and layer with
 *                 multiDrawIndirect and drawIndirectFirstInstance (drawCount = sections of the region), else one per section.
 *   fade          one float per command, behind the commands in the same buffer, read as a per-instance attribute: by the
 *                 command's firstInstance, or without that feature by binding the command's value before its draw. In the
 *                 game's frame only: a section fades from the fog colour, which the other outputs do not know, so there
 *                 (and for every section without a value) it is 1, fully visible.
 *
 * Nothing the GPU may still read is rewritten or destroyed: mesh spans and replaced objects (atlas image, staging) wait
 * FRAMES frames; each frame slot's buffer of commands and fades is rewritten only after that slot's fence. Presenter
 * thread only.
 */
public final class TerrainScene implements Scene{
    /**
     * vertexBytes/sortedBytes: arena sizes; cullBack: cull back faces; multiDraw: use multiDrawIndirect when offered;
     * inFrame: the picture goes into the game's frame pixel for pixel: no letterbox, no translucent layer (OpenGL still
     * draws water, after its entities), and the presenter brings its own shared depth images.
     */
    public record Options(long vertexBytes,long sortedBytes,boolean cullBack,boolean multiDraw,boolean inFrame){
        public Options(long vertexBytes,long sortedBytes,boolean cullBack,boolean multiDraw){
            this(vertexBytes,sortedBytes,cullBack,multiDraw,false);
        }
    }

    static final int FRAMES=SwapchainPlan.FRAMES_IN_FLIGHT, MIN_COMMANDS=4096, FADE_BYTES=4;
    static final float[] SKY={0.47f,0.65f,1f,1f};
    /** Alpha cutoff per layer (solid, cutout, translucent). */
    static final float[] CUTOFF={0f,0.5f,0f};
    static final float LOD_CLAMP_NONE=1000f;

    private record Buf(long buffer,long memory,long mapped,long bytes){}
    /** An object to destroy once frame `frame` has retired (kind: 0 buffer+memory, 1 image+view+memory). */
    private record Retired(int kind,long a,long b,long memory,long frame){}

    private final TerrainFeed feed;
    private final Options options;
    private TerrainCalls c;
    private long physical, device, queue;

    private long fnFeatures, fnMemProps, fnFormatProps, fnCreateBuffer, fnDestroyBuffer, fnBufferReq, fnAllocate, fnFree,
            fnBindBuffer, fnMap, fnCreateImage, fnDestroyImage, fnImageReq, fnBindImage, fnCreateView, fnDestroyView,
            fnCreateSampler, fnDestroySampler, fnCreateShader, fnDestroyShader, fnCreateSetLayout, fnDestroySetLayout,
            fnCreatePool, fnDestroyPool, fnAllocSets, fnUpdateSets, fnCreateLayout, fnDestroyLayout, fnCreatePipelines,
            fnDestroyPipeline, fnBindPipeline, fnBindVertex, fnBindIndex, fnBindSets, fnPush, fnDrawIndirect, fnViewport,
            fnScissor, fnCopyImage, fnBarrier;
    private long features, memProps;
    private boolean multiDraw;
    private int depthFormat;

    private Buf vertexBuf, indexBuf;
    private final Buf[] indirect=new Buf[FRAMES];
    private final int[] indirectCapacity=new int[FRAMES];
    private ByteBuffer vertexView, indexView;
    private long depthImage, depthMemory, depthView;
    private long atlasImage, atlasMemory, atlasView, lightSampler, atlasVersion, animationVersion;
    /** Atlas samplers by anisotropy, made when first asked for. */
    private final long[] samplers=new long[TerrainFeed.Filter.MAX_ANISOTROPY+1];
    private boolean anisotropy;
    private TerrainFeed.Filter filter=TerrainFeed.Filter.PLAIN;
    /** Per frame slot: the texels of an atlas update (grown, never shrunk). */
    private final Buf[] animationStaging=new Buf[FRAMES];
    private boolean whole;
    private final long[] lightImage=new long[FRAMES], lightMemory=new long[FRAMES], lightView=new long[FRAMES];
    private final Buf[] lightStaging=new Buf[FRAMES];
    /** What each frame slot's lightmap image holds; null = nothing yet. */
    private final byte[][] lightHeld=new byte[FRAMES][];
    private float[] fog;
    private long setLayout, descriptorPool, pipelineLayout, vertexShader, fragmentShader, opaquePipeline,
            translucentPipeline, pipelineRenderPass;
    /** setVersion: which atlas readback, and setSampler: which atlas sampler, each slot's descriptor set names. */
    private final long[] sets=new long[FRAMES], setVersion=new long[FRAMES], setSampler=new long[FRAMES];
    private final ArrayDeque<Retired> retired=new ArrayDeque<>();
    private TerrainPlan plan;
    private TerrainFeed.Layout layout;
    private long serial;
    private TerrainPlan.Built built;
    private float[] clip;
    private float aspect=16f/9f;
    private int[] scratch=new int[MIN_COMMANDS*TerrainPlan.INTS_PER_COMMAND];
    // Scratch native memory (allocated once in start).
    private long pHandle, pPtr, req, push, viewport, scissor, vbSlot, vbOffset, setSlot, imageInfo, write, barrier,
            formatProps;
    private long lastPrepareNs, prepareStartNs;

    // ---- counters (written on the presenter thread, read by the report) ----
    public volatile long drawCalls, framesDrawn, framesEmpty, frameNsTotal, frameNsMax, intervalNsTotal, intervals,
            uploadsApplied, uploadsRefusedIndices, uploadsNoSlot, dropsApplied, resortsApplied, atlasUploads, atlasBytes, lightUploads,
            animationUploads, framesWhole;
    public volatile int lastDrawCalls, lastRegions, lastCulled, lastSections, lastMissing, lastFading, slots, atlasWidth, atlasHeight,
            atlasLevels;
    public volatile long regionsDrawn, regionsCulled, sectionsDrawn, sectionsFaded, missingSections, vertexBytesUsed, vertexBytesPeak,
            vertexBytesCapacity;
    public volatile String depthFormatName="", memoryKind="", failure;
    public volatile boolean multiDrawIndirect, started;

    public TerrainScene(TerrainFeed feed,Options options){
        this.feed=feed;
        this.options=options;
    }

    private static IllegalStateException fail(String why){return new IllegalStateException(why);}
    private static void check(int result,String what){
        if(VkLost.lost(result))throw new VkLost(what+" returned "+SwapchainPlan.result(result));
        if(result!=SUCCESS)throw fail(what+" returned "+SwapchainPlan.result(result));
    }
    private static long need(Procs p,String name){
        long fn=p.address(name);
        if(fn==0)throw fail("no "+name);
        return fn;
    }

    // ---------------------------------------------------------------- Scene: device setup

    @Override public long features(long physical,Procs instanceProcs){
        try{
            c=new TerrainCalls();
        }catch(ReflectiveOperationException e){
            throw fail("vkterrain JNI stubs unavailable: "+e);
        }
        this.physical=physical;
        fnFeatures=need(instanceProcs,"vkGetPhysicalDeviceFeatures");
        fnMemProps=need(instanceProcs,"vkGetPhysicalDeviceMemoryProperties");
        fnFormatProps=need(instanceProcs,"vkGetPhysicalDeviceFormatProperties");
        long supported=c.alloc(FEATURES_SIZE);
        c.ppv(physical,supported,fnFeatures);
        multiDraw=options.multiDraw()&&MemoryUtil.memGetInt(supported+FEATURE_MULTI_DRAW_INDIRECT)!=0
                &&MemoryUtil.memGetInt(supported+FEATURE_DRAW_INDIRECT_FIRST_INSTANCE)!=0;
        anisotropy=MemoryUtil.memGetInt(supported+FEATURE_SAMPLER_ANISOTROPY)!=0;
        c.release(supported);
        multiDrawIndirect=multiDraw;
        // Only what is used is enabled: multiDrawIndirect (drawCount > 1 per vkCmdDrawIndexedIndirect),
        // drawIndirectFirstInstance (each command names its section's fade value), and samplerAnisotropy for the game's
        // texture filtering setting (a device that has it allows at least 16).
        features=c.alloc(FEATURES_SIZE);
        if(anisotropy)MemoryUtil.memPutInt(features+FEATURE_SAMPLER_ANISOTROPY,VK_TRUE);
        if(multiDraw){
            MemoryUtil.memPutInt(features+FEATURE_MULTI_DRAW_INDIRECT,VK_TRUE);
            MemoryUtil.memPutInt(features+FEATURE_DRAW_INDIRECT_FIRST_INSTANCE,VK_TRUE);
        }
        memProps=c.alloc(MEMPROPS_SIZE);
        c.ppv(physical,memProps,fnMemProps);
        formatProps=c.alloc(FORMAT_PROPS_SIZE);
        depthFormat=0;
        for(int f:new int[]{FORMAT_D32_SFLOAT,FORMAT_X8_D24_UNORM,FORMAT_D16_UNORM}){
            MemoryUtil.memSet(formatProps,0,FORMAT_PROPS_SIZE);
            c.pipv(physical,f,formatProps,fnFormatProps);
            if((MemoryUtil.memGetInt(formatProps+FORMAT_PROPS_OPTIMAL)&FEATURE_DEPTH_STENCIL_ATTACHMENT)!=0){depthFormat=f;break;}
        }
        if(depthFormat==0)throw fail("no depth attachment format (D32_SFLOAT, X8_D24, D16)");
        depthFormatName=depthFormat==FORMAT_D32_SFLOAT?"D32_SFLOAT":depthFormat==FORMAT_X8_D24_UNORM?"X8_D24_UNORM":"D16_UNORM";
        return features;
    }

    @Override public void start(long physical,long device,long queue,int family,Procs instanceProcs,Procs deviceProcs){
        this.device=device;
        this.queue=queue;
        Procs d=deviceProcs;
        fnCreateBuffer=need(d,"vkCreateBuffer"); fnDestroyBuffer=need(d,"vkDestroyBuffer");
        fnBufferReq=need(d,"vkGetBufferMemoryRequirements"); fnAllocate=need(d,"vkAllocateMemory"); fnFree=need(d,"vkFreeMemory");
        fnBindBuffer=need(d,"vkBindBufferMemory"); fnMap=need(d,"vkMapMemory");
        fnCreateImage=need(d,"vkCreateImage"); fnDestroyImage=need(d,"vkDestroyImage"); fnImageReq=need(d,"vkGetImageMemoryRequirements");
        fnBindImage=need(d,"vkBindImageMemory"); fnCreateView=need(d,"vkCreateImageView"); fnDestroyView=need(d,"vkDestroyImageView");
        fnCreateSampler=need(d,"vkCreateSampler"); fnDestroySampler=need(d,"vkDestroySampler");
        fnCreateShader=need(d,"vkCreateShaderModule"); fnDestroyShader=need(d,"vkDestroyShaderModule");
        fnCreateSetLayout=need(d,"vkCreateDescriptorSetLayout"); fnDestroySetLayout=need(d,"vkDestroyDescriptorSetLayout");
        fnCreatePool=need(d,"vkCreateDescriptorPool"); fnDestroyPool=need(d,"vkDestroyDescriptorPool");
        fnAllocSets=need(d,"vkAllocateDescriptorSets"); fnUpdateSets=need(d,"vkUpdateDescriptorSets");
        fnCreateLayout=need(d,"vkCreatePipelineLayout"); fnDestroyLayout=need(d,"vkDestroyPipelineLayout");
        fnCreatePipelines=need(d,"vkCreateGraphicsPipelines"); fnDestroyPipeline=need(d,"vkDestroyPipeline");
        fnBindPipeline=need(d,"vkCmdBindPipeline"); fnBindVertex=need(d,"vkCmdBindVertexBuffers");
        fnBindIndex=need(d,"vkCmdBindIndexBuffer"); fnBindSets=need(d,"vkCmdBindDescriptorSets");
        fnPush=need(d,"vkCmdPushConstants"); fnDrawIndirect=need(d,"vkCmdDrawIndexedIndirect");
        fnViewport=need(d,"vkCmdSetViewport"); fnScissor=need(d,"vkCmdSetScissor");
        fnCopyImage=need(d,"vkCmdCopyBufferToImage"); fnBarrier=need(d,"vkCmdPipelineBarrier");

        pHandle=c.alloc(8); pPtr=c.alloc(8); req=c.alloc(MEMREQ_SIZE); push=c.alloc(Spirv.PUSH_BYTES);
        viewport=c.alloc(VIEWPORT_SIZE); scissor=c.alloc(RECT_SIZE); vbSlot=c.alloc(16); vbOffset=c.alloc(16); setSlot=c.alloc(8);
        imageInfo=c.alloc(2L*DII_SIZE); write=c.alloc(2L*WDS_SIZE); barrier=c.alloc(IMB_SIZE);

        vertexShader=shader(Spirv.terrainVertex(),"vertex");
        fragmentShader=shader(Spirv.terrainFragment(),"fragment");
        createDescriptors();
        createLayout();
        lightSampler=createSampler(1);
        createLightmaps();
        long vb=Math.max(16L<<20,Math.min(1L<<30,options.vertexBytes()));
        long sortedUnits=Math.max(1L<<20,Math.min(256L<<20,options.sortedBytes()))/4;
        vertexBuf=buffer("vertices",vb,BUFFER_USAGE_VERTEX,true);
        indexBuf=buffer("indices",(TerrainPlan.SHARED_INDICES+sortedUnits)*4,BUFFER_USAGE_INDEX,true);
        vertexView=MemoryUtil.memByteBuffer(vertexBuf.mapped(),(int)vertexBuf.bytes()).order(ByteOrder.nativeOrder());
        indexView=MemoryUtil.memByteBuffer(indexBuf.mapped(),(int)indexBuf.bytes()).order(ByteOrder.nativeOrder());
        for(int q=0,at=0;q<TerrainPlan.MAX_QUADS;q++,at+=24){
            int v=q*4;
            indexView.putInt(at,v); indexView.putInt(at+4,v+1); indexView.putInt(at+8,v+2);
            indexView.putInt(at+12,v+2); indexView.putInt(at+16,v+3); indexView.putInt(at+20,v);
        }
        vertexBytesCapacity=vertexBuf.bytes();
        started=true;
    }

    @Override public int depthFormat(){return depthFormat;}
    @Override public float[] clearColor(){return SKY;}

    private int memoryType(int bits,int flags){
        int count=Math.min(32,MemoryUtil.memGetInt(memProps+MEMPROPS_TYPE_COUNT));
        for(int i=0;i<count;i++){
            int typeFlags=MemoryUtil.memGetInt(memProps+MEMPROPS_TYPES+(long)MEMTYPE_SIZE*i+MEMTYPE_FLAGS);
            if((bits&(1<<i))!=0&&(typeFlags&flags)==flags)return i;
        }
        return -1;
    }

    /** Allocates memory for `bits` from the first property set that has a type and room; 0 if none could. */
    private long allocate(long bytes,int bits,int[] preferences,String[] names,String what){
        long info=c.alloc(MAI_SIZE);
        try{
            for(int p=0;p<preferences.length;p++){
                int type=memoryType(bits,preferences[p]);
                if(type<0)continue;
                MemoryUtil.memSet(info,0,MAI_SIZE);
                MemoryUtil.memPutInt(info,ST_MEMORY_ALLOCATE_INFO);
                MemoryUtil.memPutLong(info+MAI_BYTES,bytes);
                MemoryUtil.memPutInt(info+MAI_TYPE,type);
                int r=c.ppppi(device,info,0,pHandle,fnAllocate);
                if(VkLost.lost(r))check(r,"vkAllocateMemory ("+what+")");
                if(r==SUCCESS){
                    if(names!=null&&what.equals("vertices"))memoryKind=names[p];
                    return MemoryUtil.memGetLong(pHandle);
                }
            }
            return 0;
        }finally{
            c.release(info);
        }
    }

    /** A persistently mapped buffer (device-local + host-visible first when asked, else host-visible system memory). */
    private Buf buffer(String what,long bytes,int usage,boolean deviceLocalFirst){
        long info=c.alloc(BCI_SIZE);
        long buf;
        try{
            MemoryUtil.memPutInt(info,ST_BUFFER_CREATE_INFO);
            MemoryUtil.memPutLong(info+BCI_BYTES,bytes);
            MemoryUtil.memPutInt(info+BCI_USAGE,usage);
            MemoryUtil.memPutInt(info+BCI_SHARING,SHARING_EXCLUSIVE);
            check(c.ppppi(device,info,0,pHandle,fnCreateBuffer),"vkCreateBuffer ("+what+")");
            buf=MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
        }
        long mem=0;
        try{
            c.pjpv(device,buf,req,fnBufferReq);
            long size=MemoryUtil.memGetLong(req+MEMREQ_BYTES);
            int bits=MemoryUtil.memGetInt(req+MEMREQ_TYPE_BITS);
            int hv=MEMORY_HOST_VISIBLE|MEMORY_HOST_COHERENT;
            int[] prefs=deviceLocalFirst?new int[]{MEMORY_DEVICE_LOCAL|hv,hv}:new int[]{hv};
            String[] names=deviceLocalFirst?new String[]{"device-local host-visible","host-visible"}:new String[]{"host-visible"};
            mem=allocate(size,bits,prefs,names,what);
            if(mem==0)throw fail("no host-visible memory for "+what+" ("+bytes+" bytes)");
            check(c.pjjji(device,buf,mem,0,fnBindBuffer),"vkBindBufferMemory ("+what+")");
            check(c.pjjjipi(device,mem,0,WHOLE_SIZE,0,pPtr,fnMap),"vkMapMemory ("+what+")");
            long mapped=MemoryUtil.memGetAddress(pPtr);
            if(mapped==0)throw fail("vkMapMemory ("+what+") returned no pointer");
            return new Buf(buf,mem,mapped,bytes);
        }catch(RuntimeException e){
            c.pjpv(device,buf,0,fnDestroyBuffer);
            if(mem!=0)c.pjpv(device,mem,0,fnFree);
            throw e;
        }
    }

    private void destroyBuffer(Buf b){
        if(b==null)return;
        c.pjpv(device,b.buffer(),0,fnDestroyBuffer);
        c.pjpv(device,b.memory(),0,fnFree);   // freeing unmaps
    }

    /** A device-local 2D image with its memory bound: {image, memory}. */
    private long[] image(String what,int format,int w,int h,int mips,int usage){
        long info=c.alloc(IMCI_SIZE);
        long img;
        try{
            MemoryUtil.memPutInt(info,ST_IMAGE_CREATE_INFO);
            MemoryUtil.memPutInt(info+IMCI_TYPE,IMAGE_TYPE_2D);
            MemoryUtil.memPutInt(info+IMCI_FORMAT,format);
            MemoryUtil.memPutInt(info+IMCI_W,w);
            MemoryUtil.memPutInt(info+IMCI_H,h);
            MemoryUtil.memPutInt(info+IMCI_D,1);
            MemoryUtil.memPutInt(info+IMCI_MIPS,mips);
            MemoryUtil.memPutInt(info+IMCI_LAYERS,1);
            MemoryUtil.memPutInt(info+IMCI_SAMPLES,SAMPLES_1);
            MemoryUtil.memPutInt(info+IMCI_TILING,TILING_OPTIMAL);
            MemoryUtil.memPutInt(info+IMCI_USAGE,usage);
            MemoryUtil.memPutInt(info+IMCI_SHARING,SHARING_EXCLUSIVE);
            MemoryUtil.memPutInt(info+IMCI_INITIAL,LAYOUT_UNDEFINED);
            check(c.ppppi(device,info,0,pHandle,fnCreateImage),"vkCreateImage ("+what+" "+w+"x"+h+")");
            img=MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
        }
        long mem=0;
        try{
            c.pjpv(device,img,req,fnImageReq);
            long size=MemoryUtil.memGetLong(req+MEMREQ_BYTES);
            int bits=MemoryUtil.memGetInt(req+MEMREQ_TYPE_BITS);
            mem=allocate(size,bits,new int[]{MEMORY_DEVICE_LOCAL,0},null,what);
            if(mem==0)throw fail("no memory for "+what+" ("+size+" bytes)");
            check(c.pjjji(device,img,mem,0,fnBindImage),"vkBindImageMemory ("+what+")");
            return new long[]{img,mem};
        }catch(RuntimeException e){
            c.pjpv(device,img,0,fnDestroyImage);
            if(mem!=0)c.pjpv(device,mem,0,fnFree);
            throw e;
        }
    }

    private long view(long image,int format,int aspect,int mips,String what){
        long info=c.alloc(IVCI_SIZE);
        try{
            MemoryUtil.memPutInt(info,ST_IMAGE_VIEW_CREATE_INFO);
            MemoryUtil.memPutLong(info+IVCI_IMAGE,image);
            MemoryUtil.memPutInt(info+IVCI_TYPE,IMAGE_VIEW_2D);
            MemoryUtil.memPutInt(info+IVCI_FORMAT,format);
            MemoryUtil.memPutInt(info+IVCI_ASPECT,aspect);
            MemoryUtil.memPutInt(info+IVCI_BASE_MIP,0);
            MemoryUtil.memPutInt(info+IVCI_LEVELS,mips);
            MemoryUtil.memPutInt(info+IVCI_BASE_LAYER,0);
            MemoryUtil.memPutInt(info+IVCI_LAYER_COUNT,1);
            check(c.ppppi(device,info,0,pHandle,fnCreateView),"vkCreateImageView ("+what+")");
            return MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
        }
    }

    private long shader(int[] words,String what){
        String problem=Spirv.problem(words);
        if(problem!=null)throw fail(what+" shader: "+problem);
        long code=c.alloc(4L*words.length), info=c.alloc(SMCI_SIZE);
        try{
            for(int i=0;i<words.length;i++)MemoryUtil.memPutInt(code+4L*i,words[i]);
            MemoryUtil.memPutInt(info,ST_SHADER_MODULE_CREATE_INFO);
            MemoryUtil.memPutLong(info+SMCI_CODE_SIZE,4L*words.length);
            MemoryUtil.memPutAddress(info+SMCI_CODE,code);
            check(c.ppppi(device,info,0,pHandle,fnCreateShader),"vkCreateShaderModule ("+what+")");
            return MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
            c.release(code);
        }
    }

    private void createDescriptors(){
        long binding=c.alloc(2L*DSLB_SIZE), info=c.alloc(DSLCI_SIZE), size=c.alloc(DPS_SIZE), pool=c.alloc(DPCI_SIZE),
                layouts=c.alloc(8L*FRAMES), alloc=c.alloc(DSAI_SIZE), out=c.alloc(8L*FRAMES);
        try{
            for(int i=0;i<2;i++){   // atlas, lightmap
                long b=binding+(long)DSLB_SIZE*i;
                MemoryUtil.memPutInt(b+DSLB_BINDING,i);
                MemoryUtil.memPutInt(b+DSLB_TYPE,DESCRIPTOR_COMBINED_IMAGE_SAMPLER);
                MemoryUtil.memPutInt(b+DSLB_COUNT,1);
                MemoryUtil.memPutInt(b+DSLB_STAGES,i==0?SHADER_STAGE_FRAGMENT:SHADER_STAGE_VERTEX);
            }
            MemoryUtil.memPutInt(info,ST_DESCRIPTOR_SET_LAYOUT_CREATE_INFO);
            MemoryUtil.memPutInt(info+DSLCI_COUNT,2);
            MemoryUtil.memPutAddress(info+DSLCI_BINDINGS,binding);
            check(c.ppppi(device,info,0,pHandle,fnCreateSetLayout),"vkCreateDescriptorSetLayout");
            setLayout=MemoryUtil.memGetLong(pHandle);
            MemoryUtil.memPutInt(size+DPS_TYPE,DESCRIPTOR_COMBINED_IMAGE_SAMPLER);
            MemoryUtil.memPutInt(size+DPS_COUNT,2*FRAMES);
            MemoryUtil.memPutInt(pool,ST_DESCRIPTOR_POOL_CREATE_INFO);
            MemoryUtil.memPutInt(pool+DPCI_MAX_SETS,FRAMES);
            MemoryUtil.memPutInt(pool+DPCI_SIZE_COUNT,1);
            MemoryUtil.memPutAddress(pool+DPCI_SIZES,size);
            check(c.ppppi(device,pool,0,pHandle,fnCreatePool),"vkCreateDescriptorPool");
            descriptorPool=MemoryUtil.memGetLong(pHandle);
            for(int i=0;i<FRAMES;i++)MemoryUtil.memPutLong(layouts+8L*i,setLayout);
            MemoryUtil.memPutInt(alloc,ST_DESCRIPTOR_SET_ALLOCATE_INFO);
            MemoryUtil.memPutLong(alloc+DSAI_POOL,descriptorPool);
            MemoryUtil.memPutInt(alloc+DSAI_COUNT,FRAMES);
            MemoryUtil.memPutAddress(alloc+DSAI_LAYOUTS,layouts);
            check(c.pppi(device,alloc,out,fnAllocSets),"vkAllocateDescriptorSets");
            for(int i=0;i<FRAMES;i++)sets[i]=MemoryUtil.memGetLong(out+8L*i);
        }finally{
            c.release(out);c.release(alloc);c.release(layouts);c.release(pool);c.release(size);c.release(info);c.release(binding);
        }
    }

    private void createLayout(){
        long layouts=c.alloc(8), range=c.alloc(PCR_SIZE), info=c.alloc(PLCI_SIZE);
        try{
            MemoryUtil.memPutLong(layouts,setLayout);
            MemoryUtil.memPutInt(range+PCR_STAGES,SHADER_STAGE_VERTEX|SHADER_STAGE_FRAGMENT);
            MemoryUtil.memPutInt(range+PCR_OFFSET,0);
            MemoryUtil.memPutInt(range+PCR_BYTES,Spirv.PUSH_BYTES);
            MemoryUtil.memPutInt(info,ST_PIPELINE_LAYOUT_CREATE_INFO);
            MemoryUtil.memPutInt(info+PLCI_SET_COUNT,1);
            MemoryUtil.memPutAddress(info+PLCI_SETS,layouts);
            MemoryUtil.memPutInt(info+PLCI_RANGE_COUNT,1);
            MemoryUtil.memPutAddress(info+PLCI_RANGES,range);
            check(c.ppppi(device,info,0,pHandle,fnCreateLayout),"vkCreatePipelineLayout");
            pipelineLayout=MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);c.release(range);c.release(layouts);
        }
    }

    /** One lightmap image per frame slot, so a slot's is rewritten only when no frame reads it any more. */
    private void createLightmaps(){
        for(int i=0;i<FRAMES;i++){
            lightStaging[i]=buffer("lightmap staging",TerrainFeed.Light.BYTES,BUFFER_USAGE_TRANSFER_SRC,false);
            long[] img=image("lightmap",FORMAT_R8G8B8A8_UNORM,TerrainFeed.Light.SIZE,TerrainFeed.Light.SIZE,1,
                    IMAGE_USAGE_TRANSFER_DST|IMAGE_USAGE_SAMPLED);
            lightImage[i]=img[0];
            lightMemory[i]=img[1];
            lightView[i]=view(img[0],FORMAT_R8G8B8A8_UNORM,ASPECT_COLOR,1,"lightmap");
        }
    }

    private long atlasSampler(){
        int a=anisotropy?filter.anisotropy():1;
        if(samplers[a]==0)samplers[a]=createSampler(a);
        return samplers[a];
    }
    /** Linear in both directions and between mip levels, clamped to the edge. */
    private long createSampler(int maxAnisotropy){
        long info=c.alloc(SCI2_SIZE);
        try{
            MemoryUtil.memPutInt(info,ST_SAMPLER_CREATE_INFO);
            MemoryUtil.memPutInt(info+SCI2_MAG,FILTER_LINEAR);
            MemoryUtil.memPutInt(info+SCI2_MIN,FILTER_LINEAR);
            MemoryUtil.memPutInt(info+SCI2_ANISOTROPY,maxAnisotropy>1?VK_TRUE:0);
            MemoryUtil.memPutFloat(info+SCI2_MAX_ANISOTROPY,maxAnisotropy);
            MemoryUtil.memPutInt(info+SCI2_MIPMAP,MIPMAP_LINEAR);
            MemoryUtil.memPutInt(info+SCI2_U,ADDRESS_CLAMP_TO_EDGE);
            MemoryUtil.memPutInt(info+SCI2_V,ADDRESS_CLAMP_TO_EDGE);
            MemoryUtil.memPutInt(info+SCI2_W,ADDRESS_CLAMP_TO_EDGE);
            MemoryUtil.memPutFloat(info+SCI2_MIN_LOD,0f);
            MemoryUtil.memPutFloat(info+SCI2_MAX_LOD,LOD_CLAMP_NONE);
            check(c.ppppi(device,info,0,pHandle,fnCreateSampler),"vkCreateSampler");
            return MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
        }
    }

    // ---------------------------------------------------------------- pipelines

    /** Both pipelines for `renderPass` (needs the vertex layout; without one there is nothing to draw yet). */
    private void createPipelines(long renderPass){
        destroyPipelines();
        TerrainFeed.Layout l=layout;
        if(l==null)return;
        long name=c.cstr("main");
        long stages=c.alloc(2L*PSS_SIZE), bindingDesc=c.alloc(2L*VIB_SIZE), attrs=c.alloc(5L*VIA_SIZE), vi=c.alloc(PVI_SIZE),
                ia=c.alloc(PIA_SIZE), vp=c.alloc(PVS_SIZE), rs=c.alloc(PRS_SIZE), ms=c.alloc(PMS_SIZE), ds=c.alloc(PDS_SIZE),
                blendOpaque=c.alloc(PCBA_SIZE), blendTranslucent=c.alloc(PCBA_SIZE), cbOpaque=c.alloc(PCB_SIZE),
                cbTranslucent=c.alloc(PCB_SIZE), dynStates=c.alloc(8), dyn=c.alloc(PDY_SIZE), infos=c.alloc(2L*GPCI_SIZE),
                out=c.alloc(16);
        try{
            for(int i=0;i<2;i++){
                long s=stages+(long)PSS_SIZE*i;
                MemoryUtil.memPutInt(s,ST_PIPELINE_SHADER_STAGE);
                MemoryUtil.memPutInt(s+PSS_STAGE,i==0?SHADER_STAGE_VERTEX:SHADER_STAGE_FRAGMENT);
                MemoryUtil.memPutLong(s+PSS_MODULE,i==0?vertexShader:fragmentShader);
                MemoryUtil.memPutAddress(s+PSS_NAME,name);
            }
            MemoryUtil.memPutInt(bindingDesc+VIB_BINDING,0);
            MemoryUtil.memPutInt(bindingDesc+VIB_STRIDE,l.stride());
            MemoryUtil.memPutInt(bindingDesc+VIB_RATE,INPUT_RATE_VERTEX);
            MemoryUtil.memPutInt(bindingDesc+VIB_SIZE+VIB_BINDING,1);
            MemoryUtil.memPutInt(bindingDesc+VIB_SIZE+VIB_STRIDE,FADE_BYTES);
            MemoryUtil.memPutInt(bindingDesc+VIB_SIZE+VIB_RATE,INPUT_RATE_INSTANCE);
            int[][] attributes={{0,FORMAT_R32G32B32_SFLOAT,l.position()},{1,FORMAT_R8G8B8A8_UNORM,l.color()},
                    {2,FORMAT_R32G32_SFLOAT,l.uv0()},{3,FORMAT_R16G16_UNORM,l.uv2()},{4,FORMAT_R32_SFLOAT,0}};
            for(int i=0;i<5;i++){
                long a=attrs+(long)VIA_SIZE*i;
                MemoryUtil.memPutInt(a+VIA_LOCATION,attributes[i][0]);
                MemoryUtil.memPutInt(a+VIA_BINDING,i==4?1:0);
                MemoryUtil.memPutInt(a+VIA_FORMAT,attributes[i][1]);
                MemoryUtil.memPutInt(a+VIA_OFFSET,attributes[i][2]);
            }
            MemoryUtil.memPutInt(vi,ST_PIPELINE_VERTEX_INPUT);
            MemoryUtil.memPutInt(vi+PVI_BINDING_COUNT,2);
            MemoryUtil.memPutAddress(vi+PVI_BINDINGS,bindingDesc);
            MemoryUtil.memPutInt(vi+PVI_ATTRIBUTE_COUNT,5);
            MemoryUtil.memPutAddress(vi+PVI_ATTRIBUTES,attrs);
            MemoryUtil.memPutInt(ia,ST_PIPELINE_INPUT_ASSEMBLY);
            MemoryUtil.memPutInt(ia+PIA_TOPOLOGY,TOPOLOGY_TRIANGLE_LIST);
            MemoryUtil.memPutInt(vp,ST_PIPELINE_VIEWPORT);
            MemoryUtil.memPutInt(vp+PVS_VIEWPORT_COUNT,1);   // viewport and scissor are dynamic
            MemoryUtil.memPutInt(vp+PVS_SCISSOR_COUNT,1);
            MemoryUtil.memPutInt(rs,ST_PIPELINE_RASTERIZATION);
            MemoryUtil.memPutInt(rs+PRS_POLYGON,POLYGON_FILL);
            MemoryUtil.memPutInt(rs+PRS_CULL,options.cullBack()?CULL_BACK:CULL_NONE);
            MemoryUtil.memPutInt(rs+PRS_FRONT,FRONT_CCW);
            MemoryUtil.memPutFloat(rs+PRS_LINE_WIDTH,1f);
            MemoryUtil.memPutInt(ms,ST_PIPELINE_MULTISAMPLE);
            MemoryUtil.memPutInt(ms+PMS_SAMPLES,SAMPLES_1);
            MemoryUtil.memPutInt(ds,ST_PIPELINE_DEPTH_STENCIL);
            MemoryUtil.memPutInt(ds+PDS_TEST,VK_TRUE);
            MemoryUtil.memPutInt(ds+PDS_WRITE,VK_TRUE);
            MemoryUtil.memPutInt(ds+PDS_COMPARE,COMPARE_LESS_OR_EQUAL);
            MemoryUtil.memPutFloat(ds+PDS_MAX_BOUNDS,1f);
            MemoryUtil.memPutInt(blendOpaque+PCBA_WRITE_MASK,COLOR_RGBA);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_ENABLE,VK_TRUE);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_SRC_COLOR,BLEND_SRC_ALPHA);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_DST_COLOR,BLEND_ONE_MINUS_SRC_ALPHA);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_COLOR_OP,BLEND_OP_ADD);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_SRC_ALPHA,BLEND_ONE);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_DST_ALPHA,BLEND_ONE_MINUS_SRC_ALPHA);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_ALPHA_OP,BLEND_OP_ADD);
            MemoryUtil.memPutInt(blendTranslucent+PCBA_WRITE_MASK,COLOR_RGBA);
            for(int i=0;i<2;i++){
                long cb=i==0?cbOpaque:cbTranslucent;
                MemoryUtil.memPutInt(cb,ST_PIPELINE_COLOR_BLEND);
                MemoryUtil.memPutInt(cb+PCB_ATTACHMENT_COUNT,1);
                MemoryUtil.memPutAddress(cb+PCB_ATTACHMENTS,i==0?blendOpaque:blendTranslucent);
            }
            MemoryUtil.memPutInt(dynStates,DYNAMIC_VIEWPORT);
            MemoryUtil.memPutInt(dynStates+4,DYNAMIC_SCISSOR);
            MemoryUtil.memPutInt(dyn,ST_PIPELINE_DYNAMIC);
            MemoryUtil.memPutInt(dyn+PDY_COUNT,2);
            MemoryUtil.memPutAddress(dyn+PDY_STATES,dynStates);
            for(int i=0;i<2;i++){
                long g=infos+(long)GPCI_SIZE*i;
                MemoryUtil.memPutInt(g,ST_GRAPHICS_PIPELINE_CREATE_INFO);
                MemoryUtil.memPutInt(g+GPCI_STAGE_COUNT,2);
                MemoryUtil.memPutAddress(g+GPCI_STAGES,stages);
                MemoryUtil.memPutAddress(g+GPCI_VERTEX_INPUT,vi);
                MemoryUtil.memPutAddress(g+GPCI_INPUT_ASSEMBLY,ia);
                MemoryUtil.memPutAddress(g+GPCI_VIEWPORT,vp);
                MemoryUtil.memPutAddress(g+GPCI_RASTERIZATION,rs);
                MemoryUtil.memPutAddress(g+GPCI_MULTISAMPLE,ms);
                MemoryUtil.memPutAddress(g+GPCI_DEPTH_STENCIL,ds);
                MemoryUtil.memPutAddress(g+GPCI_COLOR_BLEND,i==0?cbOpaque:cbTranslucent);
                MemoryUtil.memPutAddress(g+GPCI_DYNAMIC,dyn);
                MemoryUtil.memPutLong(g+GPCI_LAYOUT,pipelineLayout);
                MemoryUtil.memPutLong(g+GPCI_RENDER_PASS,renderPass);
                MemoryUtil.memPutInt(g+GPCI_SUBPASS,0);
                MemoryUtil.memPutInt(g+GPCI_BASE_INDEX,-1);
            }
            check(c.pjipppi(device,0,2,infos,0,out,fnCreatePipelines),"vkCreateGraphicsPipelines");
            opaquePipeline=MemoryUtil.memGetLong(out);
            translucentPipeline=MemoryUtil.memGetLong(out+8);
            pipelineRenderPass=renderPass;
        }finally{
            c.release(out);c.release(infos);c.release(dyn);c.release(dynStates);c.release(cbTranslucent);c.release(cbOpaque);
            c.release(blendTranslucent);c.release(blendOpaque);c.release(ds);c.release(ms);c.release(rs);c.release(vp);
            c.release(ia);c.release(vi);c.release(attrs);c.release(bindingDesc);c.release(stages);c.release(name);
        }
    }
    private void destroyPipelines(){
        if(opaquePipeline!=0){c.pjpv(device,opaquePipeline,0,fnDestroyPipeline);opaquePipeline=0;}
        if(translucentPipeline!=0){c.pjpv(device,translucentPipeline,0,fnDestroyPipeline);translucentPipeline=0;}
        pipelineRenderPass=0;
    }

    // ---------------------------------------------------------------- Scene: swapchain

    private long renderPass;

    @Override public long resize(long renderPass,int width,int height){
        releaseSize();
        this.renderPass=renderPass;
        if(!options.inFrame()){
            long[] img=image("depth",depthFormat,width,height,1,IMAGE_USAGE_DEPTH_ATTACHMENT);
            depthImage=img[0];
            depthMemory=img[1];
            depthView=view(depthImage,depthFormat,ASPECT_DEPTH,1,"depth");
        }
        if(renderPass!=pipelineRenderPass&&layout!=null)createPipelines(renderPass);
        return depthView;
    }

    @Override public void releaseSize(){
        if(device==0)return;
        if(depthView!=0){c.pjpv(device,depthView,0,fnDestroyView);depthView=0;}
        if(depthImage!=0){c.pjpv(device,depthImage,0,fnDestroyImage);depthImage=0;}
        if(depthMemory!=0){c.pjpv(device,depthMemory,0,fnFree);depthMemory=0;}
    }

    // ---------------------------------------------------------------- Scene: frames

    @Override public void prepare(long cb,int slot){
        long now=System.nanoTime();
        if(lastPrepareNs!=0){intervalNsTotal+=now-lastPrepareNs;intervals++;}
        lastPrepareNs=now;
        prepareStartNs=now;
        updateTerrain();
        uploadAtlas(cb);
        uploadAnimation(cb,slot);
        TerrainFeed.View v=feed.latestView();   // read once: the light must be the drawn camera's
        TerrainFeed.Light light=v!=null?v.camera().light():TerrainFeed.Light.APPROXIMATE;
        uploadLight(cb,slot,light.lightmap());
        fog=light.fog();
        if(v!=null)filter=v.camera().filter();
        if(atlasView!=0&&(setVersion[slot]!=atlasVersion||setSampler[slot]!=atlasSampler()))writeSet(slot);
        buildDraws(slot,v);
        // A view without a mesh for one of its sections, or without the textures, would leave a hole.
        whole=options.inFrame()&&built!=null&&v.complete()&&v.layers()[TerrainFeed.SOLID]!=null&&v.layers()[TerrainFeed.CUTOUT]!=null
                &&plan.lastMissing==0;
        if(whole)framesWhole++;
    }
    @Override public boolean whole(){return whole;}

    @Override public void idle(){updateTerrain();}

    private void updateTerrain(){
        serial++;
        retire(serial-FRAMES);
        if(plan==null)createPlan();
        if(plan!=null){
            plan.beginFrame(serial);
            apply();
        }
        // No plan yet: the queue is left alone. The producer sets the layout before it queues the first upload, so an
        // upload can land between createPlan's layout check and here; it stays queued and is applied next frame. Before
        // the layout exists the feed queues nothing (refused uploads, drops and re-sorts are not queued).
    }

    private void buildDraws(int slot,TerrainFeed.View v){
        built=null;
        if(plan!=null&&v!=null&&atlasView!=0&&opaquePipeline!=0){
            built=plan.build(options.inFrame()?opaque(v):unfaded(v),scratch,multiDraw);
            scratch=built.commands();
            writeCommands(slot,built);
            clip=TerrainPlan.vulkanClip(v.camera().clip());
            aspect=TerrainPlan.aspect(v.camera().clip(),aspect);
        }
        snapshot();
    }

    /** The view without its translucent sections. */
    public static TerrainFeed.View opaque(TerrainFeed.View v){
        long[][] layers=v.layers().clone();
        if(layers.length>TerrainFeed.TRANSLUCENT)layers[TerrainFeed.TRANSLUCENT]=null;
        return new TerrainFeed.View(v.serial(),layers,v.camera(),v.fades(),v.complete());
    }
    /** The view with every section fully visible (outputs without the game's fog colour to fade from). */
    public static TerrainFeed.View unfaded(TerrainFeed.View v){return new TerrainFeed.View(v.serial(),v.layers(),v.camera());}

    /** The vertex layout arrived: size the plan to the buffers and build the pipelines. */
    private void createPlan(){
        TerrainFeed.Layout l=feed.layout();
        if(l==null)return;
        layout=l;
        plan=new TerrainPlan(vertexBuf.bytes()/l.stride(),indexBuf.bytes()/4-TerrainPlan.SHARED_INDICES);
        if(renderPass!=0)createPipelines(renderPass);
    }

    /** Queued uploads and drops, in order: placed in the arenas, copied (rebased) into the mapped buffers. */
    private void apply(){
        TerrainFeed.Layout l=feed.layout();
        if(l!=null&&!l.equals(layout))throw fail("vertex layout changed from "+layout+" to "+l);
        List<Object> ops=feed.drain();
        for(Object op:ops){
            if(op instanceof TerrainFeed.Drop d){
                if(plan.drop(d.key(),d.layer()))dropsApplied++;
                continue;
            }
            if(op instanceof TerrainFeed.Resort r){
                TerrainPlan.Slot old=plan.slot(r.key(),TerrainFeed.TRANSLUCENT);
                if(old==null)continue;   // never placed (or already dropped): nothing to re-sort
                if(!indicesInRange(r.sortedIndices(),r.indexCount(),old.vertices())){
                    plan.drop(r.key(),TerrainFeed.TRANSLUCENT);
                    uploadsRefusedIndices++;
                    continue;
                }
                TerrainPlan.Slot s=plan.resort(r.key(),r.indexCount());
                if(s==null)continue;
                ByteBuffer src=r.sortedIndices().duplicate().order(ByteOrder.nativeOrder());
                indexView.put((int)((TerrainPlan.SHARED_INDICES+s.sortedFirst())*4),src,src.position(),r.indexCount()*4);
                resortsApplied++;
                continue;
            }
            TerrainFeed.Upload u=(TerrainFeed.Upload)op;
            boolean sorted=u.layer()==TerrainFeed.TRANSLUCENT;
            if(sorted&&!indicesInRange(u.sortedIndices(),u.indexCount(),u.vertices())){
                plan.drop(u.key(),u.layer());
                uploadsRefusedIndices++;
                continue;
            }
            TerrainPlan.Slot s=plan.place(u.key(),u.layer(),u.vertices(),u.indexCount());
            if(s==null){uploadsNoSlot++;continue;}
            TerrainPlan.copyRebased(u.vertexBytes(),vertexView,(int)(s.baseVertex()*layout.stride()),u.vertices(),layout,
                    TerrainPlan.dx(u.key()),TerrainPlan.dy(u.key()),TerrainPlan.dz(u.key()));
            if(sorted){
                ByteBuffer src=u.sortedIndices().duplicate().order(ByteOrder.nativeOrder());
                indexView.put((int)((TerrainPlan.SHARED_INDICES+s.sortedFirst())*4),src,src.position(),u.indexCount()*4);
            }
            uploadsApplied++;
        }
    }

    /** Every sorted index must name one of the mesh's own vertices (the GPU must never read past the mesh). */
    public static boolean indicesInRange(ByteBuffer src,int count,int vertices){
        if(src==null||src.remaining()<(long)count*4)return false;
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder());
        int at=s.position();
        for(int i=0;i<count;i++){
            int v=s.getInt(at+4*i);
            if(v<0||v>=vertices)return false;
        }
        return true;
    }

    /** A newer atlas readback: staged, copied into a fresh image with its mips, the old image retired. */
    private void uploadAtlas(long cb){
        TerrainFeed.Atlas a=feed.atlasNewerThan(atlasVersion);
        if(a==null||a.pixels().capacity()==0)return;
        int levels=a.levels(), last=levels-1;
        long texels=a.offsets()[last]+(long)a.widths()[last]*a.heights()[last];
        long bytes=texels*4;
        Buf staging=buffer("atlas staging",bytes,BUFFER_USAGE_TRANSFER_SRC,false);
        long[] img;
        long view;
        try{
            MemoryUtil.memCopy(MemoryUtil.memAddress(a.pixels()),staging.mapped(),bytes);
            img=image("atlas",FORMAT_R8G8B8A8_UNORM,a.widths()[0],a.heights()[0],levels,IMAGE_USAGE_TRANSFER_DST|IMAGE_USAGE_SAMPLED);
            try{
                view=view(img[0],FORMAT_R8G8B8A8_UNORM,ASPECT_COLOR,levels,"atlas");
            }catch(RuntimeException e){
                c.pjpv(device,img[0],0,fnDestroyImage);
                c.pjpv(device,img[1],0,fnFree);
                throw e;
            }
        }catch(RuntimeException e){
            destroyBuffer(staging);
            throw e;
        }
        imageBarrier(cb,img[0],levels,0,ACCESS_TRANSFER_WRITE,LAYOUT_UNDEFINED,LAYOUT_TRANSFER_DST,STAGE_TOP_OF_PIPE,STAGE_TRANSFER);
        long regions=c.alloc((long)BIC_SIZE*levels);
        try{
            for(int i=0;i<levels;i++){
                long r=regions+(long)BIC_SIZE*i;
                MemoryUtil.memPutLong(r+BIC_OFFSET,a.offsets()[i]*4);
                MemoryUtil.memPutInt(r+BIC_ASPECT,ASPECT_COLOR);
                MemoryUtil.memPutInt(r+BIC_MIP,i);
                MemoryUtil.memPutInt(r+BIC_LAYER,0);
                MemoryUtil.memPutInt(r+BIC_LAYERS,1);
                MemoryUtil.memPutInt(r+BIC_W,a.widths()[i]);
                MemoryUtil.memPutInt(r+BIC_H,a.heights()[i]);
                MemoryUtil.memPutInt(r+BIC_D,1);
            }
            c.pjjiipv(cb,staging.buffer(),img[0],LAYOUT_TRANSFER_DST,levels,regions,fnCopyImage);
        }finally{
            c.release(regions);
        }
        imageBarrier(cb,img[0],levels,ACCESS_TRANSFER_WRITE,ACCESS_SHADER_READ,LAYOUT_TRANSFER_DST,LAYOUT_SHADER_READ_ONLY,
                STAGE_TRANSFER,STAGE_FRAGMENT_SHADER);
        // The staging buffer is read by this frame; the old image may still be sampled by the other frame in flight.
        retired.add(new Retired(0,staging.buffer(),0,staging.memory(),serial));
        if(atlasImage!=0)retired.add(new Retired(1,atlasImage,atlasView,atlasMemory,serial));
        atlasImage=img[0];
        atlasMemory=img[1];
        atlasView=view;
        atlasVersion=a.version();
        atlasWidth=a.widths()[0];
        atlasHeight=a.heights()[0];
        atlasLevels=levels;
        atlasUploads++;
        atlasBytes=bytes;
        feed.atlasTaken(a.version());
    }

    /**
     * The newest animated parts into the atlas image. A frame still in flight may be sampling that image: the first barrier
     * makes the copy wait for it. Parts of an atlas that is not the one held are left for the frame that has it.
     */
    private void uploadAnimation(long cb,int slot){
        if(atlasImage==0)return;
        TerrainFeed.Animation a=feed.animationNewerThan(animationVersion,atlasVersion);
        if(a==null)return;
        long bytes=TerrainFeed.texels(a.rects())*4;
        if(animationStaging[slot]==null||animationStaging[slot].bytes()<bytes){
            Buf fresh=buffer("atlas animation staging",bytes,BUFFER_USAGE_TRANSFER_SRC,false);
            destroyBuffer(animationStaging[slot]);   // its last reader has completed
            animationStaging[slot]=fresh;
        }
        Buf staging=animationStaging[slot];
        MemoryUtil.memCopy(MemoryUtil.memAddress(a.pixels()),staging.mapped(),bytes);
        imageBarrier(cb,atlasImage,atlasLevels,0,ACCESS_TRANSFER_WRITE,LAYOUT_SHADER_READ_ONLY,LAYOUT_TRANSFER_DST,
                STAGE_FRAGMENT_SHADER,STAGE_TRANSFER);
        int n=a.count();
        long regions=c.alloc((long)BIC_SIZE*n), at=0;
        try{
            for(int i=0;i<n;i++){
                long r=regions+(long)BIC_SIZE*i;
                int q=i*TerrainFeed.Animation.INTS, w=a.rects()[q+3], h=a.rects()[q+4];
                MemoryUtil.memPutLong(r+BIC_OFFSET,at);
                MemoryUtil.memPutInt(r+BIC_ASPECT,ASPECT_COLOR);
                MemoryUtil.memPutInt(r+BIC_MIP,a.rects()[q]);
                MemoryUtil.memPutInt(r+BIC_LAYERS,1);
                MemoryUtil.memPutInt(r+BIC_X,a.rects()[q+1]);
                MemoryUtil.memPutInt(r+BIC_Y,a.rects()[q+2]);
                MemoryUtil.memPutInt(r+BIC_W,w);
                MemoryUtil.memPutInt(r+BIC_H,h);
                MemoryUtil.memPutInt(r+BIC_D,1);
                at+=4L*w*h;
            }
            c.pjjiipv(cb,staging.buffer(),atlasImage,LAYOUT_TRANSFER_DST,n,regions,fnCopyImage);
        }finally{
            c.release(regions);
        }
        imageBarrier(cb,atlasImage,atlasLevels,ACCESS_TRANSFER_WRITE,ACCESS_SHADER_READ,LAYOUT_TRANSFER_DST,LAYOUT_SHADER_READ_ONLY,
                STAGE_TRANSFER,STAGE_FRAGMENT_SHADER);
        animationVersion=a.version();
        animationUploads++;
    }

    /** This frame's lightmap into the slot's image, unless it is there already (the slot's previous frame has completed). */
    private void uploadLight(long cb,int slot,byte[] pixels){
        if(Arrays.equals(pixels,lightHeld[slot]))return;
        MemoryUtil.memByteBuffer(lightStaging[slot].mapped(),TerrainFeed.Light.BYTES).put(pixels);
        imageBarrier(cb,lightImage[slot],1,0,ACCESS_TRANSFER_WRITE,LAYOUT_UNDEFINED,LAYOUT_TRANSFER_DST,STAGE_TOP_OF_PIPE,STAGE_TRANSFER);
        long region=c.alloc(BIC_SIZE);
        try{
            MemoryUtil.memPutInt(region+BIC_ASPECT,ASPECT_COLOR);
            MemoryUtil.memPutInt(region+BIC_LAYERS,1);
            MemoryUtil.memPutInt(region+BIC_W,TerrainFeed.Light.SIZE);
            MemoryUtil.memPutInt(region+BIC_H,TerrainFeed.Light.SIZE);
            MemoryUtil.memPutInt(region+BIC_D,1);
            c.pjjiipv(cb,lightStaging[slot].buffer(),lightImage[slot],LAYOUT_TRANSFER_DST,1,region,fnCopyImage);
        }finally{
            c.release(region);
        }
        imageBarrier(cb,lightImage[slot],1,ACCESS_TRANSFER_WRITE,ACCESS_SHADER_READ,LAYOUT_TRANSFER_DST,LAYOUT_SHADER_READ_ONLY,
                STAGE_TRANSFER,STAGE_VERTEX_SHADER);
        lightHeld[slot]=pixels;
        lightUploads++;
    }

    private void imageBarrier(long cb,long image,int levels,int srcAccess,int dstAccess,int oldLayout,int newLayout,int srcStage,int dstStage){
        MemoryUtil.memSet(barrier,0,IMB_SIZE);
        MemoryUtil.memPutInt(barrier,ST_IMAGE_MEMORY_BARRIER);
        MemoryUtil.memPutInt(barrier+IMB_SRC_ACCESS,srcAccess);
        MemoryUtil.memPutInt(barrier+IMB_DST_ACCESS,dstAccess);
        MemoryUtil.memPutInt(barrier+IMB_OLD,oldLayout);
        MemoryUtil.memPutInt(barrier+IMB_NEW,newLayout);
        MemoryUtil.memPutInt(barrier+IMB_SRC_QF,QUEUE_FAMILY_IGNORED);
        MemoryUtil.memPutInt(barrier+IMB_DST_QF,QUEUE_FAMILY_IGNORED);
        MemoryUtil.memPutLong(barrier+IMB_IMAGE,image);
        MemoryUtil.memPutInt(barrier+IMB_ASPECT,ASPECT_COLOR);
        MemoryUtil.memPutInt(barrier+IMB_BASE_MIP,0);
        MemoryUtil.memPutInt(barrier+IMB_LEVELS,levels);
        MemoryUtil.memPutInt(barrier+IMB_BASE_LAYER,0);
        MemoryUtil.memPutInt(barrier+IMB_LAYERS,1);
        c.piiiipipipv(cb,srcStage,dstStage,0,0,0,0,0,1,barrier,fnBarrier);
    }

    /** This slot's descriptor set now samples the current atlas and its lightmap (its previous frame has completed). */
    private void writeSet(int slot){
        MemoryUtil.memSet(imageInfo,0,2L*DII_SIZE);
        MemoryUtil.memSet(write,0,2L*WDS_SIZE);
        for(int i=0;i<2;i++){
            long info=imageInfo+(long)DII_SIZE*i, w=write+(long)WDS_SIZE*i;
            MemoryUtil.memPutLong(info+DII_SAMPLER,i==0?atlasSampler():lightSampler);
            MemoryUtil.memPutLong(info+DII_VIEW,i==0?atlasView:lightView[slot]);
            MemoryUtil.memPutInt(info+DII_LAYOUT,LAYOUT_SHADER_READ_ONLY);
            MemoryUtil.memPutInt(w,ST_WRITE_DESCRIPTOR_SET);
            MemoryUtil.memPutLong(w+WDS_SET,sets[slot]);
            MemoryUtil.memPutInt(w+WDS_BINDING,i);
            MemoryUtil.memPutInt(w+WDS_ARRAY,0);
            MemoryUtil.memPutInt(w+WDS_COUNT,1);
            MemoryUtil.memPutInt(w+WDS_TYPE,DESCRIPTOR_COMBINED_IMAGE_SAMPLER);
            MemoryUtil.memPutAddress(w+WDS_IMAGE,info);
        }
        c.pipipv(device,2,write,0,0,fnUpdateSets);
        setVersion[slot]=atlasVersion;
        setSampler[slot]=atlasSampler();
    }

    /**
     * The frame's commands and, behind room for all of them, the fades into this slot's buffer (grown, never shrunk; its
     * last reader has completed).
     */
    private void writeCommands(int slot,TerrainPlan.Built b){
        int n=b.commandCount();
        if(n==0)return;
        if(indirect[slot]==null||n>indirectCapacity[slot]){
            int cap=Math.max(MIN_COMMANDS,Integer.highestOneBit(n-1)<<1);
            Buf fresh=buffer("indirect",(long)cap*(COMMAND_BYTES+FADE_BYTES),BUFFER_USAGE_INDIRECT|BUFFER_USAGE_VERTEX,true);
            destroyBuffer(indirect[slot]);
            indirect[slot]=fresh;
            indirectCapacity[slot]=cap;
        }
        MemoryUtil.memIntBuffer(indirect[slot].mapped(),n*TerrainPlan.INTS_PER_COMMAND).put(b.commands(),0,n*TerrainPlan.INTS_PER_COMMAND);
        MemoryUtil.memFloatBuffer(indirect[slot].mapped()+fadesAt(slot),n).put(b.fades(),0,n);
    }
    private long fadesAt(int slot){return (long)indirectCapacity[slot]*COMMAND_BYTES;}

    @Override public void draw(long cb,int slot,int width,int height){
        TerrainPlan.Built b=built;
        int calls=0;
        if(b==null||b.commandCount()==0||indirect[slot]==null){
            framesEmpty++;
            lastDrawCalls=0;
            finishFrame();
            return;
        }
        // Letterbox to the game's aspect ratio (the camera matrix carries it), so the image is not stretched. In the game's
        // own frame every pixel must land where OpenGL puts it: always the whole image.
        float w=width, h=height, vw=w, vh=options.inFrame()?h:w/aspect;
        if(vh>h){vh=h;vw=h*aspect;}
        MemoryUtil.memPutFloat(viewport,(w-vw)/2f);
        MemoryUtil.memPutFloat(viewport+4,(h-vh)/2f);
        MemoryUtil.memPutFloat(viewport+8,vw);
        MemoryUtil.memPutFloat(viewport+12,vh);
        MemoryUtil.memPutFloat(viewport+16,0f);
        MemoryUtil.memPutFloat(viewport+20,1f);
        MemoryUtil.memPutInt(scissor,0);
        MemoryUtil.memPutInt(scissor+4,0);
        MemoryUtil.memPutInt(scissor+8,width);
        MemoryUtil.memPutInt(scissor+12,height);
        c.piipv(cb,0,1,viewport,fnViewport);
        c.piipv(cb,0,1,scissor,fnScissor);
        MemoryUtil.memPutLong(setSlot,sets[slot]);
        c.pijiipipv(cb,BIND_POINT_GRAPHICS,pipelineLayout,0,1,setSlot,0,0,fnBindSets);
        MemoryUtil.memPutLong(vbSlot,vertexBuf.buffer());
        MemoryUtil.memPutLong(vbOffset,0);
        MemoryUtil.memPutLong(vbSlot+8,indirect[slot].buffer());
        MemoryUtil.memPutLong(vbOffset+8,fadesAt(slot));
        c.piippv(cb,0,2,vbSlot,vbOffset,fnBindVertex);
        c.pjjiv(cb,indexBuf.buffer(),0,INDEX_UINT32,fnBindIndex);
        int stages=SHADER_STAGE_VERTEX|SHADER_STAGE_FRAGMENT;
        for(int i=0;i<16;i++)MemoryUtil.memPutFloat(push+4L*i,clip[i]);
        c.pjiiipv(cb,pipelineLayout,stages,0,Spirv.PUSH_REGION_OFFSET,push,fnPush);
        for(int i=0;i<TerrainFeed.Light.FOG;i++)MemoryUtil.memPutFloat(push+Spirv.PUSH_FOG_OFFSET+4L*i,fog[i]);
        MemoryUtil.memPutFloat(push+Spirv.PUSH_FILTER_OFFSET,1f/atlasWidth);
        MemoryUtil.memPutFloat(push+Spirv.PUSH_FILTER_OFFSET+4,1f/atlasHeight);
        MemoryUtil.memPutFloat(push+Spirv.PUSH_FILTER_OFFSET+8,filter.supersample()?1f:0f);
        MemoryUtil.memPutFloat(push+Spirv.PUSH_FILTER_OFFSET+12,0f);
        c.pjiiipv(cb,pipelineLayout,stages,Spirv.PUSH_FOG_OFFSET,Spirv.PUSH_BYTES-Spirv.PUSH_FOG_OFFSET,push+Spirv.PUSH_FOG_OFFSET,fnPush);
        long bound=0, buffer=indirect[slot].buffer();
        long region=push+Spirv.PUSH_REGION_OFFSET;
        for(TerrainPlan.Draw d:b.draws()){
            long pipeline=d.layer()==TerrainFeed.TRANSLUCENT?translucentPipeline:opaquePipeline;
            if(pipeline!=bound){c.pijv(cb,BIND_POINT_GRAPHICS,pipeline,fnBindPipeline);bound=pipeline;}
            MemoryUtil.memPutFloat(region,d.offsetX());
            MemoryUtil.memPutFloat(region+4,d.offsetY());
            MemoryUtil.memPutFloat(region+8,d.offsetZ());
            MemoryUtil.memPutFloat(region+12,CUTOFF[d.layer()]);
            c.pjiiipv(cb,pipelineLayout,stages,Spirv.PUSH_REGION_OFFSET,Spirv.PUSH_FOG_OFFSET-Spirv.PUSH_REGION_OFFSET,region,fnPush);
            if(multiDraw){
                c.pjjiiv(cb,buffer,(long)d.first()*COMMAND_BYTES,d.count(),COMMAND_BYTES,fnDrawIndirect);
                calls++;
            }else{
                for(int i=0;i<d.count();i++){
                    MemoryUtil.memPutLong(vbOffset+8,fadesAt(slot)+(long)(d.first()+i)*FADE_BYTES);
                    c.piippv(cb,1,1,vbSlot+8,vbOffset+8,fnBindVertex);
                    c.pjjiiv(cb,buffer,(long)(d.first()+i)*COMMAND_BYTES,1,COMMAND_BYTES,fnDrawIndirect);
                    calls++;
                }
            }
        }
        drawCalls+=calls;
        lastDrawCalls=calls;
        framesDrawn++;
        finishFrame();
    }

    private void finishFrame(){
        long ns=System.nanoTime()-prepareStartNs;
        frameNsTotal+=ns;
        if(ns>frameNsMax)frameNsMax=ns;
    }

    private void snapshot(){
        TerrainPlan p=plan;
        if(p==null)return;
        lastRegions=p.lastRegions;
        lastCulled=p.lastCulled;
        lastSections=p.lastCommands;
        lastMissing=p.lastMissing;
        lastFading=p.lastFading;
        sectionsFaded=p.sectionsFaded;
        regionsDrawn=p.regionsDrawn;
        regionsCulled=p.regionsCulled;
        sectionsDrawn=p.sectionsDrawn;
        missingSections=p.missing;
        slots=p.slots();
        vertexBytesUsed=p.vertexUnitsUsed()*layout.stride();
        vertexBytesPeak=p.vertexUnitsPeak()*layout.stride();
    }

    /** Destroys objects retired at or before `frame` (every frame that could use them has completed). */
    private void retire(long frame){
        while(!retired.isEmpty()&&retired.peekFirst().frame()<=frame)destroyRetired(retired.pollFirst());
    }
    private void destroyRetired(Retired r){
        if(r.kind()==0){
            c.pjpv(device,r.a(),0,fnDestroyBuffer);
        }else{
            if(r.b()!=0)c.pjpv(device,r.b(),0,fnDestroyView);
            c.pjpv(device,r.a(),0,fnDestroyImage);
        }
        c.pjpv(device,r.memory(),0,fnFree);
    }

    // ---------------------------------------------------------------- Scene: teardown

    private interface Step{void run();}
    private void attempt(String what,Step s){
        try{s.run();}catch(RuntimeException|LinkageError e){if(failure==null)failure="teardown "+what+": "+e;}
    }

    @Override public void destroy(){
        if(c==null)return;
        if(device!=0){
            attempt("retired",()->{while(!retired.isEmpty())destroyRetired(retired.pollFirst());});
            attempt("pipelines",this::destroyPipelines);
            attempt("depth",this::releaseSize);
            attempt("atlas",()->{
                if(atlasView!=0)c.pjpv(device,atlasView,0,fnDestroyView);
                if(atlasImage!=0)c.pjpv(device,atlasImage,0,fnDestroyImage);
                if(atlasMemory!=0)c.pjpv(device,atlasMemory,0,fnFree);
                atlasView=atlasImage=atlasMemory=0;
            });
            attempt("indirect",()->{for(int i=0;i<FRAMES;i++){destroyBuffer(indirect[i]);indirect[i]=null;}});
            attempt("vertices",()->{destroyBuffer(vertexBuf);vertexBuf=null;});
            attempt("indices",()->{destroyBuffer(indexBuf);indexBuf=null;});
            attempt("lightmaps",()->{
                for(int i=0;i<FRAMES;i++){
                    destroyBuffer(lightStaging[i]);
                    if(lightView[i]!=0)c.pjpv(device,lightView[i],0,fnDestroyView);
                    if(lightImage[i]!=0)c.pjpv(device,lightImage[i],0,fnDestroyImage);
                    if(lightMemory[i]!=0)c.pjpv(device,lightMemory[i],0,fnFree);
                    lightStaging[i]=null;
                    lightHeld[i]=null;
                    lightView[i]=lightImage[i]=lightMemory[i]=0;
                }
            });
            attempt("samplers",()->{
                for(long s:samplers)if(s!=0)c.pjpv(device,s,0,fnDestroySampler);
                Arrays.fill(samplers,0);
                if(lightSampler!=0)c.pjpv(device,lightSampler,0,fnDestroySampler);
                lightSampler=0;
            });
            attempt("atlas animation",()->{for(int i=0;i<FRAMES;i++){destroyBuffer(animationStaging[i]);animationStaging[i]=null;}});
            attempt("pipeline layout",()->{if(pipelineLayout!=0)c.pjpv(device,pipelineLayout,0,fnDestroyLayout);pipelineLayout=0;});
            attempt("descriptor pool",()->{if(descriptorPool!=0)c.pjpv(device,descriptorPool,0,fnDestroyPool);descriptorPool=0;});
            attempt("set layout",()->{if(setLayout!=0)c.pjpv(device,setLayout,0,fnDestroySetLayout);setLayout=0;});
            attempt("shaders",()->{
                if(vertexShader!=0)c.pjpv(device,vertexShader,0,fnDestroyShader);
                if(fragmentShader!=0)c.pjpv(device,fragmentShader,0,fnDestroyShader);
                vertexShader=fragmentShader=0;
            });
        }
        vertexView=indexView=null;
        attempt("native memory",c::freeAll);
        device=0;
    }

    // ---------------------------------------------------------------- report helpers
    public double frameMsAverage(){long n=framesDrawn+framesEmpty;return n==0?0:frameNsTotal/1e6/n;}
    public double intervalMsAverage(){return intervals==0?0:intervalNsTotal/1e6/intervals;}
    public long queuedBytes(){return feed.queuedBytes();}
}
