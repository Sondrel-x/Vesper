package vesper.engine.vulkan;

import java.util.ArrayList;
import java.util.List;

/**
 * Arithmetic check of the C struct layouts VkNative writes and reads (64-bit: 8-byte pointers and VkDeviceSize,
 * 4-byte uint32/VkBool32/enums). Uses only VkNative's compile-time constants, so the unit check never loads VkNative
 * or LWJGL.
 */
public final class VkNativeLayout{
    private VkNativeLayout(){}
    private static final int PTR=8, U32=4;

    public static String problem(){
        List<String> bad=new ArrayList<>();
        // VkApplicationInfo: sType, pNext, pApplicationName, applicationVersion, pEngineName, engineVersion, apiVersion
        expect(bad,"app name",VkNative.APP_NAME,align(U32,PTR)+PTR);
        expect(bad,"app version",VkNative.APP_VERSION,VkNative.APP_NAME+PTR);
        expect(bad,"app engine",VkNative.APP_ENGINE,align(VkNative.APP_VERSION+U32,PTR));
        expect(bad,"app engine version",VkNative.APP_ENGINE_VERSION,VkNative.APP_ENGINE+PTR);
        expect(bad,"app api",VkNative.APP_API,VkNative.APP_ENGINE_VERSION+U32);
        expect(bad,"app size",VkNative.APP_SIZE,align(VkNative.APP_API+U32,PTR));
        // VkInstanceCreateInfo: sType, pNext, flags, pApplicationInfo, layerCount, ppLayers, extCount, ppExts
        expect(bad,"ici flags",VkNative.ICI_FLAGS,16);
        expect(bad,"ici app",VkNative.ICI_APP,align(VkNative.ICI_FLAGS+U32,PTR));
        int layers=align(VkNative.ICI_APP+PTR+U32,PTR);
        expect(bad,"ici ext count",VkNative.ICI_EXT_COUNT,layers+PTR);
        expect(bad,"ici exts",VkNative.ICI_EXTS,align(VkNative.ICI_EXT_COUNT+U32,PTR));
        expect(bad,"ici size",VkNative.ICI_SIZE,VkNative.ICI_EXTS+PTR);
        // VkExtensionProperties
        expect(bad,"extension size",VkNative.EXT_SIZE,VkNative.NAME_MAX+U32);
        // VkPhysicalDeviceProperties: 5 x u32, deviceName[256], pipelineCacheUUID[16], limits (504, 8-aligned), sparse (5 x u32)
        expect(bad,"props name",VkNative.P_NAME,5*U32);
        int limits=align(VkNative.P_NAME+VkNative.NAME_MAX+16,8);
        int props=align(limits+504+5*U32,8);
        expect(bad,"props size 824",props,824);
        if(VkNative.PROPS_SIZE<props)bad.add("props buffer "+VkNative.PROPS_SIZE+" < "+props);
        // VkPhysicalDeviceFeatures: 55 VkBool32; multiDrawIndirect is the 10th, drawIndirectFirstInstance the 11th
        if(VkNative.FEATURES_SIZE<55*U32)bad.add("features buffer");
        expect(bad,"multiDrawIndirect",VkNative.F_MULTI_DRAW_INDIRECT,9*U32);
        expect(bad,"drawIndirectFirstInstance",VkNative.F_DRAW_INDIRECT_FIRST_INSTANCE,10*U32);
        expect(bad,"features2 features",VkNative.F2_FEATURES,16);
        if(VkNative.F2_SIZE<16+55*U32)bad.add("features2 buffer");
        // VkPhysicalDeviceVulkan12Features: 47 VkBool32 after sType/pNext
        if(VkNative.V12_SIZE<16+47*U32)bad.add("vulkan12 buffer");
        expect(bad,"drawIndirectCount",VkNative.V12_DRAW_INDIRECT_COUNT,16+U32);
        expect(bad,"descriptorIndexing",VkNative.V12_DESCRIPTOR_INDEXING,16+9*U32);
        expect(bad,"runtimeDescriptorArray",VkNative.V12_RUNTIME_ARRAY,16+29*U32);
        expect(bad,"bufferDeviceAddress",VkNative.V12_BUFFER_DEVICE_ADDRESS,16+38*U32);
        // VkPhysicalDeviceMemoryProperties: typeCount, 32 x {u32,u32}, heapCount, 16 x {u64 size, u32 flags} (16-byte stride)
        expect(bad,"heap count",VkNative.MEM_HEAP_COUNT,U32+32*2*U32);
        expect(bad,"heaps",VkNative.MEM_HEAPS,align(VkNative.MEM_HEAP_COUNT+U32,8));
        expect(bad,"heap stride",VkNative.HEAP_STRIDE,align(8+U32,8));
        expect(bad,"memory size",VkNative.MEM_SIZE,VkNative.MEM_HEAPS+16*VkNative.HEAP_STRIDE);
        return bad.isEmpty()?null:String.join(", ",bad);
    }
    public static boolean ok(){return problem()==null;}

    private static int align(int v,int a){return (v+a-1)/a*a;}
    private static void expect(List<String> bad,String what,int actual,int wanted){
        if(actual!=wanted)bad.add(what+"="+actual+" (want "+wanted+")");
    }
}
