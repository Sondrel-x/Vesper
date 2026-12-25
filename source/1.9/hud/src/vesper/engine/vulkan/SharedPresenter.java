package vesper.engine.vulkan;

import static vesper.engine.vulkan.SharedStructs.*;
import static vesper.engine.vulkan.VkStructs.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws a Scene with Vulkan into images that OpenGL can show in the game's own window: no window, surface or swapchain
 * of its own. The images' memory and semaphores are exported as Windows NT handles (VK_KHR_external_memory_win32,
 * VK_KHR_external_semaphore_win32, Vulkan 1.1) through a SharedImages.Exchange; GlShare is the OpenGL side.
 *
 * The device is the one the game's OpenGL context runs on, matched by device and driver UUID: memory cannot be shared
 * between two GPUs. Anything missing ends the session with a reason, and the game keeps its own picture.
 *
 * A frame is published only after its fence has signalled, so OpenGL never waits for Vulkan work that could still fail.
 * That costs up to one frame of delay. In the other direction Vulkan waits (bounded by STUCK_NS) for OpenGL's "released".
 *
 * With a FrameDemand it draws only when the render thread asks, at the size it asks for, and every image comes with a
 * shared D32_SFLOAT depth image: terrain inside the game's own frame (OutputMode.FRAME). Without one it runs at its own
 * rate and keeps its depth to itself.
 *
 * One instance is one session, like VkPresenter: session() never throws, and RecoveringPresenter starts a new one after a
 * loss. Everything here runs on the presenter thread; PresentState.surfaceLock is not needed because there is no surface.
 */
public final class SharedPresenter{
    static final int FRAMES=SwapchainPlan.FRAMES_IN_FLIGHT, SLOTS=SharedRing.SLOTS, FORMAT=TerrainStructs.FORMAT_R8G8B8A8_UNORM;
    static final int USAGE=IMAGE_USAGE_COLOR_ATTACHMENT|IMAGE_USAGE_TRANSFER_SRC|TerrainStructs.IMAGE_USAGE_TRANSFER_DST
            |TerrainStructs.IMAGE_USAGE_SAMPLED;
    static final int DEPTH_FORMAT=TerrainStructs.FORMAT_D32_SFLOAT,
            DEPTH_USAGE=TerrainStructs.IMAGE_USAGE_DEPTH_ATTACHMENT|TerrainStructs.IMAGE_USAGE_SAMPLED;
    static final int DEPTH_STAGES=TerrainStructs.STAGE_EARLY_FRAGMENT_TESTS|TerrainStructs.STAGE_LATE_FRAGMENT_TESTS;
    static final int API=GpuInfo.makeVersion(1,1,0);
    static final long SLICE_NS=100_000_000L, STUCK_NS=5_000_000_000L, RETRY_NS=1_000_000L;

    private static final class Failure extends RuntimeException{
        Failure(String why){super(why,null,false,false);}
    }

    /** The OpenGL context's device and driver identity (GL_DEVICE_UUID_EXT of each device, GL_DRIVER_UUID_EXT). */
    public record GlDevice(List<byte[]> devices,byte[] driver){
        public boolean matches(byte[] device,byte[] driverUuid){
            if(!Arrays.equals(driver,driverUuid))return false;
            for(byte[] d:devices)if(Arrays.equals(d,device))return true;
            return false;
        }
    }

    private final VkPresenter.Options options;
    private final PresentState state;
    private final Scene scene;
    private final GlDevice gl;
    private final SharedImages.Exchange exchange;
    /** Null = draw at our own rate, without sharing depth. */
    private final FrameDemand demand;
    private VkCalls c;
    private TerrainCalls barriers;

    private long gipa, instance, physical, device, queue;
    private int family=-1, depthFormat;
    private boolean portabilitySubset, stuck;
    private long fnDestroyInstance, fnGetDeviceProcAddr, fnCreateDevice, fnMemProps;
    private long fnDestroyDevice, fnWaitIdle, fnGetQueue, fnCreateImage, fnDestroyImage, fnImageReq, fnAllocate, fnFree, fnBindImage,
            fnCreateView, fnDestroyView, fnCreatePass, fnDestroyPass, fnCreateFramebuffer, fnDestroyFramebuffer, fnCreatePool,
            fnDestroyPool, fnAllocBuffers, fnCreateSemaphore, fnDestroySemaphore, fnCreateFence, fnDestroyFence, fnWaitFences,
            fnResetFences, fnResetBuffer, fnBegin, fnEnd, fnBeginPass, fnEndPass, fnBarrier, fnSubmit, fnMemoryHandle, fnSemaphoreHandle;

    private long renderPass, commandPool;
    private final long[] commandBuffers=new long[FRAMES], fences=new long[FRAMES];
    private int frame;
    // Rebuilt for every size
    private final long[] images=new long[SLOTS], memories=new long[SLOTS], views=new long[SLOTS], framebuffers=new long[SLOTS],
            ready=new long[SLOTS], released=new long[SLOTS], depthImages=new long[SLOTS], depthMemories=new long[SLOTS],
            depthViews=new long[SLOTS];
    private SharedImages shared;
    private int maxW, maxH, builtW=-1, builtH=-1;
    // Scratch, allocated once
    private long pU32, pHandle, pFence, waitSlot, waitStage, commandSlot, signalSlot, submit, beginInfo, passBegin, clear, barrier;

