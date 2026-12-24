package vesper.engine.vulkan;

import static vesper.engine.vulkan.VkStructs.*;

import java.util.*;
import java.util.concurrent.locks.LockSupport;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.SharedLibrary;

/**
 * M16 Vulkan V1: a native Vulkan presenter for a separate test window (never Minecraft's GL window). On its own thread
 * it creates an instance (optionally with VK_LAYER_KHRONOS_validation), a surface for the GLFW test window, picks a
 * device with one graphics+present queue family, creates the logical device, a swapchain (FIFO, or MAILBOX/IMMEDIATE
 * when asked for and offered), one clearing render pass and framebuffers, then clears and presents frames with two
 * frames in flight until stopped, recreating the swapchain when it goes out of date or the window is resized. Teardown
 * releases every object in reverse order on the same thread.
 *
 * Owns every Vulkan object and calls no GLFW window function except glfwCreateWindowSurface (thread-safe by GLFW's
 * rules); window size and close requests come through PresentState from the main thread. Setup, each frame and teardown
 * run under PresentState.surfaceLock with bounded waits, and stop all surface/swapchain work once the main thread has
 * revoked the surface at exit. Never throws: faults end in PresentState.fail and a teardown.
 *
 * One instance is one session: session() reports a lost device or surface as Kind.LOST after its teardown, and
 * RecoveringPresenter starts a fresh instance on the same window. run() is a single session without recovery.
 */
public final class VkPresenter implements Runnable{
    static final long WAIT_NS=1_000_000_000L;
    static final int FRAMES=SwapchainPlan.FRAMES_IN_FLIGHT;
    static final int MAX_DEVICES=16, MAX_FAMILIES=64, MAX_FORMATS=256, MAX_MODES=16, MAX_IMAGES=16, MAX_EXTENSIONS=1024,
            MAX_LAYERS=256;
    static final long IDLE_NS=50_000_000L;

    /**
     * presentMode: SwapchainPlan preference; maxFps: frame cap (0 = none); gpu: physical device index (-1 = auto);
     * simulateLoss: test only, pretend the device is lost once after this many frames (0 = never).
     */
    public record Options(String presentMode,boolean validation,int maxFps,int gpu,long simulateLoss){}

    private static final class Failure extends RuntimeException{
        Failure(String why){super(why,null,false,false);}
    }

    private final long window, glfwRequiredExtensions, glfwCreateSurface;
    private final Options options;
    private final PresentState state;
    /** vkterrain's renderer (null for vkdevice: clear only). */
    private final Scene scene;
    /** The scene's depth attachment format (0 = colour only, the V1 render pass). */
    private int depthFormat;
    private VkCalls c;

    private long gipa, instance, surface, physical, device, queue;
    private long fnDestroyInstance, fnDestroySurface, fnCaps, fnFormats, fnModes, fnGetDeviceProcAddr, fnCreateDevice;
    private long fnDestroyDevice, fnDeviceWaitIdle, fnGetDeviceQueue, fnCreateSwapchain, fnDestroySwapchain,
            fnGetSwapchainImages, fnCreateImageView, fnDestroyImageView, fnCreateRenderPass, fnDestroyRenderPass,
            fnCreateFramebuffer, fnDestroyFramebuffer, fnCreateCommandPool, fnDestroyCommandPool, fnAllocateCommandBuffers,
            fnCreateSemaphore, fnDestroySemaphore, fnCreateFence, fnDestroyFence, fnWaitForFences, fnResetFences,
            fnAcquire, fnResetCommandBuffer, fnBeginCommandBuffer, fnEndCommandBuffer, fnCmdBeginRenderPass,
            fnCmdEndRenderPass, fnQueueSubmit, fnQueuePresent;
    private int family=-1, presentMode=SwapchainPlan.FIFO, width, height, builtForW=-1, builtForH=-1;
    private boolean portabilitySubset;
    private long swapchain, renderPass, commandPool;
    private int renderPassFormat=-1;
    private final long[] commandBuffers=new long[FRAMES], acquireSemaphores=new long[FRAMES], fences=new long[FRAMES];
    private long[] views=new long[0], framebuffers=new long[0], renderSemaphores=new long[0];
    private final FrameRing ring=new FrameRing(FRAMES);
    // Scratch memory, allocated once in setup and reused every frame (no per-frame allocation).
    private long pU32, pBool, pHandle, pIndex, pFence, caps, swapchainInfo, viewInfo, framebufferInfo, attachmentSlot,
            imageList, submit, present, beginInfo, passBegin, clear, waitStage, waitSemaphore, commandSlot, signalSemaphore,
            swapchainSlot;

    /**
     * window: GLFW handle of the test window (created with GLFW_NO_API); glfwRequiredExtensions / glfwCreateSurface:
     * addresses of glfwGetRequiredInstanceExtensions / glfwCreateWindowSurface in the game's GLFW library.
     */
    public VkPresenter(long window,long glfwRequiredExtensions,long glfwCreateSurface,Options options,PresentState state){
        this(window,glfwRequiredExtensions,glfwCreateSurface,options,state,null);
    }

    /** As above, drawing `scene` (with a depth attachment when it asks for one) instead of only clearing. */
    public VkPresenter(long window,long glfwRequiredExtensions,long glfwCreateSurface,Options options,PresentState state,Scene scene){
        this.window=window;
        this.glfwRequiredExtensions=glfwRequiredExtensions;
        this.glfwCreateSurface=glfwCreateSurface;
        this.options=options;
        this.state=state;
        this.scene=scene;
    }

    @Override public void run(){
        try{
            RecoveringPresenter.Outcome o=session();
            if(o.why()!=null)state.fail(o.why());
        }finally{
            state.done=true;
        }
    }

