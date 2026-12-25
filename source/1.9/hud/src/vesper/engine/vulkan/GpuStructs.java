package vesper.engine.vulkan;

import java.util.ArrayList;
import java.util.List;

/**
 * Constants for the Vulkan structs and enums the GpuDevice implementation (GpuContext, VulkanGpu) writes by hand, as far
 * as VkStructs and TerrainStructs do not have them. Vulkan 1.0, 64-bit layout. problem() walks the C member lists again.
 */
public final class GpuStructs{
    private GpuStructs(){}

    static final int ST_MEMORY_BARRIER=46;
    static final int FORMAT_R8_UNORM=9, FORMAT_R8_SINT=14;
    static final int LAYOUT_GENERAL=1, LOAD_OP_LOAD=0;
    static final int IMAGE_USAGE_TRANSFER_SRC=0x1, IMAGE_CREATE_CUBE_COMPATIBLE=0x10, IMAGE_VIEW_CUBE=3;
    static final int BUFFER_USAGE_TRANSFER_DST=0x2, BUFFER_USAGE_UNIFORM_TEXEL=0x4, BUFFER_USAGE_UNIFORM=0x10;
    static final int MEMORY_HOST_CACHED=0x8;
    static final int STAGE_HOST=0x4000, STAGE_ALL_COMMANDS=0x10000;
    static final int ACCESS_HOST_READ=0x2000, ACCESS_MEMORY_READ=0x8000, ACCESS_MEMORY_WRITE=0x10000;
    static final int TOPOLOGY_POINT_LIST=0, TOPOLOGY_LINE_LIST=1, TOPOLOGY_LINE_STRIP=2, TOPOLOGY_TRIANGLE_STRIP=4, TOPOLOGY_TRIANGLE_FAN=5;
    static final int POLYGON_LINE=1, FRONT_CW=1, INDEX_UINT16=0, LOGIC_OP_OR_REVERSE=11;
    static final int COMPARE_LESS=1, COMPARE_EQUAL=2, COMPARE_GREATER=4;
    static final int DESCRIPTOR_UNIFORM_TEXEL_BUFFER=4, DESCRIPTOR_UNIFORM_BUFFER=6;
    static final int ST_BUFFER_VIEW_CREATE_INFO=13, FORMAT_R8G8B8A8_SNORM=38, FORMAT_R16G16_SINT=82, FEATURE_UNIFORM_TEXEL_BUFFER=0x8, FORMAT_PROPS_BUFFER=8;
    // VK_KHR_get_physical_device_properties2, VK_EXT_provoking_vertex and VK_EXT_line_rasterization
    static final String PROPERTIES2_EXT="VK_KHR_get_physical_device_properties2", PROVOKING_VERTEX_EXT="VK_EXT_provoking_vertex",
            LINES_EXT="VK_EXT_line_rasterization";
    static final int ST_FEATURES2=1000059000, ST_PROVOKING_FEATURES=1000254000, ST_PROVOKING_STATE=1000254001, PROVOKING_LAST=1,
            ST_LINE_FEATURES=1000259000, ST_LINE_STATE=1000259001, LINES_BRESENHAM=2;
    static final int MIPMAP_NEAREST=0, ADDRESS_REPEAT=0, FEATURE_SAMPLED_LINEAR=0x1000, FORMAT_R8G8B8A8_SINT=42;

