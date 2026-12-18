package vesper.engine;

import com.google.gson.JsonObject;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.LongSupplier;

/** Shared render-thread allowance. Sodium owns every result, including deferred ones. */
public final class UploadBudget {
    static final long LIMIT_NS=2_000_000;
    static final int BATCH=8, MAX_PENDING=64;
    static final UploadBudget LIVE=new UploadBudget(System::nanoTime);
    private final LongSupplier time;
    private long frame, spent;
    volatile long uploadsDeferred, maxFrameUploadNs, sectionsAdmittedLate, admitted;
    volatile int pending, peakPending;
    volatile long pressureDrains, urgentDrains;
    volatile boolean failed, seen;
    private boolean repeat;

    static boolean repeatedPass() { return LIVE.repeat; }
    private Drain current;

    UploadBudget(LongSupplier time) { this.time=time; }

    // Keep backlog counts local to the manager, without retaining old worlds.
    public static final class Drain {
        private int remaining, late;
        private boolean more;
        private boolean urgent, classified;

        public void blocking(int count) {
            classified=true;
            urgent|=count>0;
        }

        public void directResult() { urgent=true; }
        private ConcurrentLinkedDeque<?> queue;

        public void upload(Runnable original) {
            LIVE.seen=true;
            if(!classified)LIVE.failed=true;
            classified=false;
            LIVE.run(this,FrameClock.uploadFrame(),original);
        }

        public Object poll(ConcurrentLinkedDeque<?> results) {
            return LIVE.poll(this,results);
        }
    }

    Object poll(Drain d,ConcurrentLinkedDeque<?> results) {
        if(current!=d||failed)return results.poll(); // Includes Sodium's destroy() drain.
        d.queue=results;
        if(d.remaining==0) {
            d.more=!results.isEmpty();
            return null;
        }
        Object result=results.poll();
        if(result!=null) {
            d.remaining--;
            admitted++;
            if(d.late>0) {
                d.late--;
                sectionsAdmittedLate++;
            }
        }
        return result;
    }

    void run(Drain d,long stamp,Runnable original) {
        if(stamp==0||failed||current!=null) {
            original.run();
            return;
        }
        if(frame!=stamp) {
            frame=stamp;
            spent=0;
        }
        current=d;
        long start=time.getAsLong();
        try {
            boolean flush=d.urgent;
            d.urgent=false;
            if(flush)urgentDrains++;
            while(true) {
                d.queue=null;
                d.remaining=flush?Integer.MAX_VALUE:spent<LIMIT_NS?BATCH:0;
                d.more=false;
                original.run();
                repeat=true;
                long now=time.getAsLong();
                spent+=now-start;
                start=now;
                maxFrameUploadNs=Math.max(maxFrameUploadNs,spent);
                if(d.queue==null) {
                    failed=true; // Missing poll hook: original already drained normally.
                    return;
                }
                if(!d.more) {
                    pending=0;
                    break;
                }
                if(spent<LIMIT_NS)continue;
                // Only the render thread removes items. Workers append behind
                // the surviving deferred prefix represented by d.late.
                int depth=d.queue.size();
                peakPending=Math.max(peakPending,depth);
                if(depth>MAX_PENDING) {
                    pressureDrains++;
                    flush=true;
                    continue;
                }
                pending=depth;
                uploadsDeferred+=Math.max(0,depth-d.late);
                d.late=depth;
                break;
            }
        } catch(RuntimeException|Error error) {
            failed=true;
            throw error; // Never retry a partially completed Sodium upload.
        } finally {
            repeat=false;
            current=null;
            d.queue=null;
        }
    }

    static Modules.State report(JsonObject entry,Modules.State state) {
        entry.addProperty("uploadsDeferred",LIVE.uploadsDeferred);
        entry.addProperty("maxFrameUploadNs",LIVE.maxFrameUploadNs);
        entry.addProperty("sectionsAdmittedLate",LIVE.sectionsAdmittedLate);
        entry.addProperty("sectionsAdmitted",LIVE.admitted);
        entry.addProperty("pendingUploads",LIVE.pending);
        entry.addProperty("peakPendingUploads",LIVE.peakPending);
        entry.addProperty("pressureDrains",LIVE.pressureDrains);
        entry.addProperty("urgentDrains",LIVE.urgentDrains);
        if(!state.on())return state;
        var clock=FrameClock.counters();
        if(LIVE.failed||clock==null||clock.failure!=null)return new Modules.State(false,"upload or frame hook unavailable");
        if(clock.observed()&&!LIVE.seen)return new Modules.State(false,"upload hook unavailable");
        if(LIVE.admitted==0||!clock.observed())return new Modules.State(false,"awaiting frames and completed uploads");
        return state;
    }
}
