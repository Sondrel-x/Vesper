package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.lwjgl.system.MemoryUtil;

/**
 * One Vulkan 1.0 device, with a window's surface or without, and the order things happen in on it: what VulkanGpu (the game's
 * GpuDevice) and GpuSwapchain stand on. Knows nothing of the game's classes.
 *
 * Work is recorded in the order it is asked for and sent off when somebody needs its result (a fence, a readback) or enough
 * has gathered. Every batch has a number; "done up to number n" is the only notion of time here. Nothing the GPU may still
 * use is destroyed or rewritten: that waits for the batch being recorded when it was let go.
 *
 * A batch has two command buffers. `early` runs first and only fills objects made while the batch is recorded, which
 * nothing before can have used; so textures and buffers may be created while a render pass is open.
 *
 * Kept simple on purpose, and to be measured before it is changed: every image stays in the GENERAL layout, and a full
 * memory barrier separates every two operations. Render thread only.
 */
final class GpuContext implements AutoCloseable{
    /** Vulkan is not possible here, or not for this: the game stays with OpenGL. */
    static final class Refused extends RuntimeException{
        Refused(String why){super(why);}
    }

    /** A GLFW window made with GLFW_NO_API, and the addresses of glfwGetRequiredInstanceExtensions and glfwCreateWindowSurface. */
    record Window(long handle,long fnExtensions,long fnSurface){}

    record Buffer(long handle,GpuMemory.Span span,long bytes){}
    record Image(long handle,GpuMemory.Span span){}
    /** Room in a staging buffer that belongs to the batch being recorded. */
    record Stage(long buffer,long offset,long address){}

    private static final class Batch{
        long early, main, fence, number;
        boolean pending;
        final List<Runnable> after=new ArrayList<>();
        final List<Buffer> staging=new ArrayList<>();
        final List<Long> pools=new ArrayList<>();
        int chunk, pool, sets, textures;
        long used;
    }

    static final int BATCHES=4, SETS=256, UNIFORMS_PER_SET=4, TEXTURES_PER_SET=3, LISTS_PER_SET=1;
    /** So many textures every Vulkan device lets one shader read (maxPerStageDescriptorSamplers is at least that). */
    static final int STAGE_TEXTURES=16;
    static final long STAGING=4L<<20, STAGING_LIMIT=64L<<20;
    /** Longest wait for the GPU before it counts as hung. */
    static final long STUCK_NS=10_000_000_000L;

    final VkCalls c;
    final TerrainCalls t;
    final GpuCalls g;
    private final boolean validation;
    /** Null = no window: nothing can be shown. */
    private final Window window;
    private long surface;
    /** Nanoseconds between two steps of a timestamp, and its bits that count; 0 bits = this GPU has no timestamps. */
    float timestampPeriod;
    int timestampBits;
    private long gipa, instance, physical, queue, fnDeviceProc, fnDestroyInstance;
    long device;
    private int family=-1;
    String gpu="", validationState="off";
    int api, vendor, maxImage, uniformRange, uniformAlignment, maxAnisotropy, texelAlignment;
    /** How many bytes a texel buffer of bytes may show, 0 if there can be none. */
    long maxTexels;
    /** lastVertex: `flat` values can come from a triangle's last vertex, as in OpenGL; bresenham: thin lines cover OpenGL's pixels. */
    boolean logicOp, wireframe, largePoints, lastVertex, bresenham;
    /** Samplers may blend between texels or mip levels of a depth texture. */
    boolean linearDepth;
    private boolean properties2;

    private long fnDestroyDevice, fnWaitIdle, fnCreateBuffer, fnDestroyBuffer, fnBufferReq, fnBindBuffer, fnCreateImage, fnDestroyImage, fnImageReq,
            fnBindImage, fnAllocate, fnFree, fnMap, fnCreateView, fnDestroyView, fnBarrier, fnBegin, fnEnd, fnReset, fnSubmit, fnWaitFences,
            fnResetFences, fnCreatePool, fnResetPool, fnAllocSets, fnDestroyPool, fnDestroyFence, fnDestroyCommandPool, fnCopyBuffer,
            fnBufferView, fnDestroyBufferView;
    private long commandPool, pHandle, req, beginInfo, submit, semaphoreSlots, commandSlots, fenceSlot, memoryBarrier, imageBarrier, setAlloc, setLayoutSlot;

    /** Null until there is a device. */
    private GpuMemory memory;
    private final Batch[] batches=new Batch[BATCHES];
    private int current;
    private boolean recording, dirty, earlyUsed, stuck;
    /**
     * Why nothing is recorded or sent off any more, null while all is well: a batch could not be begun, ended or sent off, or the
     * device is lost. That batch is gone, and what comes later builds on it, so nothing is tried again. What was sent off before is
     * still waited for.
     */
    private String failed;
    /** Only for the probes: results the next calls are to pretend (a pretended call is not made), a wait for the device that never ends, and the patience. */
    int pretendEnd, pretendSubmit;
    boolean pretendHang, pretendSubmitHang;
    /** Only for the probes: the next call of this name (result(), create()) is not made and returns pretendResult; null = none. */
    String pretendCall;
    int pretendResult;
    /** Only for the probes: what the next waits for a batch return, one after the other, without being made. */
    final java.util.ArrayDeque<Integer> pretendWaits=new java.util.ArrayDeque<>();
    /** Only for the probes: the patience a new device starts with, for what hangs while it is made. */
    static volatile long startPatience=STUCK_NS;
    volatile long patience=startPatience;
    /** What the first call did that did not come back in time, as part of a sentence. */
    private String stuckIn="the GPU did not finish";
    private final GpuWait.Helper helper=new GpuWait.Helper();
    /** For calls that may have to do with the window. */
    final GpuWatch watch=new GpuWatch(()->patience);
    /** The batch being recorded (or the next one), and the last one known to be done. */
    private long number=1, done;
    /** Objects not closed by their owner; close() does it. */
    final Set<AutoCloseable> live=Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean closed;
    // Counters for the report.
    long submits, waits;
    /** Batches given to the queue, also those it refused: for the probes. */
    long attempts;

    /**
     * loader: the address of vkGetInstanceProcAddr, 0 if there is no Vulkan on this machine. hanging: hears from the first call on which
     * driver call does not come back (on a thread of its own), and null should it come back after all; null = nobody listens.
     */
    GpuContext(boolean validation,java.util.function.LongSupplier loader,Window window,Consumer<String> hanging){
        this.validation=validation;
        this.window=window;
        if(hanging!=null)watch.listener(hanging);
        try{
            c=new VkCalls();
            t=new TerrainCalls();
            g=new GpuCalls();
        }catch(ReflectiveOperationException|LinkageError e){
            throw new Refused("LWJGL lacks a native call: "+e);
        }
        try{
            gipa=watch.call("loading the Vulkan library",loader::getAsLong);
            setup();
        }catch(RuntimeException|LinkageError e){
            close();
            throw e instanceof Refused r?r:new Refused(String.valueOf(e.getMessage()!=null?e.getMessage():e));
        }
    }

