package vesper.engine.vulkan;

/**
 * Compile-time constants for the Vulkan structs, enums and results VkPresenter writes by hand (64-bit layout: 8-byte
 * pointers, handles and VkDeviceSize; 4-byte uint32/VkBool32/enums/float). Constants only, so javac inlines them and
 * the unit check (VkPresenterLayout) never loads LWJGL. Offsets follow the C declaration order in the Vulkan spec.
 */
public final class VkStructs{
    private VkStructs(){}

    // VkResult
    public static final int SUCCESS=0, NOT_READY=1, TIMEOUT=2, INCOMPLETE=5, SUBOPTIMAL=1000001003,
            ERROR_OUT_OF_DATE=-1000001004, ERROR_SURFACE_LOST=-1000000000, ERROR_DEVICE_LOST=-4;

    // VkStructureType
    public static final int ST_APPLICATION_INFO=0, ST_INSTANCE_CREATE_INFO=1, ST_DEVICE_QUEUE_CREATE_INFO=2,
            ST_DEVICE_CREATE_INFO=3, ST_SUBMIT_INFO=4, ST_FENCE_CREATE_INFO=8, ST_SEMAPHORE_CREATE_INFO=9,
            ST_IMAGE_VIEW_CREATE_INFO=15, ST_FRAMEBUFFER_CREATE_INFO=37, ST_RENDER_PASS_CREATE_INFO=38,
            ST_COMMAND_POOL_CREATE_INFO=39, ST_COMMAND_BUFFER_ALLOCATE_INFO=40, ST_COMMAND_BUFFER_BEGIN_INFO=42,
            ST_RENDER_PASS_BEGIN_INFO=43, ST_SWAPCHAIN_CREATE_INFO=1000001000, ST_PRESENT_INFO=1000001001;

    // Enums and flags
    public static final int QUEUE_GRAPHICS=0x1, IMAGE_USAGE_COLOR_ATTACHMENT=0x10, SHARING_EXCLUSIVE=0,
            IMAGE_VIEW_2D=1, ASPECT_COLOR=0x1, SAMPLES_1=0x1, LOAD_OP_CLEAR=1, LOAD_OP_DONT_CARE=2, STORE_OP_STORE=0,
            STORE_OP_DONT_CARE=1, LAYOUT_UNDEFINED=0, LAYOUT_COLOR_ATTACHMENT=2, LAYOUT_PRESENT_SRC=1000001002,
            BIND_POINT_GRAPHICS=0, SUBPASS_EXTERNAL=-1, STAGE_COLOR_ATTACHMENT_OUTPUT=0x400,
            ACCESS_COLOR_ATTACHMENT_WRITE=0x100, POOL_RESET_COMMAND_BUFFER=0x2, CB_LEVEL_PRIMARY=0,
            CB_USAGE_ONE_TIME_SUBMIT=0x1, SUBPASS_CONTENTS_INLINE=0, FENCE_SIGNALED=0x1, VK_TRUE=1;
    public static final String SWAPCHAIN_EXT="VK_KHR_swapchain", PORTABILITY_SUBSET_EXT="VK_KHR_portability_subset",
            PORTABILITY_ENUMERATION_EXT="VK_KHR_portability_enumeration", VALIDATION_LAYER="VK_LAYER_KHRONOS_validation";
    public static final int CREATE_ENUMERATE_PORTABILITY=0x1;

