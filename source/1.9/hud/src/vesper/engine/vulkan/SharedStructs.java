package vesper.engine.vulkan;

import java.util.ArrayList;
import java.util.List;

/**
 * Compile-time constants for the Vulkan 1.1 and VK_KHR_external_{memory,semaphore}_win32 structs SharedPresenter writes
 * by hand (64-bit layout, as VkStructs), and problem(), which re-derives every offset from the C member order.
 */
public final class SharedStructs{
    private SharedStructs(){}

    // VkStructureType
    static final int ST_PROPERTIES_2=1000059001, ST_IMAGE_FORMAT_PROPERTIES_2=1000059003, ST_IMAGE_FORMAT_INFO_2=1000059004,
            ST_EXTERNAL_IMAGE_FORMAT_INFO=1000071000, ST_EXTERNAL_IMAGE_FORMAT_PROPERTIES=1000071001, ST_ID_PROPERTIES=1000071004,
            ST_EXTERNAL_MEMORY_IMAGE=1000072001, ST_EXPORT_MEMORY=1000072002, ST_MEMORY_GET_WIN32=1000073003,
            ST_EXTERNAL_SEMAPHORE_INFO=1000076000, ST_EXTERNAL_SEMAPHORE_PROPERTIES=1000076001, ST_EXPORT_SEMAPHORE=1000077000,
            ST_SEMAPHORE_GET_WIN32=1000078003, ST_DEDICATED_ALLOCATE=1000127001;

    static final String MEMORY_WIN32_EXT="VK_KHR_external_memory_win32", SEMAPHORE_WIN32_EXT="VK_KHR_external_semaphore_win32";
    /** VK_EXTERNAL_{MEMORY,SEMAPHORE}_HANDLE_TYPE_OPAQUE_WIN32_BIT (the same value for both). */
    static final int OPAQUE_WIN32=0x2;
    static final int MEMORY_EXPORTABLE=0x2, SEMAPHORE_EXPORTABLE=0x1;
    static final int IMAGE_USAGE_TRANSFER_SRC=0x1, LAYOUT_TRANSFER_SRC=6, LAYOUT_DEPTH_READ_ONLY=4,
            STAGE_BOTTOM_OF_PIPE=0x2000;
    /** VK_QUEUE_FAMILY_EXTERNAL: ownership goes to another API on the same device. */
    static final int QUEUE_FAMILY_EXTERNAL=-2;

    static final int UUID_BYTES=16;
    // VkPhysicalDeviceProperties2: head, then the 824-byte VkPhysicalDeviceProperties
    static final int PROPS2_SIZE=16+VkStructs.PROPS_SIZE, PROPS2_PROPS=16;
    // VkPhysicalDeviceIDProperties
    static final int IDP_SIZE=64, IDP_DEVICE_UUID=16, IDP_DRIVER_UUID=32;
    // VkPhysicalDeviceImageFormatInfo2 / VkImageFormatProperties2
    static final int IFI_SIZE=40, IFI_FORMAT=16, IFI_TYPE=20, IFI_TILING=24, IFI_USAGE=28;
    static final int IFP_SIZE=48, IFP_MAX_W=16, IFP_MAX_H=20;
    // VkExternalImageFormatProperties
    static final int EIFP_SIZE=32, EIFP_FEATURES=16;
    // One handleType(s) member after the head: VkPhysicalDeviceExternalImageFormatInfo, VkExternalMemoryImageCreateInfo,
    // VkExportMemoryAllocateInfo, VkPhysicalDeviceExternalSemaphoreInfo, VkExportSemaphoreCreateInfo
    static final int HANDLE_TYPE_SIZE=24, HANDLE_TYPE=16;
    // VkExternalSemaphoreProperties
    static final int ESP_SIZE=32, ESP_FEATURES=24;
    // VkMemoryDedicatedAllocateInfo
    static final int DED_SIZE=32, DED_IMAGE=16;
    // VkMemoryGetWin32HandleInfoKHR / VkSemaphoreGetWin32HandleInfoKHR
    static final int GET_SIZE=32, GET_OBJECT=16, GET_TYPE=24;
    static final int PNEXT=8;

    /** Null when every offset matches the C layout. */
    public static String problem(){
        List<String> bad=new ArrayList<>();
        // Member sizes after {VkStructureType sType; void* pNext;}; then the constants for the members that are used.
        expect(bad,"id properties",new int[]{-16,-16,-8,4,4},IDP_SIZE,0,IDP_DEVICE_UUID,1,IDP_DRIVER_UUID);
        expect(bad,"image format info",new int[]{4,4,4,4,4},IFI_SIZE,0,IFI_FORMAT,1,IFI_TYPE,2,IFI_TILING,3,IFI_USAGE);
        expect(bad,"image format properties",new int[]{4,4,4,4,4,4,8},IFP_SIZE,0,IFP_MAX_W,1,IFP_MAX_H);
        expect(bad,"external image format properties",new int[]{4,4,4},EIFP_SIZE,0,EIFP_FEATURES);
        expect(bad,"handle type",new int[]{4},HANDLE_TYPE_SIZE,0,HANDLE_TYPE);
        expect(bad,"external semaphore properties",new int[]{4,4,4},ESP_SIZE,2,ESP_FEATURES);
        expect(bad,"dedicated allocation",new int[]{8,8},DED_SIZE,0,DED_IMAGE);
        expect(bad,"get handle",new int[]{8,4},GET_SIZE,0,GET_OBJECT,1,GET_TYPE);
        return bad.isEmpty()?null:String.join(", ",bad);
    }
    /** sizes: 4 or 8 = a naturally aligned member; negative = that many bytes. pairs: member index, constant. */
    private static void expect(List<String> bad,String what,int[] sizes,int size,int... pairs){
        int at=16;
        int[] offsets=new int[sizes.length];
        for(int i=0;i<sizes.length;i++){
            int align=Math.max(sizes[i],1), bytes=Math.abs(sizes[i]);
            at=(at+align-1)/align*align;
            offsets[i]=at;
            at+=bytes;
        }
        if((at+7)/8*8!=size)bad.add(what+" size="+size+" (C layout "+(at+7)/8*8+")");
        for(int i=0;i<pairs.length;i+=2)
            if(offsets[pairs[i]]!=pairs[i+1])bad.add(what+" member "+pairs[i]+"="+pairs[i+1]+" (C layout "+offsets[pairs[i]]+")");
    }
}