    /**
     * For the result of every call on this device. A lost device is remembered here, wherever it is noticed first: nothing is recorded
     * or sent off any more, also not while closing. Only VkLost.check, for code that does not belong to a GpuContext, does not.
     */
    void check(int result,String what){
        if(result==ERROR_DEVICE_LOST)must(result,what);
        VkLost.check(result,what);
    }
    /** A watched call that checks its results itself, with VkLost.check. */
    <T> T watched(String name,Supplier<T> call){
        try{
            return watch.call(name,call);
        }catch(VkLost e){
            if(!e.surfaceOnly)fail(e.getMessage());
            throw e;
        }
    }
    /** A watched call that returns its result. */
    int result(String name,IntSupplier call){return watch.call(name,()->pretended(name,call));}
    private int pretended(String name,IntSupplier call){
        if(!name.equals(pretendCall))return call.getAsInt();
        pretendCall=null;
        return pretendResult;
    }
    long physical(){return physical;}
    long queue(){return queue;}
    /** True once the GPU did not answer: nothing it uses may be destroyed any more. */
    boolean stuck(){return stuck;}

    // ---------------------------------------------------------------- setup

    private long proc(long owner,String name){
        long s=c.cstr(name);
        try{return c.ppp(owner,s,gipa);}finally{c.release(s);}
    }
    long need(String name){
        long fn=proc(instance,name);
        if(fn==0)throw new Refused("the Vulkan loader has no "+name);
        return fn;
    }
    /** A device function; every one used is in Vulkan 1.0. */
    long fn(String name){
        long s=c.cstr(name);
        try{
            long fn=c.ppp(device,s,fnDeviceProc);
            if(fn==0)throw new Refused(gpu+" has no "+name);
            return fn;
        }finally{
            c.release(s);
        }
    }
    long struct(int size,int type){
        long p=c.alloc(size);
        MemoryUtil.memPutInt(p,type);
        return p;
    }

    private void setup(){
        if(gipa==0)throw new Refused("no Vulkan loader library");
        pHandle=c.alloc(8);
        req=c.alloc(MEMREQ_SIZE);
        createInstance();
        if(window!=null){
            String problem=createSurface();
            if(problem!=null)throw new Refused(problem);
        }
        watch.call("asking for the GPUs",()->{pickDevice();return 0;});
        createDevice();
        createBatches();
    }

    private boolean listed(long count,String name){
        // vkEnumerateInstanceLayerProperties(count, properties)
        long n=c.alloc(4), props=0;
        try{
            if(c.ppi(n,0,count)!=SUCCESS)return false;
            int layers=Math.min(MemoryUtil.memGetInt(n),VkPresenter.MAX_LAYERS);
            if(layers<=0)return false;
            props=c.alloc((long)LAYER_SIZE*layers);
            MemoryUtil.memPutInt(n,layers);
            int r=c.ppi(n,props,count);
            if(r!=SUCCESS&&r!=INCOMPLETE)return false;
            for(int i=0;i<Math.min(layers,MemoryUtil.memGetInt(n));i++)
                if(name.equals(VkCalls.string(props+(long)LAYER_SIZE*i,NAME_MAX)))return true;
            return false;
        }finally{
            if(props!=0)c.release(props);
            c.release(n);
        }
    }

    /** What vkEnumerateInstanceExtensionProperties (physical = 0) or vkEnumerateDeviceExtensionProperties lists; empty if it cannot be asked. */
    private Set<String> extensions(long physical,long fn){
        Set<String> out=new java.util.HashSet<>();
        long n=c.alloc(4), props=0;
        try{
            if(fn==0||extensions(physical,n,0,fn)!=SUCCESS)return out;
            int count=Math.min(MemoryUtil.memGetInt(n),VkPresenter.MAX_EXTENSIONS);
            if(count<=0)return out;
            props=c.alloc((long)EXT_SIZE*count);
            MemoryUtil.memPutInt(n,count);
            int r=extensions(physical,n,props,fn);
            for(int i=0;(r==SUCCESS||r==INCOMPLETE)&&i<Math.min(count,MemoryUtil.memGetInt(n));i++)
                out.add(VkCalls.string(props+(long)EXT_SIZE*i,NAME_MAX));
            return out;
        }finally{
            if(props!=0)c.release(props);
            c.release(n);
        }
    }
    private int extensions(long physical,long n,long props,long fn){return physical==0?c.pppi(0,n,props,fn):c.ppppi(physical,0,n,props,fn);}

    private void createInstance(){
        long app=struct(APP_SIZE,ST_APPLICATION_INFO);
        MemoryUtil.memPutAddress(app+APP_NAME,c.cstr("Vesper vkgpu"));
        MemoryUtil.memPutAddress(app+APP_ENGINE,c.cstr("Vesper"));
        MemoryUtil.memPutInt(app+APP_API,GpuInfo.makeVersion(1,0,0));
        long info=struct(ICI_SIZE,ST_INSTANCE_CREATE_INFO);
        MemoryUtil.memPutAddress(info+ICI_APP,app);
        if(validation){
            long layers=proc(0,"vkEnumerateInstanceLayerProperties");
            boolean has=layers!=0&&watch.call("vkEnumerateInstanceLayerProperties",()->listed(layers,VALIDATION_LAYER));
            validationState=has?"on":"requested, "+VALIDATION_LAYER+" not installed";
            if(has){
                long names=c.alloc(8);
                MemoryUtil.memPutAddress(names,c.cstr(VALIDATION_LAYER));
                MemoryUtil.memPutInt(info+ICI_LAYER_COUNT,1);
                MemoryUtil.memPutAddress(info+ICI_LAYERS,names);
            }
        }
        // Only to ask for VK_EXT_provoking_vertex and VK_EXT_line_rasterization.
        properties2=watch.call("vkEnumerateInstanceExtensionProperties",()->extensions(0,proc(0,"vkEnumerateInstanceExtensionProperties"))).contains(PROPERTIES2_EXT);
        List<String> wanted=new ArrayList<>();
        if(properties2)wanted.add(PROPERTIES2_EXT);
        if(window!=null)wanted.addAll(watch.call("glfwGetRequiredInstanceExtensions",this::surfaceExtensions));
        if(!wanted.isEmpty()){
            MemoryUtil.memPutInt(info+ICI_EXT_COUNT,wanted.size());
            MemoryUtil.memPutAddress(info+ICI_EXTS,names(wanted));
        }
        long create=proc(0,"vkCreateInstance");
        if(create==0)throw new Refused("the Vulkan loader has no vkCreateInstance");
        int r=result("vkCreateInstance",()->c.pppi(info,0,pHandle,create));
        if(r!=SUCCESS)throw new Refused("vkCreateInstance returned "+SwapchainPlan.result(r));
        instance=MemoryUtil.memGetAddress(pHandle);
        fnDestroyInstance=need("vkDestroyInstance");
    }