    // VkApplicationInfo / VkInstanceCreateInfo (VkNative has the same head; layers added here)
    public static final int APP_SIZE=48, APP_NAME=16, APP_VERSION=24, APP_ENGINE=32, APP_ENGINE_VERSION=40, APP_API=44;
    public static final int ICI_SIZE=64, ICI_FLAGS=16, ICI_APP=24, ICI_LAYER_COUNT=32, ICI_LAYERS=40, ICI_EXT_COUNT=48, ICI_EXTS=56;
    // VkLayerProperties: char layerName[256]; uint32 specVersion; uint32 implementationVersion; char description[256]
    public static final int LAYER_SIZE=520, EXT_SIZE=260, NAME_MAX=256;
    // VkPhysicalDeviceProperties head (full struct is 824 bytes)
    public static final int PROPS_SIZE=1024, P_API=0, P_TYPE=16, P_NAME=20;
    // VkQueueFamilyProperties: queueFlags, queueCount, timestampValidBits, VkExtent3D
    public static final int QF_SIZE=24, QF_FLAGS=0, QF_COUNT=4;
    // VkDeviceQueueCreateInfo
    public static final int DQCI_SIZE=40, DQCI_FAMILY=20, DQCI_COUNT=24, DQCI_PRIORITIES=32;
    // VkDeviceCreateInfo
    public static final int DCI_SIZE=72, DCI_QUEUE_COUNT=20, DCI_QUEUES=24, DCI_LAYER_COUNT=32, DCI_LAYERS=40,
            DCI_EXT_COUNT=48, DCI_EXTS=56, DCI_FEATURES=64;
    // VkSurfaceCapabilitiesKHR
    public static final int CAPS_SIZE=52, CAPS_MIN_IMAGES=0, CAPS_MAX_IMAGES=4, CAPS_CUR_W=8, CAPS_CUR_H=12,
            CAPS_MIN_W=16, CAPS_MIN_H=20, CAPS_MAX_W=24, CAPS_MAX_H=28, CAPS_TRANSFORMS=36, CAPS_CUR_TRANSFORM=40,
            CAPS_COMPOSITE=44, CAPS_USAGE=48;
    // VkSurfaceFormatKHR
    public static final int SF_SIZE=8, SF_FORMAT=0, SF_COLOR_SPACE=4;
    // VkSwapchainCreateInfoKHR
    public static final int SCI_SIZE=104, SCI_SURFACE=24, SCI_MIN_IMAGES=32, SCI_FORMAT=36, SCI_COLOR_SPACE=40,
            SCI_W=44, SCI_H=48, SCI_LAYERS=52, SCI_USAGE=56, SCI_SHARING=60, SCI_QF_COUNT=64, SCI_QF=72,
            SCI_TRANSFORM=80, SCI_COMPOSITE=84, SCI_PRESENT_MODE=88, SCI_CLIPPED=92, SCI_OLD=96;
    // VkImageViewCreateInfo (components identity = 0)
    public static final int IVCI_SIZE=80, IVCI_IMAGE=24, IVCI_TYPE=32, IVCI_FORMAT=36, IVCI_COMPONENTS=40,
            IVCI_ASPECT=56, IVCI_BASE_MIP=60, IVCI_LEVELS=64, IVCI_BASE_LAYER=68, IVCI_LAYER_COUNT=72;
    // VkAttachmentDescription
    public static final int AD_SIZE=36, AD_FORMAT=4, AD_SAMPLES=8, AD_LOAD=12, AD_STORE=16, AD_STENCIL_LOAD=20,
            AD_STENCIL_STORE=24, AD_INITIAL=28, AD_FINAL=32;
    // VkAttachmentReference
    public static final int AR_SIZE=8, AR_ATTACHMENT=0, AR_LAYOUT=4;
    // VkSubpassDescription
    public static final int SD_SIZE=72, SD_BIND_POINT=4, SD_INPUT_COUNT=8, SD_INPUTS=16, SD_COLOR_COUNT=24,
            SD_COLORS=32, SD_RESOLVE=40, SD_DEPTH=48, SD_PRESERVE_COUNT=56, SD_PRESERVE=64;
    // VkSubpassDependency
    public static final int DEP_SIZE=28, DEP_SRC=0, DEP_DST=4, DEP_SRC_STAGE=8, DEP_DST_STAGE=12, DEP_SRC_ACCESS=16,
            DEP_DST_ACCESS=20, DEP_FLAGS=24;
    // VkRenderPassCreateInfo
    public static final int RPCI_SIZE=64, RPCI_ATTACHMENT_COUNT=20, RPCI_ATTACHMENTS=24, RPCI_SUBPASS_COUNT=32,
            RPCI_SUBPASSES=40, RPCI_DEP_COUNT=48, RPCI_DEPS=56;
    // VkFramebufferCreateInfo
    public static final int FBCI_SIZE=64, FBCI_RENDER_PASS=24, FBCI_ATTACHMENT_COUNT=32, FBCI_ATTACHMENTS=40,
            FBCI_W=48, FBCI_H=52, FBCI_LAYERS=56;
    // VkCommandPoolCreateInfo
    public static final int CPCI_SIZE=24, CPCI_FLAGS=16, CPCI_FAMILY=20;
    // VkCommandBufferAllocateInfo
    public static final int CBAI_SIZE=32, CBAI_POOL=16, CBAI_LEVEL=24, CBAI_COUNT=28;
    // VkCommandBufferBeginInfo
    public static final int CBBI_SIZE=32, CBBI_FLAGS=16, CBBI_INHERITANCE=24;
    // VkRenderPassBeginInfo (renderArea = VkRect2D{VkOffset2D, VkExtent2D})
    public static final int RPBI_SIZE=64, RPBI_RENDER_PASS=16, RPBI_FRAMEBUFFER=24, RPBI_X=32, RPBI_Y=36, RPBI_W=40,
            RPBI_H=44, RPBI_CLEAR_COUNT=48, RPBI_CLEARS=56;
    // VkClearValue (union; float32[4] color)
    public static final int CLEAR_SIZE=16;
    // VkSemaphoreCreateInfo / VkFenceCreateInfo: sType, pNext, flags
    public static final int SYNC_CI_SIZE=24, SYNC_CI_FLAGS=16;
    // VkSubmitInfo
    public static final int SUBMIT_SIZE=72, SUBMIT_WAIT_COUNT=16, SUBMIT_WAITS=24, SUBMIT_WAIT_STAGES=32,
            SUBMIT_CB_COUNT=40, SUBMIT_CBS=48, SUBMIT_SIGNAL_COUNT=56, SUBMIT_SIGNALS=64;
    // VkPresentInfoKHR
    public static final int PRESENT_SIZE=64, PRESENT_WAIT_COUNT=16, PRESENT_WAITS=24, PRESENT_SWAPCHAIN_COUNT=32,
            PRESENT_SWAPCHAINS=40, PRESENT_INDICES=48, PRESENT_RESULTS=56;
}
