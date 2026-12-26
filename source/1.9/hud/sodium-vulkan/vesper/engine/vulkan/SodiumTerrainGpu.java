package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.ShaderCode.T.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;
import static vesper.engine.vulkan.VulkanGpu.require;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.LogicOp;
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.class_12137;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;
import vesper.engine.vulkan.ShaderCode.Link;
import vesper.engine.vulkan.ShaderCode.Uniforms;
import vesper.engine.vulkan.ShaderCode.V;

/**
 * Draws terrain straight from vertices of 20 bytes in Sodium's compact format (bridge.SodiumMesh describes it), with Vesper's own
 * shader. Knows no class of Sodium: SodiumTerrain says what to draw. It is in this package for what VulkanGpu is made of, and in
 * this folder because only Sodium's vertices need it; no build script compiles it.
 *
 * The shader was written from the vertex format and from pictures: SodiumTerrainProbe draws the same buffers with Sodium's own
 * renderer on OpenGL and compares. Sodium's shader files were not read.
 *
 * One render pass per call, around nothing but draws: whatever has to be copied is recorded by the caller before.
 */
public final class SodiumTerrainGpu implements AutoCloseable{
    /** Bytes of a vertex, and where its four parts are. */
    public static final int STRIDE=20;
    private static final int POSITION=0, COLOR=8, TEXTURE=12, LIGHT=16;
    /** Sections of a region, each with one number in `fades`. */
    public static final int SECTIONS=256;
    private static final int FORMAT_R32_SINT=99, FORMAT_R32G32_SINT=102, LIMIT_SUBTEXEL_BITS=LIMITS+252;

    public record Target(GpuTextureView color,GpuTextureView depth){}
    public record Textures(GpuTextureView atlas,class_12137 atlasSampler,GpuTextureView light,class_12137 lightSampler){}
    /**
     * What is the same for all of a layer. Fog: colour with its strength as alpha, then start and end of the two fogs.
     * fadeMillis = how long a new section takes to appear, 0 = at once. supersample = four samples a pixel instead of one.
     */
    public record Look(Matrix4fc projection,Matrix4fc modelView,float fogRed,float fogGreen,float fogBlue,float fogAlpha,
                       float environmentStart,float environmentEnd,float distanceStart,float distanceEnd,float fadeMillis,boolean supersample){}
    /**
     * x, y, z: its corner as seen from the camera. fades: when each section was built, `now` on the same clock, in milliseconds; a `now`
     * below 0 = so long after all of them that none is still appearing.
     * draws: `count` times first index, number of indices, first vertex; they are made in this order. Indices are 32 bits, six for
     * each quad of four vertices, and drawn only as far as `indices` knows them.
     */
    public record Region(GpuBuffer vertices,QuadIndices indices,GpuBuffer fades,float x,float y,float z,int now,int[] draws,int count){}

    // ---------------------------------------------------------------- the shader

    private static final Uniforms LAYER=Uniforms.of("Layer","ProjMat",MAT4,"ModelViewMat",MAT4,"FogColor",VEC4,"Environment",VEC2,"Distance",VEC2,
            "TexelSize",VEC2,"Inset",VEC2,"FadeMillis",FLOAT,"Supersample",INT),
            REGION=Uniforms.of("Region","Corner",VEC3,"Now",INT);
    /** What the two bits of a vertex's material say about alpha: nothing is cut, or everything below this. Measured (SodiumTerrainProbe, walls). */
    private static final double[] CUTOFFS={0,0.01,0.5,1};

    private static V bits(ShaderCode c,V of,int from,int mask){return c.and(c.right(of,c.i(from)),c.i(mask));}

