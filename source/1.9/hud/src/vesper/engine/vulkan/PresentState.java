package vesper.engine.vulkan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicLong;

/**
 * State shared by the main thread (owns the GLFW test window) and the presenter thread (owns every Vulkan object).
 * Control flows main -> presenter (stop, close request, window size); counters flow presenter -> report. Plain Java so
 * the unit check can drive it. The presenter never calls GLFW window functions: the main thread copies the close flag
 * and framebuffer size here every game frame, so no GLFW call can race glfwTerminate at exit.
 */
public final class PresentState{
    public static final String STARTING="starting", RUNNING="running", STOPPED="stopped", FAILED="failed",
            RECOVERING="recovering";

    // main thread -> presenter
    public final AtomicBoolean stop=new AtomicBoolean();
    public volatile boolean closeRequested;
    public volatile int windowWidth, windowHeight;

    /**
     * Held by the presenter around every piece of work that touches the window's VkSurface or its swapchain (setup,
     * each frame, teardown). Once surfaceRevoked is set the presenter makes no further surface/swapchain call; so when
     * the main thread has set it and then taken this lock once, the GLFW window can be destroyed safely even though the
     * presenter thread is still alive.
     */
    public final ReentrantLock surfaceLock=new ReentrantLock();
    public volatile boolean surfaceRevoked;

    // presenter -> report
    public final AtomicLong framesPresented=new AtomicLong();
    public final AtomicLong swapchainRecreates=new AtomicLong();
    public final AtomicLong acquireTimeouts=new AtomicLong();
    /** Sessions ended by a lost device or surface (RecoveringPresenter), and new sessions that presented again. */
    public final AtomicLong losses=new AtomicLong(), recoveries=new AtomicLong();
    public volatile String lastLoss;
    public volatile String status=STARTING;
    public volatile String gpu="", gpuType="", presentMode="", presentModeRequested="", format="", validation="off";
    public volatile List<String> presentModes=List.of();
    public volatile int queueFamily=-1, swapchainImages, width, height;
    public volatile long setupNs;
    public volatile String failure, teardown="pending";
    public volatile boolean done;

    public PresentState(int width,int height){windowWidth=width;windowHeight=height;}

    /** Presenter thread: a session is set up and starts presenting (after a loss: a recovery that worked). */
    public void running(){
        if(RECOVERING.equals(status))recoveries.incrementAndGet();
        status=RUNNING;
    }

    /** Records the first failure only (later ones are consequences). */
    public void fail(String why){
        if(failure==null)failure=why;
        status=FAILED;
    }

    public boolean shouldStop(){return stop.get()||closeRequested||surfaceRevoked;}

    /**
     * Main thread, at exit, when the presenter has not finished: forbids any further surface work and waits up to
     * timeoutMs for the presenter to be outside it. True when the window may be destroyed now; false when the presenter
     * is stuck inside a Vulkan call on the surface (the window must then be left alone). An interrupt does not cut the
     * wait short; the thread's interrupt status is restored afterwards.
     */
    public boolean revokeSurface(long timeoutMs){
        surfaceRevoked=true;
        long deadline=System.nanoTime()+Math.max(0,timeoutMs)*1_000_000L;
        boolean interrupted=false;
        try{
            while(true){
                long left=deadline-System.nanoTime();
                try{
                    if(surfaceLock.tryLock(Math.max(0,left),TimeUnit.NANOSECONDS)){
                        surfaceLock.unlock();
                        return true;
                    }
                    return false;
                }catch(InterruptedException e){
                    interrupted=true;
                }
            }
        }finally{
            if(interrupted)Thread.currentThread().interrupt();
        }
    }

    public void json(JsonObject o){
        o.addProperty("status",status);
        o.addProperty("gpu",gpu);
        o.addProperty("gpuType",gpuType);
        o.addProperty("queueFamily",queueFamily);
        o.addProperty("presentMode",presentMode);
        o.addProperty("presentModeRequested",presentModeRequested);
        JsonArray modes=new JsonArray();
        presentModes.forEach(modes::add);
        o.add("presentModesAvailable",modes);
        o.addProperty("framesInFlight",SwapchainPlan.FRAMES_IN_FLIGHT);
        o.addProperty("framesPresented",framesPresented.get());
        o.addProperty("swapchainRecreates",swapchainRecreates.get());
        o.addProperty("acquireTimeouts",acquireTimeouts.get());
        o.addProperty("losses",losses.get());
        o.addProperty("recoveries",recoveries.get());
        if(lastLoss!=null)o.addProperty("lastLoss",lastLoss);
        o.addProperty("swapchainImages",swapchainImages);
        o.addProperty("extent",width+"x"+height);
        o.addProperty("format",format);
        o.addProperty("validation",validation);
        o.addProperty("setupMs",setupNs/1e6);
        o.addProperty("teardown",teardown);
        o.addProperty("surfaceRevoked",surfaceRevoked);
        if(failure!=null)o.addProperty("failure",failure);
    }
}
