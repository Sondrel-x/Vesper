package vesper.engine.vulkan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * State shared by the main thread (owns the GLFW test window) and the presenter thread (owns every Vulkan object).
 * Control flows main -> presenter (stop, close request, window size); counters flow presenter -> report. Plain Java so
 * the unit check can drive it. The presenter never calls GLFW window functions: the main thread copies the close flag
 * and framebuffer size here every game frame, so no GLFW call can race glfwTerminate at exit.
 */
public final class PresentState{
    public static final String STARTING="starting", RUNNING="running", STOPPED="stopped", FAILED="failed";

    // main thread -> presenter
    public final AtomicBoolean stop=new AtomicBoolean();
    public volatile boolean closeRequested;
    public volatile int windowWidth, windowHeight;

    // presenter -> report
    public final AtomicLong framesPresented=new AtomicLong();
    public final AtomicLong swapchainRecreates=new AtomicLong();
    public final AtomicLong acquireTimeouts=new AtomicLong();
    public volatile String status=STARTING;
    public volatile String gpu="", gpuType="", presentMode="", presentModeRequested="", format="", validation="off";
    public volatile List<String> presentModes=List.of();
    public volatile int queueFamily=-1, swapchainImages, width, height;
    public volatile long setupNs;
    public volatile String failure, teardown="pending";
    public volatile boolean done;

    public PresentState(int width,int height){windowWidth=width;windowHeight=height;}

    /** Records the first failure only (later ones are consequences). */
    public void fail(String why){
        if(failure==null)failure=why;
        status=FAILED;
    }

    public boolean shouldStop(){return stop.get()||closeRequested;}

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
        o.addProperty("swapchainImages",swapchainImages);
        o.addProperty("extent",width+"x"+height);
        o.addProperty("format",format);
        o.addProperty("validation",validation);
        o.addProperty("setupMs",setupNs/1e6);
        o.addProperty("teardown",teardown);
        if(failure!=null)o.addProperty("failure",failure);
    }
}
