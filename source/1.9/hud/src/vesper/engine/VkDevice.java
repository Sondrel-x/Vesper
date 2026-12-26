package vesper.engine;

import com.google.gson.JsonObject;
import java.util.concurrent.atomic.AtomicBoolean;
import vesper.engine.vulkan.GlfwHost;
import vesper.engine.vulkan.PresentState;
import vesper.engine.vulkan.RecoveringPresenter;
import vesper.engine.vulkan.SwapchainPlan;
import vesper.engine.vulkan.TestWindowHost;
import vesper.engine.vulkan.VkPresenter;

/**
 * vkdevice (M16 Vulkan V1): a native Vulkan logical device, swapchain and cleared, presented frames in a separate test
 * window. Minecraft's GL window is never touched: right after WindowProvider.createWindow returns, the main thread
 * opens a small GLFW window without a client API (no GL context, no focus) and starts a daemon presenter thread
 * (VkPresenter) that owns every Vulkan object. Each game frame (Window.swapBuffers HEAD) the main thread forwards the
 * test window's size and close button to the presenter and destroys the window once the presenter has finished; at
 * Window.close HEAD (before glfwTerminate) it stops the presenter, waits up to closeTimeoutMs for its teardown, then
 * destroys the window; a presenter still running by then has its surface revoked first (see stop()), so GLFW never
 * destroys the window while the presenter can still touch its VkSurface.
 *
 * Off by default, test only. Properties: vesper.vkdevice.presentMode = fifo (default) | mailbox | immediate |
 * lowlatency (mailbox, else immediate, else fifo); vesper.vkdevice.validation = true enables VK_LAYER_KHRONOS_validation
 * when installed (the layer logs to stdout); vesper.vkdevice.maxFps (default 60, 0 = uncapped) caps the test window
 * so MAILBOX/IMMEDIATE cannot spin the GPU against the game; vesper.vkdevice.gpu = physical device index (default auto);
 * vesper.vkdevice.recoveries (default 3) = new sessions per minute after a lost device or surface (RecoveringPresenter);
 * vesper.vkdevice.simulateLoss = N pretends one loss after N frames (test only).
 *
 * Engaged only when the window hook ran, the window and presenter started, at least one frame was presented and
 * nothing failed. Counters: framesPresented, presentMode, swapchainRecreates (and the rest of PresentState).
 */
public final class VkDevice{
    public static final String ID="vkdevice";
    static final String WINDOW_MIXIN="vesper.engine.mixin.vkdevice.WindowMixin";
    static final String FRAME_MIXIN="vesper.engine.mixin.vkdevice.FrameMixin";
    static final int WIDTH=480, HEIGHT=270;
    static final String TITLE="Vesper engine Vulkan test window (vkdevice)";
    static final VkDevice LIVE=new VkDevice(Long.getLong("vesper.vkdevice.closeTimeoutMs",3000L));

    /** Builds the presenter for a freshly created window (VkPresenter live, a fake in the unit check). */
    interface Presenters{Runnable create(long window,TestWindowHost host,PresentState state);}

    final long joinMs;
    private final AtomicBoolean started=new AtomicBoolean();
    volatile boolean hooked, frameHooked, closeTimedOut;
    volatile String failure;
    volatile String windowStatus="none";
    volatile PresentState state;
    private TestWindowHost host;
    private long window;
    private Thread thread;
    private boolean logged;
    private final int[] fw=new int[1], fh=new int[1];

    VkDevice(long joinMs){this.joinMs=Math.max(1,joinMs);}

    // ---- mixin entry points (main thread); never throw into Minecraft ----
    public static void afterWindow(){
        try{LIVE.start(new GlfwHost(),VkDevice::livePresenter);}catch(RuntimeException|LinkageError e){LIVE.fault("start",e);}
    }
    public static void frame(){
        try{LIVE.tick();}catch(RuntimeException|LinkageError e){LIVE.fault("frame",e);}
    }
    public static void close(){
        try{LIVE.stop();}catch(RuntimeException|LinkageError e){LIVE.fault("close",e);}
    }

    static Runnable livePresenter(long window,TestWindowHost host,PresentState state){
        long extensions=host.function("glfwGetRequiredInstanceExtensions"), surface=host.function("glfwCreateWindowSurface");
        if(extensions==0||surface==0)return ()->{
            state.fail("GLFW library has no Vulkan surface functions");
            state.teardown="nothing created";
            state.done=true;
        };
        return RecoveringPresenter.live(state,attempt->new VkPresenter(window,extensions,surface,options(),state)::session);
    }

    static VkPresenter.Options options(){
        return new VkPresenter.Options(SwapchainPlan.preference(System.getProperty("vesper.vkdevice.presentMode")),
                Boolean.getBoolean("vesper.vkdevice.validation"),Integer.getInteger("vesper.vkdevice.maxFps",60),
                Integer.getInteger("vesper.vkdevice.gpu",-1),Long.getLong("vesper.vkdevice.simulateLoss",0L));
    }

    void fault(String where,Throwable e){
        if(failure==null)failure="vkdevice "+where+" fault: "+e;
    }

