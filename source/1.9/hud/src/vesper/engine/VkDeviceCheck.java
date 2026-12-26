package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;
import vesper.engine.vulkan.FrameRing;
import vesper.engine.vulkan.GpuInfo;
import vesper.engine.vulkan.PresentState;
import vesper.engine.vulkan.SwapchainPlan;
import vesper.engine.vulkan.SwapchainPlan.Device;
import vesper.engine.vulkan.SwapchainPlan.Step;
import vesper.engine.vulkan.TestWindowHost;
import vesper.engine.vulkan.VkCalls;
import vesper.engine.vulkan.VkPresenterLayout;
import vesper.engine.vulkan.VkStructs;

/**
 * vkdevice without a game, a window or a Vulkan driver: off by default and under "auto"; both mixins follow the module;
 * the struct offsets; every swapchain decision (present mode fallbacks, format, image count, extent, composite alpha,
 * queue family, device pick, acquire/present results); frames-in-flight bookkeeping; and the main-thread lifecycle
 * (start once, forward size/close, destroy the window after the presenter, close timeout) with the engagement rules,
 * through a fake window host and fake presenters. Never loads GLFW, LWJGL natives or a Vulkan loader.
 */
final class VkDeviceCheck{
    private VkDeviceCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkdevice: "+what);}

    static void run(EngineMixinPlugin plugin){
        String key="vesper.engine."+VkDevice.ID;
        String saved=System.getProperty(key), master=System.getProperty("vesper.engine");
        System.clearProperty("vesper.engine");
        try{
            decisions(plugin,key);
        }finally{
            if(saved==null)System.clearProperty(key);else System.setProperty(key,saved);
            if(master!=null)System.setProperty("vesper.engine",master);
        }
        check(VkPresenterLayout.ok(),"struct offsets: "+VkPresenterLayout.problem());
        jniStubs();
        presentModes();
        formats();
        extents();
        devices();
        steps();
        ring();
        options();
        lifecycle();
        System.out.println("Vesper engine vkdevice verified.");
    }

    static void decisions(EngineMixinPlugin plugin,String key){
        Module m=Modules.module(VkDevice.ID).orElseThrow();
        check(!m.defaultOn(),"off by default");
        System.clearProperty(key);
        check(!Modules.state(m,id->false).on(),"off with no property");
        System.setProperty(key,"auto");
        var auto=Modules.state(m,id->false);
        check(!auto.on()&&auto.reason().startsWith("auto "+VkDevice.ID)&&auto.reason().contains("experimental"),"auto stays off: "+auto);
        System.setProperty(key,"on");
        var on=Modules.state(m,id->false);
        check(on.on(),"explicit on");
        // Its own window and instance: no conflict with the game's renderer stack.
        check(Modules.state(m,Set.of("sodium","iris")::contains).on()&&Modules.state(m,"vulkanmod"::equals).on(),"on next to other renderers");
        System.setProperty(key,"off");
        check(!Modules.state(m,id->false).on(),"explicit off");
        for(String mixin:List.of(VkDevice.WINDOW_MIXIN,VkDevice.FRAME_MIXIN)){
            check(plugin.applies(mixin,Map.of(VkDevice.ID,on)),mixin+" applies when on");
            check(!plugin.applies(mixin,Map.of(VkDevice.ID,new Modules.State(false,"off"))),mixin+" skipped when off");
        }
        check(plugin.shouldApplyMixin("net.minecraft.class_3682",VkDevice.WINDOW_MIXIN)==Modules.STARTUP.get(VkDevice.ID).on(),"startup decision");
    }

