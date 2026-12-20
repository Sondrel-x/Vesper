package vesper.engine;

import com.google.gson.JsonObject;
import java.util.concurrent.atomic.LongAdder;

/**
 * Observes by default. -Dvesper.engine.framepool=on additionally coordinates the two
 * installed terrain budgets using separate union accounting. Only the installing thread (the
 * render thread) is measured; other threads (the integrated server's batcher and light queue) are
 * counted as offThreadCalls and ignored.
 *
 * Frame boundary: MinecraftClient.render HEAD (frameStart) to the next HEAD. workEnd is render TAIL,
 * so workMs includes the buffer swap. Consumer spend is attributed to the frame it finishes in.
 */
public final class FrameClock {
    public static final int TASK=0, LIGHT=1, FAR=2, UPLOAD=3;
    static final int CONSUMERS=4;
    static final String[] NAMES={"taskbudget","lightbudget","farbudget","upload"};
    private static volatile FrameClock active;

    private final Thread owner;
    private final long[] spend=new long[CONSUMERS], since=new long[CONSUMERS];
    private final boolean[] open=new boolean[CONSUMERS];
    private long frameStart;
    final Histogram frames=new Histogram(), work=new Histogram(), sum=new Histogram();
    final Histogram[] consumers=new Histogram[CONSUMERS];
    final long[] calls=new long[CONSUMERS];
    final LongAdder offThreadCalls=new LongAdder();
    volatile String failure;

    FrameClock(Thread owner) {
        this.owner=owner;
        for(int i=0;i<CONSUMERS;i++)consumers[i]=new Histogram();
    }

    static void install() {
        var c=new FrameClock(Thread.currentThread());
        if(Modules.STARTUP.get("framepool").on())
            c.pool=new FramePool(Integer.getInteger("vesper.targetFps",60));
        active=c;
    }

    private FramePool pool;

    static Modules.State poolReport(JsonObject out,Modules.State state) {
        var c=active;
        if(c==null||c.failure!=null||c.pool==null||UploadBudget.LIVE.failed||!FarBudgetHook.controlsTerrain())
            return new Modules.State(false,"terrain hooks unavailable");
        c.pool.report(out);
        return c.pool.uploadStops>0||c.pool.farCuts>0 ? state :
                new Modules.State(false,"no shared budget decisions");
    }

    static FramePool shared() {
        var c=active;
        if(c==null||c.pool==null||c.failure!=null||c.owner!=Thread.currentThread()
                ||!UploadBudget.LIVE.seen||UploadBudget.LIVE.failed||!FarBudgetHook.controlsTerrain())return null;
        return c.pool;
    }

    static long uploadFrame() {
        var c=active;
        return c!=null&&c.failure==null&&c.owner==Thread.currentThread()?c.frameStart:0;
    }

    static FrameClock counters() { return active; }
    static void activate(FrameClock clock) { active=clock; } // FrameClockCheck only.

    // ---- Mixin entry points. Each is a no-op unless installed and healthy. A fault freezes the clock: it stays
    // installed so the report still carries the fault reason and everything measured before it, but records nothing more.

    public static void frameStart() {
        var c=active;
        if(c!=null&&c.failure==null)try { c.frameStart(System.nanoTime(),Thread.currentThread()); } catch(RuntimeException e) { c.fail(e); }
    }
    public static void workEnd() {
        var c=active;
        if(c!=null&&c.failure==null)try { c.workEnd(System.nanoTime(),Thread.currentThread()); } catch(RuntimeException e) { c.fail(e); }
    }
    public static void begin(int consumer) {
        var c=active;
        if(c!=null&&c.failure==null)try { c.begin(consumer,System.nanoTime(),Thread.currentThread()); } catch(RuntimeException e) { c.fail(e); }
    }
    public static void end(int consumer) {
        var c=active;
        if(c!=null&&c.failure==null)try { c.end(consumer,System.nanoTime(),Thread.currentThread()); } catch(RuntimeException e) { c.fail(e); }
    }
    /** A queue drained by repeated polls: the first poll opens the span, the poll that yields nothing closes it. */
    public static void poll(int consumer,boolean drained) {
        var c=active;
        if(c!=null&&c.failure==null)try { c.poll(consumer,drained,System.nanoTime(),Thread.currentThread()); } catch(RuntimeException e) { c.fail(e); }
    }

    private synchronized void fail(RuntimeException e) {
        if(failure!=null)return; // Keep the first fault; a racing off-thread call must not overwrite it.
        failure="frame clock fault: "+e;
        System.err.println("Vesper engine: frameclock frozen, "+failure);
    }

    // ---- Core, driven with an explicit clock so FrameClockCheck can prove it. ----

    void frameStart(long now,Thread thread) {
        if(thread!=owner)return;
        if(frameStart!=0&&now>frameStart) {
            frames.record(now-frameStart);
            long total=0;
            for(int i=0;i<CONSUMERS;i++) {
                consumers[i].record(spend[i]);
                total+=spend[i];
            }
            sum.record(total);
        }
        // A span still open at a frame boundary lost its closing call (an exception unwound it). Drop it.
        java.util.Arrays.fill(spend,0);
        java.util.Arrays.fill(open,false);
        if(pool!=null)pool.rollover(frameStart,now);
        frameStart=now;
    }

