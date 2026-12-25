package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.List;
import vesper.engine.vulkan.FrameDemand;
import vesper.engine.vulkan.GlOutput;
import vesper.engine.vulkan.OutputMode;
import vesper.engine.vulkan.SharedImages;
import vesper.engine.vulkan.SharedPresenter;
import vesper.engine.vulkan.SharedRing;
import vesper.engine.vulkan.SharedStructs;
import vesper.engine.vulkan.SharedSync;

/**
 * vkterrain's output in the game's window, without a driver: struct offsets, which semaphore each image waits for, who
 * closes the shared handles, the GPU match, the output modes, and the lifecycle through VkDevice with a fake OpenGL side.
 * vesper.engine.vulkan.SharedProbe checks the same path on real drivers.
 */
final class VkTerrainOutputCheck{
    private VkTerrainOutputCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkterrain output: "+what);}

    static void run(){
        check(SharedStructs.problem()==null,"struct offsets: "+SharedStructs.problem());
        ring();
        soak();
        refusedSync();
        handles();
        gpu();
        modes();
        lifecycle();
        demand();
        inWorld();
        // A refusal closes the live feed for good: checked in a JVM of its own.
        try{EngineCheck.isolated(VkTerrainCheck.class.getName(),"output");}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
    }

    private static void ring(){
        SharedRing r=new SharedRing();
        check(r.take()==-1,"nothing to show yet");
        int a=r.beginWrite();
        check(a>=0&&r.takeWait(a)==SharedRing.Wait.NONE&&r.take()==-1,"a frame being drawn is not shown");
        r.publish(a);
        check(r.take()==a&&r.take()==-1,"shown once");
        // Two more frames while `a` is on screen: the first is replaced, and its unused "ready" signal is waited for.
        int b=r.beginWrite();
        r.takeWait(b);
        r.publish(b);
        int c=r.beginWrite();
        r.takeWait(c);
        r.publish(c);
        check(a!=b&&b!=c&&a!=c,"three different images");
        int again=r.beginWrite();
        check(again==b&&r.takeWait(again)==SharedRing.Wait.READY,"the replaced image comes back and waits for its own signal");
        check(r.take()==c&&r.beginWrite()==-1,"old and new both held for a moment: nothing to draw into");
        r.release(a);
        r.publish(again);
        int back=r.beginWrite();
        check(back==a&&r.takeWait(back)==SharedRing.Wait.RELEASED,"a released image waits for OpenGL");
        boolean threw=false;
        try{r.release(a);}catch(IllegalStateException e){threw=true;}
        check(threw,"an image cannot be released twice");
    }

    /** Both sides at full speed: every semaphore must alternate signal and wait, and no image may have two owners. */
    private static void soak(){
        final int rounds=50_000;
        SharedRing r=new SharedRing();
        var ready=new java.util.concurrent.atomic.AtomicIntegerArray(SharedRing.SLOTS);
        var released=new java.util.concurrent.atomic.AtomicIntegerArray(SharedRing.SLOTS);
        var owner=new java.util.concurrent.atomic.AtomicIntegerArray(SharedRing.SLOTS);
        var problem=new java.util.concurrent.atomic.AtomicReference<String>();
        Thread vulkan=new Thread(()->{
            for(int n=0;n<rounds&&problem.get()==null;){
                int s=r.beginWrite();
                if(s<0){Thread.onSpinWait();continue;}
                n++;
                if(!owner.compareAndSet(s,0,1))problem.compareAndSet(null,"drawn into while shown");
                SharedRing.Wait w=r.takeWait(s);
                if(w==SharedRing.Wait.READY&&!ready.compareAndSet(s,1,0))problem.compareAndSet(null,"waits for a ready signal nobody sent");
                if(w==SharedRing.Wait.RELEASED&&!released.compareAndSet(s,1,0))problem.compareAndSet(null,"waits for a release nobody sent");
                if(!ready.compareAndSet(s,0,1))problem.compareAndSet(null,"ready signalled twice");
                owner.set(s,0);
                r.publish(s);
            }
        },"vkterrain ring writer (check)");
        vulkan.start();
        int shown=-1, taken=0;
        while(vulkan.isAlive()&&problem.get()==null){
            int s=r.take();
            if(s<0){Thread.onSpinWait();continue;}
            taken++;
            if(!owner.compareAndSet(s,0,2))problem.compareAndSet(null,"shown while drawn into");
            if(shown>=0){
                if(!released.compareAndSet(shown,0,1))problem.compareAndSet(null,"released signalled twice");
                owner.set(shown,0);
                r.release(shown);
            }
            if(!ready.compareAndSet(s,1,0))problem.compareAndSet(null,"shown without a ready signal");
            shown=s;
        }
        try{vulkan.join();}catch(InterruptedException e){Thread.currentThread().interrupt();}
        check(problem.get()==null&&taken>0,"ring under contention: "+problem.get()+", taken "+taken);
    }