    private static void vertex(ShaderCode c){
        V packed=c.in("Position",GpuShaders.Kind.SHORT2), data=c.in("LightMaterialSection",GpuShaders.Kind.BYTES_OF_1), high=c.get(packed,0), low=c.get(packed,1);
        V[] axis=new V[3];
        for(int k=0;k<3;k++)axis[k]=c.or(c.left(bits(c,high,10*k,1023),c.i(10)),bits(c,low,10*k,1023));
        // 20 bits for 32 blocks, from 8 blocks before the section's corner: exact in a float.
        V place=c.sub(c.mul(c.real(c.join(axis)),c.f(32f/(1<<20))),c.f(8));
        V section=c.and(c.get(data,3),c.i(255)), corner=c.join(bits(c,section,5,7),bits(c,section,0,3),bits(c,section,2,7));
        V at=c.add(c.add(place,c.mul(c.real(corner),c.f(16))),c.uniform(REGION,"Corner"));
        c.position(c.mul(c.uniform(LAYER,"ProjMat"),c.uniform(LAYER,"ModelViewMat"),c.join(at,c.f(1))));
        c.out("distance",c.join(c.length(at),c.max(c.length(c.get(at,0,2)),c.abs(c.get(at,1)))));
        // Light counts 16 for a level and is already moved to the middle of its texel; the texture has 16 levels.
        V light=c.div(c.real(c.join(c.and(c.get(data,0),c.i(255)),c.and(c.get(data,1),c.i(255)))),c.f(256));
        c.out("color",c.mul(c.in("Color",GpuShaders.Kind.COLOR),c.sample("Light",light)));
        V texture=c.in("Texture",GpuShaders.Kind.SHORT2), uv=c.div(c.real(c.and(texture,c.join(c.i(0x7FFF),c.i(0x7FFF)))),c.f(1<<15));
        // The top bit tells on which side of its quad's middle the corner is; a hair towards it keeps the neighbours in the atlas out.
        V sides=c.sub(c.mul(c.real(c.and(c.right(texture,c.join(c.i(15),c.i(15))),c.join(c.i(1),c.i(1)))),c.f(2)),c.f(1));
        c.out("uv",c.add(uv,c.mul(sides,c.uniform(LAYER,"Inset"))));
        V[] cutoffs=new V[CUTOFFS.length];
        for(int i=0;i<cutoffs.length;i++)cutoffs[i]=c.f(CUTOFFS[i]);
        c.out("cutoff",c.pick(bits(c,c.get(data,2),1,3),cutoffs),true);
        V now=c.uniform(REGION,"Now"), age=c.real(c.sub(now,c.number("Fades",section))), period=c.uniform(LAYER,"FadeMillis");
        V appearing=c.choose(c.less(c.f(0),period),c.clamp(c.div(age,c.max(period,c.f(1))),0,1),c.f(1));
        c.out("shown",c.choose(c.less(c.real(now),c.f(0)),c.f(1),appearing),true);
    }

    /** 0 up to start (decided first), 1 from end on, linear between. */
    private static V fog(ShaderCode c,V distance,V range){
        V start=c.get(range,0), end=c.get(range,1);
        return c.choose(c.atMost(distance,start),c.f(0),c.choose(c.atLeast(distance,end),c.f(1),c.div(c.sub(distance,start),c.sub(end,start))));
    }
    /** Texel edges as smooth as one pixel, or four samples a pixel where texels are small: as in Spirv.terrainFragment. */
    private static V texel(ShaderCode c){
        V uv=c.from("uv"), unit=c.uniform(LAYER,"TexelSize"), du=c.across(uv), dv=c.down(uv), pixel=c.sqrt(c.add(c.mul(du,du),c.mul(dv,dv)));
        V texels=c.div(uv,unit), before=c.sub(c.round(texels),c.f(0.5));
        V step=c.add(c.div(c.mul(c.sub(c.sub(texels,before),c.f(0.5)),unit),pixel),c.f(0.5));
        V sharp=c.sample("Atlas",c.mul(c.add(before,c.clamp(step,0,1)),unit),du,dv);
        return c.branch(c.equal(c.uniform(LAYER,"Supersample"),c.i(1)),()->{
            V small=c.min(c.get(unit,0),c.get(unit,1)), share=c.smoothstep(small,c.mul(small,c.f(2)),c.max(c.get(pixel,0),c.get(pixel,1)));
            V level=c.max(c.f(0),c.log2(c.div(c.sqrt(c.mul(c.length(du),c.length(dv))),small))), low=c.floor(level);
            V[] sums=new V[2];
            for(double[] p:new double[][]{{0.125,0.375},{-0.125,-0.375},{0.375,-0.125},{-0.375,0.125}})for(int l=0;l<2;l++){
                V s=c.sample("Atlas",c.add(uv,c.mul(c.constant(p),unit)),l==0?low:c.add(low,c.f(1)));
                sums[l]=sums[l]==null?s:c.add(sums[l],s);
            }
            return c.mix(sharp,c.mul(c.mix(sums[0],sums[1],c.sub(level,low)),c.f(0.25)),share);
        },()->sharp);
    }
    private static void fragment(ShaderCode c,boolean cut){
        V color=c.mul(texel(c),c.from("color")), fog=c.uniform(LAYER,"FogColor");
        if(cut)c.discard(c.less(c.alpha(color),c.from("cutoff")));
        V distance=c.from("distance"), strength=c.max(fog(c,c.get(distance,0),c.uniform(LAYER,"Environment")),fog(c,c.get(distance,1),c.uniform(LAYER,"Distance")));
        // A new section comes out of the fog: it is a third fog that gets thinner, and the thickest of the three counts.
        strength=c.max(strength,c.sub(c.f(1),c.from("shown")));
        c.color(c.join(c.mix(c.rgb(color),c.rgb(fog),c.mul(strength,c.alpha(fog))),c.alpha(color)));
    }
    /** Flat values are the same at all corners of a quad, so it does not matter which corner a driver takes them from: not marked as flat. */
    private static GpuShaders.Program program(boolean cut){
        Link link=new Link(null,"");
        ShaderCode v=new ShaderCode(link,false), f=new ShaderCode(link,true);
        vertex(v);
        fragment(f,cut);
        return new GpuShaders.Program("Sodium terrain"+(cut?", cut":""),v.words(),f.words(),List.copyOf(link.blocks.values()),List.copyOf(link.textures.values()),
                List.copyOf(link.attributes.values()),false,false);
    }

