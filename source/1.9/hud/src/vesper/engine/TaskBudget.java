package vesper.engine;

import java.util.Arrays;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/** Single consumer. The scheduler observes vanilla's loop, never owns or removes its entries. */
final class TaskBudget {
    private static final long MS=1_000_000L, MAX_WAIT=20*MS;
    private static final int MAX_SKIPS=2, WINDOW=9;
    private final long[] intervals=new long[WINDOW], sorted=new long[WINDOW];
    final long ceiling;
    private long start, budget, forecast, deferredSince;
    private int cursor, samples, skips, pending;
    private boolean sampling, limited;

    // Published to the shutdown reporter without locking the packet path.
    volatile String failure;
    volatile long framesBudgeted, framesDeferred, tasksDeferred, maxDeferralNs, fullDrainsByCap, fullDrainsByVeto;

    TaskBudget(String ms) {
        double value;
        try { value=Double.parseDouble(ms); }
        catch(NumberFormatException e) { value=1; }
        if(!Double.isFinite(value)||value<=0)value=1;
        ceiling=Math.round(Math.clamp(value,0.05,8.0)*MS);
    }

    private void begin(long now,boolean empty,boolean playing) {
        if(skips>0)maxDeferralNs=Math.max(maxDeferralNs,now-deferredSince);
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
        forecast=Math.max(dt,median);
        if(skips>=MAX_SKIPS||forecast>=MAX_WAIT||(skips>0&&now-deferredSince>=MAX_WAIT)) {
            if(skips>0)fullDrainsByCap++;
            return;
        }
        // Reserve four fifths of a typical frame for everything after the packet drain.
        budget=Math.min(ceiling,Math.max(50_000L,median/5));
        framesBudgeted++;
        limited=true;
    }

    /**
     * Called at every isEmpty test, including the first test on idle frames. After a cut,
     * keep the original deadline while any of that suffix is still pending.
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
        int count=safeTail.getAsInt();
        if(count<=0) {
            fullDrainsByVeto++;
            return false;
        }
        // Include the cost of checking the tail. An unexpected stall can still delay the next
        // invocation, in which case begin() forces a full drain at the first opportunity.
        long cut=clock.getAsLong();
        if(cut-(skips==0?start:deferredSince)>=MAX_WAIT-forecast) {
            fullDrainsByCap++;
            return false;
        }
        if(pending==0)deferredSince=cut;
        skips++;
        framesDeferred++;
        tasksDeferred+=Math.max(0,count-pending); // Repeated cuts must not double count the same entries.
        pending=count;
        return true;
    }
}
