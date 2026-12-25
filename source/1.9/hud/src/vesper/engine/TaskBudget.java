package vesper.engine;

import java.util.Arrays;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * Single consumer. The scheduler observes vanilla's loop, never owns or removes its entries.
 *
 * Cap rule (20 ms per packet). A cut is only a promise that the next apply() runs the suffix: the
 * deferred entries sit at the head of the FIFO, so the wait of the k-th one is the gap until the
 * next invocation plus the apply time of the k-1 deferred entries ahead of it. Nothing on the
 * client thread can run them earlier, so no forecast can rule out a hitch between the cut and the
 * next frame. The rules are therefore:
 *  - each packet is deferred at most once: while any entry of an earlier suffix is still queued,
 *    the frame drains in full instead of cutting again;
 *  - a cut must fit a plan with a quarter of headroom below the cap: elapsed drain time, plus the
 *    worst recent frame interval, plus the suffix's own apply time at the worst per-entry cost seen
 *    in this drain;
 *  - every deferred packet's real wait is measured when vanilla polls it, not at the frame start;
 *  - the first measured overrun ends deferral for the session (fail-safe latch), and the module is
 *    reported off with that reason (ModuleGuard). The cap can then
 *    be broken by at most one suffix per session, and each of its late packets counts in
 *    capOverruns (reported with deferralTripped).
 */
final class TaskBudget {
    static final long MS=1_000_000L, MAX_WAIT=20*MS;
    /** Planned worst wait. The remaining quarter of the cap absorbs jitter around the forecast. */
    static final long PLAN=MAX_WAIT*3/4;
    private static final int MAX_SKIPS=2, WINDOW=9;
    private final long[] intervals=new long[WINDOW], sorted=new long[WINDOW];
    final long ceiling;
    private long start, last, budget, forecast, worstEntry, deferredSince;
    private int cursor, samples, skips, pending;
    private boolean sampling, limited;

    // Published to the shutdown reporter without locking the packet path.
    volatile String failure;
    volatile boolean tripped;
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
        long dt=now-start;
        start=now;
        worstEntry=0;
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
        if(tripped)return;
        if(skips>=MAX_SKIPS||forecast>=PLAN) {
            if(skips>0)fullDrainsByCap++;
            return;
        }
        // Reserve four fifths of a typical frame for everything after the packet drain.
        budget=Math.min(ceiling,Math.max(50_000L,median/5));
        framesBudgeted++;
        limited=true;
    }

    /** stop(), or the game's own loop test from the first fault on: the queue then drains in full every frame. */
    boolean guarded(boolean first,boolean empty,boolean playing,LongSupplier clock,IntSupplier safeTail) {
        if(failure!=null)return empty;
        try {
            return stop(first,empty,playing,clock,safeTail);
        } catch(RuntimeException|LinkageError e) {
            fail(e);
            return empty;
        }
    }

    void fail(Throwable e) {
        failure="packet guard unavailable: "+e;
        ModuleGuard.fail("taskbudget",failure);
    }

    /** The entry polled right after this test was deferred at deferredSince: its wait ends now. */
    private void waited(long now) {
        long wait=now-deferredSince;
        if(wait>maxDeferralNs)maxDeferralNs=wait;
        if(wait>MAX_WAIT) {
            capOverruns++;
            limited=false;
            if(!tripped) {
                tripped=true;
                // Nothing is deferred any more, so the module is off. The counters keep running until the old suffix is through.
                ModuleGuard.fail("taskbudget","a deferred packet waited "+wait/1e6+" ms, over the "+MAX_WAIT/MS+" ms limit");
            }
        }
    }

    /**
     * Called at every isEmpty test, including the first test on idle frames.
     * safeTail counts only a wholly deferrable suffix, or returns zero to run to completion.
     */
    boolean stop(boolean first,boolean empty,boolean playing,LongSupplier clock,IntSupplier safeTail) {
        long now=clock.getAsLong();
        if(first)begin(now,empty,playing);
        else worstEntry=Math.max(worstEntry,now-last);
        last=now;
        if(!playing)limited=sampling=false;
        if(empty) {
            pending=skips=0;
            return true;
        }
        // Deferred entries are not yet polled while pending>0, and they are next in the FIFO.
        int ahead=pending;
        if(ahead>0) {
            pending--;
            waited(now);
        }
        if(first||!limited)return false; // At least one poll before considering the time limit.
        if(now-start<budget)return false;

        limited=false; // At most one tail inspection, even if vetoed by a critical packet.
        if(ahead>0) {
            // Part of an earlier suffix is still queued (the next poll is one of them): it was
            // already deferred once.
            fullDrainsByCap++;
            return false;
        }
        int count=safeTail.getAsInt();
        if(count<=0) {
            fullDrainsByVeto++;
            return false;
        }
        // Read the clock after the tail inspection so a stall there counts. The last suffix entry
        // waits for the rest of this frame and the next frame's interval (bounded by forecast, with
        // the elapsed drain added as margin for a later interval that stretches), then for the
        // count-1 suffix entries ahead of it.
        long cut=clock.getAsLong();
        if(cut-start+forecast+(count-1)*worstEntry>=PLAN) {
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