    // ---------------------------------------------------------------- pipelines

    private record Key(RenderPipeline state,boolean cut,int color){}

    private final VulkanGpu device;
    private final GpuContext gpu;
    /**
     * One pair for all renderers there will ever be. A device keeps what it made for a shader pair until it closes, and knows a pair only
     * by the object: pairs of its own for each renderer would gather with every change of world and every F3+A.
     */
    private static final GpuShaders.Program WHOLE=program(false), CUT=program(true);
    private final Map<Key,Long> pipelines=new HashMap<>();
    private final int subTexels;
    private final long name, fnPipelines, fnDestroyPipeline, fnFramebuffer, fnDestroyFramebuffer, fnBeginPass, fnEndPass, fnBindPipeline, fnBindSets, fnBindVertex,
            fnBindIndex, fnViewport, fnScissor, fnDrawIndexed, fnUpdate, fnView, fnDestroyView;
    private boolean closed;

    public SodiumTerrainGpu(VulkanGpu device){
        this.device=device;
        gpu=device.gpu;
        fnPipelines=gpu.fn("vkCreateGraphicsPipelines"); fnDestroyPipeline=gpu.fn("vkDestroyPipeline");
        fnFramebuffer=gpu.fn("vkCreateFramebuffer"); fnDestroyFramebuffer=gpu.fn("vkDestroyFramebuffer");
        fnBeginPass=gpu.fn("vkCmdBeginRenderPass"); fnEndPass=gpu.fn("vkCmdEndRenderPass");
        fnBindPipeline=gpu.fn("vkCmdBindPipeline"); fnBindSets=gpu.fn("vkCmdBindDescriptorSets"); fnBindVertex=gpu.fn("vkCmdBindVertexBuffers");
        fnBindIndex=gpu.fn("vkCmdBindIndexBuffer"); fnViewport=gpu.fn("vkCmdSetViewport"); fnScissor=gpu.fn("vkCmdSetScissor");
        fnDrawIndexed=gpu.fn("vkCmdDrawIndexed"); fnUpdate=gpu.fn("vkUpdateDescriptorSets");
        fnView=gpu.fn("vkCreateBufferView"); fnDestroyView=gpu.fn("vkDestroyBufferView");
        long props=gpu.c.alloc(PROPS_SIZE);
        try{
            gpu.c.ppv(gpu.physical(),props,gpu.need("vkGetPhysicalDeviceProperties"));
            subTexels=1<<Math.clamp(MemoryUtil.memGetInt(props+LIMIT_SUBTEXEL_BITS),4,16);
        }finally{
            gpu.c.release(props);
        }
        name=gpu.c.cstr("main");   // last, because close() frees it
        gpu.live.add(this);
    }

    /** Why a layer with this state cannot be drawn here; null = it can. Only the state counts: its shaders and vertex format are not used. */
    public static String problem(RenderPipeline p){
        if(p.getColorLogic()!=LogicOp.NONE)return "colour logic "+p.getColorLogic();
        if(p.getPolygonMode()!=PolygonMode.FILL)return "polygon mode "+p.getPolygonMode();
        if(p.getDepthBiasConstant()!=0||p.getDepthBiasScaleFactor()!=0)return "a depth bias";
        return null;
    }