    /**
     * Every JNI stub the presenter calls resolves against the LWJGL jar on the check classpath (the game's 3.3.3), by
     * name and exact Java type, without initialising org.lwjgl.system.JNI (no natives). LWJGL 3.3 leaves int arguments
     * out of the stub name; the review found PII/PIIPV/PIPIJI looked up under names that do not exist.
     */
    static void jniStubs(){
        check(VkCalls.jniName("PII").equals("PI")&&VkCalls.jniName("PIIPV").equals("PPV")&&VkCalls.jniName("PIPIJI").equals("PPJI")
                &&VkCalls.jniName("PPIV").equals("PPV")&&VkCalls.jniName("PIPI").equals("PPI")&&VkCalls.jniName("PIJPI").equals("PJPI")
                &&VkCalls.jniName("PIPJI").equals("PPJI")&&VkCalls.jniName("PJJJJPI").equals("PJJJJPI")&&VkCalls.jniName("PPP").equals("PPP"),
                "LWJGL 3.3 stub names");
        check(VkCalls.SIGNATURES.size()==20&&new HashSet<>(VkCalls.SIGNATURES).size()==20,"signature list");
        String problem=VkCalls.resolveProblem();
        check(problem==null,"JNI stubs against the LWJGL jar: "+problem);
    }

    static void presentModes(){
        int[] all={SwapchainPlan.IMMEDIATE,SwapchainPlan.MAILBOX,SwapchainPlan.FIFO,SwapchainPlan.FIFO_RELAXED};
        int[] fifoOnly={SwapchainPlan.FIFO};
        int[] noMailbox={SwapchainPlan.FIFO,SwapchainPlan.IMMEDIATE};
        check(SwapchainPlan.preference(null).equals("fifo")&&SwapchainPlan.preference("bogus").equals("fifo"),"unknown preference is fifo");
        check(SwapchainPlan.preference(" MAILBOX ").equals("mailbox")&&SwapchainPlan.preference("low-latency").equals("lowlatency")
                &&SwapchainPlan.preference("Low_Latency").equals("lowlatency"),"preference normalised");
        check(SwapchainPlan.presentMode(all,"fifo")==SwapchainPlan.FIFO,"fifo stays fifo");
        check(SwapchainPlan.presentMode(all,"mailbox")==SwapchainPlan.MAILBOX,"mailbox when offered");
        check(SwapchainPlan.presentMode(fifoOnly,"mailbox")==SwapchainPlan.FIFO,"mailbox falls back to fifo");
        check(SwapchainPlan.presentMode(all,"immediate")==SwapchainPlan.IMMEDIATE,"immediate when offered");
        check(SwapchainPlan.presentMode(fifoOnly,"immediate")==SwapchainPlan.FIFO,"immediate falls back to fifo");
        check(SwapchainPlan.presentMode(all,"lowlatency")==SwapchainPlan.MAILBOX,"low latency prefers mailbox");
        check(SwapchainPlan.presentMode(noMailbox,"lowlatency")==SwapchainPlan.IMMEDIATE,"low latency then immediate");
        check(SwapchainPlan.presentMode(fifoOnly,"lowlatency")==SwapchainPlan.FIFO,"low latency then fifo");
        check(SwapchainPlan.presentMode(new int[0],"mailbox")==SwapchainPlan.FIFO&&SwapchainPlan.presentMode(null,"mailbox")==SwapchainPlan.FIFO,"empty list is fifo");
        check(SwapchainPlan.presentModeNames(all).equals(List.of("immediate","mailbox","fifo","fifo-relaxed")),"mode names");
        check(SwapchainPlan.frameInterval(60)==16_666_666L&&SwapchainPlan.frameInterval(0)==0&&SwapchainPlan.frameInterval(-5)==0,"frame cap");
        float[] c=SwapchainPlan.clearColor(123);
        check(c.length==4&&c[3]==1f&&c[0]>=0&&c[0]<=1&&c[1]>=0&&c[1]<=1&&c[2]>=0&&c[2]<=1,"clear colour in range");
    }

