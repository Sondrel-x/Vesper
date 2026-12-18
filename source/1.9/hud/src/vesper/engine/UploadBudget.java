package vesper.engine;

import com.google.gson.JsonObject;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.LongSupplier;

/** Shared render-thread allowance. Sodium owns every result, including deferred ones. */
public final class UploadBudget {
    static final long LIMIT_NS=2_000_000;
    static final int BATCH=8;
    static final UploadBudget LIVE=new UploadBudget(System::nanoTime);
    private final LongSupplier time;
    private long frame, spent;
    long uploadsDeferred, maxFrameUploadNs, sectionsAdmittedLate, admitted;
    boolean failed;
    private Drain current;

    UploadBudget(LongSupplier time) { this.time=time; }

    // Keep backlog counts local to the manager, without retaining old worlds.
    public static final class Drain {
        private int remaining, late;
        private boolean more;
        private long countedFrame;
        private ConcurrentLinkedDeque<?> queue;

        public void upload(Runnable original) {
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
            do {
                d.remaining=spent<LIMIT_NS?BATCH:0;
                d.more=false;
                original.run();
                long now=time.getAsLong();
                spent+=now-start;
                start=now;
                maxFrameUploadNs=Math.max(maxFrameUploadNs,spent);
                if(d.queue==null) {
                    failed=true; // Missing poll hook: original already drained normally.
                    return;
                }
            } while(d.more&&spent<LIMIT_NS);
            if(d.more&&d.countedFrame!=stamp) {
                // Snapshot once per blocked frame. New arrivals append behind this FIFO prefix.
                d.late=d.queue.size();
                uploadsDeferred+=d.late;
                d.countedFrame=stamp;
            }
        } catch(RuntimeException|Error error) {
            failed=true;
            throw error; // Never retry a partially completed Sodium upload.
        } finally {
            current=null;
            d.queue=null;
        }
    }

    static Modules.State report(JsonObject entry,Modules.State state) {
        entry.addProperty("uploadsDeferred",LIVE.uploadsDeferred);
        entry.addProperty("maxFrameUploadNs",LIVE.maxFrameUploadNs);
        entry.addProperty("sectionsAdmittedLate",LIVE.sectionsAdmittedLate);
        entry.addProperty("sectionsAdmitted",LIVE.admitted);
        if(!state.on())return state;
        var clock=FrameClock.counters();
        if(LIVE.failed||clock==null||clock.failure!=null)return new Modules.State(false,"upload or frame hook unavailable");
        if(LIVE.admitted==0||!clock.observed())return new Modules.State(false,"awaiting frames and completed uploads");
        return state;
    }
}
