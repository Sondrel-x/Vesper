package vesper.engine.vulkan;

/** For tools/start-probe: what is in the window's image, and a device that says it is lost. */
public final class Eyes{
    private Eyes(){}
    public static void open(VulkanGpu gpu){gpu.swapchain.reading(true);}
    /** The picture shown last, 4 bytes each, topmost row first; null = none since the last call. */
    public static byte[] picture(VulkanGpu gpu){
        byte[] b=gpu.swapchain.read;
        gpu.swapchain.read=null;
        return b;
    }
    public static String mode(VulkanGpu gpu){return gpu.swapchain.mode();}
    public static void lose(VulkanGpu gpu){gpu.swapchain.pretendPresent=VkStructs.ERROR_DEVICE_LOST;}
}
