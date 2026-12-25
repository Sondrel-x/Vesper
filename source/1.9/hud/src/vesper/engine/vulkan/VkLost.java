package vesper.engine.vulkan;

/**
 * VK_ERROR_DEVICE_LOST or VK_ERROR_SURFACE_LOST_KHR: every object of this presenter session is gone, but a new session
 * (new surface, device, swapchain) may work. RecoveringPresenter decides whether to try.
 */
final class VkLost extends RuntimeException{
    /** Only the window's surface is gone: the device and everything on it still work (GpuSwapchain makes a new surface). */
    final boolean surfaceOnly;

    VkLost(String why){this(why,VkStructs.ERROR_DEVICE_LOST);}
    VkLost(String why,int result){
        super(why,null,false,false);
        surfaceOnly=result==VkStructs.ERROR_SURFACE_LOST;
    }

    static boolean lost(int result){return result==VkStructs.ERROR_DEVICE_LOST||result==VkStructs.ERROR_SURFACE_LOST;}
}
