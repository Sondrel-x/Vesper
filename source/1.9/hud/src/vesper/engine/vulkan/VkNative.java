package vesper.engine.vulkan;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.SharedLibrary;

/**
 * Raw Vulkan instance-level calls through LWJGL core only (org.lwjgl.system.JNI + MemoryUtil), so Vesper ships no
 * lwjgl-vulkan jar: the game's LWJGL 3.3.3 core already carries the native call stubs, and bundling lwjgl-vulkan would
 * put a second copy of org.lwjgl.vulkan next to VulkanMod's. Structs are laid out by hand for 64-bit targets (the only
 * ones Minecraft 1.21.11 ships natives for); offsets are the Vulkan spec's C layout and are named below.
 *
 * Never throws: every outcome is a ProbeResult. The instance is destroyed before returning. The loader library is not
 * freed (VulkanMod or a later Vesper backend loads the same library; the ICD is unloaded by vkDestroyInstance).
 */
public final class VkNative{
    private VkNative(){}

    static final int VK_SUCCESS=0, VK_INCOMPLETE=5;
    static final int ST_APPLICATION_INFO=0, ST_INSTANCE_CREATE_INFO=1, ST_FEATURES_2=1000059000, ST_VULKAN_1_2_FEATURES=51;
    static final int CREATE_ENUMERATE_PORTABILITY=0x1;
    static final String PORTABILITY_EXT="VK_KHR_portability_enumeration";
    static final int MAX_DEVICES=16, MAX_EXTENSIONS=512;

    // VkApplicationInfo (48 bytes)
    static final int APP_SIZE=48, APP_NAME=16, APP_VERSION=24, APP_ENGINE=32, APP_ENGINE_VERSION=40, APP_API=44;
    // VkInstanceCreateInfo (64 bytes)
    static final int ICI_SIZE=64, ICI_FLAGS=16, ICI_APP=24, ICI_EXT_COUNT=48, ICI_EXTS=56;
    // VkExtensionProperties: char extensionName[256]; uint32 specVersion
    static final int EXT_SIZE=260;
    // VkPhysicalDeviceProperties (824 bytes; allocate more, only the head is read)
    static final int PROPS_SIZE=1024, P_API=0, P_DRIVER=4, P_VENDOR=8, P_DEVICE=12, P_TYPE=16, P_NAME=20, NAME_MAX=256;
    // VkPhysicalDeviceFeatures: 55 VkBool32 (220 bytes)
    static final int FEATURES_SIZE=256, F_MULTI_DRAW_INDIRECT=9*4, F_DRAW_INDIRECT_FIRST_INSTANCE=10*4;
    // VkPhysicalDeviceFeatures2: sType, pNext, VkPhysicalDeviceFeatures features (at 16)
    static final int F2_SIZE=16+FEATURES_SIZE, F2_PNEXT=8, F2_FEATURES=16;
    // VkPhysicalDeviceVulkan12Features: sType, pNext, then 47 VkBool32 from offset 16 (index i at 16+4*i)
    static final int V12_SIZE=256, V12_FIRST=16;
    static final int V12_DRAW_INDIRECT_COUNT=V12_FIRST+1*4, V12_DESCRIPTOR_INDEXING=V12_FIRST+9*4,
            V12_SAMPLED_IMAGE_NON_UNIFORM=V12_FIRST+14*4, V12_PARTIALLY_BOUND=V12_FIRST+27*4,
            V12_VARIABLE_COUNT=V12_FIRST+28*4, V12_RUNTIME_ARRAY=V12_FIRST+29*4,
            V12_TIMELINE_SEMAPHORE=V12_FIRST+37*4, V12_BUFFER_DEVICE_ADDRESS=V12_FIRST+38*4;
    // VkPhysicalDeviceMemoryProperties: typeCount, 32 x {flags, heap}, heapCount at 260, 16 x {u64 size, u32 flags} at 264
    static final int MEM_SIZE=520, MEM_HEAP_COUNT=260, MEM_HEAPS=264, HEAP_STRIDE=16, HEAP_FLAGS=8, HEAP_DEVICE_LOCAL=1;