    // VkPhysicalDeviceFeatures (index of the VkBool32)
    static final int FEATURE_LOGIC_OP=8*4, FEATURE_FILL_MODE_NON_SOLID=13*4, FEATURE_LARGE_POINTS=16*4;
    // VkPhysicalDeviceProperties: the head, then VkPhysicalDeviceLimits
    static final int P_VENDOR=8, LIMITS=296, LIMIT_IMAGE_2D=LIMITS+4, LIMIT_UNIFORM_RANGE=LIMITS+24,
            LIMIT_ANISOTROPY=LIMITS+272, LIMIT_UNIFORM_ALIGNMENT=LIMITS+320, LIMIT_TEXELS=LIMITS+20, LIMIT_TEXEL_ALIGNMENT=LIMITS+312;
    // Members of structs whose other offsets are in TerrainStructs
    static final int IMCI_FLAGS=16, PRS_BIAS=40, PRS_BIAS_CONSTANT=44, PRS_BIAS_SLOPE=52, PCB_LOGIC_ENABLE=20, PCB_LOGIC_OP=24, WDS_BUFFER=48, WDS_TEXELS=56;
    /** Where every "create info" struct, and the features one, has its pNext. */
    static final int NEXT=8;
    // VkPhysicalDeviceFeatures2, VkPhysicalDeviceProvokingVertexFeaturesEXT, VkPipelineRasterizationProvokingVertexStateCreateInfoEXT
    static final int F2_SIZE=240, PVF_SIZE=24, PVF_LAST=16, PVS2_SIZE=24, PVS2_MODE=16;
    // VkPhysicalDeviceLineRasterizationFeaturesEXT, VkPipelineRasterizationLineStateCreateInfoEXT
    static final int LRF_SIZE=40, LRF_BRESENHAM=20, LRS_SIZE=32, LRS_MODE=16;
    // VkBufferViewCreateInfo
    static final int BVCI_SIZE=56, BVCI_BUFFER=24, BVCI_FORMAT=32, BVCI_OFFSET=40, BVCI_RANGE=48;
    // VkMemoryBarrier
    static final int MB_SIZE=24, MB_SRC_ACCESS=16, MB_DST_ACCESS=20;
    // VkBufferCopy
    static final int BC_SIZE=24, BC_SRC=0, BC_DST=8, BC_BYTES=16;
    // VkImageCopy: subresource, offset, subresource, offset, extent
    static final int IC_SIZE=68, IC_SRC_ASPECT=0, IC_SRC_MIP=4, IC_SRC_LAYERS=12, IC_SRC_X=16, IC_SRC_Y=20, IC_DST_ASPECT=28,
            IC_DST_MIP=32, IC_DST_LAYERS=40, IC_DST_X=44, IC_DST_Y=48, IC_W=56, IC_H=60, IC_D=64;
    // VkImageSubresourceRange
    static final int ISR_SIZE=20, ISR_ASPECT=0, ISR_BASE_MIP=4, ISR_LEVELS=8, ISR_BASE_LAYER=12, ISR_LAYERS=16;
    // VkClearAttachment / VkClearRect
    static final int CA_SIZE=24, CA_ASPECT=0, CA_ATTACHMENT=4, CA_VALUE=8;
    static final int CR_SIZE=24, CR_X=0, CR_Y=4, CR_W=8, CR_H=12, CR_BASE_LAYER=16, CR_LAYERS=20;
    // VkDescriptorBufferInfo
    static final int DBI_SIZE=24, DBI_BUFFER=0, DBI_OFFSET=8, DBI_RANGE=16;

    // Showing a picture in a window
    static final int LAYOUT_TRANSFER_SRC=6, ACCESS_TRANSFER_READ=0x800, STAGE_BOTTOM_OF_PIPE=0x2000;
    // VkImageBlit: subresource, offset[2], subresource, offset[2]
    static final int IB_SIZE=80, IB_SRC_ASPECT=0, IB_SRC_MIP=4, IB_SRC_LAYERS=12, IB_SRC_END=28, IB_DST_ASPECT=40, IB_DST_LAYERS=52,
            IB_DST_FROM=56, IB_DST_END=68;
    // Timestamps: VkQueryPoolCreateInfo, VkQueueFamilyProperties, VkPhysicalDeviceLimits
    static final int ST_QUERY_POOL_CREATE_INFO=11, QUERY_TIMESTAMP=2, QUERY_RESULT_64=1;
    static final int QPCI_SIZE=32, QPCI_TYPE=20, QPCI_COUNT=24, QF_TIMESTAMP_BITS=8, LIMIT_TIMESTAMP_PERIOD=LIMITS+424;

    /** Walks a C struct: 4 = a 32-bit member, 8 = a 64-bit one or a pointer; returns the offsets, then the size. */
    static int[] walk(int... members){
        int[] out=new int[members.length+1];
        int at=0, align=4;
        for(int i=0;i<members.length;i++){
            int m=members[i];
            align=Math.max(align,m);
            at=(at+m-1)/m*m;
            out[i]=at;
            at+=m;
        }
        out[members.length]=(at+align-1)/align*align;
        return out;
    }