    private long pipeline(RenderPipeline p,boolean cutting,int color){
        Key key=new Key(p,cutting,color);
        Long known=pipelines.get(key);
        if(known!=null)return known;
        String problem=problem(p);
        if(problem!=null)throw new GpuContext.Refused(p.getLocation()+" has "+problem);
        long made=create(p,device.pipelines.layout(cutting?CUT:WHOLE),color);
        pipelines.put(key,made);
        return made;
    }
    private long create(RenderPipeline p,GpuPipelines.Layout l,int color){
        List<GpuShaders.Attribute> attributes=l.program().attributes();
        int n=attributes.size();
        long stages=gpu.c.alloc(2L*PSS_SIZE), binding=gpu.c.alloc(VIB_SIZE), attrs=gpu.c.alloc((long)VIA_SIZE*n), vi=gpu.struct(PVI_SIZE,ST_PIPELINE_VERTEX_INPUT),
                ia=gpu.struct(PIA_SIZE,ST_PIPELINE_INPUT_ASSEMBLY), vp=gpu.struct(PVS_SIZE,ST_PIPELINE_VIEWPORT), rs=gpu.struct(PRS_SIZE,ST_PIPELINE_RASTERIZATION),
                ms=gpu.struct(PMS_SIZE,ST_PIPELINE_MULTISAMPLE), ds=gpu.struct(PDS_SIZE,ST_PIPELINE_DEPTH_STENCIL), blend=gpu.c.alloc(PCBA_SIZE),
                cb=gpu.struct(PCB_SIZE,ST_PIPELINE_COLOR_BLEND), states=gpu.c.alloc(8), dynamic=gpu.struct(PDY_SIZE,ST_PIPELINE_DYNAMIC),
                info=gpu.struct(GPCI_SIZE,ST_GRAPHICS_PIPELINE_CREATE_INFO), out=gpu.c.alloc(8);
        try{
            for(int i=0;i<2;i++){
                long s=stages+(long)PSS_SIZE*i;
                MemoryUtil.memPutInt(s,ST_PIPELINE_SHADER_STAGE);
                MemoryUtil.memPutInt(s+PSS_STAGE,i==0?SHADER_STAGE_VERTEX:SHADER_STAGE_FRAGMENT);
                MemoryUtil.memPutLong(s+PSS_MODULE,i==0?l.vertex():l.fragment());
                MemoryUtil.memPutAddress(s+PSS_NAME,name);
            }
            MemoryUtil.memPutInt(binding+VIB_STRIDE,STRIDE);
            MemoryUtil.memPutInt(binding+VIB_RATE,INPUT_RATE_VERTEX);
            for(int i=0;i<n;i++){
                GpuShaders.Attribute a=attributes.get(i);
                long at=attrs+(long)VIA_SIZE*i;
                MemoryUtil.memPutInt(at+VIA_LOCATION,a.location());
                // Read as signed: the shader masks the bits it wants, so the sign never matters.
                int[] is=switch(a.name()){
                    case "Position"->new int[]{FORMAT_R32G32_SINT,POSITION};
                    case "Color"->new int[]{FORMAT_R8G8B8A8_UNORM,COLOR};
                    case "Texture"->new int[]{FORMAT_R16G16_SINT,TEXTURE};
                    case "LightMaterialSection"->new int[]{FORMAT_R8G8B8A8_SINT,LIGHT};
                    default->throw new IllegalStateException("attribute "+a.name());
                };
                MemoryUtil.memPutInt(at+VIA_FORMAT,is[0]);
                MemoryUtil.memPutInt(at+VIA_OFFSET,is[1]);
            }
            MemoryUtil.memPutInt(vi+PVI_BINDING_COUNT,1);
            MemoryUtil.memPutAddress(vi+PVI_BINDINGS,binding);
            MemoryUtil.memPutInt(vi+PVI_ATTRIBUTE_COUNT,n);
            MemoryUtil.memPutAddress(vi+PVI_ATTRIBUTES,attrs);
            MemoryUtil.memPutInt(ia+PIA_TOPOLOGY,TOPOLOGY_TRIANGLE_LIST);
            MemoryUtil.memPutInt(vp+PVS_VIEWPORT_COUNT,1);
            MemoryUtil.memPutInt(vp+PVS_SCISSOR_COUNT,1);
            MemoryUtil.memPutInt(rs+PRS_POLYGON,POLYGON_FILL);
            MemoryUtil.memPutInt(rs+PRS_CULL,p.isCull()?CULL_BACK:CULL_NONE);
            MemoryUtil.memPutInt(rs+PRS_FRONT,FRONT_CW);   // OpenGL's counter-clockwise (GpuPipelines)
            MemoryUtil.memPutFloat(rs+PRS_LINE_WIDTH,1f);
            MemoryUtil.memPutInt(ms+PMS_SAMPLES,SAMPLES_1);
            if(p.getDepthTestFunction()!=DepthTestFunction.NO_DEPTH_TEST){
                MemoryUtil.memPutInt(ds+PDS_TEST,VK_TRUE);
                MemoryUtil.memPutInt(ds+PDS_WRITE,p.isWriteDepth()?VK_TRUE:0);
                MemoryUtil.memPutInt(ds+PDS_COMPARE,GpuPipelines.compare(p.getDepthTestFunction()));
            }
            MemoryUtil.memPutFloat(ds+PDS_MAX_BOUNDS,1f);
            MemoryUtil.memPutInt(blend+PCBA_WRITE_MASK,(p.isWriteColor()?0x7:0)|(p.isWriteAlpha()?0x8:0));
            if(p.getBlendFunction().isPresent()){
                BlendFunction f=p.getBlendFunction().get();
                MemoryUtil.memPutInt(blend+PCBA_ENABLE,VK_TRUE);
                MemoryUtil.memPutInt(blend+PCBA_SRC_COLOR,GpuPipelines.factor(f.sourceColor()));
                MemoryUtil.memPutInt(blend+PCBA_DST_COLOR,GpuPipelines.factor(f.destColor()));
                MemoryUtil.memPutInt(blend+PCBA_SRC_ALPHA,GpuPipelines.factor(f.sourceAlpha()));
                MemoryUtil.memPutInt(blend+PCBA_DST_ALPHA,GpuPipelines.factor(f.destAlpha()));
            }
            MemoryUtil.memPutInt(cb+PCB_ATTACHMENT_COUNT,1);
            MemoryUtil.memPutAddress(cb+PCB_ATTACHMENTS,blend);
            MemoryUtil.memPutInt(states,DYNAMIC_VIEWPORT);
            MemoryUtil.memPutInt(states+4,DYNAMIC_SCISSOR);
            MemoryUtil.memPutInt(dynamic+PDY_COUNT,2);
            MemoryUtil.memPutAddress(dynamic+PDY_STATES,states);
            MemoryUtil.memPutInt(info+GPCI_STAGE_COUNT,2);
            MemoryUtil.memPutAddress(info+GPCI_STAGES,stages);
            MemoryUtil.memPutAddress(info+GPCI_VERTEX_INPUT,vi);
            MemoryUtil.memPutAddress(info+GPCI_INPUT_ASSEMBLY,ia);
            MemoryUtil.memPutAddress(info+GPCI_VIEWPORT,vp);
            MemoryUtil.memPutAddress(info+GPCI_RASTERIZATION,rs);
            MemoryUtil.memPutAddress(info+GPCI_MULTISAMPLE,ms);
            MemoryUtil.memPutAddress(info+GPCI_DEPTH_STENCIL,ds);
            MemoryUtil.memPutAddress(info+GPCI_COLOR_BLEND,cb);
            MemoryUtil.memPutAddress(info+GPCI_DYNAMIC,dynamic);
            MemoryUtil.memPutLong(info+GPCI_LAYOUT,l.pipeline());
            MemoryUtil.memPutLong(info+GPCI_RENDER_PASS,device.pipelines.pass(color,false,true,false));
            MemoryUtil.memPutInt(info+GPCI_BASE_INDEX,-1);
            gpu.check(gpu.result("vkCreateGraphicsPipelines",()->gpu.t.pjipppi(gpu.device,0,1,info,0,out,fnPipelines)),"vkCreateGraphicsPipelines (Sodium terrain, "+p.getLocation()+")");
            return MemoryUtil.memGetLong(out);
        }finally{
            for(long m:new long[]{out,info,dynamic,states,cb,blend,ds,ms,rs,vp,ia,vi,attrs,binding,stages})gpu.c.release(m);
        }
    }

