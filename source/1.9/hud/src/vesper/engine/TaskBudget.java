package vesper.engine;

import java.util.Arrays;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * Single consumer. The scheduler observes vanilla's loop, never owns or removes its entries.
 *
 * Cap rule (20 ms per packet): a cut is only a promise that the next apply() runs the suffix, so
 * the wait of a deferred packet is the gap until that next invocation. Three rules keep it under
 * the cap:
 *  - each packet is deferred at most once: while any entry of an earlier suffix is still queued,
 *    the frame drains in full instead of cutting again;
 *  - the gap is forecast from the worst recent interval, not the median, and must fit a plan
 *    with headroom below the cap (a median hides exactly the hitches that broke the cap);
 *  - an observed overrun (a hitch nobody could forecast) suspends deferral for a cooldown.
 */
final class TaskBudget {
    static final long MS=1_000_000L, MAX_WAIT=20*MS;
    /** Planned worst wait. The remaining quarter of the cap absorbs jitter around the forecast. */
    static final long PLAN=MAX_WAIT*3/4;
    static final long COOLDOWN=1_000*MS;
    private static final int MAX_SKIPS=2, WINDOW=9;
    private final long[] intervals=new long[WINDOW], sorted=new long[WINDOW];
    final long ceiling;
    private long start, budget, forecast, deferredSince, quietUntil;
    private int cursor, samples, skips, pending;
    private boolean sampling, limited, cooling;

    // Published to the shutdown reporter without locking the packet path.
    volatile String failure;
    volatile long framesBudgeted, framesDeferred, tasksDeferred, maxDeferralNs, fullDrainsByCap, fullDrainsByVeto,
            capOverruns;

    TaskBudget(String ms) {
        double value;
        try { value=Double.parseDouble(ms); }
        catch(NumberFormatException e) { value=1; }
        if(!Double.isFinite(value)||value<=0)value=1;
        ceiling=Math.round(Math.clamp(value,0.05,8.0)*MS);
    }

    private void begin(long now,boolean empty,boolean playing) {
        if(skips>0) {
            // Deferred entries sit at the head of the FIFO: they run right after this test.
            long age=now-deferredSince;
            if(age>maxDeferralNs)maxDeferralNs=age;
            if(age>MAX_WAIT) {
                capOverruns++;
                quietUntil=now+COOLDOWN;
                cooling=true;
            }
        }
        long dt=now-start;
        start=now;
        limited=false;
        if(!playing||!sampling||dt<=0) {
            samples=cursor=0;
            sampling=playing;
            return;
        }
        intervals[cursor]=dt;
        cursor=(cursor+1)%WINDOW;
        if(samples<WINDOW)samples++;
        if(empty||samples<WINDOW)return;

        System.arraycopy(intervals,0,sorted,0,WINDOW);
        Arrays.sort(sorted);
        long median=sorted[WINDOW/2];
        forecast=Math.max(dt,sorted[WINDOW-1]);
        if(cooling&&now-quietUntil>=0)cooling=false;
        if(skips>=MAX_SKIPS||forecast>=PLAN||cooling) {
            if(skips>0)fullDrainsByCap++;
            return;
        }
        // Reserve four fifths of a typical frame for everything after the packet drain.
        budget=Math.min(ceiling,Math.max(50_000L,median/5));
        framesBudgeted++;
        limited=true;
    }

    /**
     * Called at every isEmpty test, including the first test on idle frames.
     * safeTail counts only a wholly deferrable suffix, or returns zero to run to completion.
     */
    boolean stop(boolean first,boolean empty,boolean playing,LongSupplier clock,IntSupplier safeTail) {
        long now=clock.getAsLong();
        if(first)begin(now,empty,playing);
        if(!playing)limited=sampling=false;
        if(empty) {
            pending=skips=0;
            return true;
        }
        if(first||!limited)return false; // At least one poll before considering the time limit.
        if(pending>0)pending--;
        if(now-start<budget)return false;

        limited=false; // At most one tail inspection, even if vetoed by a critical packet.
        if(pending>0) {
            // Part of an earlier suffix is still queued: it was already deferred once.
            fullDrainsByCap++;
            return false;
        }
        int count=safeTail.getAsInt();
        if(count<=0) {
            fullDrainsByVeto++;
            return false;
        }
        // Read the clock after the tail inspection so a stall there counts. The suffix waits for
        // the rest of this frame plus, at most, one forecast interval.
        long cut=clock.getAsLong();
        if(cut-start+forecast>=PLAN) {
            fullDrainsByCap++;
            return false;
        }
        deferredSince=cut;
        skips++;
        framesDeferred++;
        tasksDeferred+=count; // Never double counted: a deferred entry is never deferred again.
        pending=count;
        return true;
    }
}