    /** Opens the test window and starts the presenter, once. */
    void start(TestWindowHost host,Presenters presenters){
        if(!started.compareAndSet(false,true))return;
        hooked=true;
        this.host=host;
        long w=host.create(WIDTH,HEIGHT,TITLE);
        if(w==0){
            failure="test window creation failed (glfwCreateWindow with GLFW_NO_API)";
            return;
        }
        window=w;
        windowStatus="open";
        PresentState s=new PresentState(WIDTH,HEIGHT);
        host.framebufferSize(w,fw,fh);
        s.windowWidth=fw[0];
        s.windowHeight=fh[0];
        state=s;
        try{
            Thread t=new Thread(presenters.create(w,host,s),"Vesper vkdevice presenter");
            t.setDaemon(true);
            t.start();
            thread=t;
        }catch(RuntimeException|LinkageError e){
            // No presenter thread: nothing holds a surface, so the window can go now.
            s.fail("presenter did not start: "+e);
            s.teardown="nothing created";
            s.done=true;
            destroyWindow();
            return;
        }
        System.out.println("Vesper engine: vkdevice "+host.label()+" open, presenter started");
    }

    /** Every game frame: forward close/size to the presenter; destroy the window once the presenter has finished. */
    void tick(){
        frameHooked=true;
        PresentState s=state;
        if(window==0||s==null)return;
        if(s.done){
            destroyWindow();
            logOnce(s);
            return;
        }
        if(host.closeRequested(window))s.closeRequested=true;
        host.framebufferSize(window,fw,fh);
        s.windowWidth=fw[0];
        s.windowHeight=fh[0];
    }

    /**
     * Game exit (Window.close HEAD, before glfwTerminate destroys every GLFW window): stop the presenter and wait up to
     * joinMs for its teardown (an interrupt does not cut the wait short). If it has not finished, revoke its surface:
     * the presenter makes no further surface/swapchain call once it sees the revoke, and the window is destroyed only
     * after the presenter has been seen outside surface work (PresentState.surfaceLock, up to another joinMs). Only a
     * presenter stuck inside a Vulkan call on the surface for that long leaves the window alone (glfwTerminate then
     * races a hung driver call either way; blocking exit forever on it would be worse).
     */
    void stop(){
        PresentState s=state;
        Thread t=thread;
        if(s!=null)s.stop.set(true);
        if(t!=null)joinUninterruptibly(t,joinMs);
        if(s!=null&&!s.done){
            closeTimedOut=true;
            if(window!=0&&s.revokeSurface(joinMs)){
                destroyWindow();
                windowStatus="destroyed after revoking the surface (presenter still running after "+joinMs+" ms)";
            }else if(window!=0){
                windowStatus="left to glfwTerminate (presenter inside a surface call for "+2*joinMs+" ms)";
                window=0;
            }
            return;
        }
        destroyWindow();
        if(s!=null)logOnce(s);
    }

    /** Thread.join with a deadline that an interrupt does not shorten; the interrupt status is restored afterwards. */
    static void joinUninterruptibly(Thread t,long ms){
        long deadline=System.nanoTime()+ms*1_000_000L;
        boolean interrupted=false;
        try{
            while(t.isAlive()){
                long left=(deadline-System.nanoTime())/1_000_000L;
                if(left<=0)break;
                try{t.join(left);}catch(InterruptedException e){interrupted=true;}
            }
        }finally{
            if(interrupted)Thread.currentThread().interrupt();
        }
    }

    private void destroyWindow(){
        if(window==0)return;
        long w=window;
        window=0;
        host.destroy(w);
        windowStatus="destroyed";
    }

    private void logOnce(PresentState s){
        if(logged)return;
        logged=true;
        System.out.println("Vesper engine: vkdevice "+s.status+", "+s.framesPresented.get()+" frame(s) presented ("
                +s.presentMode+"), "+s.swapchainRecreates.get()+" swapchain recreate(s), teardown "+s.teardown
                +(s.failure!=null?", failure: "+s.failure:""));
    }

    void json(JsonObject e){
        e.addProperty("hooked",hooked);
        e.addProperty("frameHook",frameHooked);
        e.addProperty("window",windowStatus);
        e.addProperty("closeTimedOut",closeTimedOut);
        PresentState s=state;
        if(s!=null)s.json(e);
        else{
            e.addProperty("status","not started");
            e.addProperty("presentMode","");
            e.addProperty("framesPresented",0);
            e.addProperty("swapchainRecreates",0);
        }
        // A start/window fault wins over the presenter's own failure field.
        if(failure!=null)e.addProperty("failure",failure);
    }

    static Modules.State report(JsonObject entry,Modules.State state){return LIVE.snapshot(entry,state);}

    /** Engaged only when the hook ran, the presenter presented at least one frame and nothing failed. */
    Modules.State snapshot(JsonObject e,Modules.State st){
        json(e);
        if(!st.on())return st;
        if(!hooked)return new Modules.State(false,"awaiting window creation hook ("+WINDOW_MIXIN+")");
        if(failure!=null)return new Modules.State(false,failure);
        PresentState s=state;
        if(s==null)return new Modules.State(false,"presenter not started");
        if(s.failure!=null)return new Modules.State(false,s.failure);
        if(PresentState.RECOVERING.equals(s.status))return new Modules.State(false,"recovering: "+s.lastLoss);
        if(s.framesPresented.get()==0)return new Modules.State(false,"no frame presented yet (status "+s.status+")");
        return st;
    }
}
