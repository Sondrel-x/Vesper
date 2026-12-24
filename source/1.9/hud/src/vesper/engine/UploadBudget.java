package vesper.engine;

import com.google.gson.JsonObject;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.LongSupplier;

/** Shared render-thread allowance. Sodium owns every result, including deferred ones. */
public final class UploadBudget {
    static final long LIMIT_NS=2_000_000;
    static final int FRAME_LIMIT=16, PRESSURE_THRESHOLD=64;
    static final UploadBudget LIVE=new UploadBudget(System::nanoTime);
    private final LongSupplier time;
    private final int adaptiveFps;
    volatile long pressureStops;
    private long frame, spent, start;
    volatile long uploadsDeferred, maxFrameUploadNs, sectionsAdmittedLate, admitted;
    volatile int pending, peakPending;
    volatile long excessSections, urgentDrains;
    volatile boolean failed, seen;
    private int frameSections;
    volatile int maxFrameSections, worstFrameSections;

    private boolean poolLimited;
    private FramePool pool;
    private Drain current;

    UploadBudget(LongSupplier time) {
        this(time,Boolean.getBoolean("vesper.engine.joinpressure")?Integer.getInteger("vesper.targetFps",60):0);
    }

    UploadBudget(LongSupplier time,int adaptiveFps) {
        this.time=time;
        this.adaptiveFps=adaptiveFps;
    }

    // Keep backlog counts local to the manager, without retaining old worlds.
    public static final class Drain {
        private JoinPressure pressure;
        private boolean pressureLimited;
        private int remaining, late, accepted;
        private boolean polled, relieved;
        private boolean urgent, classified;

        public void blocking(int count) {
            classified=true;
            urgent|=count>0;
        }

        public void directResult() { urgent=true; }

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
        d.polled=true;
        if(d.remaining==0) {
            if(results.isEmpty())return null;
            // Measure the uncollected tail before granting any extra work.
            // Workers append behind the deferred prefix. Only Sodium removes it.
            int depth=results.size();
            peakPending=Math.max(peakPending,depth);
            // Bound the deferred snapshot even after time or pool exhaustion.
            // Leave concurrent arrivals for the next call so producers cannot
            // keep the render thread collecting indefinitely.
            int excess=depth-PRESSURE_THRESHOLD;
            if(excess>0&&!d.relieved) {
                d.relieved=true;
                excessSections+=excess;
                d.remaining=excess;
            } else {
                if(poolLimited&&frameSections+d.accepted<FRAME_LIMIT)pool.uploadStops++;
                if(d.pressureLimited&&frameSections+d.accepted==8)pressureStops++;
                pending=depth;
                uploadsDeferred+=Math.max(0,depth-d.late);
                d.late=depth;
                return null;
            }
        }
        Object result=results.poll();
        if(result!=null) {
            d.remaining--;
            d.accepted++;
            if(d.late>0) {
                d.late--;
            }
        }
        return result;
    }

    void run(Drain d,long stamp,Runnable original) {
        run(d,stamp,original,FrameClock.shared());
    }

    void run(Drain d,long stamp,Runnable original,FramePool shared) {
        if(stamp==0||failed||current!=null) {
            original.run();
            return;
        }
        if(frame!=stamp) {
            frame=stamp;
            spent=0;
            frameSections=0;
        }
        current=d;
        pool=shared;
        start=time.getAsLong();
        try {
            boolean flush=d.urgent;
            d.urgent=false;
            if(flush)urgentDrains++;
            // Awaited and direct results may be anywhere in the FIFO.
            // Preserve the entire native drain for these urgent calls.
            // Reserve the first eight FIFO entries even if tasks or terrain spent the pool.
            poolLimited=!flush&&pool!=null&&pool.remaining(start)==0;
            int limit=poolLimited?8:FRAME_LIMIT;
            d.pressureLimited=false;
            if(adaptiveFps>0) {
                var clock=FrameClock.counters();
                if(clock==null)d.pressure=null;
                else {
                    if(d.pressure==null)d.pressure=new JoinPressure(adaptiveFps);
                    int cap=d.pressure.limit(stamp,clock.frames.count(),d.late);
                    if(!flush&&cap<limit&&spent<LIMIT_NS) {
                        limit=cap;
                        d.pressureLimited=true;
                    }
                }
            }
            d.remaining=flush?Integer.MAX_VALUE:
                    spent>=LIMIT_NS?0:Math.max(0,limit-frameSections);
            d.relieved=false;
            d.polled=false;
            d.accepted=0;
            int carried=d.late;
            pending=0;
            original.run();
            spent+=time.getAsLong()-start;
            if(!d.polled) {
                failed=true;
                return;
            }
            admitted+=d.accepted;
            sectionsAdmittedLate+=Math.min(carried,d.accepted);
            frameSections+=d.accepted;
            maxFrameSections=Math.max(maxFrameSections,frameSections);
            if(spent>maxFrameUploadNs) {
                worstFrameSections=frameSections;
                maxFrameUploadNs=spent;
            }
        } catch(RuntimeException|Error error) {
            failed=true;
            throw error; // Never retry a partially completed Sodium upload.
        } finally {
            current=null;
            pool=null;
        }
    }

    static Modules.State report(JsonObject entry,Modules.State state) {
        entry.addProperty("joinpressure",state.on()&&LIVE.adaptiveFps>0);
        entry.addProperty("joinPressureStops",LIVE.pressureStops);
        entry.addProperty("uploadsDeferred",LIVE.uploadsDeferred);
        entry.addProperty("maxFrameUploadNs",LIVE.maxFrameUploadNs);
        entry.addProperty("worstFrameSections",LIVE.worstFrameSections);
        entry.addProperty("maxFrameSections",LIVE.maxFrameSections);
        entry.addProperty("sectionsAdmittedLate",LIVE.sectionsAdmittedLate);
        entry.addProperty("sectionsAdmitted",LIVE.admitted);
        entry.addProperty("pendingUploads",LIVE.pending);
        entry.addProperty("peakPendingUploads",LIVE.peakPending);
        entry.addProperty("excessSections",LIVE.excessSections);
        entry.addProperty("urgentDrains",LIVE.urgentDrains);
        if(!state.on())return state;
        var clock=FrameClock.counters();
        if(LIVE.failed||clock==null||clock.failure!=null)return new Modules.State(false,"upload or frame hook unavailable");
        if(clock.observed()&&!LIVE.seen)return new Modules.State(false,"upload hook unavailable");
        if(LIVE.admitted==0||!clock.observed())return new Modules.State(false,"awaiting frames and completed uploads");
        return state;
    }
}