    void workEnd(long now,Thread thread) {
        if(thread==owner&&frameStart!=0&&now>=frameStart)work.record(now-frameStart);
    }

    void begin(int consumer,long now,Thread thread) {
        if(thread!=owner) { offThreadCalls.increment(); return; }
        if(consumer!=UPLOAD||!UploadBudget.repeatedPass())calls[consumer]++;
        if(pool!=null)pool.span(consumer,now,true);
        open[consumer]=true;
        since[consumer]=now;
    }

    void end(int consumer,long now,Thread thread) {
        if(thread!=owner)return;
        if(pool!=null)pool.span(consumer,now,false);
        if(!open[consumer])return;
        open[consumer]=false;
        if(now>since[consumer])spend[consumer]+=now-since[consumer];
    }

    void poll(int consumer,boolean drained,long now,Thread thread) {
        if(thread!=owner) { offThreadCalls.increment(); return; }
        if(!open[consumer]) {
            if(drained)return; // An idle check: nothing ran.
            calls[consumer]++;
            open[consumer]=true;
            since[consumer]=now;
        } else if(drained) end(consumer,now,thread);
    }

    boolean observed() { return frames.count()>0; }

    /** Engaged only once a real frame boundary was measured and nothing failed. */
    static Modules.State report(JsonObject entry,Modules.State state) {
        var c=active;
        if(c==null) {
            entry.addProperty("frames",0);
            return new Modules.State(false,state.on()?"frame clock not installed":state.reason());
        }
        c.write(entry);
        if(c.failure!=null)return new Modules.State(false,c.failure);
        if(!c.observed())return new Modules.State(false,"awaiting frame hook");
        return state;
    }

    void write(JsonObject entry) {
        entry.addProperty("frames",frames.count());
        entry.add("frameMs",frames.json(false));
        entry.add("workMs",work.json(false));
        entry.add("budgetedSumMs",sum.json(true));
        JsonObject per=new JsonObject();
        for(int i=0;i<CONSUMERS;i++) {
            JsonObject o=consumers[i].json(true);
            o.addProperty("calls",calls[i]);
            per.add(NAMES[i],o);
        }
        entry.add("consumers",per);
        // The Sodium upload hook (UploadMixin) is an unverified optional target: it is a clean miss if Sodium renamed it.
        // Zero calls means "not measured", never "uploads cost nothing"; consumers of this report must check this first.
        entry.addProperty("uploadHookSeen",calls[UPLOAD]>0);
        entry.addProperty("offThreadCalls",offThreadCalls.sum());
        if(failure!=null)entry.addProperty("failure",failure);
    }

    /**
     * Log-linear histogram of nanosecond values: 8 sub-buckets per octave (≤12.5% error), a zero bucket
     * and a sub-microsecond bucket. Fixed size, no allocation when recording. Single writer.
     */
    static final class Histogram {
        static final int SIZE=2+31*8;
        private final long[] buckets=new long[SIZE];
        private volatile long count, total, max;

        static int index(long ns) {
            if(ns<=0)return 0;
            if(ns<1024)return 1;
            int e=Math.min(40,63-Long.numberOfLeadingZeros(ns));
            int mant=e==40&&ns>=(1L<<41)?7:(int)((ns>>>(e-3))&7);
            return 2+(e-10)*8+mant;
        }
        static long upper(int index) {
            if(index==0)return 0;
            if(index==1)return 1023;
            int e=10+(index-2)/8, mant=(index-2)%8;
            return ((8L+mant+1)<<(e-3))-1;
        }

        void record(long ns) {
            buckets[index(ns)]++;
            if(ns>0)total+=ns;
            if(ns>max)max=ns;
            count++;
        }
        long count() { return count; }
        long active() { return count-buckets[0]; }
        long max() { return max; }
        long total() { return total; }

        /** Upper bound of the bucket holding the q-quantile, capped by the exact maximum. */
        long quantile(double q,boolean activeOnly) {
            long[] b=buckets.clone();
            long n=0;
            for(int i=activeOnly?1:0;i<SIZE;i++)n+=b[i];
            if(n==0)return 0;
            long rank=Math.max(1,(long)Math.ceil(q*n)), seen=0;
            for(int i=activeOnly?1:0;i<SIZE;i++) {
                seen+=b[i];
                if(seen>=rank)return Math.min(upper(i),max);
            }
            return max;
        }

        JsonObject json(boolean withActive) {
            JsonObject o=new JsonObject();
            o.addProperty("p50",quantile(0.50,false)/1e6);
            o.addProperty("p99",quantile(0.99,false)/1e6);
            o.addProperty("p999",quantile(0.999,false)/1e6);
            o.addProperty("max",max/1e6);
            o.addProperty("total",total/1e6);
            if(withActive) {
                o.addProperty("activeFrames",active());
                o.addProperty("p99Active",quantile(0.99,true)/1e6);
            }
            return o;
        }
    }
}