    // ---------------------------------------------------------------- drawing

    private VulkanObjects.View attachment(GpuTextureView view,boolean depth){
        VulkanObjects.View v=VulkanEncoder.view(gpu,view);
        require((v.texture.usage()&GpuTexture.USAGE_RENDER_ATTACHMENT)!=0,"texture was not made for drawing into: "+v.texture.getLabel());
        require(depth?v.texture.getFormat().hasDepthAspect():v.texture.getFormat()==TextureFormat.RGBA8,"cannot draw terrain into "+v.texture.getFormat());
        return v;
    }
    private VulkanObjects.View texture(GpuTextureView view,class_12137 sampler){
        VulkanObjects.View v=VulkanEncoder.view(gpu,view);
        require((v.texture.usage()&GpuTexture.USAGE_TEXTURE_BINDING)!=0&&!v.texture.cube,"texture was not made for this: "+v.texture.getLabel());
        VulkanEncoder.sampler(gpu,sampler);
        return v;
    }

    /**
     * Draws one layer: the regions in this order, each region's draws in theirs. `state` = depth test, blending and culling;
     * discard = whether pixels below their vertex's cutoff are left out. Everything is checked before anything is recorded; a mistake in one
     * region throws, and none is drawn.
     */
    public void draw(RenderPipeline state,boolean discard,Target target,Textures textures,Look look,List<Region> regions){
        if(closed)throw new IllegalStateException("the terrain renderer is closed");
        VulkanObjects.View color=attachment(target.color(),false), depth=attachment(target.depth(),true), atlas=texture(textures.atlas(),textures.atlasSampler()),
                light=texture(textures.light(),textures.lightSampler());
        int w=color.getWidth(0), h=color.getHeight(0);
        require(depth.getWidth(0)>=w&&depth.getHeight(0)>=h,"the depth texture is smaller than the colour texture");
        for(Region r:regions)check(r);
        if(regions.isEmpty())return;
        long pipeline=pipeline(state,discard,color.texture.format);
        GpuPipelines.Layout layout=device.pipelines.layout(discard?CUT:WHOLE);

        int layerBytes=aligned(LAYER.bytes()), regionBytes=aligned(REGION.bytes());
        ByteBuffer data=MemoryUtil.memCalloc(Math.addExact(layerBytes,Math.multiplyExact(regionBytes,regions.size())));
        VulkanObjects.Buffer uniforms;
        try{
            layer(MemoryUtil.memAddress(data),look,atlas);
            for(int i=0;i<regions.size();i++){
                Region r=regions.get(i);
                long at=MemoryUtil.memAddress(data)+layerBytes+(long)regionBytes*i;
                MemoryUtil.memPutFloat(at,r.x());
                MemoryUtil.memPutFloat(at+4,r.y());
                MemoryUtil.memPutFloat(at+8,r.z());
                MemoryUtil.memPutInt(at+12,r.now());
            }
            uniforms=(VulkanObjects.Buffer)device.createBuffer(()->"Sodium terrain",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_HINT_CLIENT_STORAGE,data);
        }finally{
            MemoryUtil.memFree(data);
        }
        // From here on it goes when the GPU is done with this batch, whatever happens.
        try(uniforms){
            // Writes nothing, but throws if the game has a render pass open: this one must not begin inside it.
            device.createCommandEncoder().writeToBuffer(uniforms.slice(),ByteBuffer.allocateDirect(0));
            record(pipeline,layout,color,depth,w,h,regions,uniforms,layerBytes,regionBytes,atlas,(VulkanObjects.Sampler)textures.atlasSampler(),light,(VulkanObjects.Sampler)textures.lightSampler());
        }
    }