    /** A driver that records calls and refuses the chosen one with an error, as OpenGL does: no exception, only a flag. */
    private static final class FakeSync implements SharedSync.Driver{
        final StringBuilder calls=new StringBuilder();
        String refuse="";
        int pending;
        private void call(String name){
            calls.append(name).append(' ');
            if(name.startsWith(refuse)&&!refuse.isEmpty())pending=0x502;
        }
        @Override public void signalReleased(int slot){call("signal"+slot);}
        @Override public void waitReady(int slot){call("wait"+slot);}
        @Override public void flush(){call("flush");}
        @Override public int error(){int e=pending;pending=0;return e;}
    }
    private static int draw(SharedRing r){
        int s=r.beginWrite();
        r.takeWait(s);
        r.publish(s);
        return s;
    }
    private static boolean refused(SharedSync sync,SharedRing r){
        try{sync.advance(r);return false;}catch(IllegalStateException e){return e.getMessage().contains("0x502");}
    }

    /** A semaphore operation the driver refuses must neither give an image back to Vulkan nor let one be shown. */
    private static void refusedSync(){
        SharedRing r=new SharedRing();
        FakeSync gl=new FakeSync();
        SharedSync sync=new SharedSync(gl);
        sync.advance(r);
        check(sync.shown()==-1&&gl.calls.isEmpty(),"no new frame, no driver call");
        int a=draw(r);
        gl.pending=0x500;
        sync.advance(r);
        check(sync.shown()==a,"an error from before is not ours");
        int b=draw(r);
        gl.calls.setLength(0);
        sync.advance(r);
        check(sync.shown()==b&&gl.calls.toString().equals("signal"+a+" wait"+b+" flush "),"signal, wait, flush: "+gl.calls);
        int back=r.beginWrite();
        check(back==a&&r.takeWait(back)==SharedRing.Wait.RELEASED,"then the old image is given back");

        for(String step:new String[]{"signal","wait","flush"}){
            SharedRing ring=new SharedRing();
            FakeSync driver=new FakeSync();
            SharedSync s=new SharedSync(driver);
            draw(ring);
            s.advance(ring);
            draw(ring);
            driver.refuse=step;
            check(refused(s,ring)&&s.shown()==-1,"later "+step+" refused: reported, nothing to show");
            check(!step.equals("signal")||!driver.calls.toString().endsWith("flush "),"stops at a refused signal");
            // Only the never-used third image is left; the old one must not come back to wait for a missing signal.
            int free=ring.beginWrite();
            check(free>=0&&ring.takeWait(free)==SharedRing.Wait.NONE&&ring.beginWrite()==-1,"later "+step+" refused: old image not released");
        }
        SharedRing first=new SharedRing();
        FakeSync driver=new FakeSync();
        SharedSync s=new SharedSync(driver);
        draw(first);
        driver.refuse="wait";
        check(refused(s,first)&&s.shown()==-1,"first wait refused: reported, nothing to show");
    }

    private static void handles(){
        SharedImages.Exchange x=new SharedImages.Exchange();
        long[] closed=new long[1];
        SharedImages unseen=images();
        x.offer(unseen);
        check(x.current()==unseen,"offered");
        x.retire(unseen,h->closed[0]++);
        check(x.current()==null&&closed[0]==9,"images nobody imported: all nine handles closed by the presenter");
        SharedImages imported=images();
        x.offer(imported);
        check(imported.claim()&&!imported.claim(),"one owner");
        x.retire(imported,h->closed[0]++);
        check(closed[0]==9,"imported images: the presenter leaves the handles alone");
        imported.closeHandles(h->closed[0]++);
        imported.closeHandles(h->closed[0]++);
        check(closed[0]==18,"closed exactly once");
        SharedImages newer=images();
        x.offer(newer);
        x.retire(imported,h->{});
        check(x.current()==newer,"retiring old images keeps the new ones");
        x.retire(null,h->{throw new AssertionError("nothing to close");});
        SharedImages deep=new SharedImages(4,4,true);
        for(long[] h:new long[][]{deep.memory,deep.depthMemory,deep.ready,deep.released})Arrays.fill(h,7);
        closed[0]=0;
        x.offer(deep);
        x.retire(deep,h->closed[0]++);
        check(closed[0]==12,"with depth: twelve handles closed");
    }
    private static SharedImages images(){
        SharedImages s=new SharedImages(4,4,false);
        for(long[] h:new long[][]{s.memory,s.ready,s.released})Arrays.fill(h,7);
        return s;
    }

