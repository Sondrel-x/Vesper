package vesper.engine.vulkan;

/**
 * Compile-time constants for the Vulkan structs and enums vkterrain's TerrainScene writes by hand (64-bit layout, as
 * VkStructs). Constants only: TerrainLayout re-derives every offset from the C member lists without loading LWJGL.
 * Values from the Vulkan 1.0 specification.
 */
public final class TerrainStructs{
    private TerrainStructs(){}

    // VkStructureType
    public static final int ST_MEMORY_ALLOCATE_INFO=5, ST_BUFFER_CREATE_INFO=12, ST_IMAGE_CREATE_INFO=14,
            ST_SHADER_MODULE_CREATE_INFO=16, ST_PIPELINE_SHADER_STAGE=18, ST_PIPELINE_VERTEX_INPUT=19,
            ST_PIPELINE_INPUT_ASSEMBLY=20, ST_PIPELINE_VIEWPORT=22, ST_PIPELINE_RASTERIZATION=23,
            ST_PIPELINE_MULTISAMPLE=24, ST_PIPELINE_DEPTH_STENCIL=25, ST_PIPELINE_COLOR_BLEND=26, ST_PIPELINE_DYNAMIC=27,
            ST_GRAPHICS_PIPELINE_CREATE_INFO=28, ST_PIPELINE_LAYOUT_CREATE_INFO=30, ST_SAMPLER_CREATE_INFO=31,
            ST_DESCRIPTOR_SET_LAYOUT_CREATE_INFO=32, ST_DESCRIPTOR_POOL_CREATE_INFO=33, ST_DESCRIPTOR_SET_ALLOCATE_INFO=34,
            ST_WRITE_DESCRIPTOR_SET=35, ST_IMAGE_MEMORY_BARRIER=45;

    // Formats
    public static final int FORMAT_R8G8B8A8_UNORM=37, FORMAT_R16G16_UNORM=77, FORMAT_R32_SFLOAT=100, FORMAT_R32G32_SFLOAT=103,
            FORMAT_R32G32B32_SFLOAT=106, FORMAT_D16_UNORM=124, FORMAT_X8_D24_UNORM=125, FORMAT_D32_SFLOAT=126;
    public static final int FEATURE_DEPTH_STENCIL_ATTACHMENT=0x200;
    // Image layouts / usage / aspects
    public static final int LAYOUT_DEPTH_ATTACHMENT=3, LAYOUT_SHADER_READ_ONLY=5, LAYOUT_TRANSFER_DST=7;
    public static final int IMAGE_USAGE_TRANSFER_DST=0x2, IMAGE_USAGE_SAMPLED=0x4, IMAGE_USAGE_DEPTH_ATTACHMENT=0x20;
    public static final int ASPECT_DEPTH=0x2, IMAGE_TYPE_2D=1, TILING_OPTIMAL=0;
    // Buffers / memory
    public static final int BUFFER_USAGE_TRANSFER_SRC=0x1, BUFFER_USAGE_INDEX=0x40, BUFFER_USAGE_VERTEX=0x80,
            BUFFER_USAGE_INDIRECT=0x100;
    public static final int MEMORY_DEVICE_LOCAL=0x1, MEMORY_HOST_VISIBLE=0x2, MEMORY_HOST_COHERENT=0x4;
    public static final long WHOLE_SIZE=-1L;
    // Pipeline stages / access
    public static final int STAGE_TOP_OF_PIPE=0x1, STAGE_VERTEX_SHADER=0x8, STAGE_FRAGMENT_SHADER=0x80, STAGE_EARLY_FRAGMENT_TESTS=0x100,
            STAGE_LATE_FRAGMENT_TESTS=0x200, STAGE_TRANSFER=0x1000;
    public static final int ACCESS_SHADER_READ=0x20, ACCESS_DEPTH_READ=0x200, ACCESS_DEPTH_WRITE=0x400,
            ACCESS_TRANSFER_WRITE=0x1000;
    public static final int QUEUE_FAMILY_IGNORED=-1;
    // Shaders / pipeline state
    public static final int SHADER_STAGE_VERTEX=0x1, SHADER_STAGE_FRAGMENT=0x10;
    public static final int TOPOLOGY_TRIANGLE_LIST=3, POLYGON_FILL=0, CULL_NONE=0, CULL_BACK=2, FRONT_CCW=0;
    public static final int COMPARE_LESS_OR_EQUAL=3, BLEND_ZERO=0, BLEND_ONE=1, BLEND_SRC_ALPHA=6,
            BLEND_ONE_MINUS_SRC_ALPHA=7, BLEND_OP_ADD=0, COLOR_RGBA=0xF;
    public static final int DYNAMIC_VIEWPORT=0, DYNAMIC_SCISSOR=1, INPUT_RATE_VERTEX=0, INPUT_RATE_INSTANCE=1, INDEX_UINT32=1;
    public static final int DESCRIPTOR_COMBINED_IMAGE_SAMPLER=1;
    public static final int FILTER_NEAREST=0, FILTER_LINEAR=1, MIPMAP_LINEAR=1, ADDRESS_CLAMP_TO_EDGE=2;

