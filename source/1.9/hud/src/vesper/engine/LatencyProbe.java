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
    private static Thread client;
    private long keys,mouse;
    private static volatile boolean failed;
    final InputLatencyProbe input=new InputLatencyProbe();
    final Histogram total=new Histogram(),waitTime=new Histogram();
    final PingProbe ping=new PingProbe();

    // The shutdown reporter takes the same monitor as all live mutations.
    public static synchronized void event(boolean keyboard){
        try{
            long now=System.nanoTime();
            if(keyboard)LIVE.keys++; else LIVE.mouse++;
            LIVE.input.event(now);
        }
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    public static synchronized void render(){
        client=Thread.currentThread();
        LIVE.input.render();
    }
    public static synchronized void submit(){
        try{LIVE.input.submit(System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    public static synchronized void apply(long arrival,long queued){
        if(arrival==0||Thread.currentThread()!=client)return;
        try{LIVE.packet(arrival,queued,System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    void packet(long arrival,long queued,long now){
        if(queued-arrival<0||now-queued<0)return;
        total.record(now-arrival);
        waitTime.record(now-queued);
    }
    /** Network thread: the server's keepalive reached its handler. The number is only compared, never reported. */
    public static synchronized void keepAlive(long id){
        try{LIVE.ping.received(id,System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    /** Network thread: the game put its reply aside because window events have been blocking for more than 200 ms. */
    public static synchronized void postponed(long id){
        try{LIVE.ping.postponed(id);}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    /** Network or client thread: the game hands the reply to its connection. */
    public static synchronized void replied(long id){
        try{LIVE.ping.replied(id,System.nanoTime());}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    /** Client thread: the server's own figure for this player, the number in the tab list and in the HUD. */
    public static synchronized void listed(int ms){
        try{LIVE.ping.listed(ms);}
        catch(RuntimeException|LinkageError e){failed=true;}
    }
    static synchronized Modules.State report(JsonObject out,Modules.State requested){
        return LIVE.snapshot(out,requested,failed);
    }
    Modules.State snapshot(JsonObject out,Modules.State requested,boolean failure){
        out.addProperty("keyboardCallbacks",keys);
        out.addProperty("mouseCallbacks",mouse);
        out.addProperty("renderStarts",input.renders);
        out.addProperty("inputStatus",input.delay.count>0?"sampled":
                keys+mouse==0?"no callbacks observed (hooks unconfirmed)":"awaiting submit");
        out.addProperty("submittedFrames",input.frames);
        out.addProperty("droppedInputs",input.dropped);
        out.addProperty("framesInFlight","unavailable");
        out.add("inputToEligibleSubmit",input.delay.json());
        out.add("nettyToMain",total.json());
        out.add("packetQueueWait",waitTime.json());
        ping.report(out);
        if(failure)return new Modules.State(false,"latency hook failed");
        if(input.frames==0||total.count==0||waitTime.count==0)
            return new Modules.State(false,"awaiting frame submits and packet samples");
        if(input.renders==0)return new Modules.State(false,"render hook unobserved");
        return requested;
    }
}