    private long names(List<String> all){
        long names=c.alloc(8L*all.size());
        for(int i=0;i<all.size();i++)MemoryUtil.memPutAddress(names+8L*i,c.cstr(all.get(i)));
        return names;
    }

    /** What the instance needs for GLFW to make a surface on this system. */
    private List<String> surfaceExtensions(){
        long n=c.alloc(4);
        try{
            long all=window.fnExtensions()==0||window.fnSurface()==0?0:c.pp(n,window.fnExtensions());
            if(all==0)throw new Refused("GLFW has no Vulkan surfaces here");
            List<String> out=new ArrayList<>();
            for(int i=0;i<MemoryUtil.memGetInt(n);i++)out.add(VkCalls.string(MemoryUtil.memGetAddress(all+8L*i),NAME_MAX));
            return out;
        }finally{
            c.release(n);
        }
    }

    // ---------------------------------------------------------------- the window's surface

    long surface(){return surface;}
    /** Makes the surface; null, or why it cannot be. */
    String createSurface(){
        int r=watch.call("glfwCreateWindowSurface",()->c.ppppi(instance,window.handle(),0,pHandle,window.fnSurface()));
        if(r==ERROR_DEVICE_LOST)check(r,"glfwCreateWindowSurface");
        if(r!=SUCCESS)return "no Vulkan surface on this window: "+SwapchainPlan.result(r);
        surface=MemoryUtil.memGetLong(pHandle);
        // A second surface of the same window; Vulkan wants to be asked again.
        if(physical!=0&&!presents(physical,family))return gpu+" cannot show pictures in this window any more";
        return null;
    }
    private boolean presents(long dev,int queueFamily){
        String name="vkGetPhysicalDeviceSurfaceSupportKHR";
        long out=c.alloc(4), fn=need(name);
        try{
            return watched(name,()->{
                int r=pretended(name,()->c.pijpi(dev,queueFamily,surface,out,fn));
                return VkLost.yes(r,MemoryUtil.memGetInt(out),name);
            });
        }finally{
            c.release(out);
        }
    }
    /** Its swapchain is gone already. */
    void destroySurface(){
        if(surface!=0)watch.call("vkDestroySurfaceKHR",()->{c.pjpv(instance,surface,0,need("vkDestroySurfaceKHR"));return 0;});
        surface=0;
    }

    /** By SwapchainPlan's rule: the first discrete GPU that can draw (and show it in the window, if there is one), else an integrated one, else any. */
    private void pickDevice(){
        long fnEnumerate=need("vkEnumeratePhysicalDevices"), fnProps=need("vkGetPhysicalDeviceProperties"),
                fnFamilies=need("vkGetPhysicalDeviceQueueFamilyProperties");
        fnDeviceProc=need("vkGetDeviceProcAddr");
        long n=c.alloc(4), handles=c.alloc(8L*VkPresenter.MAX_DEVICES), props=c.alloc(PROPS_SIZE),
                families=c.alloc((long)QF_SIZE*VkPresenter.MAX_FAMILIES);
        MemoryUtil.memPutInt(n,VkPresenter.MAX_DEVICES);
        int r=c.pppi(instance,n,handles,fnEnumerate);
        if(r!=INCOMPLETE&&r!=SUCCESS)throw new Refused("vkEnumeratePhysicalDevices returned "+SwapchainPlan.result(r));
        int count=Math.min(MemoryUtil.memGetInt(n),VkPresenter.MAX_DEVICES);
        List<SwapchainPlan.Device> devices=new ArrayList<>();
        for(int i=0;i<count;i++){
            long dev=MemoryUtil.memGetAddress(handles+8L*i);
            c.ppv(dev,props,fnProps);
            int[] flags=new int[families(dev,n,families,fnFamilies)];
            boolean[] presents=new boolean[flags.length];
            for(int q=0;q<flags.length;q++){
                flags[q]=MemoryUtil.memGetInt(families+(long)QF_SIZE*q+QF_FLAGS);
                presents[q]=window==null||presents(dev,q);
            }
            boolean swapchain=window==null||extensions(dev,need("vkEnumerateDeviceExtensionProperties")).contains(SWAPCHAIN_EXT);
            devices.add(new SwapchainPlan.Device(i,VkCalls.string(props+P_NAME,NAME_MAX),MemoryUtil.memGetInt(props+P_TYPE),SwapchainPlan.queueFamily(flags,presents),swapchain));
        }
        SwapchainPlan.Device chosen=SwapchainPlan.pick(devices,-1);
        if(chosen==null)throw new Refused((window==null?"no Vulkan device with a graphics queue (":"no Vulkan device can show pictures in this window (")+count+" found)");
        physical=MemoryUtil.memGetAddress(handles+8L*chosen.index());
        family=chosen.family();
        gpu=chosen.name();
        c.ppv(physical,props,fnProps);
        api=MemoryUtil.memGetInt(props+P_API);
        vendor=MemoryUtil.memGetInt(props+P_VENDOR);
        maxImage=MemoryUtil.memGetInt(props+LIMIT_IMAGE_2D);
        uniformRange=MemoryUtil.memGetInt(props+LIMIT_UNIFORM_RANGE);
        uniformAlignment=(int)Math.max(1,MemoryUtil.memGetLong(props+LIMIT_UNIFORM_ALIGNMENT));
        maxAnisotropy=(int)MemoryUtil.memGetFloat(props+LIMIT_ANISOTROPY);
        maxTexels=Integer.toUnsignedLong(MemoryUtil.memGetInt(props+LIMIT_TEXELS));
        texelAlignment=(int)Math.max(1,MemoryUtil.memGetLong(props+LIMIT_TEXEL_ALIGNMENT));
        timestampPeriod=MemoryUtil.memGetFloat(props+LIMIT_TIMESTAMP_PERIOD);
        families(physical,n,families,fnFamilies);
        timestampBits=MemoryUtil.memGetInt(families+(long)QF_SIZE*family+QF_TIMESTAMP_BITS);
    }
    /** Reads the queue families of a device into `families`; returns how many. */
    private int families(long dev,long n,long families,long fn){
        MemoryUtil.memPutInt(n,VkPresenter.MAX_FAMILIES);
        c.pppv(dev,n,families,fn);
        return Math.clamp(MemoryUtil.memGetInt(n),0,VkPresenter.MAX_FAMILIES);
    }