    private static void gpu(){
        byte[] a=new byte[16], b=new byte[16], driver=new byte[16];
        a[0]=1;
        b[0]=2;
        driver[0]=3;
        var gl=new SharedPresenter.GlDevice(List.of(a),driver);
        check(gl.matches(a.clone(),driver.clone()),"same GPU and driver");
        check(!gl.matches(b,driver)&&!gl.matches(a,b),"another GPU or driver never shares memory");
        check(!new SharedPresenter.GlDevice(List.of(),driver).matches(a,driver),"unknown GPU");
    }

    private static void modes(){
        check(OutputMode.of(null)==OutputMode.WINDOW&&OutputMode.of("nonsense")==OutputMode.WINDOW&&OutputMode.of(" Inset ")==OutputMode.INSET
                &&OutputMode.of("full")==OutputMode.FULL&&!OutputMode.WINDOW.inGame()&&OutputMode.FULL.inGame(),"names, default window");
        check(OutputMode.of("frame")==OutputMode.FRAME&&OutputMode.FRAME.inGame(),"frame");
        for(OutputMode m:OutputMode.values()){
            check(m.place().contains("test window")==!m.inGame(),"only the test window is called one: "+m.place());
            JsonObject vk=new JsonObject(), modules=new JsonObject();
            vk.addProperty("state","on");
            vk.addProperty("output",m.id());
            modules.add(VkTerrain.ID,vk);
            var row=new BackendPlan.Row(BackendPlan.Provider.STANDALONE_VULKAN,BackendPlan.Support.TEST_WINDOW,"vanilla",java.util.Set.of(),"");
            JsonObject o=BackendPlan.json("vulkan",row,modules);
            check(o.has("vulkanTestWindow")==!m.inGame()&&o.has("vulkanInGameWindow")==m.inGame()
                    &&o.get("support").getAsString().equals("test-window")==!m.inGame()&&!o.get("vesperVulkanPresentsGameFrames").getAsBoolean(),
                    "backend report names the output: "+o);
        }
        int[] box=new int[4];
        OutputMode.FRAME.box(1920,1080,box);
        check(Arrays.equals(box,new int[]{0,0,1920,1080}),"frame covers the window");
        OutputMode.FULL.box(1920,1080,box);
        check(Arrays.equals(box,new int[]{0,0,1920,1080}),"full");
        OutputMode.INSET.box(1920,1080,box);
        check(Arrays.equals(box,new int[]{1272,712,640,360}),"inset top right "+Arrays.toString(box));
        OutputMode.INSET.box(2,1,box);
        check(box[0]==0&&box[1]==0&&box[2]==1&&box[3]==1,"tiny window");
        OutputMode.INSET.box(0,0,box);
        check(box[2]==0&&box[3]==0,"minimised");
    }

    private static final class FakeGl implements GlOutput{
        boolean ready;
        int shows, closes, target=-1;
        @Override public boolean show(int target,OutputMode mode,int width,int height){this.target=target;shows++;return ready;}
        int composes;
        boolean alone;
        @Override public boolean compose(int color,int depth,int width,int height,boolean alone){composes++;this.alone=alone;return ready;}
        @Override public void close(){closes++;}
    }

