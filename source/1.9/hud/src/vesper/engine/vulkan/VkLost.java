package vesper.engine.vulkan;

/**
 * VK_ERROR_DEVICE_LOST or VK_ERROR_SURFACE_LOST_KHR: every object of this presenter session is gone, but a new session
 * (new surface, device, swapchain) may work. RecoveringPresenter decides whether to try.
 */
final class VkLost extends RuntimeException{
    VkLost(String why){super(why,null,false,false);}

    static boolean lost(int result){return result==VkStructs.ERROR_DEVICE_LOST||result==VkStructs.ERROR_SURFACE_LOST;}
}
