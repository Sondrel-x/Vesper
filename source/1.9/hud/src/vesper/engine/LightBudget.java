package vesper.engine;

/** A single client queue. Always finish a chunk, and never cut two consecutive drains. */
final class LightBudget {
    private static final long MS=1_000_000L, MAX_WAIT=20*MS;
    static final int MAX_TAIL=16;
    private static final int MAX_QUEUE=32;
    final long ceiling;
    private long start, allowance, forecast, deferredAt;
    private boolean draining, limited;
    private int pending;

    volatile String failure;
    volatile long drains, maxQueue, drainsBudgeted, drainsDeferred, chunksDeferred, maxDeferralNs,
            fullDrainsByCap, fullDrainsByVeto;

    LightBudget(String ms) {
        double value;
        try { value=Double.parseDouble(ms); }
        catch(NumberFormatException e) { value=1; }
        if(!Double.isFinite(value)||value<=0)value=1;
        ceiling=Math.round(Math.clamp(value,0.05,8.0)*MS);
    }

    void reset() {
        draining=limited=false;
        pending=0;
    }

    boolean starting() { return !draining; }

    // A newly received chunk supplies all sections, including the empty ones. A partial
    // section change can belong to a local edit and must propagate in the current drain.
    static boolean distantColumn(Boolean[] changes,int height,int dx,int dz) {
        if(changes==null||changes.length!=height||height<=0||Math.max(Math.abs(dx),Math.abs(dz))<=2)return false;
        for(Boolean status:changes)if(status==null)return false;
        return true;
    }

    // The queue isn't polled on idle frames. Use the client's measured FPS and last render
    // duration, subtract work already done this frame and reserve most of a render for drawing.
    void begin(int size,boolean playing,int fps,long render,long elapsed,long now) {
        draining=true;
        limited=false;
        drains++;
        maxQueue=Math.max(maxQueue,size);
        if(pending!=0||size>MAX_QUEUE) {
            fullDrainsByCap++;
            return;
        }
        if(!playing||size<2||fps<=0||render<=0||elapsed<0)return;
        long period=1_000_000_000L/fps;
        forecast=Math.max(period,render);
        if(forecast>=MAX_WAIT||elapsed>=MAX_WAIT-forecast)return;
        long spare=period-elapsed-render*3/4;
        allowance=Math.min(ceiling,Math.clamp(spare,50_000L,Math.max(50_000L,period/5)));
        start=now;
        limited=true;
        drainsBudgeted++;
    }

    // Only called between two polls in a non-empty drain. Inspect at most one suffix.
    boolean due(int size,boolean playing,long now) {
        if(!limited)return false;
        if(!playing) {
            limited=false;
            fullDrainsByVeto++;
            return false;
        }
        if(size>MAX_QUEUE) {
            limited=false;
            fullDrainsByCap++;
            return false;
        }
        if(size>MAX_TAIL||now-start<allowance)return false;
        limited=false;
        return true;
    }

    // Include the time spent checking eligibility. A stall can still delay the next render,
    // so the next drain must run to empty regardless of new arrivals or frame timing.
    boolean cut(int size,boolean eligible,long elapsed,long now) {
        if(!eligible) {
            fullDrainsByVeto++;
            return false;
        }
        if(size<=0||size>MAX_TAIL||elapsed<0||elapsed>=MAX_WAIT-forecast||now-start>=MAX_WAIT-forecast) {
            fullDrainsByCap++;
            return false;
        }
        deferredAt=now;
        pending=size;
        draining=false;
        drainsDeferred++;
        chunksDeferred+=size;
        return true;
    }

    int end(long now) {
        int redraw=pending;
        if(redraw!=0)maxDeferralNs=Math.max(maxDeferralNs,now-deferredAt);
        reset();
        return redraw;
    }
}