    private void createDevice(){
        long supported=c.alloc(FEATURES_SIZE), enabled=c.alloc(FEATURES_SIZE), formats=c.alloc(FORMAT_PROPS_SIZE);
        t.ppv(physical,supported,need("vkGetPhysicalDeviceFeatures"));
        for(int f:new int[]{FEATURE_LOGIC_OP,FEATURE_FILL_MODE_NON_SOLID,FEATURE_SAMPLER_ANISOTROPY,FEATURE_LARGE_POINTS})
            MemoryUtil.memPutInt(enabled+f,MemoryUtil.memGetInt(supported+f));
        largePoints=MemoryUtil.memGetInt(enabled+FEATURE_LARGE_POINTS)!=0;
        logicOp=MemoryUtil.memGetInt(enabled+FEATURE_LOGIC_OP)!=0;
        wireframe=MemoryUtil.memGetInt(enabled+FEATURE_FILL_MODE_NON_SOLID)!=0;
        if(MemoryUtil.memGetInt(enabled+FEATURE_SAMPLER_ANISOTROPY)==0)maxAnisotropy=1;
        t.pipv(physical,FORMAT_D32_SFLOAT,formats,need("vkGetPhysicalDeviceFormatProperties"));
        if((MemoryUtil.memGetInt(formats+FORMAT_PROPS_OPTIMAL)&FEATURE_DEPTH_STENCIL_ATTACHMENT)==0)
            throw new Refused(gpu+" cannot draw with 32-bit depth");
        linearDepth=(MemoryUtil.memGetInt(formats+FORMAT_PROPS_OPTIMAL)&FEATURE_SAMPLED_LINEAR)!=0;
        t.pipv(physical,FORMAT_R8_SINT,formats,need("vkGetPhysicalDeviceFormatProperties"));
        if((MemoryUtil.memGetInt(formats+FORMAT_PROPS_BUFFER)&FEATURE_UNIFORM_TEXEL_BUFFER)==0)maxTexels=0;
        long memProps=c.alloc(MEMPROPS_SIZE);
        t.ppv(physical,memProps,need("vkGetPhysicalDeviceMemoryProperties"));
        int[] types=new int[Math.clamp(MemoryUtil.memGetInt(memProps+MEMPROPS_TYPE_COUNT),0,32)];
        for(int i=0;i<types.length;i++)types[i]=MemoryUtil.memGetInt(memProps+MEMPROPS_TYPES+(long)MEMTYPE_SIZE*i+MEMTYPE_FLAGS);
        memory=new GpuMemory(types,new Memory());

        Set<String> offered=extensions(physical,need("vkEnumerateDeviceExtensionProperties"));
        List<String> wanted=new ArrayList<>();
        // A driver that is only a subset of Vulkan (MoltenVK) wants to be asked for by that name.
        if(offered.contains(PORTABILITY_SUBSET_EXT))wanted.add(PORTABILITY_SUBSET_EXT);
        if(window!=null)wanted.add(SWAPCHAIN_EXT);
        long provoking=struct(PVF_SIZE,ST_PROVOKING_FEATURES), lines=struct(LRF_SIZE,ST_LINE_FEATURES),
                fnFeatures2=properties2?proc(instance,"vkGetPhysicalDeviceFeatures2KHR"):0;
        lastVertex=feature(fnFeatures2,offered,PROVOKING_VERTEX_EXT,provoking,PVF_LAST);
        bresenham=feature(fnFeatures2,offered,LINES_EXT,lines,LRF_BRESENHAM);
        if(lastVertex)wanted.add(PROVOKING_VERTEX_EXT);
        if(bresenham)wanted.add(LINES_EXT);
        long priority=c.alloc(4), queueInfo=struct(DQCI_SIZE,ST_DEVICE_QUEUE_CREATE_INFO), info=struct(DCI_SIZE,ST_DEVICE_CREATE_INFO);
        MemoryUtil.memPutFloat(priority,1f);
        MemoryUtil.memPutInt(queueInfo+DQCI_FAMILY,family);
        MemoryUtil.memPutInt(queueInfo+DQCI_COUNT,1);
        MemoryUtil.memPutAddress(queueInfo+DQCI_PRIORITIES,priority);
        MemoryUtil.memPutInt(info+DCI_QUEUE_COUNT,1);
        MemoryUtil.memPutAddress(info+DCI_QUEUES,queueInfo);
        MemoryUtil.memPutAddress(info+DCI_FEATURES,enabled);
        if(!wanted.isEmpty()){
            MemoryUtil.memPutInt(info+DCI_EXT_COUNT,wanted.size());
            MemoryUtil.memPutAddress(info+DCI_EXTS,names(wanted));
        }
        long last=info;
        if(lastVertex){
            MemoryUtil.memPutAddress(last+NEXT,provoking);
            last=provoking;
        }
        if(bresenham)MemoryUtil.memPutAddress(last+NEXT,lines);
        long create=need("vkCreateDevice");
        int r=result("vkCreateDevice",()->c.ppppi(physical,info,0,pHandle,create));
        if(r!=SUCCESS)throw new Refused("vkCreateDevice returned "+SwapchainPlan.result(r));
        device=MemoryUtil.memGetAddress(pHandle);
        fnDestroyDevice=fn("vkDestroyDevice"); fnWaitIdle=fn("vkDeviceWaitIdle");
        fnCreateBuffer=fn("vkCreateBuffer"); fnDestroyBuffer=fn("vkDestroyBuffer"); fnBufferReq=fn("vkGetBufferMemoryRequirements");
        fnBindBuffer=fn("vkBindBufferMemory"); fnCreateImage=fn("vkCreateImage"); fnDestroyImage=fn("vkDestroyImage");
        fnImageReq=fn("vkGetImageMemoryRequirements"); fnBindImage=fn("vkBindImageMemory"); fnAllocate=fn("vkAllocateMemory");
        fnFree=fn("vkFreeMemory"); fnMap=fn("vkMapMemory"); fnCreateView=fn("vkCreateImageView"); fnDestroyView=fn("vkDestroyImageView");
        fnBarrier=fn("vkCmdPipelineBarrier"); fnBegin=fn("vkBeginCommandBuffer"); fnEnd=fn("vkEndCommandBuffer"); fnReset=fn("vkResetCommandBuffer");
        fnSubmit=fn("vkQueueSubmit"); fnWaitFences=fn("vkWaitForFences"); fnResetFences=fn("vkResetFences");
        fnCreatePool=fn("vkCreateDescriptorPool"); fnResetPool=fn("vkResetDescriptorPool"); fnAllocSets=fn("vkAllocateDescriptorSets");
        fnDestroyPool=fn("vkDestroyDescriptorPool"); fnDestroyFence=fn("vkDestroyFence"); fnDestroyCommandPool=fn("vkDestroyCommandPool");
        fnCopyBuffer=fn("vkCmdCopyBuffer"); fnBufferView=fn("vkCreateBufferView"); fnDestroyBufferView=fn("vkDestroyBufferView");
        c.piipv(device,family,0,pHandle,fn("vkGetDeviceQueue"));
        queue=MemoryUtil.memGetAddress(pHandle);
    }

    /** Fills `features`, the struct of an extension, and says whether the one at `offset` is there. */
    private boolean feature(long fnFeatures2,Set<String> offered,String extension,long features,int offset){
        if(fnFeatures2==0||!offered.contains(extension))return false;
        long features2=struct(F2_SIZE,ST_FEATURES2);
        MemoryUtil.memPutAddress(features2+NEXT,features);
        c.ppv(physical,features2,fnFeatures2);
        return MemoryUtil.memGetInt(features+offset)!=0;
    }

