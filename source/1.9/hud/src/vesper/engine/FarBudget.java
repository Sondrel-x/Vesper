package vesper.engine;

import com.google.gson.JsonObject;

/**
 * Render-thread admission policy for new LOD requests. The renderer still owns every
 * request, mesh and upload. All times are monotonic nanoseconds, supplied by the caller.
 */
final class FarBudget {
    private static final long MS=1_000_000L, MAX_WINDOW=40*MS;
    private static final int MAX_STREAK=3, BUFFER_CAPACITY=50, BENCH=1<<8;
    private final int targetFps;
    private final long period;
    private long previous, typical, firstCut, sync;
    private int streak, pressure;
    private boolean sampling, paired;

    // Each traversal queues one asynchronous readback. Match it in FIFO order, even
    // when a benchmark starts or stops with work in flight. Zero denotes stock.
    private final int[] pending=new int[64];
    private int head, size;
    private volatile long traversals, limited, recoveries, slotsWithheld, maxStreak;
    private volatile long nodeSyncs, costlySyncs, totalSyncNs, maxSyncNs;
    private volatile long readbacks, requests, limitedAtCap, overshoots;
    private volatile long benchTraversals, benchLimited, benchRequests, benchLimitedAtCap, benchLimitedFull;
    volatile String failure;

    FarBudget(int fps) {
        targetFps=Math.clamp(fps,30,1000);
        period=1_000_000_000L/targetFps;
    }

    void reset() {
        sampling=paired=false;
        pressure=streak=head=size=0;
        sync=0;
    }

    void nodeSync(long ns) {
        if(ns<=0)return;
        sync=ns;
        nodeSyncs++;
        totalSyncNs+=ns;
        maxSyncNs=Math.max(maxSyncNs,ns);
        if(ns>=period/8)costlySyncs++;
    }

    int admit(int stock,long now,boolean playing,boolean bench) {
        if(stock<0||stock>BUFFER_CAPACITY||size==pending.length) {
            failure="unexpected Voxy request budget or missing readbacks";
            return stock;
        }
        // Verify both optional injections on this traverser before changing any allowance.
        int limit=choose(stock,now,playing&&paired,FrameClock.shared());
        sync=0;
        traversals++;
        if(bench)benchTraversals++;
        if(limit<stock) {
            limited++;
            slotsWithheld+=stock-limit;
            if(bench)benchLimited++;
        }
        pending[(head+size)%pending.length]=(limit<stock?limit:0)|(bench?BENCH:0);
        size++;
        return limit;
    }

    int choose(int stock,long now,boolean playing,FramePool pool) {
        long dt=now-previous;
        previous=now;
        if(!playing||!sampling||dt<=0||dt>=250*MS) {
            sampling=playing;
            typical=0;
            pressure=streak=0;
            return stock;
        }

        // Catch misses against the selected target and spikes even above it. Clip
        // outliers in the moving baseline so one hitch can't mask the next few.
        boolean spike=typical>0&&dt>typical+Math.max(MS,typical/2);
        typical=typical==0?Math.min(dt,period):typical+(Math.min(dt,2*typical)-typical)/16;
        if(dt>period+period/2||sync>=period/4)pressure=3;
        else if(spike||dt>period+period/10||sync>=period/8)pressure=2;
        else if(pressure>0)pressure--;

        // Restore the native allowance regularly, including on a permanently slow
        // machine. This bounds our intervention, not Voxy's own time to build a mesh.
        if(streak>0&&(streak>=MAX_STREAK||now-firstCut>=MAX_WINDOW)) {
            recoveries++;
            streak=0;
            return stock;
        }
        int limit=pressure==0?stock:Math.min(stock,pressure==3?8:24);
        if(pool!=null)limit=pool.distant(limit,now);
        if(limit<stock) {
            if(streak++==0)firstCut=now;
            maxStreak=Math.max(maxStreak,streak);
        } else streak=0;
        return limit;
    }

    void readback(int count) {
        if(size==0||count<0||count>50_000) {
            failure="unexpected Voxy request readback";
            return;
        }
        int tag=pending[head];
        head=(head+1)%pending.length;
        size--;
        int cap=tag&~BENCH;
        boolean bench=(tag&BENCH)!=0;
        paired=true;
        readbacks++;
        // Parallel shader lanes can race past the soft limit. Voxy's buffer
        // accommodates 50 actual entries and the CPU clamps the counter to fit.
        requests+=Math.min(count,BUFFER_CAPACITY);
        if(bench)benchRequests+=Math.min(count,BUFFER_CAPACITY);
        if(cap>0&&count>=cap) {
            limitedAtCap++;
            if(bench)benchLimitedAtCap++;
            if(bench&&count>=BUFFER_CAPACITY)benchLimitedFull++;
            if(count>cap)overshoots++;
        }
    }

    boolean observed() { return readbacks!=0; }

    void report(JsonObject out) {
        out.addProperty("targetFps",targetFps);
        out.addProperty("traversals",traversals);
        out.addProperty("limited",limited);
        out.addProperty("slotsWithheld",slotsWithheld);
        out.addProperty("recoveries",recoveries);
        out.addProperty("maxStreak",maxStreak);
        out.addProperty("nodeSyncs",nodeSyncs);
        out.addProperty("costlySyncs",costlySyncs);
        out.addProperty("totalNodeSyncMs",totalSyncNs/1e6);
        out.addProperty("maxNodeSyncMs",maxSyncNs/1e6);
        out.addProperty("readbacks",readbacks);
        out.addProperty("requests",requests);
        out.addProperty("limitedAtCap",limitedAtCap);
        out.addProperty("overshoots",overshoots);
        out.addProperty("benchTraversals",benchTraversals);
        out.addProperty("benchLimited",benchLimited);
        out.addProperty("benchRequests",benchRequests);
        out.addProperty("benchLimitedAtCap",benchLimitedAtCap);
        out.addProperty("benchLimitedFull",benchLimitedFull);
    }
}