    /** Loader library names for this OS; LWJGL's own org.lwjgl.vulkan.libname override comes first. */
    public static List<String> defaultLibraries(){
        List<String> out=new ArrayList<>();
        String custom=System.getProperty("org.lwjgl.vulkan.libname");
        if(custom!=null&&!custom.isBlank())out.add(custom);
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        if(os.contains("win"))out.add("vulkan-1.dll");
        else if(os.contains("mac")||os.contains("darwin"))out.addAll(List.of("libvulkan.1.dylib","libvulkan.dylib","libMoltenVK.dylib"));
        else out.addAll(List.of("libvulkan.so.1","libvulkan.so"));
        return out;
    }

    /** org.lwjgl.system.JNI stubs; LWJGL has named them call* (3.3) and invoke* (older), so resolve by name. */
    private static final class Jni{
        final MethodHandle ppp, pppi, pi, ppv;
        Jni() throws ReflectiveOperationException{
            Class<?> c=Class.forName("org.lwjgl.system.JNI");
            ppp=find(c,"PPP",MethodType.methodType(long.class,long.class,long.class,long.class));
            pppi=find(c,"PPPI",MethodType.methodType(int.class,long.class,long.class,long.class,long.class));
            pi=find(c,"PI",MethodType.methodType(int.class,long.class,long.class));
            ppv=find(c,"PPV",MethodType.methodType(void.class,long.class,long.class,long.class));
        }
        private static MethodHandle find(Class<?> c,String sig,MethodType type) throws ReflectiveOperationException{
            for(String prefix:new String[]{"call","invoke"}){
                try{return MethodHandles.publicLookup().findStatic(c,prefix+sig,type);}catch(NoSuchMethodException next){}
            }
            throw new NoSuchMethodException("org.lwjgl.system.JNI.call"+sig+type);
        }
    }

    /** Calls with Throwable unwrapped to a runtime failure (MethodHandle.invokeExact declares Throwable). */
    private static final class Calls{
        final Jni jni; final long gipa;
        final ArrayDeque<Long> allocations=new ArrayDeque<>();
        Calls(Jni jni,long gipa){this.jni=jni;this.gipa=gipa;}
        long alloc(long size){
            long p=MemoryUtil.nmemCalloc(1,size);
            if(p==0)throw new IllegalStateException("native allocation of "+size+" bytes failed");
            allocations.push(p);
            return p;
        }
        long cstr(String s){
            byte[] b=s.getBytes(StandardCharsets.UTF_8);
            long p=alloc(b.length+1);
            for(int i=0;i<b.length;i++)MemoryUtil.memPutByte(p+i,b[i]);
            return p;
        }
        void freeAll(){while(!allocations.isEmpty())MemoryUtil.nmemFree(allocations.pop());}
        long proc(long instance,String name){
            try{return (long)jni.ppp.invokeExact(instance,cstr(name),gipa);}catch(Throwable t){throw rethrow(t);}
        }
        int pppi(long a,long b,long c,long fn){
            try{return (int)jni.pppi.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}
        }
        int pi(long a,long fn){
            try{return (int)jni.pi.invokeExact(a,fn);}catch(Throwable t){throw rethrow(t);}
        }
        void ppv(long a,long b,long fn){
            try{jni.ppv.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}
        }
        private static RuntimeException rethrow(Throwable t){
            if(t instanceof RuntimeException r)return r;
            if(t instanceof Error e)throw e;
            return new IllegalStateException(t);
        }
    }

    static String string(long p,int max){
        byte[] b=new byte[max];
        int n=0;
        while(n<max){byte c=MemoryUtil.memGetByte(p+n);if(c==0)break;b[n++]=c;}
        return new String(b,0,n,StandardCharsets.UTF_8);
    }