    private void createBatches(){
        long pool=struct(CPCI_SIZE,ST_COMMAND_POOL_CREATE_INFO);
        MemoryUtil.memPutInt(pool+CPCI_FLAGS,POOL_RESET_COMMAND_BUFFER);
        MemoryUtil.memPutInt(pool+CPCI_FAMILY,family);
        check(c.ppppi(device,pool,0,pHandle,fn("vkCreateCommandPool")),"vkCreateCommandPool");
        commandPool=MemoryUtil.memGetLong(pHandle);
        long alloc=struct(CBAI_SIZE,ST_COMMAND_BUFFER_ALLOCATE_INFO), buffers=c.alloc(16L*BATCHES), fence=struct(SYNC_CI_SIZE,ST_FENCE_CREATE_INFO);
        MemoryUtil.memPutLong(alloc+CBAI_POOL,commandPool);
        MemoryUtil.memPutInt(alloc+CBAI_LEVEL,CB_LEVEL_PRIMARY);
        MemoryUtil.memPutInt(alloc+CBAI_COUNT,2*BATCHES);
        check(c.pppi(device,alloc,buffers,fn("vkAllocateCommandBuffers")),"vkAllocateCommandBuffers");
        long fnFence=fn("vkCreateFence");
        for(int i=0;i<BATCHES;i++){
            Batch b=batches[i]=new Batch();
            b.early=MemoryUtil.memGetAddress(buffers+16L*i);
            b.main=MemoryUtil.memGetAddress(buffers+16L*i+8);
            check(c.ppppi(device,fence,0,pHandle,fnFence),"vkCreateFence");
            b.fence=MemoryUtil.memGetLong(pHandle);
        }
        beginInfo=struct(CBBI_SIZE,ST_COMMAND_BUFFER_BEGIN_INFO);
        MemoryUtil.memPutInt(beginInfo+CBBI_FLAGS,CB_USAGE_ONE_TIME_SUBMIT);
        commandSlots=c.alloc(16);
        fenceSlot=c.alloc(8);
        submit=struct(SUBMIT_SIZE,ST_SUBMIT_INFO);
        MemoryUtil.memPutInt(submit+SUBMIT_CB_COUNT,2);
        MemoryUtil.memPutAddress(submit+SUBMIT_CBS,commandSlots);
        semaphoreSlots=c.alloc(16);
        long stage=c.alloc(4);
        MemoryUtil.memPutInt(stage,STAGE_TRANSFER);
        MemoryUtil.memPutAddress(submit+SUBMIT_WAITS,semaphoreSlots);
        MemoryUtil.memPutAddress(submit+SUBMIT_WAIT_STAGES,stage);
        MemoryUtil.memPutAddress(submit+SUBMIT_SIGNALS,semaphoreSlots+8);
        memoryBarrier=struct(MB_SIZE,ST_MEMORY_BARRIER);
        imageBarrier=c.alloc(IMB_SIZE);
        setAlloc=struct(DSAI_SIZE,ST_DESCRIPTOR_SET_ALLOCATE_INFO);
        setLayoutSlot=c.alloc(8);
        MemoryUtil.memPutInt(setAlloc+DSAI_COUNT,1);
        MemoryUtil.memPutAddress(setAlloc+DSAI_LAYOUTS,setLayoutSlot);
    }

    // ---------------------------------------------------------------- batches

    /** False: nothing may be recorded or sent off any more. */
    boolean alive(){return !stuck&&failed==null;}
    /** Throws if nothing may be recorded or sent off any more. */
    void usable(){
        if(stuck)throw hung();
        if(failed!=null)throw new VkLost("the Vulkan device is not used any more since "+failed);
    }
    /** For calls without which the batch being made is worth nothing. */
    private void must(int result,String what){
        if(result==SUCCESS)return;
        String why=what+" returned "+SwapchainPlan.result(result);
        fail(why);
        throw new VkLost(why);
    }
    /** Nothing is sent off after this; what is being recorded is given up. */
    void fail(String why){
        if(failed==null)failed=why;
        recording=false;
    }

    private Batch batch(){
        // A loop, because what runs when a batch is done (a readback's callback) may itself record something: that batch is then the one.
        while(!recording){
            usable();
            Batch b=batches[current];
            if(b.pending){finishUpTo(b.number);continue;}
            for(long cb:new long[]{b.early,b.main}){
                must(c.pii(cb,0,fnReset),"vkResetCommandBuffer");
                must(c.ppi(cb,beginInfo,fnBegin),"vkBeginCommandBuffer");
            }
            b.number=number;
            b.chunk=b.pool=b.sets=b.textures=0;
            b.used=0;
            recording=true;
            dirty=earlyUsed=false;
        }
        return batches[current];
    }

    /** The command buffer for the next operation, separated from everything before it. Not inside a render pass. */
    long next(){
        long cb=batch().main;
        if(dirty)barrier(cb,STAGE_ALL_COMMANDS,STAGE_ALL_COMMANDS,ACCESS_MEMORY_WRITE,ACCESS_MEMORY_READ|ACCESS_MEMORY_WRITE);
        dirty=true;
        return cb;
    }
    /** The command buffer that runs before all others of this batch, for objects nobody has used yet. */
    private long early(){
        long cb=batch().early;
        earlyUsed=true;
        return cb;
    }

    private void barrier(long cb,int from,int to,int written,int read){
        MemoryUtil.memPutInt(memoryBarrier+MB_SRC_ACCESS,written);
        MemoryUtil.memPutInt(memoryBarrier+MB_DST_ACCESS,read);
        t.piiiipipipv(cb,from,to,0,1,memoryBarrier,0,0,0,0,fnBarrier);
    }

    /** The number of the batch that anything recorded now belongs to. */
    long number(){return number;}
    /** The last batch that has anything in it: the one being recorded, else the last one sent off (0 = none yet). */
    long last(){return recording?number:number-1;}

    /** Sends off what is recorded; returns the number to wait for. */
    long submit(){return submit(0,0);}
    /**
     * Its transfers wait for the semaphore `wait`, and `signal` is set when it is done (0 = neither): for a window's image. If it
     * cannot be sent off, that is the end of this device (VkLost, `failed`).
     */
    long submit(long wait,long signal){
        usable();
        if(!recording)return number-1;
        Batch b=batches[current];
        if(earlyUsed)barrier(b.early,STAGE_ALL_COMMANDS,STAGE_ALL_COMMANDS,ACCESS_MEMORY_WRITE,ACCESS_MEMORY_READ|ACCESS_MEMORY_WRITE);
        // What was copied into buffers the CPU maps.
        barrier(b.main,STAGE_ALL_COMMANDS,STAGE_HOST,ACCESS_MEMORY_WRITE,ACCESS_HOST_READ);
        // The next batch starts after all of this one.
        barrier(b.main,STAGE_ALL_COMMANDS,STAGE_ALL_COMMANDS,ACCESS_MEMORY_WRITE,ACCESS_MEMORY_READ|ACCESS_MEMORY_WRITE);
        must(c.pi(b.early,fnEnd),"vkEndCommandBuffer");
        must(pretendEnd!=0?pretendEnd:c.pi(b.main,fnEnd),"vkEndCommandBuffer");
        MemoryUtil.memPutAddress(commandSlots,b.early);
        MemoryUtil.memPutAddress(commandSlots+8,b.main);
        MemoryUtil.memPutLong(semaphoreSlots,wait);
        MemoryUtil.memPutLong(semaphoreSlots+8,signal);
        MemoryUtil.memPutInt(submit+SUBMIT_WAIT_COUNT,wait!=0?1:0);
        MemoryUtil.memPutInt(submit+SUBMIT_SIGNAL_COUNT,signal!=0?1:0);
        attempts++;
        must(pretendSubmit!=0?pretendSubmit:limited(pretendSubmitHang,()->c.pipji(queue,1,submit,b.fence,fnSubmit),"vkQueueSubmit did not come back"),"vkQueueSubmit");
        b.pending=true;
        recording=false;
        submits++;
        current=(current+1)%BATCHES;
        return number++;
    }