    private void check(Region r){
        VulkanObjects.Buffer v=VulkanEncoder.buffer(gpu,r.vertices(),GpuBuffer.USAGE_VERTEX,"vertices"),
                i=VulkanEncoder.buffer(gpu,r.indices()==null?null:r.indices().of,GpuBuffer.USAGE_INDEX,"indices"),
                f=VulkanEncoder.buffer(gpu,r.fades(),GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER,"texels");
        require(f.size()>=4L*SECTIONS,f.size()+" bytes are too few for the times of "+SECTIONS+" sections");
        require(r.count()>=0&&3L*r.count()<=r.draws().length,r.count()+" draws in a list of "+r.draws().length);
        long indices=i.size()/4, vertices=v.size()/STRIDE;
        for(int d=0;d<r.count();d++){
            int first=r.draws()[3*d], count=r.draws()[3*d+1], base=r.draws()[3*d+2];
            require(first>=0&&count>=0&&(long)first+count<=indices,count+" indices from "+first+" are outside the index buffer of "+indices);
            // What the indices say was looked at when they were written. An index outside the vertices would have the GPU read anything.
            long reach=r.indices().reach(first,count);
            require(reach>=0,count+" indices from "+first+" are not known as whole quads");
            require(base>=0&&base+reach<=vertices,"the vertices of "+count+" indices from vertex "+base+" are outside the vertex buffer of "+vertices);
        }
    }
    /**
     * How far coordinates are moved inwards in an atlas side of so many texels: one step of the vertices' 15 bits, less the smallest step the
     * GPU's filter knows. Measured for sides from 64 to 8192 as what Sodium tells its shader (GameTerrain); below 128 it is negative there too.
     */
    public float inset(int texels){return 1f/(1<<15)-1/((float)texels*subTexels);}
    private int aligned(int bytes){return (bytes+gpu.uniformAlignment-1)/gpu.uniformAlignment*gpu.uniformAlignment;}
    private static long at(long block,String member){return block+LAYER.members().get(LAYER.index(member)).offset();}
    private static void pair(long at,float a,float b){
        MemoryUtil.memPutFloat(at,a);
        MemoryUtil.memPutFloat(at+4,b);
    }
    private void layer(long to,Look look,VulkanObjects.View atlas){
        look.projection().getToAddress(at(to,"ProjMat"));
        look.modelView().getToAddress(at(to,"ModelViewMat"));
        long fog=at(to,"FogColor");
        pair(fog,look.fogRed(),look.fogGreen());
        pair(fog+8,look.fogBlue(),look.fogAlpha());
        pair(at(to,"Environment"),look.environmentStart(),look.environmentEnd());
        pair(at(to,"Distance"),look.distanceStart(),look.distanceEnd());
        int w=atlas.getWidth(0), h=atlas.getHeight(0);
        pair(at(to,"TexelSize"),1f/w,1f/h);
        pair(at(to,"Inset"),inset(w),inset(h));
        MemoryUtil.memPutFloat(at(to,"FadeMillis"),look.fadeMillis());
        MemoryUtil.memPutInt(at(to,"Supersample"),look.supersample()?1:0);
    }