    // VkPhysicalDeviceFeatures: 55 VkBool32 members
    public static final int FEATURES_SIZE=55*4, FEATURE_MULTI_DRAW_INDIRECT=9*4, FEATURE_DRAW_INDIRECT_FIRST_INSTANCE=10*4,
            FEATURE_SAMPLER_ANISOTROPY=19*4;
    // VkPhysicalDeviceMemoryProperties: count, VkMemoryType[32]{flags, heap}, count, VkMemoryHeap[16]{size, flags}
    public static final int MEMPROPS_SIZE=520, MEMPROPS_TYPE_COUNT=0, MEMPROPS_TYPES=4, MEMTYPE_SIZE=8, MEMTYPE_FLAGS=0;
    // VkFormatProperties
    public static final int FORMAT_PROPS_SIZE=12, FORMAT_PROPS_OPTIMAL=4;
    // VkMemoryRequirements
    public static final int MEMREQ_SIZE=24, MEMREQ_BYTES=0, MEMREQ_ALIGNMENT=8, MEMREQ_TYPE_BITS=16;
    // VkMemoryAllocateInfo
    public static final int MAI_SIZE=32, MAI_BYTES=16, MAI_TYPE=24;
    // VkBufferCreateInfo
    public static final int BCI_SIZE=56, BCI_FLAGS=16, BCI_BYTES=24, BCI_USAGE=32, BCI_SHARING=36;
    // VkImageCreateInfo
    public static final int IMCI_SIZE=88, IMCI_TYPE=20, IMCI_FORMAT=24, IMCI_W=28, IMCI_H=32, IMCI_D=36, IMCI_MIPS=40,
            IMCI_LAYERS=44, IMCI_SAMPLES=48, IMCI_TILING=52, IMCI_USAGE=56, IMCI_SHARING=60, IMCI_INITIAL=80;
    // VkShaderModuleCreateInfo
    public static final int SMCI_SIZE=40, SMCI_CODE_SIZE=24, SMCI_CODE=32;
    // VkPipelineShaderStageCreateInfo
    public static final int PSS_SIZE=48, PSS_STAGE=20, PSS_MODULE=24, PSS_NAME=32;
    // VkVertexInputBindingDescription / VkVertexInputAttributeDescription
    public static final int VIB_SIZE=12, VIB_BINDING=0, VIB_STRIDE=4, VIB_RATE=8;
    public static final int VIA_SIZE=16, VIA_LOCATION=0, VIA_BINDING=4, VIA_FORMAT=8, VIA_OFFSET=12;
    // VkPipelineVertexInputStateCreateInfo
    public static final int PVI_SIZE=48, PVI_BINDING_COUNT=20, PVI_BINDINGS=24, PVI_ATTRIBUTE_COUNT=32, PVI_ATTRIBUTES=40;
    // VkPipelineInputAssemblyStateCreateInfo
    public static final int PIA_SIZE=32, PIA_TOPOLOGY=20;
    // VkPipelineViewportStateCreateInfo
    public static final int PVS_SIZE=48, PVS_VIEWPORT_COUNT=20, PVS_SCISSOR_COUNT=32;
    // VkPipelineRasterizationStateCreateInfo
    public static final int PRS_SIZE=64, PRS_POLYGON=28, PRS_CULL=32, PRS_FRONT=36, PRS_LINE_WIDTH=56;
    // VkPipelineMultisampleStateCreateInfo
    public static final int PMS_SIZE=48, PMS_SAMPLES=20;
    // VkPipelineDepthStencilStateCreateInfo (two 28-byte VkStencilOpState)
    public static final int PDS_SIZE=104, PDS_TEST=20, PDS_WRITE=24, PDS_COMPARE=28, PDS_MAX_BOUNDS=100;
    // VkPipelineColorBlendAttachmentState
    public static final int PCBA_SIZE=32, PCBA_ENABLE=0, PCBA_SRC_COLOR=4, PCBA_DST_COLOR=8, PCBA_COLOR_OP=12,
            PCBA_SRC_ALPHA=16, PCBA_DST_ALPHA=20, PCBA_ALPHA_OP=24, PCBA_WRITE_MASK=28;
    // VkPipelineColorBlendStateCreateInfo
    public static final int PCB_SIZE=56, PCB_ATTACHMENT_COUNT=28, PCB_ATTACHMENTS=32;
    // VkPipelineDynamicStateCreateInfo
    public static final int PDY_SIZE=32, PDY_COUNT=20, PDY_STATES=24;
    // VkGraphicsPipelineCreateInfo
    public static final int GPCI_SIZE=144, GPCI_STAGE_COUNT=20, GPCI_STAGES=24, GPCI_VERTEX_INPUT=32,
            GPCI_INPUT_ASSEMBLY=40, GPCI_VIEWPORT=56, GPCI_RASTERIZATION=64, GPCI_MULTISAMPLE=72, GPCI_DEPTH_STENCIL=80,
            GPCI_COLOR_BLEND=88, GPCI_DYNAMIC=96, GPCI_LAYOUT=104, GPCI_RENDER_PASS=112, GPCI_SUBPASS=120,
            GPCI_BASE_INDEX=136;
    // VkPushConstantRange
    public static final int PCR_SIZE=12, PCR_STAGES=0, PCR_OFFSET=4, PCR_BYTES=8;
    // VkPipelineLayoutCreateInfo
    public static final int PLCI_SIZE=48, PLCI_SET_COUNT=20, PLCI_SETS=24, PLCI_RANGE_COUNT=32, PLCI_RANGES=40;
    // VkDescriptorSetLayoutBinding / VkDescriptorSetLayoutCreateInfo
    public static final int DSLB_SIZE=24, DSLB_BINDING=0, DSLB_TYPE=4, DSLB_COUNT=8, DSLB_STAGES=12;
    public static final int DSLCI_SIZE=32, DSLCI_COUNT=20, DSLCI_BINDINGS=24;
    // VkDescriptorPoolSize / VkDescriptorPoolCreateInfo / VkDescriptorSetAllocateInfo
    public static final int DPS_SIZE=8, DPS_TYPE=0, DPS_COUNT=4;
    public static final int DPCI_SIZE=40, DPCI_MAX_SETS=20, DPCI_SIZE_COUNT=24, DPCI_SIZES=32;
    public static final int DSAI_SIZE=40, DSAI_POOL=16, DSAI_COUNT=24, DSAI_LAYOUTS=32;
    // VkDescriptorImageInfo / VkWriteDescriptorSet
    public static final int DII_SIZE=24, DII_SAMPLER=0, DII_VIEW=8, DII_LAYOUT=16;
    public static final int WDS_SIZE=64, WDS_SET=16, WDS_BINDING=24, WDS_ARRAY=28, WDS_COUNT=32, WDS_TYPE=36, WDS_IMAGE=40;
    // VkSamplerCreateInfo
    public static final int SCI2_SIZE=80, SCI2_MAG=20, SCI2_MIN=24, SCI2_MIPMAP=28, SCI2_U=32, SCI2_V=36, SCI2_W=40,
            SCI2_ANISOTROPY=48, SCI2_MAX_ANISOTROPY=52, SCI2_MIN_LOD=64, SCI2_MAX_LOD=68;
    // VkBufferImageCopy
    public static final int BIC_SIZE=56, BIC_OFFSET=0, BIC_ROW=8, BIC_HEIGHT=12, BIC_ASPECT=16, BIC_MIP=20,
            BIC_LAYER=24, BIC_LAYERS=28, BIC_X=32, BIC_Y=36, BIC_W=44, BIC_H=48, BIC_D=52;
    // VkImageMemoryBarrier
    public static final int IMB_SIZE=72, IMB_SRC_ACCESS=16, IMB_DST_ACCESS=20, IMB_OLD=24, IMB_NEW=28, IMB_SRC_QF=32,
            IMB_DST_QF=36, IMB_IMAGE=40, IMB_ASPECT=48, IMB_BASE_MIP=52, IMB_LEVELS=56, IMB_BASE_LAYER=60, IMB_LAYERS=64;
    // VkViewport / VkRect2D
    public static final int VIEWPORT_SIZE=24, RECT_SIZE=16;
    // VkDrawIndexedIndirectCommand
    public static final int COMMAND_BYTES=20;
}