    /**
     * True once every batch up to n is done; false if it is not within `ns`. From `patience` on there is no false: a GPU that takes
     * that long for one batch hangs (VkLost, stuck()).
     */
    boolean await(long n,long ns){
        if(n<=done)return true;
        if(stuck)throw hung();   // it had its time
        if(n>=number)submit();
        return switch(GpuWait.upTo(n,ns,patience,queued,System::nanoTime)){
            case DONE->true;
            case NOT_YET->false;
            case HUNG->{
                stuck=true;
                throw hung();
            }
        };
    }
    private VkLost hung(){return new VkLost(stuckIn+" within "+patience/1_000_000L+" ms");}
    /** A call of the device without a time limit of its own: here it hangs like a batch. */
    private int limited(boolean pretend,IntSupplier call,String otherwise){
        OptionalInt r=helper.within(patience,pretend?GpuContext::never:call);
        if(r.isPresent())return r.getAsInt();
        stuck=true;
        recording=false;
        stuckIn=otherwise;
        throw hung();
    }
    /** Every batch up to n is done after this, or it throws: for whoever goes on to use what they used. */
    void finishUpTo(long n){
        if(!await(n,patience))throw new IllegalStateException("batch "+n+" was never sent off");
    }
    private final GpuWait.Queue queued=new GpuWait.Queue(){
        @Override public long done(){return done;}
        @Override public boolean empty(){return oldest()==null;}
        @Override public boolean finishOldest(long ns){return finish(oldest(),ns);}
        private Batch oldest(){
            for(int i=0;i<BATCHES;i++){
                Batch b=batches[(current+i)%BATCHES];
                if(b.pending)return b;
            }
            return null;
        }
    };

    /** Sends off what is recorded and waits until the GPU has nothing left to do, showing pictures included. */
    void idle(){
        finishUpTo(submit());
        waitIdle();
    }
    /** vkDeviceWaitIdle also waits for showing, which no fence covers. */
    private void waitIdle(){
        if(fnWaitIdle!=0)check(limited(pretendHang,()->c.pi(device,fnWaitIdle),"the GPU did not finish"),"vkDeviceWaitIdle");
    }
    private static int never(){
        for(;;)java.util.concurrent.locks.LockSupport.park();
    }
    /**
     * Before anything is destroyed: sends off what is recorded, unless sending has failed before, and waits, each wait with a limit.
     * False = the GPU hangs and may use everything still, so nothing may be destroyed. `trouble` hears of errors on the way; a lost
     * device is none, because its objects may be destroyed.
     */
    boolean settle(Consumer<RuntimeException> trouble){
        if(recording&&!stuck)try{submit();}catch(RuntimeException e){trouble.accept(e);}
        if(!stuck)try{await(number-1,patience);}catch(VkLost ignored){}catch(RuntimeException e){trouble.accept(e);}
        if(!stuck)try{waitIdle();}catch(RuntimeException ignored){}
        return !stuck;
    }

    private boolean finish(Batch b,long ns){
        if(ns>0)waits++;
        MemoryUtil.memPutLong(fenceSlot,b.fence);
        int r=pretendWaits.isEmpty()?c.pipiji(device,1,fenceSlot,VK_TRUE,ns,fnWaitFences):pretendWaits.poll();
        if(r==TIMEOUT)return false;
        check(r,"vkWaitForFences");
        check(c.pipi(device,1,fenceSlot,fnResetFences),"vkResetFences");
        b.pending=false;
        done=b.number;
        RuntimeException e=after(b);
        if(e!=null)throw e;
        return true;
    }
    /** Runs what waits for this batch, all of it; returns the first error. */
    private static RuntimeException after(Batch b){
        List<Runnable> all=List.copyOf(b.after);
        b.after.clear();
        RuntimeException first=null;
        for(Runnable r:all)try{r.run();}catch(RuntimeException e){if(first==null)first=e;}
        return first;
    }

    /** Runs once the GPU can no longer use anything recorded so far: never, if it hangs. */
    void later(Runnable r){
        if(stuck)return;
        if(recording)batches[current].after.add(r);
        else if(done>=number-1)r.run();
        else batches[(current+BATCHES-1)%BATCHES].after.add(r);   // the last one sent off
    }

    // ---------------------------------------------------------------- memory

    private final class Memory implements GpuMemory.Driver{
        @Override public long allocate(long bytes,int type){
            long info=struct(MAI_SIZE,ST_MEMORY_ALLOCATE_INFO);
            try{
                MemoryUtil.memPutLong(info+MAI_BYTES,bytes);
                MemoryUtil.memPutInt(info+MAI_TYPE,type);
                int r=result("vkAllocateMemory",()->c.ppppi(device,info,0,pHandle,fnAllocate));
                if(r==ERROR_DEVICE_LOST)check(r,"vkAllocateMemory");
                return r==SUCCESS?MemoryUtil.memGetLong(pHandle):0;
            }finally{
                c.release(info);
            }
        }
        @Override public long map(long of){
            int r=pretended("vkMapMemory",()->t.pjjjipi(device,of,0,WHOLE_SIZE,0,pHandle,fnMap));
            if(r==ERROR_DEVICE_LOST)check(r,"vkMapMemory");
            return r==SUCCESS?MemoryUtil.memGetAddress(pHandle):0;
        }
        @Override public void free(long of){c.pjpv(device,of,0,fnFree);}
    }
    /** For the object whose requirements are in `req`. */
    private GpuMemory.Span allocate(boolean image,GpuMemory.Use use){
        return memory.take(MemoryUtil.memGetLong(req+MEMREQ_BYTES),MemoryUtil.memGetLong(req+MEMREQ_ALIGNMENT),MemoryUtil.memGetInt(req+MEMREQ_TYPE_BITS),image,use);
    }