    static void formats(){
        int U=SwapchainPlan.SRGB_NONLINEAR, OTHER=1000104002;
        check(SwapchainPlan.format(new int[0],new int[0])==null,"no format");
        check(Arrays.equals(SwapchainPlan.format(new int[]{SwapchainPlan.FORMAT_UNDEFINED},new int[]{U}),
                new int[]{SwapchainPlan.B8G8R8A8_UNORM,U}),"undefined means any");
        check(Arrays.equals(SwapchainPlan.format(new int[]{SwapchainPlan.B8G8R8A8_SRGB,SwapchainPlan.B8G8R8A8_UNORM},new int[]{U,U}),
                new int[]{SwapchainPlan.B8G8R8A8_UNORM,U}),"BGRA unorm preferred");
        check(Arrays.equals(SwapchainPlan.format(new int[]{SwapchainPlan.R8G8B8A8_SRGB,SwapchainPlan.R8G8B8A8_UNORM},new int[]{U,U}),
                new int[]{SwapchainPlan.R8G8B8A8_UNORM,U}),"RGBA unorm next");
        check(Arrays.equals(SwapchainPlan.format(new int[]{SwapchainPlan.B8G8R8A8_UNORM,SwapchainPlan.R8G8B8A8_SRGB},new int[]{OTHER,U}),
                new int[]{SwapchainPlan.B8G8R8A8_UNORM,OTHER}),"wrong colour space falls back to the first pair");
        check(SwapchainPlan.formatName(SwapchainPlan.B8G8R8A8_UNORM).equals("B8G8R8A8_UNORM"),"format name");
        check(SwapchainPlan.imageCount(2,0)==3&&SwapchainPlan.imageCount(2,8)==3&&SwapchainPlan.imageCount(3,3)==3
                &&SwapchainPlan.imageCount(0,0)==2,"image count");
        check(SwapchainPlan.compositeAlpha(0b1011)==SwapchainPlan.COMPOSITE_OPAQUE&&SwapchainPlan.compositeAlpha(0b1100)==0b100
                &&SwapchainPlan.compositeAlpha(0)==0,"composite alpha");
    }

    static void extents(){
        int U=SwapchainPlan.EXTENT_UNDEFINED;
        check(Arrays.equals(SwapchainPlan.extent(800,600,1,1,4096,4096,1,1),new int[]{800,600}),"surface extent wins");
        check(Arrays.equals(SwapchainPlan.extent(U,U,64,64,1024,1024,480,270),new int[]{480,270}),"window size when undefined");
        check(Arrays.equals(SwapchainPlan.extent(U,U,64,64,1024,1024,5000,10),new int[]{1024,64}),"clamped to the allowed range");
        check(Arrays.equals(SwapchainPlan.extent(0,0,0,0,4096,4096,480,270),new int[]{0,0}),"minimised surface has no area");
    }

    static void devices(){
        int G=VkStructs.QUEUE_GRAPHICS, COMPUTE=0x2;
        check(SwapchainPlan.queueFamily(new int[]{COMPUTE,G|COMPUTE,G},new boolean[]{true,false,true})==2,"graphics+present family");
        check(SwapchainPlan.queueFamily(new int[]{G,COMPUTE},new boolean[]{false,true})==-1,"split graphics/present is unsupported in V1");
        check(SwapchainPlan.queueFamily(new int[0],new boolean[0])==-1,"no families");
        var igpu=new Device(0,"Radeon Graphics",GpuInfo.TYPE_INTEGRATED,0,true);
        var dgpu=new Device(1,"RTX 5060",GpuInfo.TYPE_DISCRETE,0,true);
        var cpu=new Device(2,"llvmpipe",GpuInfo.TYPE_CPU,0,true);
        var noPresent=new Device(3,"headless",GpuInfo.TYPE_DISCRETE,-1,true);
        var noSwapchain=new Device(4,"compute",GpuInfo.TYPE_DISCRETE,0,false);
        check(SwapchainPlan.pick(List.of(igpu,dgpu,cpu),-1)==dgpu,"discrete first on a hybrid machine");
        check(SwapchainPlan.pick(List.of(noPresent,noSwapchain,cpu,igpu),-1)==igpu,"unusable discrete skipped, integrated next");
        check(SwapchainPlan.pick(List.of(cpu),-1)==cpu,"any usable device last");
        check(SwapchainPlan.pick(List.of(noPresent,noSwapchain),-1)==null,"nothing can present");
        check(SwapchainPlan.pick(List.of(),-1)==null,"no devices");
        check(SwapchainPlan.pick(List.of(igpu,dgpu),0)==igpu,"forced index");
        check(SwapchainPlan.pick(List.of(igpu,noPresent),3)==null,"forced unusable device is not replaced");
        check(SwapchainPlan.pick(List.of(igpu),7)==null,"forced missing index");
    }

