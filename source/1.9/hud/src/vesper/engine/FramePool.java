package vesper.engine;

import com.google.gson.JsonObject;

/** Render thread only. Charge the union of Sodium uploadChunks, Voxy node sync and packet application.
 * Neither GPU readback latency nor the enclosing upload retry loop is CPU spend.
 * A traversal controls future requests, never drains or delays a node sync.
 */
final class FramePool {
    private final long period, allowance;
    private int uploads, syncs, tasks, pressure;
    private long frame, start, last, spent;
    private boolean timed, uploadSeen, syncSeen;
    volatile long uploadStops, farCuts;
    long sequence;

    FramePool(int fps) {
        period=1_000_000_000L/Math.clamp(fps,30,1000);
        allowance=Math.min(UploadBudget.LIMIT_NS,period/8);
    }

    void rollover(long previous,long now) {
        // Duplicate frame notifications must not replenish a partially spent allowance.
        if(sequence!=0&&now==frame)return;
        long dt=now-previous;
        timed=previous!=0&&now!=0&&dt>0&&dt<250_000_000L&&uploads+syncs+tasks==0;
        if(!timed) {
            pressure=0;
            uploadSeen=syncSeen=false;
        } else if(dt>period+period/10)pressure=Math.min(3,pressure+1);
        else pressure=Math.max(0,pressure-1);
        sequence++;
        uploads=syncs=tasks=0;
        spent=0;
        frame=last=now;
    }

    void span(int kind,long now,boolean begin) {
        if(kind!=FrameClock.UPLOAD&&kind!=FrameClock.FAR&&kind!=FrameClock.TASK)return;
        if(now<last)timed=false;
        last=now;
        if(begin) {
            if(uploads+syncs+tasks==0)start=now;
            if(kind==FrameClock.UPLOAD)uploads++;
            else if(kind==FrameClock.TASK)tasks++;
            else syncs++;
            return;
        }
        if((kind==FrameClock.UPLOAD?uploads:kind==FrameClock.TASK?tasks:syncs)==0) {
            timed=false;
            return;
        }
        if(kind==FrameClock.UPLOAD) {
            uploads--;
            uploadSeen|=now>start;
        } else if(kind==FrameClock.TASK) {
            tasks--;
        } else {
            syncs--;
            syncSeen|=now>start;
        }
        if(uploads+syncs+tasks==0)spent+=now-start;
    }

    long remaining(long now) {
        if(!timed||!uploadSeen||!syncSeen||now<last||now-frame>=250_000_000L)return Long.MAX_VALUE;
        return Math.max(0,allowance-spent-(uploads+syncs+tasks==0?0:now-start));
    }

    int distant(int local,long now) {
        if(pressure<2)return local;
        long left=remaining(now);
        int cap=left==0?4:left<allowance/2?12:local;
        if(cap>=local)return local;
        farCuts++;
        return cap;
    }

    void report(JsonObject out) {
        out.addProperty("poolUploadStops",uploadStops);
        out.addProperty("poolFarCuts",farCuts);

    }
}