    /** Mapped for as long as it lives if the CPU uses it; for the GPU alone only if its memory happens to be. */
    Buffer buffer(long bytes,int usage,GpuMemory.Use use){
        long info=struct(BCI_SIZE,ST_BUFFER_CREATE_INFO), handle;
        try{
            MemoryUtil.memPutLong(info+BCI_BYTES,Math.max(1,bytes));
            MemoryUtil.memPutInt(info+BCI_USAGE,usage|BUFFER_USAGE_TRANSFER_SRC|BUFFER_USAGE_TRANSFER_DST);
            MemoryUtil.memPutInt(info+BCI_SHARING,SHARING_EXCLUSIVE);
            check(c.ppppi(device,info,0,pHandle,fnCreateBuffer),"vkCreateBuffer ("+bytes+" bytes)");
            handle=MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
        }
        GpuMemory.Span span=null;
        try{
            c.pjpv(device,handle,req,fnBufferReq);
            span=allocate(false,use);
            check(t.pjjji(device,handle,span.block().memory,span.offset(),fnBindBuffer),"vkBindBufferMemory");
            return new Buffer(handle,span,bytes);
        }catch(RuntimeException e){
            c.pjpv(device,handle,0,fnDestroyBuffer);
            if(span!=null)memory.give(span);
            throw e;
        }
    }
    void destroy(Buffer b){
        c.pjpv(device,b.handle(),0,fnDestroyBuffer);
        memory.give(b.span());
    }

    /** An image in the GENERAL layout; its contents are undefined, as in OpenGL. */
    Image image(int format,int aspect,int w,int h,int layers,int mips,int usage,boolean cube){
        long info=struct(IMCI_SIZE,ST_IMAGE_CREATE_INFO), handle;
        try{
            if(cube)MemoryUtil.memPutInt(info+IMCI_FLAGS,IMAGE_CREATE_CUBE_COMPATIBLE);
            MemoryUtil.memPutInt(info+IMCI_TYPE,IMAGE_TYPE_2D);
            MemoryUtil.memPutInt(info+IMCI_FORMAT,format);
            MemoryUtil.memPutInt(info+IMCI_W,w);
            MemoryUtil.memPutInt(info+IMCI_H,h);
            MemoryUtil.memPutInt(info+IMCI_D,1);
            MemoryUtil.memPutInt(info+IMCI_MIPS,mips);
            MemoryUtil.memPutInt(info+IMCI_LAYERS,layers);
            MemoryUtil.memPutInt(info+IMCI_SAMPLES,SAMPLES_1);
            MemoryUtil.memPutInt(info+IMCI_TILING,TILING_OPTIMAL);
            MemoryUtil.memPutInt(info+IMCI_USAGE,usage);
            MemoryUtil.memPutInt(info+IMCI_SHARING,SHARING_EXCLUSIVE);
            MemoryUtil.memPutInt(info+IMCI_INITIAL,LAYOUT_UNDEFINED);
            check(c.ppppi(device,info,0,pHandle,fnCreateImage),"vkCreateImage ("+w+"x"+h+")");
            handle=MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
        }
        GpuMemory.Span span=null;
        try{
            c.pjpv(device,handle,req,fnImageReq);
            span=allocate(true,GpuMemory.Use.GPU);
            check(t.pjjji(device,handle,span.block().memory,span.offset(),fnBindImage),"vkBindImageMemory");
            // early() throws if the device is lost: the image goes then, too.
            imageBarrier(early(),handle,aspect,mips,layers,STAGE_ALL_COMMANDS,0,LAYOUT_UNDEFINED,STAGE_ALL_COMMANDS,ACCESS_MEMORY_READ|ACCESS_MEMORY_WRITE,LAYOUT_GENERAL);
        }catch(RuntimeException e){
            c.pjpv(device,handle,0,fnDestroyImage);
            if(span!=null)memory.give(span);
            throw e;
        }
        return new Image(handle,span);
    }
    /** For a window's image: one colour level. */
    void imageBarrier(long cb,long image,int from,int written,int old,int to,int read,int now){
        imageBarrier(cb,image,ASPECT_COLOR,1,1,from,written,old,to,read,now);
    }
    private void imageBarrier(long cb,long image,int aspect,int mips,int layers,int from,int written,int old,int to,int read,int now){
        MemoryUtil.memSet(imageBarrier,0,IMB_SIZE);
        MemoryUtil.memPutInt(imageBarrier,ST_IMAGE_MEMORY_BARRIER);
        MemoryUtil.memPutInt(imageBarrier+IMB_SRC_ACCESS,written);
        MemoryUtil.memPutInt(imageBarrier+IMB_DST_ACCESS,read);
        MemoryUtil.memPutInt(imageBarrier+IMB_OLD,old);
        MemoryUtil.memPutInt(imageBarrier+IMB_NEW,now);
        MemoryUtil.memPutInt(imageBarrier+IMB_SRC_QF,QUEUE_FAMILY_IGNORED);
        MemoryUtil.memPutInt(imageBarrier+IMB_DST_QF,QUEUE_FAMILY_IGNORED);
        MemoryUtil.memPutLong(imageBarrier+IMB_IMAGE,image);
        MemoryUtil.memPutInt(imageBarrier+IMB_ASPECT,aspect);
        MemoryUtil.memPutInt(imageBarrier+IMB_LEVELS,mips);
        MemoryUtil.memPutInt(imageBarrier+IMB_LAYERS,layers);
        t.piiiipipipv(cb,from,to,0,0,0,0,0,1,imageBarrier,fnBarrier);
    }
    void destroy(Image i){
        c.pjpv(device,i.handle(),0,fnDestroyImage);
        memory.give(i.span());
    }

    long view(Image image,int type,int format,int aspect,int baseMip,int mips,int layers){
        long info=struct(IVCI_SIZE,ST_IMAGE_VIEW_CREATE_INFO);
        try{
            MemoryUtil.memPutLong(info+IVCI_IMAGE,image.handle());
            MemoryUtil.memPutInt(info+IVCI_TYPE,type);
            MemoryUtil.memPutInt(info+IVCI_FORMAT,format);
            MemoryUtil.memPutInt(info+IVCI_ASPECT,aspect);
            MemoryUtil.memPutInt(info+IVCI_BASE_MIP,baseMip);
            MemoryUtil.memPutInt(info+IVCI_LEVELS,mips);
            MemoryUtil.memPutInt(info+IVCI_LAYER_COUNT,layers);
            return create(info,fnCreateView,"vkCreateImageView");
        }finally{
            c.release(info);
        }
    }
    /** A part of a buffer as a list of signed bytes for shaders, gone once the GPU is done with what is recorded now. */
    long byteList(Buffer of,long offset,long bytes){
        long info=struct(BVCI_SIZE,ST_BUFFER_VIEW_CREATE_INFO);
        try{
            MemoryUtil.memPutLong(info+BVCI_BUFFER,of.handle());
            MemoryUtil.memPutInt(info+BVCI_FORMAT,FORMAT_R8_SINT);
            MemoryUtil.memPutLong(info+BVCI_OFFSET,offset);
            MemoryUtil.memPutLong(info+BVCI_RANGE,bytes);
            long view=create(info,fnBufferView,"vkCreateBufferView");
            later(()->c.pjpv(device,view,0,fnDestroyBufferView));
            return view;
        }finally{
            c.release(info);
        }
    }
    void destroyView(long view){if(view!=0)c.pjpv(device,view,0,fnDestroyView);}