    private static final long SECOND=1_000_000_000L;
    /** A presenter thread for one FrameDemand: `serve` runs for each request before it is finished; false = never finish it. */
    private static final class Server extends Thread{
        final FrameDemand demand;
        final java.util.function.Predicate<FrameDemand.Request> serve;
        volatile boolean stop;
        Server(FrameDemand demand,java.util.function.Predicate<FrameDemand.Request> serve){
            super("vkterrain demand server (check)");
            this.demand=demand;
            this.serve=serve;
            setDaemon(true);
        }
        @Override public void run(){
            while(!stop){
                FrameDemand.Request r=demand.next(SECOND/100);
                if(r!=null&&serve.test(r))demand.finish(r);
            }
        }
    }
    private static Server serving(FrameDemand d,java.util.function.Predicate<FrameDemand.Request> serve){
        Server s=new Server(d,serve);
        s.start();
        return s;
    }
    private static void end(Server s){
        s.stop=true;
        try{s.join(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        check(!s.isAlive(),"test server ended");
    }
    private static void sleep(long ms){try{Thread.sleep(ms);}catch(InterruptedException e){Thread.currentThread().interrupt();}}

    /** Asking for a frame: only its own answer counts, the wait is bounded, and an ending session frees the waiter. */
    private static void demand(){
        FrameDemand d=new FrameDemand();
        long t0=System.nanoTime();
        check(d.draw(4,4,10*SECOND)==FrameDemand.Result.NOT_READY&&System.nanoTime()-t0<SECOND&&d.next(0)==null,
                "no session: nothing asked, no waiting");
        d.open();
        t0=System.nanoTime();
        check(d.draw(4,4,SECOND/50)==FrameDemand.Result.TIMEOUT&&System.nanoTime()-t0>=SECOND/50&&d.next(0)==null,
                "nobody answers: timeout, request withdrawn");

        var last=new java.util.concurrent.atomic.AtomicReference<FrameDemand.Request>();
        Server server=serving(d,r->{last.set(r);return true;});
        boolean own=true;
        for(int i=1;i<=2000&&own;i++)own=d.draw(i,2*i,10*SECOND)==FrameDemand.Result.DONE&&last.get().width()==i&&last.get().height()==2*i;
        check(own,"2000 frames, each the one asked for");
        Thread.currentThread().interrupt();
        check(d.draw(1,1,10*SECOND)==FrameDemand.Result.DONE&&Thread.interrupted(),"an interrupt neither shortens the wait nor gets lost");
        end(server);

        // The first request is taken but answered too late: the second must not be satisfied by it.
        var gate=new java.util.concurrent.CountDownLatch(1);
        var count=new java.util.concurrent.atomic.AtomicInteger();
        Server slow=serving(d,r->{
            if(count.incrementAndGet()==1)try{gate.await();}catch(InterruptedException e){return false;}
            return r.width()!=2;
        });
        check(d.draw(1,1,SECOND/20)==FrameDemand.Result.TIMEOUT,"late frame: timeout");
        gate.countDown();
        check(d.draw(2,2,SECOND/5)==FrameDemand.Result.TIMEOUT,"a late frame never answers a newer request");
        check(d.draw(3,3,10*SECOND)==FrameDemand.Result.DONE,"and the next one works again");
        end(slow);

        Thread closer=new Thread(()->{sleep(50);d.close();},"vkterrain demand closer (check)");
        closer.start();
        t0=System.nanoTime();
        check(d.draw(1,1,20*SECOND)==FrameDemand.Result.STOPPED&&System.nanoTime()-t0<10*SECOND,"session ends: the waiter is freed");
        check(d.draw(1,1,20*SECOND)==FrameDemand.Result.NOT_READY,"closed");
    }

    /** Output frame without a driver: what is drawn, counted and given up on. */
    private static void inWorld(){
        FakeGl gl=new FakeGl();
        FrameDemand d=new FrameDemand();
        VkTerrainOutput o=new VkTerrainOutput(OutputMode.FRAME,gl,(w,h)->{w[0]=64;h[0]=32;},d,SECOND/200);
        gl.ready=true;
        o.compose(1,2,64,32,false);
        check(gl.composes==0&&o.framesNotReady==1&&o.framesAsked==0,"no session yet: frame untouched");
        d.open();
        o.compose(1,2,0,32,false);
        check(o.framesAsked==0,"no size, nothing asked");
        o.compose(1,2,64,32,false);
        check(gl.composes==0&&o.framesLate==1&&o.framesShown==0,"late: frame untouched and counted");
        o.show();
        check(gl.shows==0,"nothing is copied over the finished frame");
        var on=new Modules.State(true,"explicit on");
        check(!VkTerrain.shown(o,on).on(),"not engaged before terrain is in a frame");

        FakeGl drawn=new FakeGl();
        VkTerrainOutput live=new VkTerrainOutput(OutputMode.FRAME,drawn,(w,h)->{w[0]=64;h[0]=32;},d,10*SECOND);
        Server server=serving(d,r->true);
        live.compose(1,2,64,32,false);
        check(drawn.composes==1&&live.framesShown==0&&live.framesUnusable==1,"finished but not usable: counted, not shown");
        drawn.ready=true;
        live.compose(1,2,64,32,false);
        JsonObject e=new JsonObject();
        live.json(e);
        JsonObject f=e.getAsJsonObject("frameInWorld");
        check(VkTerrain.shown(live,on).equals(on)&&e.get("framesShownInGameWindow").getAsLong()==1&&f.get("asked").getAsLong()==2
                &&f.get("late").getAsLong()==0&&f.get("waitLimitMs").getAsDouble()==10000&&f.has("waitMsMax"),"engaged and reported: "+e);
        // Instead of the game's terrain: only a whole picture, and with its own depth.
        check(!live.compose(1,2,64,32,true)&&live.framesPartial==1&&drawn.composes==2,"a picture that lacks something is not used alone");
        end(server);
        var isWhole=new java.util.concurrent.atomic.AtomicBoolean(true);
        Server vouching=serving(d,r->{d.finish(r,isWhole.get());return false;});
        check(live.compose(1,2,64,32,true)&&drawn.alone&&drawn.composes==3,"a whole picture is");
        check(live.compose(1,2,64,32,false)&&!drawn.alone,"next to the game's terrain it is moved a little nearer");
        isWhole.set(false);
        check(!live.compose(1,2,64,32,true)&&live.framesPartial==2,"whole counts for its own frame only");
        isWhole.set(true);
        drawn.ready=false;
        check(!live.compose(1,2,64,32,true),"finished but not usable is not drawn");
        end(vouching);
        TerrainHandoverCheck.run();   // late, refused and failing pictures among others

        String gaveUp=null;
        int tries=0;
        while(gaveUp==null&&tries<100)try{tries++;o.compose(1,2,64,32,false);}catch(IllegalStateException x){gaveUp=x.getMessage();}
        check(gaveUp!=null&&gaveUp.contains("in a row")&&tries==VkTerrainOutput.MAX_TIMEOUTS-1&&gl.composes==0,
                "gives up after "+VkTerrainOutput.MAX_TIMEOUTS+" late frames in a row: "+gaveUp+" ("+tries+")");
        o.destroy(1);
        o.compose(1,2,64,32,false);
        check(gl.closes==1&&o.framesLate==VkTerrainOutput.MAX_TIMEOUTS,"closed: nothing asked any more");
    }

    private static void lifecycle(){
        FakeGl gl=new FakeGl();
        int[] size={1920,1080};
        VkTerrainOutput o=new VkTerrainOutput(OutputMode.INSET,gl,(w,h)->{w[0]=size[0];h[0]=size[1];});
        VkDevice dev=new VkDevice(2000);
        dev.start(o,(w,h,s)->VkDeviceCheck.presenting(s,1));
        check(dev.failure==null&&dev.state.windowWidth==640&&dev.state.windowHeight==360,"Vulkan draws at the inset's size");
        var on=new Modules.State(true,"explicit on");
        o.show();
        check(gl.target==0&&o.framesShown==0&&!VkTerrain.shown(o,on).on(),"not engaged before something is on screen");
        gl.ready=true;
        o.show();
        JsonObject e=new JsonObject();
        o.json(e);
        check(VkTerrain.shown(o,on).equals(on)&&e.get("framesShownInGameWindow").getAsLong()==1,"engaged once shown");
        check(VkTerrain.shown(null,on).equals(on),"the test window is unaffected");
        size[0]=size[1]=0;
        int before=gl.shows;
        o.show();
        dev.tick();
        check(gl.shows==before&&dev.state.windowWidth==0,"minimised: nothing drawn or shown");
        dev.stop();
        o.show();
        check(gl.closes==1&&gl.shows==before&&dev.state.done,"exit lets go of the images once and shows nothing more");
        check(VkTerrain.OUTPUT==OutputMode.WINDOW||System.getProperty("vesper.vkterrain.output")!=null,"off by default");
    }
}