    private void record(long pipeline,GpuPipelines.Layout layout,VulkanObjects.View color,VulkanObjects.View depth,int w,int h,List<Region> regions,VulkanObjects.Buffer uniforms,
                        int layerBytes,int regionBytes,VulkanObjects.View atlas,VulkanObjects.Sampler atlasSampler,VulkanObjects.View light,VulkanObjects.Sampler lightSampler){
        long renderPass=device.pipelines.pass(color.texture.format,false,true,false);
        long info=gpu.struct(FBCI_SIZE,ST_FRAMEBUFFER_CREATE_INFO), views=gpu.c.alloc(16), begin=gpu.struct(RPBI_SIZE,ST_RENDER_PASS_BEGIN_INFO), area=gpu.c.alloc(VIEWPORT_SIZE),
                rect=gpu.c.alloc(RECT_SIZE), slot=gpu.c.alloc(8), offset=gpu.c.alloc(8);
        try{
            MemoryUtil.memPutLong(views,color.attachment());
            MemoryUtil.memPutLong(views+8,depth.attachment());
            MemoryUtil.memPutLong(info+FBCI_RENDER_PASS,renderPass);
            MemoryUtil.memPutInt(info+FBCI_ATTACHMENT_COUNT,2);
            MemoryUtil.memPutAddress(info+FBCI_ATTACHMENTS,views);
            MemoryUtil.memPutInt(info+FBCI_W,w);
            MemoryUtil.memPutInt(info+FBCI_H,h);
            MemoryUtil.memPutInt(info+FBCI_LAYERS,1);
            long framebuffer=gpu.create(info,fnFramebuffer,"vkCreateFramebuffer");
            long cb;
            long[] sets=new long[regions.size()];
            try{
                cb=gpu.next();
                // All that can fail comes before the pass begins, so that none is left open.
                for(int i=0;i<sets.length;i++)sets[i]=set(layout,uniforms,layerBytes,layerBytes+(long)regionBytes*i,regions.get(i),atlas,atlasSampler,light,lightSampler);
            }finally{
                gpu.later(()->gpu.c.pjpv(gpu.device,framebuffer,0,fnDestroyFramebuffer));
            }
            MemoryUtil.memPutLong(begin+RPBI_RENDER_PASS,renderPass);
            MemoryUtil.memPutLong(begin+RPBI_FRAMEBUFFER,framebuffer);
            MemoryUtil.memPutInt(begin+RPBI_W,w);
            MemoryUtil.memPutInt(begin+RPBI_H,h);
            gpu.c.ppiv(cb,begin,SUBPASS_CONTENTS_INLINE,fnBeginPass);
            gpu.t.pijv(cb,BIND_POINT_GRAPHICS,pipeline,fnBindPipeline);
            MemoryUtil.memPutFloat(area+8,w);
            MemoryUtil.memPutFloat(area+12,h);
            MemoryUtil.memPutFloat(area+20,1f);
            gpu.t.piipv(cb,0,1,area,fnViewport);
            MemoryUtil.memPutInt(rect+8,w);
            MemoryUtil.memPutInt(rect+12,h);
            gpu.t.piipv(cb,0,1,rect,fnScissor);
            long number=gpu.number();
            uniforms.used=number;
            for(int i=0;i<sets.length;i++){
                Region r=regions.get(i);
                VulkanObjects.Buffer vertices=(VulkanObjects.Buffer)r.vertices(), indices=(VulkanObjects.Buffer)r.indices().of;
                vertices.used=indices.used=((VulkanObjects.Buffer)r.fades()).used=number;
                MemoryUtil.memPutLong(slot,sets[i]);
                gpu.t.pijiipipv(cb,BIND_POINT_GRAPHICS,layout.pipeline(),0,1,slot,0,0,fnBindSets);
                MemoryUtil.memPutLong(slot,vertices.vk.handle());
                gpu.t.piippv(cb,0,1,slot,offset,fnBindVertex);
                gpu.t.pjjiv(cb,indices.vk.handle(),0,INDEX_UINT32,fnBindIndex);
                int[] d=r.draws();
                for(int k=0;k<3*r.count();k+=3)if(d[k+1]>0)gpu.g.drawIndexed(cb,d[k+1],1,d[k],d[k+2],0,fnDrawIndexed);
            }
            gpu.c.pv(cb,fnEndPass);
        }finally{
            for(long m:new long[]{offset,slot,rect,area,begin,views,info})gpu.c.release(m);
        }
    }