    // ---------------------------------------------------------------- staging and descriptors

    /** Memory the CPU fills now and this batch copies from. */
    Stage stage(long bytes){
        Batch b=batch();
        long at=(b.used+15)/16*16;
        while(b.chunk<b.staging.size()&&at+bytes>b.staging.get(b.chunk).bytes()){b.chunk++;at=0;}
        if(b.chunk==b.staging.size()){
            b.staging.add(buffer(Math.max(STAGING,bytes),BUFFER_USAGE_TRANSFER_SRC,GpuMemory.Use.WRITE));
            at=0;
        }
        Buffer s=b.staging.get(b.chunk);
        b.used=at+bytes;
        return new Stage(s.handle(),at,s.span().mapped()+at);
    }
    /** Sends off a batch that has gathered a lot of staging memory. Only between operations. */
    void relieve(){
        if(!recording)return;
        Batch b=batches[current];
        long held=0;
        for(int i=0;i<Math.min(b.chunk+1,b.staging.size());i++)held+=b.staging.get(i).bytes();
        if(held<STAGING_LIMIT)return;
        submit();
        List<Buffer> all=List.copyOf(b.staging);
        b.staging.clear();
        b.after.add(()->all.forEach(this::destroy));
    }

    /** Fills a new buffer that the CPU cannot see, before anything recorded can use it. */
    void fill(Buffer to,long from,long bytes){
        Stage s=stage(bytes);
        MemoryUtil.memCopy(from,s.address(),bytes);
        copy(early(),s.buffer(),s.offset(),to.handle(),0,bytes);
    }
    void copy(long cb,long from,long fromAt,long to,long toAt,long bytes){
        long region=c.alloc(BC_SIZE);
        try{
            MemoryUtil.memPutLong(region+BC_SRC,fromAt);
            MemoryUtil.memPutLong(region+BC_DST,toAt);
            MemoryUtil.memPutLong(region+BC_BYTES,bytes);
            g.copyBuffer(cb,from,to,1,region,fnCopyBuffer);
        }finally{
            c.release(region);
        }
    }

    /**
     * A descriptor set for this batch only, with so many sampled textures. Vulkan 1.0 leaves undefined what happens when a pool has
     * too few descriptors left, so they are counted here: one post effect has more textures than TEXTURES_PER_SET.
     */
    long descriptorSet(long layout,int textures){
        Batch b=batch();
        if(textures>SETS*TEXTURES_PER_SET)throw new Refused(textures+" textures in one shader");
        if(b.sets==SETS||b.textures+textures>SETS*TEXTURES_PER_SET){b.pool++;b.sets=b.textures=0;}
        b.textures+=textures;
        if(b.pool==b.pools.size())b.pools.add(descriptorPool());
        long pool=b.pools.get(b.pool);
        if(b.sets++==0)check(g.resetPool(device,pool,0,fnResetPool),"vkResetDescriptorPool");
        MemoryUtil.memPutLong(setAlloc+DSAI_POOL,pool);
        MemoryUtil.memPutLong(setLayoutSlot,layout);
        check(c.pppi(device,setAlloc,pHandle,fnAllocSets),"vkAllocateDescriptorSets");
        return MemoryUtil.memGetLong(pHandle);
    }
    /** How many there are, for the probe. */
    int pools(){
        int n=0;
        for(Batch b:batches)n+=b.pools.size();
        return n;
    }
    private long descriptorPool(){
        int[][] kinds={{DESCRIPTOR_UNIFORM_BUFFER,UNIFORMS_PER_SET},{DESCRIPTOR_COMBINED_IMAGE_SAMPLER,TEXTURES_PER_SET},{DESCRIPTOR_UNIFORM_TEXEL_BUFFER,LISTS_PER_SET}};
        long sizes=c.alloc((long)kinds.length*DPS_SIZE), info=struct(DPCI_SIZE,ST_DESCRIPTOR_POOL_CREATE_INFO);
        try{
            for(int i=0;i<kinds.length;i++){
                MemoryUtil.memPutInt(sizes+(long)i*DPS_SIZE+DPS_TYPE,kinds[i][0]);
                MemoryUtil.memPutInt(sizes+(long)i*DPS_SIZE+DPS_COUNT,SETS*kinds[i][1]);
            }
            MemoryUtil.memPutInt(info+DPCI_MAX_SETS,SETS);
            MemoryUtil.memPutInt(info+DPCI_SIZE_COUNT,kinds.length);
            MemoryUtil.memPutAddress(info+DPCI_SIZES,sizes);
            check(c.ppppi(device,info,0,pHandle,fnCreatePool),"vkCreateDescriptorPool");
            return MemoryUtil.memGetLong(pHandle);
        }finally{
            c.release(info);
            c.release(sizes);
        }
    }

    /** Creates an object from a filled struct with the usual (device, info, allocator, out) call. */
    long create(long info,long fn,String what){
        check(pretended(what,()->c.ppppi(device,info,0,pHandle,fn)),what);
        return MemoryUtil.memGetLong(pHandle);
    }

    String describe(){
        return submits+" submits, "+waits+" waits, "+(memory==null?0:memory.allocations)+" memory blocks";
    }

    /** Waits for the GPU, then destroys everything, also what its owners forgot. Safe to call twice and after a failed start. */
    @Override public void close(){
        if(closed)return;
        closed=true;
        try{
            destroyAll();
        }finally{
            helper.close();
            watch.close();
        }
    }
    private void destroyAll(){
        RuntimeException first=null;
        if(device!=0){
            List<RuntimeException> troubles=new ArrayList<>();
            if(!settle(troubles::add))return;   // destroying what a hung GPU uses is undefined: left to the end of the process
            if(!troubles.isEmpty())first=troubles.getFirst();
            for(AutoCloseable o:List.copyOf(live))try{o.close();}catch(Exception e){if(first==null)first=new IllegalStateException(e);}
            for(Batch b:batches)if(b!=null){
                RuntimeException e=after(b);
                // A readback's callback that wants to record on a device that has failed: that was reported when it failed.
                if(first==null&&!(e instanceof VkLost))first=e;
            }
            for(Batch b:batches)if(b!=null){
                b.staging.forEach(this::destroy);
                for(long p:b.pools)c.pjpv(device,p,0,fnDestroyPool);
                if(b.fence!=0)c.pjpv(device,b.fence,0,fnDestroyFence);
            }
            if(commandPool!=0)c.pjpv(device,commandPool,0,fnDestroyCommandPool);
            if(memory!=null)memory.close();
            if(fnDestroyDevice!=0)watch.call("vkDestroyDevice",()->{c.ppv(device,0,fnDestroyDevice);return 0;});
            device=0;
        }
        destroySurface();
        if(instance!=0&&fnDestroyInstance!=0)c.ppv(instance,0,fnDestroyInstance);
        instance=0;
        t.freeAll();
        c.freeAll();
        if(first!=null)throw first;
    }
}
