package vesper.render.pace;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Vesper Render: precise frame cap. When Max Framerate is set below Unlimited, the game waits between frames with a
 * coarse timer, so frames arrive unevenly. Vesper keeps an exact cadence (see {@link PaceClock}) and reads input
 * right before the next frame starts, so the frame that follows uses the newest mouse and keyboard state.
 * Costs a little CPU on one core for the last fraction of a millisecond of each wait. No visual change.
 * Off when the FramePacer mod is installed (it does the same job). OPT-IN: -Dvesper.render.pace=on.
 * Measured (RTX 5060, core set, cap 144, 3 interleaved rounds each): avg 140 vs 140 FPS, 1% low 109 -> 112,
 * 0.1% low 74 -> 80: all within run-to-run noise, so it is not on by default.
 * Test hook: -Dvesper.render.pace.cap=144 sets Max Framerate in the game once a world is loaded (benchmarks only).
 */
public final class FramePacer{
    private FramePacer(){}
    public static final boolean ON=vesper.render.VesperRender.ON&&"on".equals(System.getProperty("vesper.render.pace"))
        &&!FabricLoader.getInstance().isModLoaded("framepacer");
    private static final PaceClock clock=new PaceClock(new PaceClock.Clock(){
        public long now(){return System.nanoTime();}
        // Event-aware wait like the game's own: input and window events are handled while waiting.
        public void sleep(long n){org.lwjgl.glfw.GLFW.glfwWaitEventsTimeout(n/1e9);}
        public void spin(){Thread.onSpinWait();}
    });
    /** Replaces RenderSystem.limitDisplayFPS. */
    public static void limit(int fps){
        clock.waitFrame(fps);
        org.lwjgl.glfw.GLFW.glfwPollEvents();
    }
    private static final int CAP=Integer.getInteger("vesper.render.pace.cap",0);private static boolean capped;
    /** Benchmark hook: apply the requested cap once a world is loaded. */
    public static void frame(){
        if(CAP<=0||capped)return;
        var mc=net.minecraft.class_310.method_1551();
        if(mc.field_1687==null)return;
        capped=true;
        mc.field_1690.method_42524().method_41748(CAP);
        System.out.println("Vesper Render pace test: Max Framerate set to "+CAP+", precise pacing "+(ON?"on":"off"));
    }
}