    static void steps(){
        check(SwapchainPlan.acquired(VkStructs.SUCCESS)==Step.GO,"acquire ok");
        check(SwapchainPlan.acquired(VkStructs.SUBOPTIMAL)==Step.GO_STALE,"acquire suboptimal renders then recreates");
        check(SwapchainPlan.acquired(VkStructs.ERROR_OUT_OF_DATE)==Step.RECREATE,"acquire out of date");
        check(SwapchainPlan.acquired(VkStructs.TIMEOUT)==Step.RETRY&&SwapchainPlan.acquired(VkStructs.NOT_READY)==Step.RETRY,"acquire retry");
        check(SwapchainPlan.acquired(VkStructs.ERROR_SURFACE_LOST)==Step.FAIL&&SwapchainPlan.acquired(VkStructs.ERROR_DEVICE_LOST)==Step.FAIL,"acquire fail");
        check(SwapchainPlan.presented(VkStructs.SUCCESS)==Step.PRESENTED,"present ok");
        check(SwapchainPlan.presented(VkStructs.SUBOPTIMAL)==Step.PRESENTED_STALE,"present suboptimal");
        check(SwapchainPlan.presented(VkStructs.ERROR_OUT_OF_DATE)==Step.RECREATE,"present out of date");
        check(SwapchainPlan.presented(VkStructs.ERROR_DEVICE_LOST)==Step.FAIL&&SwapchainPlan.presented(VkStructs.TIMEOUT)==Step.FAIL,"present fail");
        check(SwapchainPlan.result(VkStructs.ERROR_OUT_OF_DATE).equals("VK_ERROR_OUT_OF_DATE_KHR")&&SwapchainPlan.result(-3).equals("VkResult -3"),"result names");
    }

    static void ring(){
        check(SwapchainPlan.FRAMES_IN_FLIGHT==2,"two frames in flight");
        var r=new FrameRing(SwapchainPlan.FRAMES_IN_FLIGHT);
        check(r.frame()==0&&r.advance()==1&&r.advance()==0,"slots cycle");
        r.reset(3);
        check(r.claim(0,0)==-1,"fresh image");
        check(r.claim(1,1)==-1,"second fresh image");
        check(r.claim(0,0)==-1,"same slot already waited");
        check(r.claim(0,1)==0,"other slot's image must be waited on");
        check(r.claim(2,0)==-1&&r.claim(2,1)==0,"ownership follows the last claim");
        r.reset(3);
        check(r.claim(1,0)==-1,"reset clears owners");
        boolean threw=false;
        try{r.claim(3,0);}catch(IllegalArgumentException e){threw=true;}
        check(threw,"image index out of range");
        threw=false;
        try{new FrameRing(0);}catch(IllegalArgumentException e){threw=true;}
        check(threw,"zero slots");
    }

    static void options(){
        String[] keys={"vesper.vkdevice.presentMode","vesper.vkdevice.validation","vesper.vkdevice.maxFps","vesper.vkdevice.gpu"};
        Map<String,String> saved=new HashMap<>();
        for(String k:keys){String v=System.getProperty(k);if(v!=null)saved.put(k,v);System.clearProperty(k);}
        try{
            var d=VkDevice.options();
            check(d.presentMode().equals("fifo")&&!d.validation()&&d.maxFps()==60&&d.gpu()==-1,"defaults "+d);
            System.setProperty(keys[0],"MAILBOX");
            System.setProperty(keys[1],"true");
            System.setProperty(keys[2],"0");
            System.setProperty(keys[3],"1");
            var o=VkDevice.options();
            check(o.presentMode().equals("mailbox")&&o.validation()&&o.maxFps()==0&&o.gpu()==1,"properties "+o);
        }finally{
            for(String k:keys){System.clearProperty(k);if(saved.containsKey(k))System.setProperty(k,saved.get(k));}
        }
    }