    public SharedPresenter(VkPresenter.Options options,PresentState state,Scene scene,GlDevice gl,SharedImages.Exchange exchange){
        this(options,state,scene,gl,exchange,null);
    }
    public SharedPresenter(VkPresenter.Options options,PresentState state,Scene scene,GlDevice gl,SharedImages.Exchange exchange,
                           FrameDemand demand){
        this.demand=demand;
        this.options=options;
        this.state=state;
        this.scene=scene;
        this.gl=gl;
        this.exchange=exchange;
    }

    /** Sets up, draws until stopped or broken, tears everything down, then says how it ended. Never throws. */
    public RecoveringPresenter.Outcome session(){
        long t0=System.nanoTime();
        boolean ran=false;
        RecoveringPresenter.Outcome out=RecoveringPresenter.Outcome.OK;
        try{
            c=new VkCalls();
            barriers=new TerrainCalls();
            setup();
            state.setupNs=System.nanoTime()-t0;
            state.running();
            ran=true;
            if(demand!=null)onDemand();
            else loop();
            if(state.failure==null)state.status=PresentState.STOPPED;
        }catch(VkLost lost){
            out=new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.LOST,lost.getMessage(),ran);
        }catch(Failure f){
            out=new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.FAILED,f.getMessage(),ran);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            out=new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.FAILED,"shared presenter fault: "+e,ran);
        }finally{
            if(demand!=null)demand.close();   // first: the render thread must not wait for the teardown
            teardown();
        }
        return out;
    }

    private static void check(int result,String what){
        if(result==SUCCESS)return;
        String why=what+" returned "+SwapchainPlan.result(result);
        throw VkLost.lost(result)?new VkLost(why):new Failure(why);
    }
    private long proc(long handle,String name){
        long s=c.cstr(name);
        try{return c.ppp(handle,s,gipa);}finally{c.release(s);}
    }
    private long deviceProc(String name){
        long s=c.cstr(name);
        try{return c.ppp(device,s,fnGetDeviceProcAddr);}finally{c.release(s);}
    }
    private long need(String name){
        long fn=proc(instance,name);
        if(fn==0)throw new Failure("instance has no "+name);
        return fn;
    }
    private long dneed(String name){
        long fn=deviceProc(name);
        if(fn==0)throw new Failure("device has no "+name);
        return fn;
    }
    private static int bounded(long p,int max){return Math.min(Math.max(MemoryUtil.memGetInt(p),0),max);}
    /** A zeroed struct with its sType set. */
    private long struct(int size,int type){
        long p=c.alloc(size);
        MemoryUtil.memPutInt(p,type);
        return p;
    }
    private long handleType(int type,long next){
        long p=struct(HANDLE_TYPE_SIZE,type);
        MemoryUtil.memPutAddress(p+PNEXT,next);
        MemoryUtil.memPutInt(p+HANDLE_TYPE,OPAQUE_WIN32);
        return p;
    }

    // ---------------------------------------------------------------- setup

    private void setup(){
        pU32=c.alloc(4); pHandle=c.alloc(8); pFence=c.alloc(8);
        gipa=VkPresenter.loader();
        if(gipa==0)throw new Failure("no Vulkan loader library");
        createInstance();
        pickDevice();
        createDevice();
        createFrameObjects();
        if(demand!=null&&depthFormat!=DEPTH_FORMAT)throw new Failure(state.gpu+" does not draw with the depth format that is shared (D32_SFLOAT)");
        renderPass=VkPresenter.renderPass(c,device,fnCreatePass,FORMAT,LAYOUT_COLOR_ATTACHMENT,depthFormat,demand!=null);
        state.presentMode=demand!=null?"shared with OpenGL, on demand, with depth":"shared with OpenGL";
        state.presentModeRequested=state.presentMode;
        state.format=SwapchainPlan.formatName(FORMAT);
    }

    private void createInstance(){
        // Vulkan 1.0 loaders do not have this function; 1.1 is needed for external memory without more extensions.
        long version=proc(0,"vkEnumerateInstanceVersion");
        if(version==0||c.pi(pU32,version)!=SUCCESS||MemoryUtil.memGetInt(pU32)<API)throw new Failure("the Vulkan loader is older than 1.1");
        boolean validation=options.validation()&&hasValidationLayer();
        if(options.validation())state.validation=validation?"on":"requested, "+VALIDATION_LAYER+" not installed";
        long app=struct(APP_SIZE,ST_APPLICATION_INFO);
        MemoryUtil.memPutAddress(app+APP_NAME,c.cstr("Vesper vkterrain"));
        MemoryUtil.memPutInt(app+APP_VERSION,1);
        MemoryUtil.memPutAddress(app+APP_ENGINE,c.cstr("Vesper"));
        MemoryUtil.memPutInt(app+APP_ENGINE_VERSION,1);
        MemoryUtil.memPutInt(app+APP_API,API);
        long info=struct(ICI_SIZE,ST_INSTANCE_CREATE_INFO);
        MemoryUtil.memPutAddress(info+ICI_APP,app);
        if(validation){
            long layers=c.alloc(8);
            MemoryUtil.memPutAddress(layers,c.cstr(VALIDATION_LAYER));
            MemoryUtil.memPutInt(info+ICI_LAYER_COUNT,1);
            MemoryUtil.memPutAddress(info+ICI_LAYERS,layers);
        }
        long create=proc(0,"vkCreateInstance");
        if(create==0)throw new Failure("loader has no vkCreateInstance");
        check(c.pppi(info,0,pHandle,create),"vkCreateInstance");
        instance=MemoryUtil.memGetAddress(pHandle);
        fnDestroyInstance=need("vkDestroyInstance");
    }

    private boolean hasValidationLayer(){
        long fn=proc(0,"vkEnumerateInstanceLayerProperties");
        if(fn==0)return false;
        MemoryUtil.memPutInt(pU32,0);
        if(c.ppi(pU32,0,fn)!=SUCCESS)return false;
        int n=bounded(pU32,VkPresenter.MAX_LAYERS);
        if(n==0)return false;
        long props=c.alloc((long)LAYER_SIZE*n);
        MemoryUtil.memPutInt(pU32,n);
        int r=c.ppi(pU32,props,fn);
        if(r!=SUCCESS&&r!=INCOMPLETE)return false;
        n=bounded(pU32,n);
        for(int i=0;i<n;i++)if(VALIDATION_LAYER.equals(VkCalls.string(props+(long)LAYER_SIZE*i,NAME_MAX)))return true;
        return false;
    }

    private Set<String> extensions(long dev,long fn){
        Set<String> out=new HashSet<>();
        MemoryUtil.memPutInt(pU32,0);
        if(c.ppppi(dev,0,pU32,0,fn)!=SUCCESS)return out;
        int n=bounded(pU32,VkPresenter.MAX_EXTENSIONS);
        if(n==0)return out;
        long props=c.alloc((long)EXT_SIZE*n);
        MemoryUtil.memPutInt(pU32,n);
        int r=c.ppppi(dev,0,pU32,props,fn);
        if(r==SUCCESS||r==INCOMPLETE){
            n=bounded(pU32,n);
            for(int i=0;i<n;i++)out.add(VkCalls.string(props+(long)EXT_SIZE*i,NAME_MAX));
        }
        return out;
    }

    private static byte[] bytes(long p){
        byte[] b=new byte[UUID_BYTES];
        for(int i=0;i<b.length;i++)b[i]=MemoryUtil.memGetByte(p+i);
        return b;
    }

    /** The device the OpenGL context runs on, with a graphics queue and exportable images and semaphores. */
    private void pickDevice(){
        long fnEnum=need("vkEnumeratePhysicalDevices"), fnProps=need("vkGetPhysicalDeviceProperties"),
                fnProps2=need("vkGetPhysicalDeviceProperties2"), fnFamilies=need("vkGetPhysicalDeviceQueueFamilyProperties"),
                fnExtensions=need("vkEnumerateDeviceExtensionProperties");
        fnGetDeviceProcAddr=need("vkGetDeviceProcAddr");
        fnCreateDevice=need("vkCreateDevice");
        fnMemProps=need("vkGetPhysicalDeviceMemoryProperties");
        MemoryUtil.memPutInt(pU32,VkPresenter.MAX_DEVICES);
        long handles=c.alloc(8L*VkPresenter.MAX_DEVICES);
        int r=c.pppi(instance,pU32,handles,fnEnum);
        if(r!=INCOMPLETE)check(r,"vkEnumeratePhysicalDevices");
        int n=bounded(pU32,VkPresenter.MAX_DEVICES);
        if(n==0)throw new Failure("no Vulkan device");
        List<String> others=new ArrayList<>();
        long props=c.alloc(PROPS_SIZE), props2=struct(PROPS2_SIZE,ST_PROPERTIES_2), id=struct(IDP_SIZE,ST_ID_PROPERTIES);
        MemoryUtil.memPutAddress(props2+PNEXT,id);
        for(int i=0;i<n&&physical==0;i++){
            long dev=MemoryUtil.memGetAddress(handles+8L*i);
            c.ppv(dev,props,fnProps);
            String name=VkCalls.string(props+P_NAME,NAME_MAX);
            if(MemoryUtil.memGetInt(props+P_API)<API){others.add(name+" (Vulkan 1.0 only)");continue;}
            c.ppv(dev,props2,fnProps2);
            if(!gl.matches(bytes(id+IDP_DEVICE_UUID),bytes(id+IDP_DRIVER_UUID))){others.add(name);continue;}
            physical=dev;
            state.gpu=name;
            state.gpuType=GpuInfo.typeName(MemoryUtil.memGetInt(props+P_TYPE));
        }
        if(physical==0)throw new Failure("no Vulkan device is the one OpenGL draws the game with (found "+others+")");
        Set<String> ext=extensions(physical,fnExtensions);
        for(String wanted:List.of(MEMORY_WIN32_EXT,SEMAPHORE_WIN32_EXT))
            if(!ext.contains(wanted))throw new Failure(state.gpu+" has no "+wanted);
        portabilitySubset=ext.contains(PORTABILITY_SUBSET_EXT);
        MemoryUtil.memPutInt(pU32,VkPresenter.MAX_FAMILIES);
        long families=c.alloc((long)QF_SIZE*VkPresenter.MAX_FAMILIES);
        c.pppv(physical,pU32,families,fnFamilies);
        int count=bounded(pU32,VkPresenter.MAX_FAMILIES);
        for(int q=0;q<count&&family<0;q++){
            long f=families+(long)QF_SIZE*q;
            if((MemoryUtil.memGetInt(f+QF_FLAGS)&QUEUE_GRAPHICS)!=0&&MemoryUtil.memGetInt(f+QF_COUNT)>0)family=q;
        }
        if(family<0)throw new Failure(state.gpu+" has no graphics queue");
        state.queueFamily=family;
        requireExportable();
    }

    private void requireExportable(){
        maxW=maxH=Integer.MAX_VALUE;
        requireExportable(FORMAT,USAGE,"images");
        if(demand!=null)requireExportable(DEPTH_FORMAT,DEPTH_USAGE,"depth images");
        long semaphore=struct(ESP_SIZE,ST_EXTERNAL_SEMAPHORE_PROPERTIES);
        c.pppv(physical,handleType(ST_EXTERNAL_SEMAPHORE_INFO,0),semaphore,need("vkGetPhysicalDeviceExternalSemaphoreProperties"));
        if((MemoryUtil.memGetInt(semaphore+ESP_FEATURES)&SEMAPHORE_EXPORTABLE)==0)throw new Failure(state.gpu+" cannot export semaphores");
    }

    private void requireExportable(int vkFormat,int usage,String what){
        long format=struct(IFI_SIZE,ST_IMAGE_FORMAT_INFO_2);
        MemoryUtil.memPutAddress(format+PNEXT,handleType(ST_EXTERNAL_IMAGE_FORMAT_INFO,0));
        MemoryUtil.memPutInt(format+IFI_FORMAT,vkFormat);
        MemoryUtil.memPutInt(format+IFI_TYPE,TerrainStructs.IMAGE_TYPE_2D);
        MemoryUtil.memPutInt(format+IFI_TILING,TerrainStructs.TILING_OPTIMAL);
        MemoryUtil.memPutInt(format+IFI_USAGE,usage);
        long result=struct(IFP_SIZE,ST_IMAGE_FORMAT_PROPERTIES_2), external=struct(EIFP_SIZE,ST_EXTERNAL_IMAGE_FORMAT_PROPERTIES);
        MemoryUtil.memPutAddress(result+PNEXT,external);
        check(c.pppi(physical,format,result,need("vkGetPhysicalDeviceImageFormatProperties2")),
                "vkGetPhysicalDeviceImageFormatProperties2 (shared "+what+")");
        if((MemoryUtil.memGetInt(external+EIFP_FEATURES)&MEMORY_EXPORTABLE)==0)throw new Failure(state.gpu+" cannot export "+what);
        maxW=Math.min(maxW,MemoryUtil.memGetInt(result+IFP_MAX_W));
        maxH=Math.min(maxH,MemoryUtil.memGetInt(result+IFP_MAX_H));
    }

    private void createDevice(){
        long priority=c.alloc(4);
        MemoryUtil.memPutFloat(priority,1f);
        long queueInfo=struct(DQCI_SIZE,ST_DEVICE_QUEUE_CREATE_INFO);
        MemoryUtil.memPutInt(queueInfo+DQCI_FAMILY,family);
        MemoryUtil.memPutInt(queueInfo+DQCI_COUNT,1);
        MemoryUtil.memPutAddress(queueInfo+DQCI_PRIORITIES,priority);
        long names=c.alloc(24);
        MemoryUtil.memPutAddress(names,c.cstr(MEMORY_WIN32_EXT));
        MemoryUtil.memPutAddress(names+8,c.cstr(SEMAPHORE_WIN32_EXT));
        if(portabilitySubset)MemoryUtil.memPutAddress(names+16,c.cstr(PORTABILITY_SUBSET_EXT));
        long info=struct(DCI_SIZE,ST_DEVICE_CREATE_INFO);
        MemoryUtil.memPutInt(info+DCI_QUEUE_COUNT,1);
        MemoryUtil.memPutAddress(info+DCI_QUEUES,queueInfo);
        MemoryUtil.memPutInt(info+DCI_EXT_COUNT,portabilitySubset?3:2);
        MemoryUtil.memPutAddress(info+DCI_EXTS,names);
        long features=scene.features(physical,n->proc(instance,n));
        if(features!=0)MemoryUtil.memPutAddress(info+DCI_FEATURES,features);
        check(c.ppppi(physical,info,0,pHandle,fnCreateDevice),"vkCreateDevice");
        device=MemoryUtil.memGetAddress(pHandle);
        fnDestroyDevice=dneed("vkDestroyDevice"); fnWaitIdle=dneed("vkDeviceWaitIdle"); fnGetQueue=dneed("vkGetDeviceQueue");
        fnCreateImage=dneed("vkCreateImage"); fnDestroyImage=dneed("vkDestroyImage"); fnImageReq=dneed("vkGetImageMemoryRequirements");
        fnAllocate=dneed("vkAllocateMemory"); fnFree=dneed("vkFreeMemory"); fnBindImage=dneed("vkBindImageMemory");
        fnCreateView=dneed("vkCreateImageView"); fnDestroyView=dneed("vkDestroyImageView");
        fnCreatePass=dneed("vkCreateRenderPass"); fnDestroyPass=dneed("vkDestroyRenderPass");
        fnCreateFramebuffer=dneed("vkCreateFramebuffer"); fnDestroyFramebuffer=dneed("vkDestroyFramebuffer");
        fnCreatePool=dneed("vkCreateCommandPool"); fnDestroyPool=dneed("vkDestroyCommandPool"); fnAllocBuffers=dneed("vkAllocateCommandBuffers");
        fnCreateSemaphore=dneed("vkCreateSemaphore"); fnDestroySemaphore=dneed("vkDestroySemaphore");
        fnCreateFence=dneed("vkCreateFence"); fnDestroyFence=dneed("vkDestroyFence"); fnWaitFences=dneed("vkWaitForFences");
        fnResetFences=dneed("vkResetFences"); fnResetBuffer=dneed("vkResetCommandBuffer"); fnBegin=dneed("vkBeginCommandBuffer");
        fnEnd=dneed("vkEndCommandBuffer"); fnBeginPass=dneed("vkCmdBeginRenderPass"); fnEndPass=dneed("vkCmdEndRenderPass");
        fnBarrier=dneed("vkCmdPipelineBarrier"); fnSubmit=dneed("vkQueueSubmit");
        fnMemoryHandle=dneed("vkGetMemoryWin32HandleKHR"); fnSemaphoreHandle=dneed("vkGetSemaphoreWin32HandleKHR");
        c.piipv(device,family,0,pHandle,fnGetQueue);
        queue=MemoryUtil.memGetAddress(pHandle);
        if(queue==0)throw new Failure("vkGetDeviceQueue returned no queue");
        scene.start(physical,device,queue,family,n->proc(instance,n),this::deviceProc);
        depthFormat=scene.depthFormat();
    }

    private void createFrameObjects(){
        long pool=struct(CPCI_SIZE,ST_COMMAND_POOL_CREATE_INFO);
        MemoryUtil.memPutInt(pool+CPCI_FLAGS,POOL_RESET_COMMAND_BUFFER);
        MemoryUtil.memPutInt(pool+CPCI_FAMILY,family);
        check(c.ppppi(device,pool,0,pHandle,fnCreatePool),"vkCreateCommandPool");
        commandPool=MemoryUtil.memGetLong(pHandle);
        long alloc=struct(CBAI_SIZE,ST_COMMAND_BUFFER_ALLOCATE_INFO), buffers=c.alloc(8L*FRAMES);
        MemoryUtil.memPutLong(alloc+CBAI_POOL,commandPool);
        MemoryUtil.memPutInt(alloc+CBAI_LEVEL,CB_LEVEL_PRIMARY);
        MemoryUtil.memPutInt(alloc+CBAI_COUNT,FRAMES);
        check(c.pppi(device,alloc,buffers,fnAllocBuffers),"vkAllocateCommandBuffers");
        long fence=struct(SYNC_CI_SIZE,ST_FENCE_CREATE_INFO);
        for(int i=0;i<FRAMES;i++){
            commandBuffers[i]=MemoryUtil.memGetAddress(buffers+8L*i);
            check(c.ppppi(device,fence,0,pHandle,fnCreateFence),"vkCreateFence");
            fences[i]=MemoryUtil.memGetLong(pHandle);
        }
        waitSlot=c.alloc(8); waitStage=c.alloc(4); commandSlot=c.alloc(8); signalSlot=c.alloc(8);
        MemoryUtil.memPutInt(waitStage,STAGE_COLOR_ATTACHMENT_OUTPUT|(demand!=null?DEPTH_STAGES:0));
        submit=struct(SUBMIT_SIZE,ST_SUBMIT_INFO);
        MemoryUtil.memPutAddress(submit+SUBMIT_WAITS,waitSlot);
        MemoryUtil.memPutAddress(submit+SUBMIT_WAIT_STAGES,waitStage);
        MemoryUtil.memPutInt(submit+SUBMIT_CB_COUNT,1);
        MemoryUtil.memPutAddress(submit+SUBMIT_CBS,commandSlot);
        MemoryUtil.memPutInt(submit+SUBMIT_SIGNAL_COUNT,1);
        MemoryUtil.memPutAddress(submit+SUBMIT_SIGNALS,signalSlot);
        beginInfo=struct(CBBI_SIZE,ST_COMMAND_BUFFER_BEGIN_INFO);
        MemoryUtil.memPutInt(beginInfo+CBBI_FLAGS,CB_USAGE_ONE_TIME_SUBMIT);
        clear=c.alloc(2L*CLEAR_SIZE);
        MemoryUtil.memPutFloat(clear+CLEAR_SIZE,1f);   // depth
        passBegin=struct(RPBI_SIZE,ST_RENDER_PASS_BEGIN_INFO);
        MemoryUtil.memPutInt(passBegin+RPBI_CLEAR_COUNT,depthFormat!=0?2:1);
        MemoryUtil.memPutAddress(passBegin+RPBI_CLEARS,clear);
        // Layout changes and hand-over to the other API; the next use discards the contents (UNDEFINED). Colour, then depth.
        barrier=c.alloc(2L*TerrainStructs.IMB_SIZE);
        handOver(barrier,ACCESS_COLOR_ATTACHMENT_WRITE,LAYOUT_COLOR_ATTACHMENT,LAYOUT_TRANSFER_SRC,ASPECT_COLOR);
        handOver(barrier+TerrainStructs.IMB_SIZE,TerrainStructs.ACCESS_DEPTH_WRITE,TerrainStructs.LAYOUT_DEPTH_ATTACHMENT,
                LAYOUT_DEPTH_READ_ONLY,TerrainStructs.ASPECT_DEPTH);
    }
    private void handOver(long b,int access,int from,int to,int aspect){
        MemoryUtil.memPutInt(b,TerrainStructs.ST_IMAGE_MEMORY_BARRIER);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_SRC_ACCESS,access);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_OLD,from);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_NEW,to);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_SRC_QF,family);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_DST_QF,QUEUE_FAMILY_EXTERNAL);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_ASPECT,aspect);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_LEVELS,1);
        MemoryUtil.memPutInt(b+TerrainStructs.IMB_LAYERS,1);
    }

    // ---------------------------------------------------------------- images for one size

    private void build(int w,int h){
        if(w>maxW||h>maxH)throw new Failure("window "+w+"x"+h+" is larger than a shared image can be ("+maxW+"x"+maxH+")");
        long depthView=scene.resize(renderPass,w,h);
        if(demand==null&&depthFormat!=0&&depthView==0)throw new Failure("scene has a depth format but returned no depth view");
        SharedImages s=new SharedImages(w,h,demand!=null);
        shared=s;   // set first: teardown closes the handles made so far if a step below fails
        for(int i=0;i<SLOTS;i++){
            createImage(s,i,FORMAT,USAGE,images,memories,s.bytes,s.memory);
            views[i]=createView(images[i],FORMAT,ASPECT_COLOR);
            if(s.depth){
                createImage(s,i,DEPTH_FORMAT,DEPTH_USAGE,depthImages,depthMemories,s.depthBytes,s.depthMemory);
                depthViews[i]=createView(depthImages[i],DEPTH_FORMAT,TerrainStructs.ASPECT_DEPTH);
            }
            createFramebuffer(i,w,h,s.depth?depthViews[i]:depthView);
            ready[i]=exportedSemaphore();
            s.ready[i]=handle(ready[i],ST_SEMAPHORE_GET_WIN32,fnSemaphoreHandle,"vkGetSemaphoreWin32HandleKHR");
            released[i]=exportedSemaphore();
            s.released[i]=handle(released[i],ST_SEMAPHORE_GET_WIN32,fnSemaphoreHandle,"vkGetSemaphoreWin32HandleKHR");
        }
        builtW=w;
        builtH=h;
        state.width=w;
        state.height=h;
        state.swapchainImages=SLOTS;
        exchange.offer(s);
    }

    /** Image i with exported memory of its own; every object is stored as soon as it exists, so teardown finds it. */
    private void createImage(SharedImages s,int i,int format,int usage,long[] image,long[] memory,long[] bytes,long[] handles){
        long next=handleType(ST_EXTERNAL_MEMORY_IMAGE,0), info=struct(TerrainStructs.IMCI_SIZE,TerrainStructs.ST_IMAGE_CREATE_INFO),
                req=c.alloc(TerrainStructs.MEMREQ_SIZE), dedicated=struct(DED_SIZE,ST_DEDICATED_ALLOCATE),
                export=handleType(ST_EXPORT_MEMORY,dedicated), alloc=struct(TerrainStructs.MAI_SIZE,TerrainStructs.ST_MEMORY_ALLOCATE_INFO),
                memProps=c.alloc(TerrainStructs.MEMPROPS_SIZE);
        try{
            MemoryUtil.memPutAddress(info+PNEXT,next);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_TYPE,TerrainStructs.IMAGE_TYPE_2D);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_FORMAT,format);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_W,s.width);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_H,s.height);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_D,1);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_MIPS,1);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_LAYERS,1);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_SAMPLES,SAMPLES_1);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_TILING,TerrainStructs.TILING_OPTIMAL);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_USAGE,usage);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_SHARING,SHARING_EXCLUSIVE);
            MemoryUtil.memPutInt(info+TerrainStructs.IMCI_INITIAL,LAYOUT_UNDEFINED);
            check(c.ppppi(device,info,0,pHandle,fnCreateImage),"vkCreateImage (shared "+s.width+"x"+s.height+")");
            image[i]=MemoryUtil.memGetLong(pHandle);
            barriers.pjpv(device,image[i],req,fnImageReq);
            bytes[i]=MemoryUtil.memGetLong(req+TerrainStructs.MEMREQ_BYTES);
            int bits=MemoryUtil.memGetInt(req+TerrainStructs.MEMREQ_TYPE_BITS), type=-1;
            c.ppv(physical,memProps,fnMemProps);
            int types=bounded(memProps+TerrainStructs.MEMPROPS_TYPE_COUNT,32);
            for(int t=0;t<types&&type<0;t++){
                int flags=MemoryUtil.memGetInt(memProps+TerrainStructs.MEMPROPS_TYPES+(long)TerrainStructs.MEMTYPE_SIZE*t+TerrainStructs.MEMTYPE_FLAGS);
                if((bits&(1<<t))!=0&&(flags&TerrainStructs.MEMORY_DEVICE_LOCAL)!=0)type=t;
            }
            if(type<0)throw new Failure("no device-local memory type for shared images");
            MemoryUtil.memPutLong(dedicated+DED_IMAGE,image[i]);
            MemoryUtil.memPutAddress(alloc+PNEXT,export);
            MemoryUtil.memPutLong(alloc+TerrainStructs.MAI_BYTES,bytes[i]);
            MemoryUtil.memPutInt(alloc+TerrainStructs.MAI_TYPE,type);
            check(c.ppppi(device,alloc,0,pHandle,fnAllocate),"vkAllocateMemory (shared image)");
            memory[i]=MemoryUtil.memGetLong(pHandle);
            check(barriers.pjjji(device,image[i],memory[i],0,fnBindImage),"vkBindImageMemory (shared image)");
            handles[i]=handle(memory[i],ST_MEMORY_GET_WIN32,fnMemoryHandle,"vkGetMemoryWin32HandleKHR");
        }finally{
            for(long p:new long[]{memProps,alloc,export,dedicated,req,info,next})c.release(p);
        }
    }

    private long createView(long image,int format,int aspect){
        long view=struct(IVCI_SIZE,ST_IMAGE_VIEW_CREATE_INFO);
        try{
            MemoryUtil.memPutLong(view+IVCI_IMAGE,image);
            MemoryUtil.memPutInt(view+IVCI_TYPE,IMAGE_VIEW_2D);
            MemoryUtil.memPutInt(view+IVCI_FORMAT,format);
            MemoryUtil.memPutInt(view+IVCI_ASPECT,aspect);
            MemoryUtil.memPutInt(view+IVCI_LEVELS,1);
            MemoryUtil.memPutInt(view+IVCI_LAYER_COUNT,1);
            check(c.ppppi(device,view,0,pHandle,fnCreateView),"vkCreateImageView (shared image)");
            return MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(view);
        }
    }

    private void createFramebuffer(int i,int w,int h,long depthView){
        long info=struct(FBCI_SIZE,ST_FRAMEBUFFER_CREATE_INFO), attachments=c.alloc(16);
        try{
            MemoryUtil.memPutLong(attachments,views[i]);
            MemoryUtil.memPutLong(attachments+8,depthView);
            MemoryUtil.memPutLong(info+FBCI_RENDER_PASS,renderPass);
            MemoryUtil.memPutInt(info+FBCI_ATTACHMENT_COUNT,depthFormat!=0?2:1);
            MemoryUtil.memPutAddress(info+FBCI_ATTACHMENTS,attachments);
            MemoryUtil.memPutInt(info+FBCI_W,w);
            MemoryUtil.memPutInt(info+FBCI_H,h);
            MemoryUtil.memPutInt(info+FBCI_LAYERS,1);
            check(c.ppppi(device,info,0,pHandle,fnCreateFramebuffer),"vkCreateFramebuffer (shared image)");
            framebuffers[i]=MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(attachments);c.release(info);
        }
    }

    private long exportedSemaphore(){
        long export=handleType(ST_EXPORT_SEMAPHORE,0), info=struct(SYNC_CI_SIZE,ST_SEMAPHORE_CREATE_INFO);
        try{
            MemoryUtil.memPutAddress(info+PNEXT,export);
            check(c.ppppi(device,info,0,pHandle,fnCreateSemaphore),"vkCreateSemaphore (exported)");
            return MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);c.release(export);
        }
    }

    private long handle(long object,int type,long fn,String what){
        long info=struct(GET_SIZE,type);
        try{
            MemoryUtil.memPutLong(info+GET_OBJECT,object);
            MemoryUtil.memPutInt(info+GET_TYPE,OPAQUE_WIN32);
            MemoryUtil.memPutLong(pHandle,0);
            check(c.pppi(device,info,pHandle,fn),what);
            long h=MemoryUtil.memGetAddress(pHandle);
            if(h==0)throw new Failure(what+" returned no handle");
            return h;
        }finally{
            c.release(info);
        }
    }

    /**
     * The device is idle. OpenGL may still be showing these images: it holds its own references to the memory and the
     * semaphores, so they stay valid there until it lets go.
     */
    private void destroyImages(){
        exchange.retire(shared,Win32Handles::close);
        shared=null;
        builtW=builtH=-1;
        for(int i=0;i<SLOTS;i++){
            framebuffers[i]=destroy(framebuffers[i],fnDestroyFramebuffer);
            views[i]=destroy(views[i],fnDestroyView);
            images[i]=destroy(images[i],fnDestroyImage);
            memories[i]=destroy(memories[i],fnFree);
            depthViews[i]=destroy(depthViews[i],fnDestroyView);
            depthImages[i]=destroy(depthImages[i],fnDestroyImage);
            depthMemories[i]=destroy(depthMemories[i],fnFree);
            ready[i]=destroy(ready[i],fnDestroySemaphore);
            released[i]=destroy(released[i],fnDestroySemaphore);
        }
        scene.releaseSize();
    }
    private long destroy(long handle,long fn){
        if(handle!=0&&fn!=0)c.pjpv(device,handle,0,fn);
        return 0;
    }

    // ---------------------------------------------------------------- frames

    private void loop(){
        long interval=SwapchainPlan.frameInterval(options.maxFps()), next=System.nanoTime();
        while(!state.shouldStop()){
            int w=state.windowWidth, h=state.windowHeight;
            if(w<=0||h<=0){
                scene.idle();   // every submission has completed: draw() waits for its own fence
                LockSupport.parkNanos(VkPresenter.IDLE_NS);
                continue;
            }
            fit(w,h);
            int slot=shared.ring.beginWrite();
            if(slot<0){LockSupport.parkNanos(RETRY_NS);continue;}
            draw(slot);
            simulateLoss();
            if(interval<=0)continue;
            next+=interval;
            long now=System.nanoTime();
            if(next>now)LockSupport.parkNanos(next-now);
            else if(now-next>4*interval)next=now;
        }
    }

    /**
     * One frame per request. In between (menus, a paused or minimised game) queued meshes are still taken, so the feed does
     * not fill up; that is safe because every submission has completed when draw() returns.
     */
    private void onDemand(){
        demand.open();
        while(!state.shouldStop()){
            FrameDemand.Request r=demand.next(VkPresenter.IDLE_NS);
            if(r==null){scene.idle();continue;}
            fit(r.width(),r.height());
            int slot;
            while((slot=shared.ring.beginWrite())<0){
                if(state.shouldStop())return;
                LockSupport.parkNanos(RETRY_NS);
            }
            draw(slot);
            simulateLoss();
            demand.finish(r,scene.whole());
        }
    }

    /** Shared images of this size, rebuilt when it changed. */
    private void fit(int w,int h){
        if(w==builtW&&h==builtH)return;
        boolean had=shared!=null;
        check(c.pi(device,fnWaitIdle),"vkDeviceWaitIdle");
        destroyImages();
        build(w,h);
        if(had)state.swapchainRecreates.incrementAndGet();
    }
    private void simulateLoss(){
        if(options.simulateLoss()>0&&state.losses.get()==0&&state.framesPresented.get()>=options.simulateLoss())
            throw new VkLost("simulated device loss after "+state.framesPresented.get()+" frames");
    }

    private void draw(int slot){
        int f=frame;
        frame=(frame+1)%FRAMES;
        long cb=commandBuffers[f];
        check(c.pii(cb,0,fnResetBuffer),"vkResetCommandBuffer");
        check(c.ppi(cb,beginInfo,fnBegin),"vkBeginCommandBuffer");
        scene.prepare(cb,f);
        MemoryUtil.memPutLong(passBegin+RPBI_RENDER_PASS,renderPass);
        MemoryUtil.memPutLong(passBegin+RPBI_FRAMEBUFFER,framebuffers[slot]);
        MemoryUtil.memPutInt(passBegin+RPBI_W,builtW);
        MemoryUtil.memPutInt(passBegin+RPBI_H,builtH);
        float[] rgba=scene.clearColor();
        for(int i=0;i<4;i++)MemoryUtil.memPutFloat(clear+4L*i,rgba[i]);
        c.ppiv(cb,passBegin,SUBPASS_CONTENTS_INLINE,fnBeginPass);
        scene.draw(cb,f,builtW,builtH);
        c.pv(cb,fnEndPass);
        MemoryUtil.memPutLong(barrier+TerrainStructs.IMB_IMAGE,images[slot]);
        MemoryUtil.memPutLong(barrier+TerrainStructs.IMB_SIZE+TerrainStructs.IMB_IMAGE,depthImages[slot]);
        boolean depth=shared.depth;
        barriers.piiiipipipv(cb,STAGE_COLOR_ATTACHMENT_OUTPUT|(depth?DEPTH_STAGES:0),STAGE_BOTTOM_OF_PIPE,0,0,0,0,0,depth?2:1,
                barrier,fnBarrier);
        check(c.pi(cb,fnEnd),"vkEndCommandBuffer");

        SharedRing.Wait wait=shared.ring.takeWait(slot);
        MemoryUtil.memPutInt(submit+SUBMIT_WAIT_COUNT,wait==SharedRing.Wait.NONE?0:1);
        MemoryUtil.memPutLong(waitSlot,wait==SharedRing.Wait.RELEASED?released[slot]:ready[slot]);
        MemoryUtil.memPutAddress(commandSlot,cb);
        MemoryUtil.memPutLong(signalSlot,ready[slot]);
        check(c.pipji(queue,1,submit,fences[f],fnSubmit),"vkQueueSubmit");
        awaitFence(fences[f]);
        shared.ring.publish(slot);
        state.framesPresented.incrementAndGet();
    }

    /** Waits even when asked to stop (teardown needs the GPU done), but never longer than STUCK_NS. */
    private void awaitFence(long fence){
        MemoryUtil.memPutLong(pFence,fence);
        long deadline=System.nanoTime()+STUCK_NS;
        int r;
        while((r=c.pipiji(device,1,pFence,VK_TRUE,SLICE_NS,fnWaitFences))==TIMEOUT){
            state.acquireTimeouts.incrementAndGet();
            if(System.nanoTime()>deadline){
                stuck=true;
                throw new Failure("the GPU did not finish a shared frame within "+STUCK_NS/1_000_000_000L+" s");
            }
        }
        check(r,"vkWaitForFences");
        check(c.pipi(device,1,pFence,fnResetFences),"vkResetFences");
    }

    // ---------------------------------------------------------------- teardown

    private void teardown(){
        String problem=null;
        try{
            if(c==null){state.teardown="nothing created";return;}
            if(stuck){
                // Waiting for the device could block forever and destroying busy objects is undefined: leave them to exit.
                exchange.retire(shared,Win32Handles::close);
                state.teardown="skipped: the GPU did not finish, Vulkan objects left to process exit";
                return;
            }
            if(device!=0){
                if(fnWaitIdle!=0)c.pi(device,fnWaitIdle);
                destroyImages();
            }
            scene.destroy();
            if(device!=0){
                for(int i=0;i<FRAMES;i++)fences[i]=destroy(fences[i],fnDestroyFence);
                commandPool=destroy(commandPool,fnDestroyPool);
                renderPass=destroy(renderPass,fnDestroyPass);
                if(fnDestroyDevice!=0)c.ppv(device,0,fnDestroyDevice);
                device=0;
            }
            if(instance!=0&&fnDestroyInstance!=0)c.ppv(instance,0,fnDestroyInstance);
            instance=0;
        }catch(RuntimeException|LinkageError e){
            problem=e.toString();
        }finally{
            if(c!=null&&!stuck){
                if(barriers!=null)barriers.freeAll();
                c.freeAll();
                state.teardown=problem==null?"clean":"error: "+problem;
            }
        }
    }
}