    private static SharedLibrary open(String name) throws ReflectiveOperationException{
        // APIUtil.apiCreateLibrary: plain OS loader lookup (LoadLibrary/dlopen), no native extraction, no logging.
        return (SharedLibrary)Class.forName("org.lwjgl.system.APIUtil").getMethod("apiCreateLibrary",String.class).invoke(null,name);
    }

    public static ProbeResult probe(List<String> libraries){
        long t0=System.nanoTime();
        List<String> tried=new ArrayList<>();
        Jni jni;
        try{jni=new Jni();}
        catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            return ProbeResult.failed("LWJGL JNI call path unavailable: "+e,System.nanoTime()-t0,tried);
        }
        String loader=null; long gipa=0;
        for(String name:libraries){
            tried.add(name);
            try{
                SharedLibrary lib=open(name);
                long fn=lib.getFunctionAddress("vkGetInstanceProcAddr");
                if(fn!=0){loader=name;gipa=fn;break;}
                lib.free();
            }catch(ClassNotFoundException|NoSuchMethodException e){
                return ProbeResult.failed("LWJGL library loader unavailable: "+e,System.nanoTime()-t0,tried);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                // Not installed under this name: try the next one.
            }
        }
        if(gipa==0)return new ProbeResult(ProbeResult.NO_LOADER,"",0,List.of(),"no Vulkan loader library",System.nanoTime()-t0,tried);
        Calls calls=new Calls(jni,gipa);
        try{
            return enumerate(calls,loader,t0,tried);
        }catch(RuntimeException|LinkageError e){
            return ProbeResult.failed("probe fault: "+e,System.nanoTime()-t0,tried);
        }finally{
            try{calls.freeAll();}catch(RuntimeException|LinkageError ignored){}
        }
    }

    private static ProbeResult enumerate(Calls c,String loader,long t0,List<String> tried){
        long enumVersion=c.proc(0,"vkEnumerateInstanceVersion");
        int instanceVersion=GpuInfo.makeVersion(1,0,0);
        if(enumVersion!=0){
            long p=c.alloc(4);
            if(c.pi(p,enumVersion)==VK_SUCCESS)instanceVersion=MemoryUtil.memGetInt(p);
        }
        // A 1.0 loader rejects any other apiVersion; 1.1+ accepts higher. Ask for at most 1.3.
        int api=GpuInfo.makeVersion(1,0,0);
        if(Integer.compareUnsigned(instanceVersion,GpuInfo.makeVersion(1,1,0))>=0)
            api=Integer.compareUnsigned(instanceVersion,GpuInfo.makeVersion(1,3,0))>=0?GpuInfo.makeVersion(1,3,0):instanceVersion&~0xFFF;
        boolean portability=hasInstanceExtension(c,PORTABILITY_EXT);

        long app=c.alloc(APP_SIZE);
        MemoryUtil.memPutInt(app,ST_APPLICATION_INFO);
        MemoryUtil.memPutAddress(app+APP_NAME,c.cstr("Vesper vkprobe"));
        MemoryUtil.memPutInt(app+APP_VERSION,1);
        MemoryUtil.memPutAddress(app+APP_ENGINE,c.cstr("Vesper"));
        MemoryUtil.memPutInt(app+APP_ENGINE_VERSION,1);
        MemoryUtil.memPutInt(app+APP_API,api);
        long info=c.alloc(ICI_SIZE);
        MemoryUtil.memPutInt(info,ST_INSTANCE_CREATE_INFO);
        MemoryUtil.memPutAddress(info+ICI_APP,app);
        if(portability){
            long names=c.alloc(8);
            MemoryUtil.memPutAddress(names,c.cstr(PORTABILITY_EXT));
            MemoryUtil.memPutInt(info+ICI_FLAGS,CREATE_ENUMERATE_PORTABILITY);
            MemoryUtil.memPutInt(info+ICI_EXT_COUNT,1);
            MemoryUtil.memPutAddress(info+ICI_EXTS,names);
        }
        long create=c.proc(0,"vkCreateInstance");
        if(create==0)return new ProbeResult(ProbeResult.NO_DRIVER,loader,instanceVersion,List.of(),"loader has no vkCreateInstance",System.nanoTime()-t0,tried);
        long pInstance=c.alloc(8);
        int res=c.pppi(info,0,pInstance,create);
        if(res!=VK_SUCCESS)
            return new ProbeResult(ProbeResult.NO_DRIVER,loader,instanceVersion,List.of(),"vkCreateInstance returned "+res,System.nanoTime()-t0,tried);
        long instance=MemoryUtil.memGetAddress(pInstance);
        long destroy=0;
        try{
            destroy=c.proc(instance,"vkDestroyInstance");
            long enumerateDevices=c.proc(instance,"vkEnumeratePhysicalDevices");
            long getProps=c.proc(instance,"vkGetPhysicalDeviceProperties");
            long getFeatures=c.proc(instance,"vkGetPhysicalDeviceFeatures");
            long getMemory=c.proc(instance,"vkGetPhysicalDeviceMemoryProperties");
            long getFeatures2=Integer.compareUnsigned(api,GpuInfo.makeVersion(1,2,0))>=0?c.proc(instance,"vkGetPhysicalDeviceFeatures2"):0;
            if(enumerateDevices==0||getProps==0||getFeatures==0||getMemory==0)
                return ProbeResult.failed("instance is missing core 1.0 entry points",System.nanoTime()-t0,tried);
            long pCount=c.alloc(4);
            res=c.pppi(instance,pCount,0,enumerateDevices);
            if(res!=VK_SUCCESS)
                return new ProbeResult(ProbeResult.OK,loader,instanceVersion,List.of(),"vkEnumeratePhysicalDevices returned "+res,System.nanoTime()-t0,tried);
            int n=Math.min(Math.max(MemoryUtil.memGetInt(pCount),0),MAX_DEVICES);
            List<GpuInfo> devices=new ArrayList<>();
            if(n>0){
                long handles=c.alloc(8L*n);
                MemoryUtil.memPutInt(pCount,n);
                res=c.pppi(instance,pCount,handles,enumerateDevices);
                if(res!=VK_SUCCESS&&res!=VK_INCOMPLETE)
                    return new ProbeResult(ProbeResult.OK,loader,instanceVersion,List.of(),"vkEnumeratePhysicalDevices returned "+res,System.nanoTime()-t0,tried);
                n=Math.min(MemoryUtil.memGetInt(pCount),n);
                for(int i=0;i<n;i++)devices.add(device(c,MemoryUtil.memGetAddress(handles+8L*i),getProps,getFeatures,getFeatures2,getMemory));
            }
            return new ProbeResult(ProbeResult.OK,loader,instanceVersion,devices,"",System.nanoTime()-t0,tried);
        }finally{
            if(destroy!=0)c.ppv(instance,0,destroy);
        }
    }

    private static boolean hasInstanceExtension(Calls c,String wanted){
        long fn=c.proc(0,"vkEnumerateInstanceExtensionProperties");
        if(fn==0)return false;
        long pCount=c.alloc(4);
        if(c.pppi(0,pCount,0,fn)!=VK_SUCCESS)return false;
        int n=Math.min(Math.max(MemoryUtil.memGetInt(pCount),0),MAX_EXTENSIONS);
        if(n==0)return false;
        long props=c.alloc((long)EXT_SIZE*n);
        MemoryUtil.memPutInt(pCount,n);
        int res=c.pppi(0,pCount,props,fn);
        if(res!=VK_SUCCESS&&res!=VK_INCOMPLETE)return false;
        n=Math.min(MemoryUtil.memGetInt(pCount),n);
        for(int i=0;i<n;i++)if(wanted.equals(string(props+(long)EXT_SIZE*i,NAME_MAX)))return true;
        return false;
    }

    private static GpuInfo device(Calls c,long dev,long getProps,long getFeatures,long getFeatures2,long getMemory){
        long props=c.alloc(PROPS_SIZE);
        c.ppv(dev,props,getProps);
        int api=MemoryUtil.memGetInt(props+P_API);
        Map<String,Boolean> features=new LinkedHashMap<>();
        long base;
        long v12=0;
        if(getFeatures2!=0&&Integer.compareUnsigned(api,GpuInfo.makeVersion(1,2,0))>=0){
            long f2=c.alloc(F2_SIZE);
            v12=c.alloc(V12_SIZE);
            MemoryUtil.memPutInt(v12,ST_VULKAN_1_2_FEATURES);
            MemoryUtil.memPutInt(f2,ST_FEATURES_2);
            MemoryUtil.memPutAddress(f2+F2_PNEXT,v12);
            c.ppv(dev,f2,getFeatures2);
            base=f2+F2_FEATURES;
        }else{
            base=c.alloc(FEATURES_SIZE);
            c.ppv(dev,base,getFeatures);
        }
        features.put(GpuInfo.MULTI_DRAW_INDIRECT,MemoryUtil.memGetInt(base+F_MULTI_DRAW_INDIRECT)!=0);
        features.put(GpuInfo.DRAW_INDIRECT_FIRST_INSTANCE,MemoryUtil.memGetInt(base+F_DRAW_INDIRECT_FIRST_INSTANCE)!=0);
        if(v12!=0){
            features.put(GpuInfo.DRAW_INDIRECT_COUNT,MemoryUtil.memGetInt(v12+V12_DRAW_INDIRECT_COUNT)!=0);
            features.put(GpuInfo.DESCRIPTOR_INDEXING,MemoryUtil.memGetInt(v12+V12_DESCRIPTOR_INDEXING)!=0);
            features.put(GpuInfo.SAMPLED_IMAGE_NON_UNIFORM,MemoryUtil.memGetInt(v12+V12_SAMPLED_IMAGE_NON_UNIFORM)!=0);
            features.put(GpuInfo.PARTIALLY_BOUND,MemoryUtil.memGetInt(v12+V12_PARTIALLY_BOUND)!=0);
            features.put(GpuInfo.VARIABLE_COUNT,MemoryUtil.memGetInt(v12+V12_VARIABLE_COUNT)!=0);
            features.put(GpuInfo.RUNTIME_ARRAY,MemoryUtil.memGetInt(v12+V12_RUNTIME_ARRAY)!=0);
            features.put(GpuInfo.TIMELINE_SEMAPHORE,MemoryUtil.memGetInt(v12+V12_TIMELINE_SEMAPHORE)!=0);
            features.put(GpuInfo.BUFFER_DEVICE_ADDRESS,MemoryUtil.memGetInt(v12+V12_BUFFER_DEVICE_ADDRESS)!=0);
        }
        long mem=c.alloc(MEM_SIZE);
        c.ppv(dev,mem,getMemory);
        List<GpuInfo.Heap> heaps=new ArrayList<>();
        int heapCount=Math.min(Math.max(MemoryUtil.memGetInt(mem+MEM_HEAP_COUNT),0),16);
        for(int i=0;i<heapCount;i++){
            long h=mem+MEM_HEAPS+(long)HEAP_STRIDE*i;
            heaps.add(new GpuInfo.Heap(MemoryUtil.memGetLong(h),(MemoryUtil.memGetInt(h+HEAP_FLAGS)&HEAP_DEVICE_LOCAL)!=0));
        }
        return new GpuInfo(string(props+P_NAME,NAME_MAX),MemoryUtil.memGetInt(props+P_VENDOR),MemoryUtil.memGetInt(props+P_DEVICE),
                MemoryUtil.memGetInt(props+P_TYPE),api,MemoryUtil.memGetInt(props+P_DRIVER),heaps,features);
    }
}
