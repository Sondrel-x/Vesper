package vesper.render;
import java.util.*;

/**
 * Decides, per F3 entry, whether to gather it live this frame or replay the
 * lines recorded last time. Pure logic (no game classes) so it is unit-tested.
 *
 * Rules:
 *  - Every entry is gathered live until it has been timed a few times.
 *  - Cheap entries (average below {@code liveNanos}: coordinates, FPS, facing,
 *    targeted block) stay live every frame, so they are always current.
 *  - Expensive entries are gathered once per {@code periodNanos} and replayed
 *    in between. Their timing keeps updating on each refresh, so an entry that
 *    becomes cheap goes back to live.
 *  - {@link #invalidate()} (world change, F3 reopened) forces a full refresh.
 */
public final class ThrottlePolicy<K>{
    public static final int WARMUP=3;
    private final long periodNanos,liveNanos;
    private final Map<K,long[]> stats=new IdentityHashMap<>(); // {samples, ema nanos}
    private long lastRefresh=Long.MIN_VALUE;private boolean refresh=true;

    public ThrottlePolicy(long periodNanos,long liveNanos){this.periodNanos=periodNanos;this.liveNanos=liveNanos;}
    /** Start of a frame at time {@code now}: decides whether expensive entries refresh. */
    public void beginFrame(long now){
        refresh=lastRefresh==Long.MIN_VALUE||now-lastRefresh>=periodNanos;
        if(refresh)lastRefresh=now;
    }
    /** True when this entry must be gathered live this frame (otherwise replay its last lines). */
    public boolean live(K entry,boolean haveCache){
        if(refresh||!haveCache)return true;
        long[] s=stats.get(entry);
        return s==null||s[0]<WARMUP||s[1]<liveNanos;
    }
    /** Only warmed cheap entries may skip recording, never during a full refresh. */
    public boolean needsRecording(K entry){
        if(refresh)return true;
        long[] s=stats.get(entry);
        return s==null||s[0]<WARMUP||s[1]>=liveNanos;
    }
    /** Records how long a live gather of this entry took. */
    public void timed(K entry,long nanos){
        long[] s=stats.computeIfAbsent(entry,k->new long[2]);
        s[1]=s[0]==0?nanos:(s[1]*3+nanos)/4;
        s[0]++;
    }
    public void invalidate(){lastRefresh=Long.MIN_VALUE;refresh=true;}
    public boolean refreshing(){return refresh;}
    /** Entries that are currently replayed between refreshes. */
    public int throttled(){int n=0;for(long[] s:stats.values())if(s[0]>=WARMUP&&s[1]>=liveNanos)n++;return n;}
    public int known(){return stats.size();}
    /** Reads a duration such as "250" (ms), "off" or null (default). Returns -1 for off. */
    public static long millis(String value,long fallback){
        if(value==null||value.isBlank()||value.equals("default")||value.equals("on"))return fallback;
        if(value.equals("off"))return -1;
        try{long v=Long.parseLong(value.trim());return v<=0?-1:Math.min(v,5000);}catch(NumberFormatException ex){return fallback;}
    }
}
