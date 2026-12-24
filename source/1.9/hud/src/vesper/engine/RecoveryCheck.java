package vesper.engine;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import vesper.engine.vulkan.PresentState;
import vesper.engine.vulkan.RecoveringPresenter;
import vesper.engine.vulkan.RecoveringPresenter.Kind;
import vesper.engine.vulkan.RecoveringPresenter.Outcome;
import vesper.engine.vulkan.RecoveringPresenter.Policy;
import vesper.engine.vulkan.TerrainFeed;

/** Device-loss recovery with scripted sessions: retried, bounded, stopped at exit; other failures stay final. No Vulkan. */
final class RecoveryCheck{
    private RecoveryCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vulkan recovery: "+what);}
    private static final long MINUTE=60_000_000_000L;

    /** Runs the script (one outcome per session) and returns the state; sessions that "ran" presented one frame. */
    private static PresentState play(int max,AtomicInteger sessions,Outcome... script){
        PresentState s=new PresentState(1,1);
        new RecoveringPresenter(s,new Policy(max,MINUTE,1),attempt->()->{
            check(attempt==sessions.getAndIncrement(),"attempt number");
            Outcome o=script[attempt];
            if(o.ran()){s.running();s.framesPresented.incrementAndGet();}
            if(o.kind()==Kind.ENDED)s.status=PresentState.STOPPED;
            return o;
        }).run();
        check(s.done,"done after the last session");
        return s;
    }

    static void run(){
        Policy p=new Policy(3,MINUTE,250);
        check(p.next(0)==250&&p.next(1)==500&&p.next(2)==1000&&p.next(3)==-1,"backoff doubles, then gives up");
        check(p.next(MINUTE+3)==250,"attempts older than the window no longer count");
        check(new Policy(0,MINUTE,250).next(0)==-1,"zero recoveries: a loss is final");

        Outcome ended=new Outcome(Kind.ENDED,null,true), lost=new Outcome(Kind.LOST,"VK_ERROR_DEVICE_LOST",true),
                broken=new Outcome(Kind.FAILED,"no format",true), setup=new Outcome(Kind.FAILED,"no Vulkan device",false);
        AtomicInteger n=new AtomicInteger();
        PresentState s=play(3,n,ended);
        check(n.get()==1&&s.failure==null&&s.losses.get()==0&&s.recoveries.get()==0,"clean run is one session");

        n.set(0);
        s=play(3,n,lost,ended);
        check(n.get()==2&&s.failure==null&&s.losses.get()==1&&s.recoveries.get()==1&&s.lastLoss.contains("DEVICE_LOST")
                &&s.status.equals(PresentState.STOPPED),"one loss recovered");

        n.set(0);
        s=play(3,n,lost,setup,ended);
        check(n.get()==3&&s.failure==null&&s.recoveries.get()==1,"a device missing right after a loss is retried");

        n.set(0);
        s=play(2,n,lost,lost,lost,ended);
        check(n.get()==3&&s.status.equals(PresentState.FAILED)&&s.failure.contains("gave up")&&s.losses.get()==3,"bounded: "+s.failure);

        n.set(0);
        s=play(3,n,broken,ended);
        check(n.get()==1&&s.failure.equals("no format")&&s.losses.get()==0,"another failure is final");
        n.set(0);
        s=play(3,n,setup,ended);
        check(n.get()==1&&s.failure.equals("no Vulkan device"),"no Vulkan at the start is final");
        n.set(0);
        s=play(3,n,lost,broken,ended);
        check(n.get()==2&&s.failure.equals("no format"),"a failure after presenting again is final");

        // Game exit during the wait: no new session on a window that is about to go.
        PresentState exit=new PresentState(1,1);
        AtomicInteger started=new AtomicInteger();
        new RecoveringPresenter(exit,new Policy(3,MINUTE,30_000_000_000L),attempt->()->{
            started.incrementAndGet();
            Thread t=new Thread(()->{
                VkDeviceCheck.await(()->exit.status.equals(PresentState.RECOVERING),"recovering");
                exit.stop.set(true);
            });
            t.setDaemon(true);
            t.start();
            return lost;
        }).run();
        check(started.get()==1&&exit.done&&exit.failure==null&&exit.status.equals(PresentState.STOPPED),"exit during recovery");
        PresentState threw=new PresentState(1,1);
        new RecoveringPresenter(threw,new Policy(3,MINUTE,1),attempt->{throw new IllegalStateException("boom");}).run();
        check(threw.done&&threw.failure.contains("boom"),"a session that cannot be built ends the run");

        // Recovering is never reported as engaged, even with earlier frames.
        VkDevice dev=new VkDevice(100);
        PresentState mid=new PresentState(1,1);
        mid.framesPresented.set(5);
        mid.status=PresentState.RECOVERING;
        mid.lastLoss="VK_ERROR_SURFACE_LOST_KHR";
        dev.hooked=true;
        dev.state=mid;
        var state=dev.snapshot(new com.google.gson.JsonObject(),new Modules.State(true,"explicit on"));
        check(!state.on()&&state.reason().startsWith("recovering"),"recovering: "+state);

        // The feed after a loss: empty, still open, same layout, lists must be sent again.
        TerrainFeed f=new TerrainFeed(1<<20);
        f.layout(VkTerrainCheck.LAYOUT);
        f.camera(new TerrainFeed.Camera(new float[16],0,0,0));
        f.upload(1,TerrainFeed.SOLID,28,0,4,6,VkTerrainCheck.vertices(4,28,0),null);
        f.view(1,new long[]{1},null,null);
        f.atlas(new int[]{4},new int[]{4},java.nio.ByteBuffer.allocateDirect(64));
        f.restart();
        check(f.drain().isEmpty()&&f.queuedBytes()==0&&f.latestView()==null&&f.atlasNewerThan(0)==null&&!f.viewAgain(2),"restart empties the feed");
        check(!f.closed()&&f.layout()!=null&&f.upload(1,TerrainFeed.SOLID,28,0,4,6,VkTerrainCheck.vertices(4,28,0),null),"feed goes on after restart");
        System.out.println("Vesper engine Vulkan recovery verified.");
    }
}
