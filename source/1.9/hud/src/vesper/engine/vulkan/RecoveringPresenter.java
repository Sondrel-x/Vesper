package vesper.engine.vulkan;

import java.util.ArrayDeque;
import java.util.concurrent.locks.LockSupport;

/**
 * Runs presenter sessions on the presenter thread until one ends normally. A session owns everything from the Vulkan
 * instance down and has torn all of it down when it returns, so recovering from a lost device or surface is simply a new
 * session on the same window. Attempts are bounded (Policy): a GPU that keeps failing ends in PresentState.fail, which the
 * owner treats like any other presenter failure (window closed, OpenGL output untouched).
 *
 * A failure that is not a loss ends the run at once, unless it happens while setting up after a loss: right after a driver
 * reset the device can be missing for a moment, so that attempt is retried under the same bound.
 *
 * Plain Java: the unit check drives it with fake sessions.
 */
public final class RecoveringPresenter implements Runnable{
    public enum Kind{ENDED, LOST, FAILED}
    /** How a session ended; ran = it got as far as presenting frames. */
    public record Outcome(Kind kind,String why,boolean ran){
        static final Outcome OK=new Outcome(Kind.ENDED,null,true);
    }
    public interface Session{Outcome run();}
    /** Builds session number `attempt` (0 = the first; anything later is a recovery). Presenter thread. */
    public interface Sessions{Session create(int attempt);}

    /** At most `max` recoveries in any `windowNs`, waiting baseNs, 2*baseNs, 4*baseNs... before them. */
    public static final class Policy{
        private final int max;
        private final long windowNs, baseNs;
        private final ArrayDeque<Long> recent=new ArrayDeque<>();
        public Policy(int max,long windowNs,long baseNs){
            this.max=max;
            this.windowNs=windowNs;
            this.baseNs=baseNs;
        }
        /** Nanoseconds to wait before the next attempt, or -1 to give up. */
        public long next(long now){
            while(!recent.isEmpty()&&now-recent.peekFirst()>windowNs)recent.pollFirst();
            if(recent.size()>=max)return -1;
            long wait=baseNs<<Math.min(recent.size(),10);
            recent.addLast(now);
            return wait;
        }
    }

    static final long WINDOW_NS=60_000_000_000L, BASE_NS=250_000_000L, SLICE_NS=20_000_000L;

    private final PresentState state;
    private final Policy policy;
    private final Sessions sessions;

    /** vesper.vkdevice.recoveries: recoveries allowed per minute (default 3, 0 = a loss is final). */
    public static RecoveringPresenter live(PresentState state,Sessions sessions){
        int max=Math.max(0,Math.min(20,Integer.getInteger("vesper.vkdevice.recoveries",3)));
        return new RecoveringPresenter(state,new Policy(max,WINDOW_NS,BASE_NS),sessions);
    }
    public RecoveringPresenter(PresentState state,Policy policy,Sessions sessions){
        this.state=state;
        this.policy=policy;
        this.sessions=sessions;
    }

    @Override public void run(){
        try{
            boolean lost=false;
            for(int attempt=0;;attempt++){
                Outcome o=sessions.create(attempt).run();
                if(o.kind()==Kind.ENDED)return;
                boolean retry=o.kind()==Kind.LOST||lost&&!o.ran();
                if(!retry){state.fail(o.why());return;}
                lost=true;
                state.losses.incrementAndGet();
                state.lastLoss=o.why();
                if(state.shouldStop()){state.status=PresentState.STOPPED;return;}
                long wait=policy.next(System.nanoTime());
                if(wait<0){state.fail(o.why()+" (gave up after "+state.recoveries.get()+" recoveries)");return;}
                state.status=PresentState.RECOVERING;
                System.err.println("Vesper engine: Vulkan presenter lost ("+o.why()+"), recovering");
                long until=System.nanoTime()+wait;
                while(System.nanoTime()<until&&!state.shouldStop())LockSupport.parkNanos(Math.min(SLICE_NS,Math.max(1,until-System.nanoTime())));
                if(state.shouldStop()){state.status=PresentState.STOPPED;return;}
            }
        }catch(RuntimeException|LinkageError e){
            state.fail("presenter session fault: "+e);
        }finally{
            state.done=true;
        }
    }
}