    /** VkPhysicalDeviceLimits up to timestampPeriod, in the order of the C header. */
    private static int[] limits(){
        List<Integer> m=new ArrayList<>();
        for(int i=0;i<11;i++)m.add(4);    // maxImageDimension1D .. maxSamplerAllocationCount
        m.add(8); m.add(8);               // bufferImageGranularity, sparseAddressSpaceSize
        for(int i=0;i<39;i++)m.add(4);    // maxBoundDescriptorSets .. maxComputeSharedMemorySize
        for(int i=0;i<3;i++)m.add(4);     // maxComputeWorkGroupCount
        m.add(4);                         // maxComputeWorkGroupInvocations
        for(int i=0;i<3;i++)m.add(4);     // maxComputeWorkGroupSize
        for(int i=0;i<5;i++)m.add(4);     // subPixelPrecisionBits, subTexel, mipmap, maxDrawIndexedIndexValue, maxDrawIndirectCount
        m.add(4); m.add(4);               // maxSamplerLodBias, maxSamplerAnisotropy
        for(int i=0;i<6;i++)m.add(4);     // maxViewports, maxViewportDimensions[2], viewportBoundsRange[2], viewportSubPixelBits
        m.add(8); m.add(8); m.add(8);     // minMemoryMapAlignment, minTexelBufferOffsetAlignment, minUniformBufferOffsetAlignment
        m.add(8);                         // minStorageBufferOffsetAlignment
        for(int i=0;i<7;i++)m.add(4);     // min/maxTexelOffset, min/maxTexelGatherOffset, min/maxInterpolationOffset, subPixelInterpolationOffsetBits
        for(int i=0;i<7;i++)m.add(4);     // maxFramebufferWidth, Height, Layers, framebufferColor/Depth/Stencil/NoAttachmentsSampleCounts
        m.add(4);                         // maxColorAttachments
        for(int i=0;i<5;i++)m.add(4);     // sampledImageColor/Integer/Depth/StencilSampleCounts, storageImageSampleCounts
        m.add(4); m.add(4); m.add(4);     // maxSampleMaskWords, timestampComputeAndGraphics, timestampPeriod
        return walk(m.stream().mapToInt(Integer::intValue).toArray());
    }

