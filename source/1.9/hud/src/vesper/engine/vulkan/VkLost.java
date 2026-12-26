package vesper.engine.vulkan;

/**
 * VK_ERROR_DEVICE_LOST or VK_ERROR_SURFACE_LOST_KHR: every object of this presenter session is gone, but a new session
 * (new surface, device, swapchain) may work. RecoveringPresenter decides whether to try.
 */
public final class VkLost extends RuntimeException{
    /** Only the window's surface is gone: the device and everything on it still work (GpuSwapchain makes a new surface). */
    final boolean surfaceOnly;

    VkLost(String why){this(why,VkStructs.ERROR_DEVICE_LOST);}
    VkLost(String why,int result){
        super(why,null,false,false);
        surfaceOnly=result==VkStructs.ERROR_SURFACE_LOST;
    }

    /** The loss that ended in this exception, however often the game has wrapped it; null if it was something else. */
    public static VkLost in(Throwable t){
        for(int i=0;t!=null&&i<100;i++,t=t.getCause())if(t instanceof VkLost v)return v;
        return null;
    }

    /** Throws unless it is SUCCESS. Remembers nothing: code with a GpuContext calls its check or watched, which stop the device too. */
    static void check(int result,String what){
        if(result==VkStructs.SUCCESS)return;
        String why=what+" returned "+SwapchainPlan.result(result);
        throw lost(result)?new VkLost(why,result):new IllegalStateException(why);
    }
    /** For a question with yes or no as its answer. An error is a no, but not a loss: that is thrown. */
    static boolean yes(int result,int answer,String what){
        if(lost(result))check(result,what);
        return result==VkStructs.SUCCESS&&answer!=0;
    }
    static boolean lost(int result){return result==VkStructs.ERROR_DEVICE_LOST||result==VkStructs.ERROR_SURFACE_LOST;}
}
