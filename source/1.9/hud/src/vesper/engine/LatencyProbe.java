package vesper.engine;

import com.google.gson.JsonObject;

/** Software intervals only. No server clock, RTT, GPU fence or display feedback. */
public final class LatencyProbe {
    static final class Histogram {
        // Upper bounds in 100 us steps, capped at one second.
        private final long[] bins=new long[10001];
        long count,overflow;
        void record(long nanos){
            if(nanos<0)return;
            if(nanos>1_000_000_000L)overflow++;
            bins[(int)((Math.min(nanos,1_000_000_000L)+99999)/100000)]++;
            count++;
        }
        JsonObject json(){
            JsonObject out=new JsonObject();
            out.addProperty("samples",count);
            out.addProperty("over1s",overflow);
            for(int p:new int[]{50,95,99}){
                long rank=(count*p+99)/100;
                for(int i=0;rank>0&&i<bins.length;i++)
                    if((rank-=bins[i])<=0)out.addProperty("p"+p+"Us",i*100);
            }
            return out;
        }
    }

    private static final LatencyProbe LIVE=new LatencyProbe();
    private static volatile Thread client;
    private static volatile boolean failed;
    final InputLatencyProbe input=new InputLatencyProbe();
    final Histogram total=new Histogram(),waitTime=new Histogram();

    public static void event(){
        try{LIVE.input.event(System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    public static void render(){
        client=Thread.currentThread();
        LIVE.input.render();
    }
    public static void submit(){
        try{LIVE.input.submit(System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    public static void apply(long arrival,long queued){
        if(arrival==0||Thread.currentThread()!=client)return;
        try{LIVE.packet(arrival,queued,System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    void packet(long arrival,long queued,long now){
        if(queued-arrival<0||now-queued<0)return;
        total.record(now-arrival);
        waitTime.record(now-queued);
    }
    static Modules.State report(JsonObject out,Modules.State requested){
        return LIVE.snapshot(out,requested,failed);
    }
    Modules.State snapshot(JsonObject out,Modules.State requested,boolean failure){
        out.addProperty("submittedFrames",input.frames);
        out.addProperty("droppedInputs",input.dropped);
        out.addProperty("framesInFlight","unavailable");
        out.add("inputToEligibleSubmit",input.delay.json());
        out.add("nettyToMain",total.json());
        out.add("packetQueueWait",waitTime.json());
        if(failure)return new Modules.State(false,"latency hook failed");
        if(input.delay.count==0||total.count==0||waitTime.count==0)
            return new Modules.State(false,"awaiting paired input and packet samples");
        return requested;
    }
}