    private long set(GpuPipelines.Layout layout,VulkanObjects.Buffer uniforms,int layerBytes,long regionAt,Region r,VulkanObjects.View atlas,VulkanObjects.Sampler atlasSampler,
                     VulkanObjects.View light,VulkanObjects.Sampler lightSampler){
        GpuShaders.Program p=layout.program();
        int n=p.blocks().size()+p.textures().size(), i=0;
        long writes=gpu.c.alloc((long)WDS_SIZE*n), infos=gpu.c.alloc((long)DBI_SIZE*n);
        try{
            long set=gpu.descriptorSet(layout.set(),(int)p.textures().stream().filter(t->t.shape()!=GpuShaders.Shape.LIST).count());
            for(GpuShaders.Block b:p.blocks()){
                long at=infos+(long)DBI_SIZE*i;
                MemoryUtil.memPutLong(at+DBI_BUFFER,uniforms.vk.handle());
                MemoryUtil.memPutLong(at+DBI_OFFSET,b.name().equals(LAYER.name())?0:regionAt);
                MemoryUtil.memPutLong(at+DBI_RANGE,b.bytes());
                MemoryUtil.memPutAddress(write(writes+(long)WDS_SIZE*i++,set,b.binding(),DESCRIPTOR_UNIFORM_BUFFER)+WDS_BUFFER,at);
            }
            for(GpuShaders.Texture t:p.textures()){
                long at=infos+(long)DBI_SIZE*i;
                if(t.shape()==GpuShaders.Shape.LIST){
                    MemoryUtil.memPutLong(at,numbers((VulkanObjects.Buffer)r.fades()));
                    MemoryUtil.memPutAddress(write(writes+(long)WDS_SIZE*i++,set,t.binding(),DESCRIPTOR_UNIFORM_TEXEL_BUFFER)+WDS_TEXELS,at);
                    continue;
                }
                boolean isAtlas=t.name().equals("Atlas");
                VulkanObjects.View v=isAtlas?atlas:light;
                MemoryUtil.memPutLong(at+DII_SAMPLER,(isAtlas?atlasSampler:lightSampler).of(v));
                MemoryUtil.memPutLong(at+DII_VIEW,v.sampled);
                MemoryUtil.memPutInt(at+DII_LAYOUT,LAYOUT_GENERAL);
                MemoryUtil.memPutAddress(write(writes+(long)WDS_SIZE*i++,set,t.binding(),DESCRIPTOR_COMBINED_IMAGE_SAMPLER)+WDS_IMAGE,at);
            }
            gpu.t.pipipv(gpu.device,n,writes,0,0,fnUpdate);
            return set;
        }finally{
            gpu.c.release(infos);
            gpu.c.release(writes);
        }
    }
    private static long write(long at,long set,int binding,int type){
        MemoryUtil.memPutInt(at,ST_WRITE_DESCRIPTOR_SET);
        MemoryUtil.memPutLong(at+WDS_SET,set);
        MemoryUtil.memPutInt(at+WDS_BINDING,binding);
        MemoryUtil.memPutInt(at+WDS_COUNT,1);
        MemoryUtil.memPutInt(at+WDS_TYPE,type);
        return at;
    }
    /** The sections' times as whole numbers of 32 bits, which every GPU can read from a texel buffer. */
    private long numbers(VulkanObjects.Buffer of){
        long info=gpu.struct(BVCI_SIZE,ST_BUFFER_VIEW_CREATE_INFO);
        try{
            MemoryUtil.memPutLong(info+BVCI_BUFFER,of.vk.handle());
            MemoryUtil.memPutInt(info+BVCI_FORMAT,FORMAT_R32_SINT);
            MemoryUtil.memPutLong(info+BVCI_RANGE,4L*SECTIONS);
            long view=gpu.create(info,fnView,"vkCreateBufferView");
            gpu.later(()->gpu.c.pjpv(gpu.device,view,0,fnDestroyView));
            return view;
        }finally{
            gpu.c.release(info);
        }
    }

    /** The shaders and layouts of WHOLE and CUT stay with the device, for the next renderer. */
    @Override public void close(){
        if(closed)return;
        closed=true;
        gpu.live.remove(this);
        gpu.c.release(name);   // only read while a pipeline is made
        List<Long> old=List.copyOf(pipelines.values());
        pipelines.clear();
        gpu.later(()->old.forEach(p->gpu.c.pjpv(gpu.device,p,0,fnDestroyPipeline)));
    }
}