    /** Fake main-thread host: counts windows, reports a size and a close button. */
    static final class FakeHost implements TestWindowHost{
        long next=0x1000;
        int created;
        volatile int destroyed;
        volatile int width=480, height=270;
        volatile boolean close;
        boolean fail;
        long functions;
        @Override public long create(int w,int h,String title){
            if(fail)return 0;
            created++;
            return next++;
        }
        @Override public void destroy(long window){destroyed++;}
        @Override public boolean closeRequested(long window){return close;}
        @Override public void framebufferSize(long window,int[] w,int[] h){w[0]=width;h[0]=height;}
        @Override public long function(String name){return functions;}
    }

    static void await(java.util.function.BooleanSupplier condition,String what){
        long end=System.nanoTime()+5_000_000_000L;
        while(!condition.getAsBoolean()){
            if(System.nanoTime()>end)throw new AssertionError("vkdevice: timed out waiting for "+what);
            try{Thread.sleep(1);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
        }
    }

    /** Presents `frames` frames, then runs until asked to stop and tears down cleanly. */
    static Runnable presenting(PresentState s,int frames){
        return ()->{
            s.presentMode="fifo";
            s.presentModeRequested="fifo";
            s.status=PresentState.RUNNING;
            s.framesPresented.addAndGet(frames);
            s.swapchainRecreates.incrementAndGet();
            while(!s.shouldStop()){try{Thread.sleep(1);}catch(InterruptedException e){break;}}
            s.status=PresentState.STOPPED;
            s.teardown="clean";
            s.done=true;
        };
    }

    static void lifecycle(){
        var on=new Modules.State(true,"explicit on");
        var off=new Modules.State(false,"explicit off");
        check(new VkDevice(100).snapshot(new JsonObject(),off).equals(off),"off stays off");
        JsonObject idleJson=new JsonObject();
        var idle=new VkDevice(100).snapshot(idleJson,on);
        check(!idle.on()&&idle.reason().startsWith("awaiting window creation hook"),"not hooked: "+idle);
        check(idleJson.get("framesPresented").getAsLong()==0&&idleJson.get("status").getAsString().equals("not started"),"idle counters "+idleJson);

        // Normal run: window, frames, resize, close button, window destroyed after the presenter finished.
        var host=new FakeHost();
        var dev=new VkDevice(2000);
        dev.start(host,(w,h,s)->presenting(s,3));
        dev.start(host,(w,h,s)->{throw new AssertionError("must not start twice");});
        check(host.created==1&&dev.windowStatus.equals("open"),"one window");
        PresentState s=dev.state;
        check(s!=null&&s.windowWidth==480&&s.windowHeight==270,"initial size forwarded");
        await(()->s.framesPresented.get()==3,"frames");
        var running=dev.snapshot(new JsonObject(),on);
        check(running.on(),"engaged while running: "+running);
        host.width=800;
        host.height=600;
        dev.tick();
        check(dev.frameHooked&&s.windowWidth==800&&s.windowHeight==600,"resize forwarded");
        check(!s.closeRequested,"no close yet");
        host.close=true;
        dev.tick();
        check(s.closeRequested,"close button forwarded");
        await(()->s.done,"presenter finished");
        dev.tick();
        check(host.destroyed==1&&dev.windowStatus.equals("destroyed"),"window destroyed after the presenter");
        dev.tick();
        dev.stop();
        check(host.destroyed==1,"destroyed once");
        JsonObject e=new JsonObject();
        check(dev.snapshot(e,on).equals(on),"engaged after a clean run");
        check(e.get("hooked").getAsBoolean()&&e.get("frameHook").getAsBoolean()&&e.get("framesPresented").getAsLong()==3
                &&e.get("presentMode").getAsString().equals("fifo")&&e.get("swapchainRecreates").getAsLong()==1
                &&e.get("framesInFlight").getAsInt()==2&&e.get("teardown").getAsString().equals("clean")
                &&e.get("status").getAsString().equals("stopped")&&!e.get("closeTimedOut").getAsBoolean(),"counters "+e);

        // Game exit stops the presenter, waits for its teardown, then destroys the window.
        var host2=new FakeHost();
        var dev2=new VkDevice(2000);
        dev2.start(host2,(w,h,st)->presenting(st,1));
        await(()->dev2.state.framesPresented.get()==1,"exit frames");
        dev2.stop();
        check(dev2.state.done&&host2.destroyed==1&&!dev2.closeTimedOut,"exit tears down then destroys");

        // A presenter that ignores stop but is outside surface work: the surface is revoked, then the window destroyed.
        var host3=new FakeHost();
        var dev3=new VkDevice(30);
        var release=new java.util.concurrent.atomic.AtomicBoolean();
        dev3.start(host3,(w,h,st)->()->{
            st.framesPresented.incrementAndGet();
            while(!release.get()){try{Thread.sleep(1);}catch(InterruptedException ex){break;}}
            st.done=true;
        });
        long t0=System.nanoTime();
        dev3.stop();
        check(System.nanoTime()-t0<2_000_000_000L,"close timeout does not block");
        check(dev3.closeTimedOut&&dev3.state.surfaceRevoked&&host3.destroyed==1&&dev3.windowStatus.startsWith("destroyed after revoking"),
                "slow presenter outside surface work: "+dev3.windowStatus);
        release.set(true);

        // A presenter stuck inside surface work (holds the surface lock): the window is never destroyed under it.
        var host9=new FakeHost();
        var dev9=new VkDevice(30);
        var release9=new java.util.concurrent.atomic.AtomicBoolean();
        var inside=new java.util.concurrent.atomic.AtomicBoolean();
        dev9.start(host9,(w,h,st)->()->{
            st.surfaceLock.lock();
            try{
                inside.set(true);
                while(!release9.get()){try{Thread.sleep(1);}catch(InterruptedException ex){break;}}
            }finally{
                st.surfaceLock.unlock();
            }
            st.done=true;
        });
        await(inside::get,"presenter inside surface work");
        long t9=System.nanoTime();
        dev9.stop();
        check(System.nanoTime()-t9<2_000_000_000L,"stuck presenter does not block exit");
        check(dev9.closeTimedOut&&dev9.state.surfaceRevoked&&host9.destroyed==0&&dev9.windowStatus.startsWith("left to glfwTerminate"),
                "stuck presenter: "+dev9.windowStatus);
        release9.set(true);

        // The presenter finishes surface work after the revoke: the window waits for it, then goes.
        var host10=new FakeHost();
        var dev10=new VkDevice(300);
        var inside10=new java.util.concurrent.atomic.AtomicBoolean();
        var destroyedWhileInside=new java.util.concurrent.atomic.AtomicBoolean();
        var revokedSeen=new java.util.concurrent.atomic.AtomicBoolean();
        dev10.start(host10,(w,h,st)->()->{
            st.surfaceLock.lock();
            try{
                inside10.set(true);
                try{Thread.sleep(450);}catch(InterruptedException ex){}   // past joinMs, well inside 2 x joinMs
                destroyedWhileInside.set(host10.destroyed!=0);
            }finally{
                st.surfaceLock.unlock();
            }
            // Next unit of surface work: a real presenter checks the revoke under the lock and stops.
            st.surfaceLock.lock();
            try{revokedSeen.set(st.surfaceRevoked);}finally{st.surfaceLock.unlock();}
            st.done=true;
        });
        await(inside10::get,"presenter inside surface work (revoke)");
        dev10.stop();
        check(dev10.closeTimedOut&&host10.destroyed==1&&dev10.windowStatus.startsWith("destroyed after revoking")&&!destroyedWhileInside.get(),
                "window destroyed only after the presenter left surface work: "+dev10.windowStatus);
        await(()->dev10.state.done,"revoked presenter finished");
        check(revokedSeen.get(),"revoke visible to the presenter's next surface work");

        // An interrupt on the main thread does not cut the exit wait short.
        var host11=new FakeHost();
        var dev11=new VkDevice(2000);
        dev11.start(host11,(w,h,st)->()->{
            while(!st.shouldStop()){try{Thread.sleep(1);}catch(InterruptedException ex){break;}}
            try{Thread.sleep(50);}catch(InterruptedException ex){}   // teardown takes a while
            st.teardown="clean";
            st.done=true;
        });
        Thread.currentThread().interrupt();
        dev11.stop();
        boolean stillInterrupted=Thread.interrupted();   // clears the flag again for the rest of the check
        check(stillInterrupted,"interrupt status restored");
        check(dev11.state.done&&host11.destroyed==1&&!dev11.closeTimedOut&&dev11.windowStatus.equals("destroyed"),
                "interrupted exit still waits for teardown: "+dev11.windowStatus);

        // Window creation failed.
        var host4=new FakeHost();
        host4.fail=true;
        var dev4=new VkDevice(100);
        dev4.start(host4,(w,h,st)->{throw new AssertionError("no presenter without a window");});
        var noWindow=dev4.snapshot(new JsonObject(),on);
        check(!noWindow.on()&&noWindow.reason().contains("test window creation failed"),"no window: "+noWindow);

        // The presenter could not be built: failed, and the window is destroyed at once (no surface holds it).
        var host8=new FakeHost();
        var dev8=new VkDevice(100);
        dev8.start(host8,(w,h,x)->{throw new IllegalStateException("no stub");});
        var noPresenter=dev8.snapshot(new JsonObject(),on);
        check(!noPresenter.on()&&noPresenter.reason().contains("presenter did not start")&&host8.destroyed==1
                &&dev8.windowStatus.equals("destroyed"),"no presenter: "+noPresenter);

        // Presenter failure (after frames, too) is not engaged.
        var dev5=new VkDevice(2000);
        var host5=new FakeHost();
        dev5.start(host5,(w,h,st)->()->{
            st.framesPresented.incrementAndGet();
            st.fail("vkQueuePresentKHR returned VK_ERROR_DEVICE_LOST");
            st.teardown="clean";
            st.done=true;
        });
        await(()->dev5.state.done,"failing presenter");
        dev5.tick();
        JsonObject f=new JsonObject();
        var failed=dev5.snapshot(f,on);
        check(!failed.on()&&failed.reason().contains("DEVICE_LOST")&&f.get("status").getAsString().equals("failed")
                &&host5.destroyed==1,"presenter failure: "+failed);

        // Running but nothing presented yet.
        var dev6=new VkDevice(2000);
        var host6=new FakeHost();
        dev6.start(host6,(w,h,st)->()->{
            st.status=PresentState.RUNNING;
            while(!st.shouldStop()){try{Thread.sleep(1);}catch(InterruptedException ex){break;}}
            st.done=true;
        });
        var none=dev6.snapshot(new JsonObject(),on);
        check(!none.on()&&none.reason().startsWith("no frame presented yet"),"zero frames: "+none);
        dev6.stop();

        // A fault in a mixin entry point is recorded, never thrown, and wins over the presenter.
        var dev7=new VkDevice(100);
        dev7.start(new FakeHost(),(w,h,st)->presenting(st,2));
        await(()->dev7.state.framesPresented.get()==2,"fault frames");
        dev7.fault("frame",new IllegalStateException("boom"));
        var faulted=dev7.snapshot(new JsonObject(),on);
        check(!faulted.on()&&faulted.reason().contains("boom"),"fault: "+faulted);
        dev7.stop();

        // Live presenter factory without GLFW's Vulkan functions fails cleanly, without loading Vulkan.
        var bare=new FakeHost();
        var st=new PresentState(480,270);
        VkDevice.livePresenter(0x1000,bare,st).run();
        check(st.done&&st.failure!=null&&st.failure.contains("Vulkan surface functions")&&st.status.equals(PresentState.FAILED),"no GLFW Vulkan: "+st.failure);
    }
}