    /** Sets up, presents until stopped or broken, tears everything down, then says how it ended. Never throws. */
    public RecoveringPresenter.Outcome session(){
        long t0=System.nanoTime();
        boolean ran=false;
        RecoveringPresenter.Outcome out=RecoveringPresenter.Outcome.OK;
        try{
            c=new VkCalls();
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            state.teardown="nothing created";
            return new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.FAILED,"LWJGL JNI call path unavailable: "+e,false);
        }
        try{
            state.surfaceLock.lock();
            try{
                if(state.surfaceRevoked)throw new Failure("surface revoked before setup (game exiting)");
                setup();
            }finally{
                state.surfaceLock.unlock();
            }
            state.setupNs=System.nanoTime()-t0;
            state.running();
            ran=true;
            loop();
            if(state.failure==null)state.status=PresentState.STOPPED;
        }catch(VkLost lost){
            out=new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.LOST,lost.getMessage(),ran);
        }catch(Failure f){
            out=new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.FAILED,f.getMessage(),ran);
        }catch(RuntimeException|LinkageError e){
            out=new RecoveringPresenter.Outcome(RecoveringPresenter.Kind.FAILED,"presenter fault: "+e,ran);
        }finally{
            if(state.setupNs==0)state.setupNs=System.nanoTime()-t0;
            teardown();
        }
        return out;
    }

    private static RuntimeException failed(int result,String what){
        String why=what+" returned "+SwapchainPlan.result(result);
        return VkLost.lost(result)?new VkLost(why):new Failure(why);
    }
    private static void check(int result,String what){
        if(result!=SUCCESS)throw failed(result,what);
    }
    private static int listed(int result,String what){
        if(result!=SUCCESS&&result!=INCOMPLETE)throw failed(result,what);
        return result;
    }
    private long proc(long handle,String name){return c.ppp(handle,c.cstr(name),gipa);}
    private long need(String name){
        long fn=proc(instance,name);
        if(fn==0)throw new Failure("instance has no "+name);
        return fn;
    }
    private long dneed(String name){
        long fn=c.ppp(device,c.cstr(name),fnGetDeviceProcAddr);
        if(fn==0)throw new Failure("device has no "+name);
        return fn;
    }
    private static int bounded(long p,int max){return Math.min(Math.max(MemoryUtil.memGetInt(p),0),max);}

    // ---------------------------------------------------------------- setup

    private void setup(){
        pU32=c.alloc(4); pBool=c.alloc(4); pHandle=c.alloc(8); pIndex=c.alloc(4); pFence=c.alloc(8);
        openLoader();
        createInstance();
        fnDestroySurface=need("vkDestroySurfaceKHR");
        long pSurface=c.alloc(8);
        check(c.ppppi(instance,window,0,pSurface,glfwCreateSurface),"glfwCreateWindowSurface");
        surface=MemoryUtil.memGetLong(pSurface);
        pickDevice();
        createDevice();
        createFrameObjects();
        choosePresentMode();
        caps=c.alloc(CAPS_SIZE);
        swapchainInfo=c.alloc(SCI_SIZE);
        viewInfo=c.alloc(IVCI_SIZE);
        framebufferInfo=c.alloc(FBCI_SIZE);
        attachmentSlot=c.alloc(16);   // colour view, then the scene's depth view
        imageList=c.alloc(8L*MAX_IMAGES);
    }

    private void openLoader(){
        gipa=loader();
        if(gipa==0)throw new Failure("no Vulkan loader library");
    }

    /** vkGetInstanceProcAddr of the system's Vulkan loader, 0 when none is installed. */
    static long loader(){
        for(String name:VkNative.defaultLibraries()){
            try{
                // APIUtil.apiCreateLibrary: plain OS loader lookup, the same call VkNative uses.
                SharedLibrary lib=(SharedLibrary)Class.forName("org.lwjgl.system.APIUtil").getMethod("apiCreateLibrary",String.class).invoke(null,name);
                long fn=lib.getFunctionAddress("vkGetInstanceProcAddr");
                if(fn!=0)return fn;
                lib.free();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError next){
                // Not installed under this name: try the next one.
            }
        }
        return 0;
    }

    private void createInstance(){
        boolean validation=false;
        if(options.validation()){
            long enumLayers=proc(0,"vkEnumerateInstanceLayerProperties");
            validation=enumLayers!=0&&hasLayer(enumLayers,VALIDATION_LAYER);
            state.validation=validation?"on":"requested, "+VALIDATION_LAYER+" not installed";
        }
        boolean portability=hasInstanceExtension(PORTABILITY_ENUMERATION_EXT);
        // The surface extensions GLFW needs for this platform (VK_KHR_surface + VK_KHR_win32_surface etc.).
        MemoryUtil.memPutInt(pU32,0);
        long glfwNames=c.pp(pU32,glfwRequiredExtensions);
        int glfwCount=bounded(pU32,64);
        if(glfwNames==0||glfwCount==0)throw new Failure("GLFW reports no Vulkan surface support");
        int extCount=glfwCount+(portability?1:0);
        long names=c.alloc(8L*extCount);
        for(int i=0;i<glfwCount;i++)MemoryUtil.memPutAddress(names+8L*i,MemoryUtil.memGetAddress(glfwNames+8L*i));
        if(portability)MemoryUtil.memPutAddress(names+8L*glfwCount,c.cstr(PORTABILITY_ENUMERATION_EXT));

        long app=c.alloc(APP_SIZE);
        MemoryUtil.memPutInt(app,ST_APPLICATION_INFO);
        MemoryUtil.memPutAddress(app+APP_NAME,c.cstr("Vesper vkdevice"));
        MemoryUtil.memPutInt(app+APP_VERSION,1);
        MemoryUtil.memPutAddress(app+APP_ENGINE,c.cstr("Vesper"));
        MemoryUtil.memPutInt(app+APP_ENGINE_VERSION,1);
        // Clear + present needs Vulkan 1.0 only; every loader accepts 1.0.
        MemoryUtil.memPutInt(app+APP_API,GpuInfo.makeVersion(1,0,0));
        long info=c.alloc(ICI_SIZE);
        MemoryUtil.memPutInt(info,ST_INSTANCE_CREATE_INFO);
        MemoryUtil.memPutAddress(info+ICI_APP,app);
        if(portability)MemoryUtil.memPutInt(info+ICI_FLAGS,CREATE_ENUMERATE_PORTABILITY);
        if(validation){
            long layers=c.alloc(8);
            MemoryUtil.memPutAddress(layers,c.cstr(VALIDATION_LAYER));
            MemoryUtil.memPutInt(info+ICI_LAYER_COUNT,1);
            MemoryUtil.memPutAddress(info+ICI_LAYERS,layers);
        }
        MemoryUtil.memPutInt(info+ICI_EXT_COUNT,extCount);
        MemoryUtil.memPutAddress(info+ICI_EXTS,names);
        long create=proc(0,"vkCreateInstance");
        if(create==0)throw new Failure("loader has no vkCreateInstance");
        long pInstance=c.alloc(8);
        check(c.pppi(info,0,pInstance,create),"vkCreateInstance");
        instance=MemoryUtil.memGetAddress(pInstance);
        fnDestroyInstance=need("vkDestroyInstance");
    }

    private boolean hasLayer(long fn,String wanted){
        MemoryUtil.memPutInt(pU32,0);
        if(c.ppi(pU32,0,fn)!=SUCCESS)return false;
        int n=bounded(pU32,MAX_LAYERS);
        if(n==0)return false;
        long props=c.alloc((long)LAYER_SIZE*n);
        MemoryUtil.memPutInt(pU32,n);
        int r=c.ppi(pU32,props,fn);
        if(r!=SUCCESS&&r!=INCOMPLETE)return false;
        n=Math.min(bounded(pU32,MAX_LAYERS),n);
        for(int i=0;i<n;i++)if(wanted.equals(VkCalls.string(props+(long)LAYER_SIZE*i,NAME_MAX)))return true;
        return false;
    }

    private boolean hasInstanceExtension(String wanted){
        long fn=proc(0,"vkEnumerateInstanceExtensionProperties");
        if(fn==0)return false;
        MemoryUtil.memPutInt(pU32,0);
        if(c.pppi(0,pU32,0,fn)!=SUCCESS)return false;
        int n=bounded(pU32,MAX_EXTENSIONS);
        if(n==0)return false;
        long props=c.alloc((long)EXT_SIZE*n);
        MemoryUtil.memPutInt(pU32,n);
        int r=c.pppi(0,pU32,props,fn);
        if(r!=SUCCESS&&r!=INCOMPLETE)return false;
        n=Math.min(bounded(pU32,MAX_EXTENSIONS),n);
        for(int i=0;i<n;i++)if(wanted.equals(VkCalls.string(props+(long)EXT_SIZE*i,NAME_MAX)))return true;
        return false;
    }

    private Set<String> deviceExtensions(long dev,long fn){
        Set<String> out=new HashSet<>();
        MemoryUtil.memPutInt(pU32,0);
        if(c.ppppi(dev,0,pU32,0,fn)!=SUCCESS)return out;
        int n=bounded(pU32,MAX_EXTENSIONS);
        if(n==0)return out;
        long props=c.alloc((long)EXT_SIZE*n);
        MemoryUtil.memPutInt(pU32,n);
        int r=c.ppppi(dev,0,pU32,props,fn);
        if(r!=SUCCESS&&r!=INCOMPLETE)return out;
        n=Math.min(bounded(pU32,MAX_EXTENSIONS),n);
        for(int i=0;i<n;i++)out.add(VkCalls.string(props+(long)EXT_SIZE*i,NAME_MAX));
        return out;
    }

    private void pickDevice(){
        long fnEnum=need("vkEnumeratePhysicalDevices"), fnProps=need("vkGetPhysicalDeviceProperties"),
                fnFamilies=need("vkGetPhysicalDeviceQueueFamilyProperties"), fnSupport=need("vkGetPhysicalDeviceSurfaceSupportKHR"),
                fnDeviceExtensions=need("vkEnumerateDeviceExtensionProperties");
        fnCaps=need("vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
        fnFormats=need("vkGetPhysicalDeviceSurfaceFormatsKHR");
        fnModes=need("vkGetPhysicalDeviceSurfacePresentModesKHR");
        fnGetDeviceProcAddr=need("vkGetDeviceProcAddr");
        fnCreateDevice=need("vkCreateDevice");
        MemoryUtil.memPutInt(pU32,0);
        check(c.pppi(instance,pU32,0,fnEnum),"vkEnumeratePhysicalDevices (count)");
        int n=bounded(pU32,MAX_DEVICES);
        if(n==0)throw new Failure("no Vulkan device");
        long handles=c.alloc(8L*n);
        MemoryUtil.memPutInt(pU32,n);
        listed(c.pppi(instance,pU32,handles,fnEnum),"vkEnumeratePhysicalDevices");
        n=Math.min(bounded(pU32,MAX_DEVICES),n);
        long props=c.alloc(PROPS_SIZE);
        long families=c.alloc((long)QF_SIZE*MAX_FAMILIES);
        List<SwapchainPlan.Device> devices=new ArrayList<>();
        long[] physicals=new long[n];
        boolean[] subset=new boolean[n];
        for(int i=0;i<n;i++){
            long dev=MemoryUtil.memGetAddress(handles+8L*i);
            physicals[i]=dev;
            c.ppv(dev,props,fnProps);
            String name=VkCalls.string(props+P_NAME,NAME_MAX);
            int type=MemoryUtil.memGetInt(props+P_TYPE);
            MemoryUtil.memPutInt(pU32,MAX_FAMILIES);
            c.pppv(dev,pU32,families,fnFamilies);
            int fc=bounded(pU32,MAX_FAMILIES);
            int[] flags=new int[fc];
            boolean[] canPresent=new boolean[fc];
            for(int q=0;q<fc;q++){
                long fp=families+(long)QF_SIZE*q;
                flags[q]=MemoryUtil.memGetInt(fp+QF_FLAGS);
                MemoryUtil.memPutInt(pBool,0);
                canPresent[q]=MemoryUtil.memGetInt(fp+QF_COUNT)>0&&c.pijpi(dev,q,surface,pBool,fnSupport)==SUCCESS
                        &&MemoryUtil.memGetInt(pBool)!=0;
            }
            Set<String> ext=deviceExtensions(dev,fnDeviceExtensions);
            subset[i]=ext.contains(PORTABILITY_SUBSET_EXT);
            devices.add(new SwapchainPlan.Device(i,name,type,SwapchainPlan.queueFamily(flags,canPresent),ext.contains(SWAPCHAIN_EXT)));
        }
        SwapchainPlan.Device d=SwapchainPlan.pick(devices,options.gpu());
        if(d==null)throw new Failure(options.gpu()>=0?"GPU "+options.gpu()+" cannot present to the test window"
                :"no device can present to the test window ("+devices+")");
        physical=physicals[d.index()];
        family=d.family();
        portabilitySubset=subset[d.index()];
        state.gpu=d.name();
        state.gpuType=GpuInfo.typeName(d.type());
        state.queueFamily=family;
    }

    private void createDevice(){
        long priority=c.alloc(4);
        MemoryUtil.memPutFloat(priority,1f);
        long queueInfo=c.alloc(DQCI_SIZE);
        MemoryUtil.memPutInt(queueInfo,ST_DEVICE_QUEUE_CREATE_INFO);
        MemoryUtil.memPutInt(queueInfo+DQCI_FAMILY,family);
        MemoryUtil.memPutInt(queueInfo+DQCI_COUNT,1);
        MemoryUtil.memPutAddress(queueInfo+DQCI_PRIORITIES,priority);
        int extCount=portabilitySubset?2:1;
        long exts=c.alloc(8L*extCount);
        MemoryUtil.memPutAddress(exts,c.cstr(SWAPCHAIN_EXT));
        if(portabilitySubset)MemoryUtil.memPutAddress(exts+8,c.cstr(PORTABILITY_SUBSET_EXT));
        long info=c.alloc(DCI_SIZE);
        MemoryUtil.memPutInt(info,ST_DEVICE_CREATE_INFO);
        MemoryUtil.memPutInt(info+DCI_QUEUE_COUNT,1);
        MemoryUtil.memPutAddress(info+DCI_QUEUES,queueInfo);
        MemoryUtil.memPutInt(info+DCI_EXT_COUNT,extCount);
        MemoryUtil.memPutAddress(info+DCI_EXTS,exts);
        if(scene!=null){
            long features=scene.features(physical,n->proc(instance,n));
            if(features!=0)MemoryUtil.memPutAddress(info+DCI_FEATURES,features);
        }
        long pDevice=c.alloc(8);
        check(c.ppppi(physical,info,0,pDevice,fnCreateDevice),"vkCreateDevice");
        device=MemoryUtil.memGetAddress(pDevice);
        fnDestroyDevice=dneed("vkDestroyDevice");
        fnDeviceWaitIdle=dneed("vkDeviceWaitIdle");
        fnGetDeviceQueue=dneed("vkGetDeviceQueue");
        fnCreateSwapchain=dneed("vkCreateSwapchainKHR");
        fnDestroySwapchain=dneed("vkDestroySwapchainKHR");
        fnGetSwapchainImages=dneed("vkGetSwapchainImagesKHR");
        fnCreateImageView=dneed("vkCreateImageView");
        fnDestroyImageView=dneed("vkDestroyImageView");
        fnCreateRenderPass=dneed("vkCreateRenderPass");
        fnDestroyRenderPass=dneed("vkDestroyRenderPass");
        fnCreateFramebuffer=dneed("vkCreateFramebuffer");
        fnDestroyFramebuffer=dneed("vkDestroyFramebuffer");
        fnCreateCommandPool=dneed("vkCreateCommandPool");
        fnDestroyCommandPool=dneed("vkDestroyCommandPool");
        fnAllocateCommandBuffers=dneed("vkAllocateCommandBuffers");
        fnCreateSemaphore=dneed("vkCreateSemaphore");
        fnDestroySemaphore=dneed("vkDestroySemaphore");
        fnCreateFence=dneed("vkCreateFence");
        fnDestroyFence=dneed("vkDestroyFence");
        fnWaitForFences=dneed("vkWaitForFences");
        fnResetFences=dneed("vkResetFences");
        fnAcquire=dneed("vkAcquireNextImageKHR");
        fnResetCommandBuffer=dneed("vkResetCommandBuffer");
        fnBeginCommandBuffer=dneed("vkBeginCommandBuffer");
        fnEndCommandBuffer=dneed("vkEndCommandBuffer");
        fnCmdBeginRenderPass=dneed("vkCmdBeginRenderPass");
        fnCmdEndRenderPass=dneed("vkCmdEndRenderPass");
        fnQueueSubmit=dneed("vkQueueSubmit");
        fnQueuePresent=dneed("vkQueuePresentKHR");
        long pQueue=c.alloc(8);
        c.piipv(device,family,0,pQueue,fnGetDeviceQueue);
        queue=MemoryUtil.memGetAddress(pQueue);
        if(queue==0)throw new Failure("vkGetDeviceQueue returned no queue");
        if(scene!=null){
            scene.start(physical,device,queue,family,n->proc(instance,n),n->c.ppp(device,c.cstr(n),fnGetDeviceProcAddr));
            depthFormat=scene.depthFormat();
        }
    }

    private void createFrameObjects(){
        long poolInfo=c.alloc(CPCI_SIZE);
        MemoryUtil.memPutInt(poolInfo,ST_COMMAND_POOL_CREATE_INFO);
        MemoryUtil.memPutInt(poolInfo+CPCI_FLAGS,POOL_RESET_COMMAND_BUFFER);
        MemoryUtil.memPutInt(poolInfo+CPCI_FAMILY,family);
        check(c.ppppi(device,poolInfo,0,pHandle,fnCreateCommandPool),"vkCreateCommandPool");
        commandPool=MemoryUtil.memGetLong(pHandle);
        long allocInfo=c.alloc(CBAI_SIZE);
        MemoryUtil.memPutInt(allocInfo,ST_COMMAND_BUFFER_ALLOCATE_INFO);
        MemoryUtil.memPutLong(allocInfo+CBAI_POOL,commandPool);
        MemoryUtil.memPutInt(allocInfo+CBAI_LEVEL,CB_LEVEL_PRIMARY);
        MemoryUtil.memPutInt(allocInfo+CBAI_COUNT,FRAMES);
        long pBuffers=c.alloc(8L*FRAMES);
        check(c.pppi(device,allocInfo,pBuffers,fnAllocateCommandBuffers),"vkAllocateCommandBuffers");
        for(int i=0;i<FRAMES;i++)commandBuffers[i]=MemoryUtil.memGetAddress(pBuffers+8L*i);
        long semaphoreInfo=c.alloc(SYNC_CI_SIZE);
        MemoryUtil.memPutInt(semaphoreInfo,ST_SEMAPHORE_CREATE_INFO);
        long fenceInfo=c.alloc(SYNC_CI_SIZE);
        MemoryUtil.memPutInt(fenceInfo,ST_FENCE_CREATE_INFO);
        // Signalled, so the first wait on each frame slot returns at once.
        MemoryUtil.memPutInt(fenceInfo+SYNC_CI_FLAGS,FENCE_SIGNALED);
        for(int i=0;i<FRAMES;i++){
            check(c.ppppi(device,semaphoreInfo,0,pHandle,fnCreateSemaphore),"vkCreateSemaphore");
            acquireSemaphores[i]=MemoryUtil.memGetLong(pHandle);
            check(c.ppppi(device,fenceInfo,0,pHandle,fnCreateFence),"vkCreateFence");
            fences[i]=MemoryUtil.memGetLong(pHandle);
        }
        // Per-frame structs: the constant fields are written once, the handles before each use.
        waitStage=c.alloc(4);
        MemoryUtil.memPutInt(waitStage,STAGE_COLOR_ATTACHMENT_OUTPUT);
        waitSemaphore=c.alloc(8);
        commandSlot=c.alloc(8);
        signalSemaphore=c.alloc(8);
        swapchainSlot=c.alloc(8);
        submit=c.alloc(SUBMIT_SIZE);
        MemoryUtil.memPutInt(submit,ST_SUBMIT_INFO);
        MemoryUtil.memPutInt(submit+SUBMIT_WAIT_COUNT,1);
        MemoryUtil.memPutAddress(submit+SUBMIT_WAITS,waitSemaphore);
        MemoryUtil.memPutAddress(submit+SUBMIT_WAIT_STAGES,waitStage);
        MemoryUtil.memPutInt(submit+SUBMIT_CB_COUNT,1);
        MemoryUtil.memPutAddress(submit+SUBMIT_CBS,commandSlot);
        MemoryUtil.memPutInt(submit+SUBMIT_SIGNAL_COUNT,1);
        MemoryUtil.memPutAddress(submit+SUBMIT_SIGNALS,signalSemaphore);
        present=c.alloc(PRESENT_SIZE);
        MemoryUtil.memPutInt(present,ST_PRESENT_INFO);
        MemoryUtil.memPutInt(present+PRESENT_WAIT_COUNT,1);
        MemoryUtil.memPutAddress(present+PRESENT_WAITS,signalSemaphore);
        MemoryUtil.memPutInt(present+PRESENT_SWAPCHAIN_COUNT,1);
        MemoryUtil.memPutAddress(present+PRESENT_SWAPCHAINS,swapchainSlot);
        MemoryUtil.memPutAddress(present+PRESENT_INDICES,pIndex);
        beginInfo=c.alloc(CBBI_SIZE);
        MemoryUtil.memPutInt(beginInfo,ST_COMMAND_BUFFER_BEGIN_INFO);
        MemoryUtil.memPutInt(beginInfo+CBBI_FLAGS,CB_USAGE_ONE_TIME_SUBMIT);
        // Colour clear, then (with a scene depth attachment) VkClearDepthStencilValue{1.0, 0}.
        clear=c.alloc(2L*CLEAR_SIZE);
        MemoryUtil.memPutFloat(clear+CLEAR_SIZE,1f);
        passBegin=c.alloc(RPBI_SIZE);
        MemoryUtil.memPutInt(passBegin,ST_RENDER_PASS_BEGIN_INFO);
        MemoryUtil.memPutInt(passBegin+RPBI_CLEAR_COUNT,depthFormat!=0?2:1);
        MemoryUtil.memPutAddress(passBegin+RPBI_CLEARS,clear);
    }

    private void choosePresentMode(){
        MemoryUtil.memPutInt(pU32,0);
        check(c.pjppi(physical,surface,pU32,0,fnModes),"vkGetPhysicalDeviceSurfacePresentModesKHR (count)");
        int n=bounded(pU32,MAX_MODES);
        int[] modes=new int[0];
        if(n>0){
            long list=c.alloc(4L*n);
            MemoryUtil.memPutInt(pU32,n);
            listed(c.pjppi(physical,surface,pU32,list,fnModes),"vkGetPhysicalDeviceSurfacePresentModesKHR");
            n=Math.min(bounded(pU32,MAX_MODES),n);
            modes=new int[n];
            for(int i=0;i<n;i++)modes[i]=MemoryUtil.memGetInt(list+4L*i);
        }
        presentMode=SwapchainPlan.presentMode(modes,options.presentMode());
        state.presentModes=List.copyOf(SwapchainPlan.presentModeNames(modes));
        state.presentModeRequested=SwapchainPlan.preference(options.presentMode());
        state.presentMode=SwapchainPlan.presentModeName(presentMode);
    }

    private int[] surfaceFormat(){
        MemoryUtil.memPutInt(pU32,0);
        check(c.pjppi(physical,surface,pU32,0,fnFormats),"vkGetPhysicalDeviceSurfaceFormatsKHR (count)");
        int n=bounded(pU32,MAX_FORMATS);
        if(n==0)return null;
        long list=c.alloc((long)SF_SIZE*n);
        try{
            MemoryUtil.memPutInt(pU32,n);
            listed(c.pjppi(physical,surface,pU32,list,fnFormats),"vkGetPhysicalDeviceSurfaceFormatsKHR");
            n=Math.min(bounded(pU32,MAX_FORMATS),n);
            int[] formats=new int[n], spaces=new int[n];
            for(int i=0;i<n;i++){
                formats[i]=MemoryUtil.memGetInt(list+(long)SF_SIZE*i+SF_FORMAT);
                spaces[i]=MemoryUtil.memGetInt(list+(long)SF_SIZE*i+SF_COLOR_SPACE);
            }
            return SwapchainPlan.format(formats,spaces);
        }finally{
            // Called on every swapchain rebuild: release this list now rather than at teardown.
            release(list);
        }
    }

    /** Frees one arena allocation early (rebuild paths), so repeated resizes do not grow the arena. */
    private void release(long p){c.release(p);}

    private void createRenderPass(int format){
        renderPass=renderPass(c,device,fnCreateRenderPass,format,LAYOUT_PRESENT_SRC,depthFormat);
        renderPassFormat=format;
    }

    /** One subpass: colour cleared and stored, ending in finalLayout; with depthFormat != 0 also a cleared depth buffer. */
    static long renderPass(VkCalls c,long device,long fnCreate,int format,int finalLayout,int depthFormat){
        return renderPass(c,device,fnCreate,format,finalLayout,depthFormat,false);
    }
    /** keepDepth: the depth image is read after the pass (SharedPresenter shares it), so it is stored. */
    static long renderPass(VkCalls c,long device,long fnCreate,int format,int finalLayout,int depthFormat,boolean keepDepth){
        boolean depth=depthFormat!=0;
        int attachments=depth?2:1;
        long attachment=c.alloc((long)AD_SIZE*attachments), reference=c.alloc(2L*AR_SIZE), subpass=c.alloc(SD_SIZE),
                dependency=c.alloc(DEP_SIZE), info=c.alloc(RPCI_SIZE), out=c.alloc(8);
        try{
            MemoryUtil.memPutInt(attachment+AD_FORMAT,format);
            MemoryUtil.memPutInt(attachment+AD_SAMPLES,SAMPLES_1);
            MemoryUtil.memPutInt(attachment+AD_LOAD,LOAD_OP_CLEAR);
            MemoryUtil.memPutInt(attachment+AD_STORE,STORE_OP_STORE);
            MemoryUtil.memPutInt(attachment+AD_STENCIL_LOAD,LOAD_OP_DONT_CARE);
            MemoryUtil.memPutInt(attachment+AD_STENCIL_STORE,STORE_OP_DONT_CARE);
            MemoryUtil.memPutInt(attachment+AD_INITIAL,LAYOUT_UNDEFINED);
            MemoryUtil.memPutInt(attachment+AD_FINAL,finalLayout);
            MemoryUtil.memPutInt(reference+AR_ATTACHMENT,0);
            MemoryUtil.memPutInt(reference+AR_LAYOUT,LAYOUT_COLOR_ATTACHMENT);
            MemoryUtil.memPutInt(subpass+SD_BIND_POINT,BIND_POINT_GRAPHICS);
            MemoryUtil.memPutInt(subpass+SD_COLOR_COUNT,1);
            MemoryUtil.memPutAddress(subpass+SD_COLORS,reference);
            // The acquire semaphore is waited on at COLOR_ATTACHMENT_OUTPUT: make the layout transition wait for it too.
            MemoryUtil.memPutInt(dependency+DEP_SRC,SUBPASS_EXTERNAL);
            MemoryUtil.memPutInt(dependency+DEP_DST,0);
            MemoryUtil.memPutInt(dependency+DEP_SRC_STAGE,STAGE_COLOR_ATTACHMENT_OUTPUT);
            MemoryUtil.memPutInt(dependency+DEP_DST_STAGE,STAGE_COLOR_ATTACHMENT_OUTPUT);
            MemoryUtil.memPutInt(dependency+DEP_SRC_ACCESS,0);
            MemoryUtil.memPutInt(dependency+DEP_DST_ACCESS,ACCESS_COLOR_ATTACHMENT_WRITE);
            if(depth){
                // One depth image serves both frames in flight: cleared at load, laid out for depth tests.
                long d=attachment+AD_SIZE;
                MemoryUtil.memPutInt(d+AD_FORMAT,depthFormat);
                MemoryUtil.memPutInt(d+AD_SAMPLES,SAMPLES_1);
                MemoryUtil.memPutInt(d+AD_LOAD,LOAD_OP_CLEAR);
                MemoryUtil.memPutInt(d+AD_STORE,keepDepth?STORE_OP_STORE:STORE_OP_DONT_CARE);
                MemoryUtil.memPutInt(d+AD_STENCIL_LOAD,LOAD_OP_DONT_CARE);
                MemoryUtil.memPutInt(d+AD_STENCIL_STORE,STORE_OP_DONT_CARE);
                MemoryUtil.memPutInt(d+AD_INITIAL,LAYOUT_UNDEFINED);
                MemoryUtil.memPutInt(d+AD_FINAL,TerrainStructs.LAYOUT_DEPTH_ATTACHMENT);
                MemoryUtil.memPutInt(reference+AR_SIZE+AR_ATTACHMENT,1);
                MemoryUtil.memPutInt(reference+AR_SIZE+AR_LAYOUT,TerrainStructs.LAYOUT_DEPTH_ATTACHMENT);
                MemoryUtil.memPutAddress(subpass+SD_DEPTH,reference+AR_SIZE);
                // The previous frame's depth writes (late tests) finish before this frame's clear and tests (early).
                MemoryUtil.memPutInt(dependency+DEP_SRC_STAGE,STAGE_COLOR_ATTACHMENT_OUTPUT|TerrainStructs.STAGE_LATE_FRAGMENT_TESTS);
                MemoryUtil.memPutInt(dependency+DEP_DST_STAGE,STAGE_COLOR_ATTACHMENT_OUTPUT|TerrainStructs.STAGE_EARLY_FRAGMENT_TESTS);
                MemoryUtil.memPutInt(dependency+DEP_SRC_ACCESS,TerrainStructs.ACCESS_DEPTH_WRITE);
                MemoryUtil.memPutInt(dependency+DEP_DST_ACCESS,ACCESS_COLOR_ATTACHMENT_WRITE|TerrainStructs.ACCESS_DEPTH_READ
                        |TerrainStructs.ACCESS_DEPTH_WRITE);
            }
            MemoryUtil.memPutInt(info,ST_RENDER_PASS_CREATE_INFO);
            MemoryUtil.memPutInt(info+RPCI_ATTACHMENT_COUNT,attachments);
            MemoryUtil.memPutAddress(info+RPCI_ATTACHMENTS,attachment);
            MemoryUtil.memPutInt(info+RPCI_SUBPASS_COUNT,1);
            MemoryUtil.memPutAddress(info+RPCI_SUBPASSES,subpass);
            MemoryUtil.memPutInt(info+RPCI_DEP_COUNT,1);
            MemoryUtil.memPutAddress(info+RPCI_DEPS,dependency);
            check(c.ppppi(device,info,0,out,fnCreate),"vkCreateRenderPass");
            return MemoryUtil.memGetLong(out);
        }finally{
            c.release(out);c.release(info);c.release(dependency);c.release(subpass);c.release(reference);c.release(attachment);
        }
    }

    /** Builds the swapchain and its per-image objects; false (nothing changed) while the surface has no area. */
    private boolean createSwapchain(){
        check(c.pjpi(physical,surface,caps,fnCaps),"vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
        int wantW=state.windowWidth, wantH=state.windowHeight;
        int[] extent=SwapchainPlan.extent(MemoryUtil.memGetInt(caps+CAPS_CUR_W),MemoryUtil.memGetInt(caps+CAPS_CUR_H),
                MemoryUtil.memGetInt(caps+CAPS_MIN_W),MemoryUtil.memGetInt(caps+CAPS_MIN_H),
                MemoryUtil.memGetInt(caps+CAPS_MAX_W),MemoryUtil.memGetInt(caps+CAPS_MAX_H),wantW,wantH);
        if(extent[0]<=0||extent[1]<=0)return false;
        int composite=SwapchainPlan.compositeAlpha(MemoryUtil.memGetInt(caps+CAPS_COMPOSITE));
        if(composite==0)throw new Failure("surface offers no composite alpha mode");
        int images=SwapchainPlan.imageCount(MemoryUtil.memGetInt(caps+CAPS_MIN_IMAGES),MemoryUtil.memGetInt(caps+CAPS_MAX_IMAGES));
        int transform=MemoryUtil.memGetInt(caps+CAPS_CUR_TRANSFORM);
        int[] fmt=surfaceFormat();
        if(fmt==null)throw new Failure("surface offers no format");
        if(renderPass==0||fmt[0]!=renderPassFormat){
            // The new pass exists before the old one goes: a driver may hand out a destroyed handle's value again, and the
            // scene rebuilds its pipelines only when the handle changes. (The device is idle: rebuild waited for it.)
            long prior=renderPass;
            createRenderPass(fmt[0]);
            if(prior!=0)c.pjpv(device,prior,0,fnDestroyRenderPass);
        }

        long old=swapchain, sci=swapchainInfo;
        MemoryUtil.memSet(sci,0,SCI_SIZE);
        MemoryUtil.memPutInt(sci,ST_SWAPCHAIN_CREATE_INFO);
        MemoryUtil.memPutLong(sci+SCI_SURFACE,surface);
        MemoryUtil.memPutInt(sci+SCI_MIN_IMAGES,images);
        MemoryUtil.memPutInt(sci+SCI_FORMAT,fmt[0]);
        MemoryUtil.memPutInt(sci+SCI_COLOR_SPACE,fmt[1]);
        MemoryUtil.memPutInt(sci+SCI_W,extent[0]);
        MemoryUtil.memPutInt(sci+SCI_H,extent[1]);
        MemoryUtil.memPutInt(sci+SCI_LAYERS,1);
        MemoryUtil.memPutInt(sci+SCI_USAGE,IMAGE_USAGE_COLOR_ATTACHMENT);
        MemoryUtil.memPutInt(sci+SCI_SHARING,SHARING_EXCLUSIVE);
        MemoryUtil.memPutInt(sci+SCI_TRANSFORM,transform);
        MemoryUtil.memPutInt(sci+SCI_COMPOSITE,composite);
        MemoryUtil.memPutInt(sci+SCI_PRESENT_MODE,presentMode);
        MemoryUtil.memPutInt(sci+SCI_CLIPPED,VK_TRUE);
        MemoryUtil.memPutLong(sci+SCI_OLD,old);
        int r=c.ppppi(device,sci,0,pHandle,fnCreateSwapchain);
        // The old swapchain is retired either way (its images were idle: rebuild waited for the device).
        if(old!=0){c.pjpv(device,old,0,fnDestroySwapchain);swapchain=0;}
        check(r,"vkCreateSwapchainKHR");
        swapchain=MemoryUtil.memGetLong(pHandle);

        MemoryUtil.memPutInt(pU32,0);
        check(c.pjppi(device,swapchain,pU32,0,fnGetSwapchainImages),"vkGetSwapchainImagesKHR (count)");
        int n=bounded(pU32,MAX_IMAGES);
        if(n==0)throw new Failure("swapchain has no images");
        MemoryUtil.memPutInt(pU32,n);
        listed(c.pjppi(device,swapchain,pU32,imageList,fnGetSwapchainImages),"vkGetSwapchainImagesKHR");
        n=Math.min(bounded(pU32,MAX_IMAGES),n);
        views=new long[n];
        framebuffers=new long[n];
        renderSemaphores=new long[n];
        // The scene's size-dependent objects (depth image, pipelines for a new render pass) come before the framebuffers.
        long depthView=scene!=null?scene.resize(renderPass,extent[0],extent[1]):0;
        if(depthFormat!=0&&depthView==0)throw new Failure("scene has a depth format but returned no depth view");
        long semaphoreInfo=c.alloc(SYNC_CI_SIZE);
        try{
            MemoryUtil.memPutInt(semaphoreInfo,ST_SEMAPHORE_CREATE_INFO);
            for(int i=0;i<n;i++){
                MemoryUtil.memSet(viewInfo,0,IVCI_SIZE);
                MemoryUtil.memPutInt(viewInfo,ST_IMAGE_VIEW_CREATE_INFO);
                MemoryUtil.memPutLong(viewInfo+IVCI_IMAGE,MemoryUtil.memGetLong(imageList+8L*i));
                MemoryUtil.memPutInt(viewInfo+IVCI_TYPE,IMAGE_VIEW_2D);
                MemoryUtil.memPutInt(viewInfo+IVCI_FORMAT,fmt[0]);
                MemoryUtil.memPutInt(viewInfo+IVCI_ASPECT,ASPECT_COLOR);
                MemoryUtil.memPutInt(viewInfo+IVCI_BASE_MIP,0);
                MemoryUtil.memPutInt(viewInfo+IVCI_LEVELS,1);
                MemoryUtil.memPutInt(viewInfo+IVCI_BASE_LAYER,0);
                MemoryUtil.memPutInt(viewInfo+IVCI_LAYER_COUNT,1);
                check(c.ppppi(device,viewInfo,0,pHandle,fnCreateImageView),"vkCreateImageView");
                views[i]=MemoryUtil.memGetLong(pHandle);

                MemoryUtil.memSet(framebufferInfo,0,FBCI_SIZE);
                MemoryUtil.memPutInt(framebufferInfo,ST_FRAMEBUFFER_CREATE_INFO);
                MemoryUtil.memPutLong(framebufferInfo+FBCI_RENDER_PASS,renderPass);
                MemoryUtil.memPutLong(attachmentSlot,views[i]);
                MemoryUtil.memPutLong(attachmentSlot+8,depthView);
                MemoryUtil.memPutInt(framebufferInfo+FBCI_ATTACHMENT_COUNT,depthFormat!=0?2:1);
                MemoryUtil.memPutAddress(framebufferInfo+FBCI_ATTACHMENTS,attachmentSlot);
                MemoryUtil.memPutInt(framebufferInfo+FBCI_W,extent[0]);
                MemoryUtil.memPutInt(framebufferInfo+FBCI_H,extent[1]);
                MemoryUtil.memPutInt(framebufferInfo+FBCI_LAYERS,1);
                check(c.ppppi(device,framebufferInfo,0,pHandle,fnCreateFramebuffer),"vkCreateFramebuffer");
                framebuffers[i]=MemoryUtil.memGetLong(pHandle);

                // One render-finished semaphore per image: it is only reused once that image is acquired again.
                check(c.ppppi(device,semaphoreInfo,0,pHandle,fnCreateSemaphore),"vkCreateSemaphore");
                renderSemaphores[i]=MemoryUtil.memGetLong(pHandle);
            }
        }finally{
            release(semaphoreInfo);
        }
        ring.reset(n);
        width=extent[0];
        height=extent[1];
        builtForW=wantW;
        builtForH=wantH;
        state.swapchainImages=n;
        state.width=width;
        state.height=height;
        state.format=SwapchainPlan.formatName(fmt[0]);
        return true;
    }

    private void destroySwapchainObjects(){
        if(scene!=null)scene.releaseSize();
        for(int i=0;i<framebuffers.length;i++)if(framebuffers[i]!=0){c.pjpv(device,framebuffers[i],0,fnDestroyFramebuffer);framebuffers[i]=0;}
        for(int i=0;i<views.length;i++)if(views[i]!=0){c.pjpv(device,views[i],0,fnDestroyImageView);views[i]=0;}
        for(int i=0;i<renderSemaphores.length;i++)if(renderSemaphores[i]!=0){c.pjpv(device,renderSemaphores[i],0,fnDestroySemaphore);renderSemaphores[i]=0;}
        framebuffers=new long[0];
        views=new long[0];
        renderSemaphores=new long[0];
    }

    /** (Re)creates the swapchain after the device is idle; counts a recreate only when one existed. */
    private boolean rebuild(){
        check(c.pi(device,fnDeviceWaitIdle),"vkDeviceWaitIdle");
        boolean had=swapchain!=0;
        destroySwapchainObjects();
        if(!createSwapchain())return false;
        if(had)state.swapchainRecreates.incrementAndGet();
        return true;
    }

    // ---------------------------------------------------------------- frames

    private enum Frame{PRESENTED, IDLE, AGAIN}
    private boolean recreate=true;

    private void serviceMinimisedScene(){
        // No submissions rotate the frame ring here. Poll every slot before advancing arena retirement.
        for(long fence:fences){
            MemoryUtil.memPutLong(pFence,fence);
            int result=c.pipiji(device,1,pFence,VK_TRUE,0L,fnWaitForFences);
            if(result==TIMEOUT)return;
            check(result,"vkWaitForFences (minimised)");
        }
        scene.idle();
    }

    private void loop(){
        long interval=SwapchainPlan.frameInterval(options.maxFps()), next=System.nanoTime();
        while(!state.shouldStop()){
            int ww=state.windowWidth, wh=state.windowHeight;
            Frame outcome;
            // Each frame touches the surface/swapchain under the lock; sleeps and pacing happen outside it.
            state.surfaceLock.lock();
            try{
                if(state.surfaceRevoked)break;
                outcome=ww<=0||wh<=0?Frame.IDLE:frame(ww,wh);
            }finally{
                state.surfaceLock.unlock();
            }
            if(outcome==Frame.IDLE){
                if(scene!=null)serviceMinimisedScene();
                LockSupport.parkNanos(IDLE_NS);
                continue;
            }
            if(options.simulateLoss()>0&&state.losses.get()==0&&state.framesPresented.get()>=options.simulateLoss())
                throw new VkLost("simulated device loss after "+state.framesPresented.get()+" frames");
            if(outcome!=Frame.PRESENTED||interval<=0)continue;
            next+=interval;
            long now=System.nanoTime();
            if(next>now)LockSupport.parkNanos(next-now);
            else if(now-next>4*interval)next=now;   // fell far behind (stall): do not burst to catch up
        }
    }

    /** One frame under the surface lock; every wait inside is bounded (WAIT_NS) so the lock is never held for long. */
    private Frame frame(int ww,int wh){
        if(swapchain!=0&&(ww!=builtForW||wh!=builtForH))recreate=true;   // resized, even if the driver did not say so
        if(recreate){
            if(!rebuild())return Frame.IDLE;
            recreate=false;
        }
        int f=ring.frame();
        MemoryUtil.memPutLong(pFence,fences[f]);
        int waited=c.pipiji(device,1,pFence,VK_TRUE,WAIT_NS,fnWaitForFences);
        if(waited==TIMEOUT){state.acquireTimeouts.incrementAndGet();return Frame.AGAIN;}
        check(waited,"vkWaitForFences");

        int acquired=c.pjjjjpi(device,swapchain,WAIT_NS,acquireSemaphores[f],0,pIndex,fnAcquire);
        SwapchainPlan.Step step=SwapchainPlan.acquired(acquired);
        if(step==SwapchainPlan.Step.RECREATE){recreate=true;return Frame.AGAIN;}
        if(step==SwapchainPlan.Step.RETRY){state.acquireTimeouts.incrementAndGet();return Frame.AGAIN;}
        if(step==SwapchainPlan.Step.FAIL)throw failed(acquired,"vkAcquireNextImageKHR");
        boolean stale=step==SwapchainPlan.Step.GO_STALE;
        int image=MemoryUtil.memGetInt(pIndex);
        if(image<0||image>=framebuffers.length)throw new Failure("vkAcquireNextImageKHR returned image "+image+" of "+framebuffers.length);
        int prior=ring.claim(image,f);
        if(prior>=0){
            // Another frame slot's submission may still be rendering into this image. Bounded waits, so a stop or
            // revoke is seen within WAIT_NS; abandoning the acquired image at exit is fine (teardown waits idle).
            MemoryUtil.memPutLong(pFence,fences[prior]);
            int r;
            while((r=c.pipiji(device,1,pFence,VK_TRUE,WAIT_NS,fnWaitForFences))==TIMEOUT){
                state.acquireTimeouts.incrementAndGet();
                if(state.shouldStop())return Frame.AGAIN;
            }
            check(r,"vkWaitForFences (image)");
        }
        record(f,image);
        // Reset only now that a submit is certain to follow: a reset fence that is never submitted would hang the next wait.
        MemoryUtil.memPutLong(pFence,fences[f]);
        check(c.pipi(device,1,pFence,fnResetFences),"vkResetFences");
        MemoryUtil.memPutLong(waitSemaphore,acquireSemaphores[f]);
        MemoryUtil.memPutAddress(commandSlot,commandBuffers[f]);
        MemoryUtil.memPutLong(signalSemaphore,renderSemaphores[image]);
        check(c.pipji(queue,1,submit,fences[f],fnQueueSubmit),"vkQueueSubmit");

        MemoryUtil.memPutLong(swapchainSlot,swapchain);
        int presented=c.ppi(queue,present,fnQueuePresent);
        SwapchainPlan.Step result=SwapchainPlan.presented(presented);
        if(result==SwapchainPlan.Step.FAIL)throw failed(presented,"vkQueuePresentKHR");
        boolean shown=result==SwapchainPlan.Step.PRESENTED||result==SwapchainPlan.Step.PRESENTED_STALE;
        if(shown)state.framesPresented.incrementAndGet();
        if(result!=SwapchainPlan.Step.PRESENTED||stale)recreate=true;
        ring.advance();
        return shown?Frame.PRESENTED:Frame.AGAIN;
    }

    private void record(int f,int image){
        long cb=commandBuffers[f];
        check(c.pii(cb,0,fnResetCommandBuffer),"vkResetCommandBuffer");
        check(c.ppi(cb,beginInfo,fnBeginCommandBuffer),"vkBeginCommandBuffer");
        if(scene!=null)scene.prepare(cb,f);
        MemoryUtil.memPutLong(passBegin+RPBI_RENDER_PASS,renderPass);
        MemoryUtil.memPutLong(passBegin+RPBI_FRAMEBUFFER,framebuffers[image]);
        MemoryUtil.memPutInt(passBegin+RPBI_X,0);
        MemoryUtil.memPutInt(passBegin+RPBI_Y,0);
        MemoryUtil.memPutInt(passBegin+RPBI_W,width);
        MemoryUtil.memPutInt(passBegin+RPBI_H,height);
        float[] rgba=scene!=null?scene.clearColor():SwapchainPlan.clearColor(state.framesPresented.get());
        for(int i=0;i<4;i++)MemoryUtil.memPutFloat(clear+4L*i,rgba[i]);
        c.ppiv(cb,passBegin,SUBPASS_CONTENTS_INLINE,fnCmdBeginRenderPass);
        if(scene!=null)scene.draw(cb,f,width,height);
        c.pv(cb,fnCmdEndRenderPass);
        check(c.pi(cb,fnEndCommandBuffer),"vkEndCommandBuffer");
    }

    // ---------------------------------------------------------------- teardown

    private interface Action{void run();}
    private int teardownErrors;
    private String firstTeardownError;
    private void attempt(String what,Action action){
        try{action.run();}catch(RuntimeException|LinkageError e){
            teardownErrors++;
            if(firstTeardownError==null)firstTeardownError=what+": "+e;
        }
    }
    private void destroy(String what,long handle,long fn){
        if(handle!=0&&fn!=0&&device!=0)attempt(what,()->c.pjpv(device,handle,0,fn));
    }

    /**
     * Reverse creation order; every step is guarded so one failure cannot leak the rest. Runs under the surface lock;
     * if the main thread revoked the surface (game exiting, the presenter was too slow) the GLFW window may already be
     * gone, so no Vulkan call is made at all and the objects go with the process.
     */
    private void teardown(){
        state.surfaceLock.lock();
        try{
            if(state.surfaceRevoked&&instance!=0){
                attempt("free native memory",c::freeAll);
                state.teardown="skipped: surface revoked at exit, Vulkan objects left to process exit";
                return;
            }
            destroyAll();
        }finally{
            state.surfaceLock.unlock();
        }
    }

    private void destroyAll(){
        if(device!=0&&fnDeviceWaitIdle!=0)attempt("vkDeviceWaitIdle",()->c.pi(device,fnDeviceWaitIdle));
        attempt("swapchain objects",()->{if(device!=0)destroySwapchainObjects();});
        // The scene's objects belong to the device: released while it is idle, before vkDestroyDevice. Without a device
        // (vkCreateDevice failed after scene.features) this only frees the scene's native memory.
        if(scene!=null)attempt("scene",scene::destroy);
        for(int i=0;i<FRAMES;i++){
            destroy("semaphore",acquireSemaphores[i],fnDestroySemaphore);
            destroy("fence",fences[i],fnDestroyFence);
            acquireSemaphores[i]=0;
            fences[i]=0;
        }
        destroy("command pool",commandPool,fnDestroyCommandPool);
        commandPool=0;
        destroy("render pass",renderPass,fnDestroyRenderPass);
        renderPass=0;
        destroy("swapchain",swapchain,fnDestroySwapchain);
        swapchain=0;
        if(device!=0&&fnDestroyDevice!=0)attempt("vkDestroyDevice",()->c.ppv(device,0,fnDestroyDevice));
        device=0;
        if(surface!=0&&fnDestroySurface!=0)attempt("vkDestroySurfaceKHR",()->c.pjpv(instance,surface,0,fnDestroySurface));
        surface=0;
        if(instance!=0&&fnDestroyInstance!=0)attempt("vkDestroyInstance",()->c.ppv(instance,0,fnDestroyInstance));
        instance=0;
        attempt("free native memory",c::freeAll);
        state.teardown=teardownErrors==0?"clean":teardownErrors+" error(s), first: "+firstTeardownError;
    }
}