    /** Null when every offset agrees with the C layout. */
    public static String problem(){
        List<String> bad=new ArrayList<>();
        // apiVersion, driverVersion, vendorID, deviceID, deviceType, char[256], uint8[16]; the limits hold 64-bit members.
        eq(bad,"limits",LIMITS,(5*4+256+16+7)/8*8);
        int[] l=limits();
        eq(bad,"limit image 2D",LIMIT_IMAGE_2D-LIMITS,l[1]);
        eq(bad,"limit uniform range",LIMIT_UNIFORM_RANGE-LIMITS,l[6]);
        eq(bad,"limit anisotropy",LIMIT_ANISOTROPY-LIMITS,l[11+2+39+3+1+3+5+1]);
        int alignments=11+2+39+3+1+3+5+2+6;   // the first of the four alignments
        eq(bad,"limit uniform alignment",LIMIT_UNIFORM_ALIGNMENT-LIMITS,l[alignments+2]);
        eq(bad,"limit texel alignment",LIMIT_TEXEL_ALIGNMENT-LIMITS,l[alignments+1]);
        eq(bad,"limit timestamp period",LIMIT_TIMESTAMP_PERIOD-LIMITS,l[l.length-2]);
        eq(bad,"limit texels",LIMIT_TEXELS-LIMITS,l[5]);
        int[] s=walk(4,8,4,4);
        eq(bad,"next",NEXT,s[1]); eq(bad,"provoking feature",PVF_LAST,s[2]); eq(bad,"provoking features",PVF_SIZE,s[4]);
        s=walk(4,8,4);
        eq(bad,"provoking mode",PVS2_MODE,s[2]); eq(bad,"provoking state",PVS2_SIZE,s[3]);
        eq(bad,"features 2",F2_SIZE,(s[2]+55*4+7)/8*8);
        s=walk(4,8,4,4,4,4,4,4);
        eq(bad,"line feature",LRF_BRESENHAM,s[3]); eq(bad,"line features",LRF_SIZE,s[8]);
        // The last member is a uint16_t; padding gives it the room of a uint32_t.
        s=walk(4,8,4,4,4,4);
        eq(bad,"line mode",LRS_MODE,s[2]); eq(bad,"line state",LRS_SIZE,s[6]);
        s=walk(4,8,4,8,4,8,8);
        eq(bad,"buffer view buffer",BVCI_BUFFER,s[3]); eq(bad,"buffer view format",BVCI_FORMAT,s[4]); eq(bad,"buffer view offset",BVCI_OFFSET,s[5]);
        eq(bad,"buffer view range",BVCI_RANGE,s[6]); eq(bad,"buffer view",BVCI_SIZE,s[7]);
        s=walk(4,8,4);
        eq(bad,"image flags",IMCI_FLAGS,s[2]);
        s=walk(4,8,4,4,4,4,4,4,4,4,4,4,4);
        eq(bad,"raster bias",PRS_BIAS,s[8]); eq(bad,"raster bias constant",PRS_BIAS_CONSTANT,s[9]); eq(bad,"raster bias slope",PRS_BIAS_SLOPE,s[11]);
        s=walk(4,8,4,4,4);
        eq(bad,"blend logic enable",PCB_LOGIC_ENABLE,s[3]); eq(bad,"blend logic op",PCB_LOGIC_OP,s[4]);
        s=walk(4,8,8,4,4,4,4,8,8,8);
        eq(bad,"write buffer info",WDS_BUFFER,s[8]); eq(bad,"write texel buffer",WDS_TEXELS,s[9]);
        s=walk(4,8,4,4);
        eq(bad,"memory barrier src",MB_SRC_ACCESS,s[2]); eq(bad,"memory barrier dst",MB_DST_ACCESS,s[3]); eq(bad,"memory barrier",MB_SIZE,s[4]);
        s=walk(8,8,8);
        eq(bad,"buffer copy dst",BC_DST,s[1]); eq(bad,"buffer copy bytes",BC_BYTES,s[2]); eq(bad,"buffer copy",BC_SIZE,s[3]);
        eq(bad,"buffer info offset",DBI_OFFSET,s[1]); eq(bad,"buffer info range",DBI_RANGE,s[2]); eq(bad,"buffer info",DBI_SIZE,s[3]);
        s=walk(4,4,4,4, 4,4,4, 4,4,4,4, 4,4,4, 4,4,4);
        eq(bad,"image copy src mip",IC_SRC_MIP,s[1]); eq(bad,"image copy src layers",IC_SRC_LAYERS,s[3]);
        eq(bad,"image copy src x",IC_SRC_X,s[4]); eq(bad,"image copy src y",IC_SRC_Y,s[5]);
        eq(bad,"image copy dst aspect",IC_DST_ASPECT,s[7]); eq(bad,"image copy dst mip",IC_DST_MIP,s[8]); eq(bad,"image copy dst layers",IC_DST_LAYERS,s[10]);
        eq(bad,"image copy dst x",IC_DST_X,s[11]); eq(bad,"image copy dst y",IC_DST_Y,s[12]);
        eq(bad,"image copy w",IC_W,s[14]); eq(bad,"image copy h",IC_H,s[15]); eq(bad,"image copy d",IC_D,s[16]); eq(bad,"image copy",IC_SIZE,s[17]);
        s=walk(4,4,4,4,4);
        eq(bad,"range base mip",ISR_BASE_MIP,s[1]); eq(bad,"range levels",ISR_LEVELS,s[2]); eq(bad,"range base layer",ISR_BASE_LAYER,s[3]);
        eq(bad,"range layers",ISR_LAYERS,s[4]); eq(bad,"range",ISR_SIZE,s[5]);
        s=walk(4,4,4,4,4,4);
        eq(bad,"clear attachment value",CA_VALUE,s[2]); eq(bad,"clear attachment",CA_SIZE,s[6]);
        eq(bad,"clear rect layers",CR_LAYERS,s[5]); eq(bad,"clear rect",CR_SIZE,s[6]);
        s=walk(4,4,4,4, 4,4,4, 4,4,4, 4,4,4,4, 4,4,4, 4,4,4);
        eq(bad,"blit src mip",IB_SRC_MIP,s[1]); eq(bad,"blit src layers",IB_SRC_LAYERS,s[3]); eq(bad,"blit src end",IB_SRC_END,s[7]);
        eq(bad,"blit dst aspect",IB_DST_ASPECT,s[10]); eq(bad,"blit dst layers",IB_DST_LAYERS,s[13]); eq(bad,"blit dst from",IB_DST_FROM,s[14]);
        eq(bad,"blit dst end",IB_DST_END,s[17]); eq(bad,"blit",IB_SIZE,s[20]);
        s=walk(4,8,4,4,4,4);
        eq(bad,"query pool type",QPCI_TYPE,s[3]); eq(bad,"query pool count",QPCI_COUNT,s[4]); eq(bad,"query pool",QPCI_SIZE,s[6]);
        eq(bad,"queue family timestamps",QF_TIMESTAMP_BITS,walk(4,4,4,4,4,4)[2]);
        return bad.isEmpty()?null:String.join(", ",bad);
    }
    private static void eq(List<String> bad,String what,int actual,int derived){
        if(actual!=derived)bad.add(what+"="+actual+" (C layout "+derived+")");
    }
}
