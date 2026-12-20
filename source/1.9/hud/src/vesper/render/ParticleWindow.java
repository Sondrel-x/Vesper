package vesper.render;

/**
 * Adaptive sampling for the Sodium particle section query (render thread only; -Dvesper.render.particles.adaptive=on).
 * While queries keep finding nothing to skip, it pauses them for a short, bounded cooldown. While paused it still
 * probes one particle in {@link #PROBE}, so one hidden particle anywhere ends the pause at once. A skipped query never
 * hides a particle: the caller keeps the game's own view decision for it.
 *
 * Holds no renderer, world or particle reference (only counters and frame numbers), so it cannot keep an old world
 * alive; the caller calls {@link #reset()} when Sodium's renderer changes.
 */
public final class ParticleWindow {
    /** Consecutive visible answers that count as "no benefit". */
    public static final int SAMPLE=256;
    /** Longest pause, in frames; doubles from 1 while there is still no benefit. */
    public static final long MAX_PAUSE=64;
    /** While paused, every PROBE-th particle is still queried. */
    public static final int PROBE=64;

    private int tested, sinceProbe;
    private long retry, pause=1;
    private long bypassed, probes, windows, resets;

    /** True when this particle should be queried. */
    public boolean query(long frame){
        if(frame>=retry)return true;
        if(++sinceProbe>=PROBE){sinceProbe=0;probes++;return true;}
        bypassed++;
        return false;
    }

    /** The answer of a query that {@link #query} allowed. */
    public void record(long frame,boolean visible){
        if(!visible){ // a benefit: query everything again, restart the cooldown ladder
            tested=0;sinceProbe=0;pause=1;retry=0;
            return;
        }
        if(frame<retry)return; // a probe that found nothing: the pause continues
        if(++tested>=SAMPLE){
            tested=0;sinceProbe=0;
            retry=frame+pause; // the rest of this frame and the next pause-1 frames are sampled only
            pause=Math.min(MAX_PAUSE,pause*2);
            windows++;
        }
    }

    /** New renderer (world change) or a failure: forget the history, query everything. Counters are kept. */
    public void reset(){tested=0;sinceProbe=0;retry=0;pause=1;resets++;}

    public boolean paused(long frame){return frame<retry;}
    public long bypassed(){return bypassed;}
    public long probes(){return probes;}
    public long windows(){return windows;}
    public long resets(){return resets;}
    public long pause(){return pause;}
}
