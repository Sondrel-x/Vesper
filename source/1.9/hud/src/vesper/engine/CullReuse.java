package vesper.engine;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.BiPredicate;

/** One cache per Sodium culler. No world/section references in process-wide statistics. */
public final class CullReuse {
    static Modules.State version(String v) {
        return "0.8.12+mc1.21.11".equals(v) ? new Modules.State(true,"explicit on")
                : new Modules.State(false,"unsupported Sodium "+v);
    }

    /**
     * A graph change only matters to a cached traversal if the traversal touched that section.
     * Every touched section carries the frame stamp of the last traversal or replay (replay
     * re-stamps all of them); untouched sections carry an older stamp. Unknown stamp: relevant.
     */
    static boolean touched(int stamp,int lastFrame) { return stamp>=lastFrame; }

    /** Render-thread traversal time, 10 us buckets up to 20 ms plus one overflow bucket. */
    static final class Histogram {
        static final int BUCKETS=2000;
        final long[] counts=new long[BUCKETS+1];
        long samples;

        void add(long ns) {
            counts[(int)Math.min(BUCKETS,Math.max(0,ns/10_000))]++;
            samples++;
        }

        /** Upper bucket edge in ms, so a percentile is never under-reported. 0 without samples. */
        double ms(double q) {
            if(samples==0)return 0;
            long rank=Math.max(1,(long)Math.ceil(q*samples)),seen=0;
            for(int i=0;i<counts.length;i++) {
                seen+=counts[i];
                if(seen>=rank)return Math.min(BUCKETS,i+1)*0.01;
            }
            return BUCKETS*0.01;
        }
    }

    /**
     * Per-window check whether occlusion culling pays off. A cycle is one window with Sodium's
     * occlusion culling (base), one frustum-only window (probe), then HOLD windows with the
     * winner. Frustum-only wins only by a clear median frame-time margin, else occlusion stays.
     * Frustum-only renders a superset of the occluded result, so a wrong pick costs time, never
     * correctness. Samples right after a switch (cache rebuild) and stalls are not counted.
     *
     * Samples are rendered-frame intervals ({@link #renderedFrame}), not intervals between
     * traversals: Sodium may skip the traversal on some frames or run more than one. A frame
     * only counts once a traversal has run in the current phase's mode, so a window never
     * measures a render list that came from the other mode.
     */
    static final class Adaptive {
        enum Phase { BASE, PROBE, HOLD }
        static final int SETTLE=10,WINDOW=120,HOLD=10;
        static final long STALL_NS=100_000_000L;
        static final double GAIN=0.97;
        private static final int UNKNOWN=-1,OCCLUSION=0,FRUSTUM=1;
        private final long[] samples=new long[WINDOW];
        private int skip=SETTLE,n,held,applied=UNKNOWN;
        private long base,lastFrameNs;
        Phase phase=Phase.BASE;
        boolean off;
        long windows,windowsCullOff,probes,offDecisions,interrupted,renderedFrames,awaitingTraversal;

        boolean frustumOnly() { return phase==Phase.PROBE||(phase==Phase.HOLD&&off); }

        private int mode() { return frustumOnly()?FRUSTUM:OCCLUSION; }

        /**
         * A traversal starts. requested=false (Sodium's own frustum-only request) is outside
         * the controller: the open window is dropped and frames wait for a requested traversal.
         * Returns whether this traversal should use occlusion culling.
         */
        boolean traversal(boolean requested) {
            if(!requested) {
                interrupt();
                applied=UNKNOWN;
                return false;
            }
            applied=mode();
            return applied==OCCLUSION;
        }

        /** Start of a rendered frame; the interval since the previous start is one frame time. */
        void renderedFrame(long nowNs) {
            long last=lastFrameNs;
            lastFrameNs=nowNs;
            renderedFrames++;
            if(last==0)return;
            if(applied!=mode()) { awaitingTraversal++; return; }
            frame(nowNs-last);
        }

        /** Drop the open window; a cut probe is repeated from a fresh base window. */
        void interrupt() {
            if(n>0||skip<SETTLE)interrupted++;
            n=0;
            skip=SETTLE;
            if(phase==Phase.PROBE)phase=Phase.BASE;
        }

        void frame(long intervalNs) {
            if(intervalNs<=0||intervalNs>STALL_NS) { interrupt(); return; }
            if(skip>0) { skip--; return; }
            samples[n++]=intervalNs;
            if(n<WINDOW)return;
            n=0;
            skip=SETTLE;
            windows++;
            if(frustumOnly())windowsCullOff++;
            Arrays.sort(samples);
            long median=samples[WINDOW/2];
            switch(phase) {
                case BASE -> { base=median; phase=Phase.PROBE; probes++; }
                case PROBE -> {
                    off=median<base*GAIN;
                    if(off)offDecisions++;
                    held=0;
                    phase=Phase.HOLD;
                }
                case HOLD -> { if(++held>=HOLD)phase=Phase.BASE; }
            }
        }
    }

    static final class Stats {
        volatile String failure;
        long framesReused,framesFiltered,rebuildsSpread,fullTraversals,captures,sectionsReplayed;
        long topology,info,position,section,distance,occlusion,frustum,gap,unsupported;
        long linksIgnored,infoIgnored,occlusionCalls;
        boolean precise,adaptiveEnabled;
        final Histogram traversal=new Histogram();
        final Adaptive adaptive=new Adaptive();

        private static double round(double v) { return Math.round(v*1000)/1000.0; }

        Modules.State report(JsonObject entry,Modules.State state) {
            entry.addProperty("reuseHits",framesReused);
            entry.addProperty("framesReused",framesReused);
            entry.addProperty("framesFiltered",framesFiltered);
            entry.addProperty("rebuildsSpread",rebuildsSpread);
            entry.addProperty("fullTraversals",fullTraversals);
            entry.addProperty("captures",captures);
            entry.addProperty("sectionsReplayed",sectionsReplayed);
            entry.addProperty("traversalSamples",traversal.samples);
            entry.addProperty("traversalMsP50",round(traversal.ms(0.50)));
            entry.addProperty("traversalMsP99",round(traversal.ms(0.99)));
            entry.addProperty("traversalOver20ms",traversal.counts[Histogram.BUCKETS]);
            entry.addProperty("preciseInvalidation",precise);
            entry.addProperty("windowsCullOff",adaptive.windowsCullOff);
            JsonObject a=new JsonObject();
            a.addProperty("enabled",adaptiveEnabled);
            a.addProperty("hookCalls",occlusionCalls);
            a.addProperty("renderedFrames",adaptive.renderedFrames);
            a.addProperty("framesAwaitingTraversal",adaptive.awaitingTraversal);
            a.addProperty("windows",adaptive.windows);
            a.addProperty("windowsCullOff",adaptive.windowsCullOff);
            a.addProperty("probes",adaptive.probes);
            a.addProperty("cullOffDecisions",adaptive.offDecisions);
            a.addProperty("interruptedWindows",adaptive.interrupted);
            a.addProperty("phase",adaptive.phase.name().toLowerCase());
            a.addProperty("frustumOnly",adaptive.frustumOnly());
            entry.add("adaptive",a);
            JsonObject reasons=new JsonObject();
            reasons.addProperty("topology",topology);
            reasons.addProperty("sectionInfo",info);
            reasons.addProperty("position",position);
            reasons.addProperty("section",section);
            reasons.addProperty("distance",distance);
            reasons.addProperty("occlusion",occlusion);
            reasons.addProperty("frustum",frustum);
            reasons.addProperty("frameGap",gap);
            reasons.addProperty("unsupported",unsupported);
            reasons.addProperty("untouchedTopologyIgnored",linksIgnored);
            reasons.addProperty("untouchedSectionInfoIgnored",infoIgnored);
            entry.add("invalidations",reasons);
            if(failure!=null)return new Modules.State(false,failure);
            if(fullTraversals==0)return new Modules.State(false,"awaiting Sodium culler");
            return state;
        }
    }

    enum Action { FULL, CAPTURE, FILTER, REUSE }
    // Wait for a quiet graph. Building the margin while streaming is wasted work.
    private static final int WARMUP=4;
    private int stable;
    private long topology,info;
    private double x,y,z;
    private float distance;
    private boolean occlusion,ready;
    // Camera is no longer at the position of the current capture (moved inside its section).
    private boolean displaced;
    private final float[] lastPlanes=new float[24];
    int frame,layer;
    final ArrayList<Object> stamped=new ArrayList<>(),visible=new ArrayList<>();
    private final ArrayList<Object> candidates=new ArrayList<>(),edge=new ArrayList<>(),far=new ArrayList<>();
    private int nearCount;

    private static int section(double v) { return (int)Math.floor(v/16); }

    /**
     * A camera move inside one section keeps Sodium's traversal origin and its outward
     * directions; only the per-section range and frustum tests see the new position. Both are
     * re-run on every recorded section by {@link #filter}, so the move is handled like a turn;
     * the range test keeps running on later turns until the next capture. Crossing a section
     * boundary moves the origin and always rebuilds.
     */
    Action begin(Stats stats,int next,long links,long builds,double cx,double cy,double cz,
                 float radius,boolean cull,float[] planes,Object view,BiPredicate<Object,Object> inside,
                 BiPredicate<Object,Object> loose,BiPredicate<Object,Object> range) {
        boolean changed=stable==0,moved=false;
        if(!changed) {
            if(next!=frame+1) { stats.gap++; changed=true; }
            if(topology!=links) { stats.topology++; changed=true; }
            if(info!=builds) { stats.info++; changed=true; }
            if(x!=cx||y!=cy||z!=cz) {
                if(section(x)!=section(cx)||section(y)!=section(cy)||section(z)!=section(cz)) {
                    stats.section++;
                    changed=true;
                } else moved=true;
            }
            if(distance!=radius) { stats.distance++; changed=true; }
            if(occlusion!=cull) { stats.occlusion++; changed=true; }
        }
        if(changed) { reset(); moved=false; }
        frame=next;
        x=cx; y=cy; z=cz;
        distance=radius;
        occlusion=cull;
        topology=links;
        info=builds;
        if(stable<WARMUP) {
            stable++;
            return Action.FULL;
        }
        // REUSE: the last result was filtered (or captured) at this exact position and view.
        if(ready&&!moved&&Arrays.equals(planes,lastPlanes))return Action.REUSE;
        System.arraycopy(planes,0,lastPlanes,0,planes.length);
        if(ready) {
            // Once the camera has left the capture position, every later filter (a turn too)
            // re-runs the range test until the next capture: the far ring and the candidates
            // were classified against the capture position, not the current one.
            if(filter(view,inside,loose,moved||displaced?range:null)) {
                if(moved) {
                    displaced=true;
                    stats.rebuildsSpread++;
                }
                return Action.FILTER;
            }
            if(moved)stats.position++;
            else stats.frustum++;
            // A fast turn or move can escape the margin on every frame. Hand it straight back
            // to Sodium and wait before paying for another widened search.
            reset();
            stable=1;
            return Action.FULL;
        }
        clearLists();
        return Action.CAPTURE;
    }

    // A widened path can stamp a node that Sodium would otherwise submit via
    // addNearbySections. Cover its looser test on the first three Manhattan layers,
    // which include the entire 3x3x3 neighborhood. Unreached neighbors still go
    // through the original nearby pass. The minimum search radius covers that cube.
    boolean nearLayer() { return layer<=3; }

    boolean record(Object node,boolean submit,boolean inRange,boolean inMargin) {
        stamped.add(node);
        if(!inRange) {
            far.add(node);
            return false;
        }
        if(!submit&&!inMargin) {
            edge.add(node);
            return false;
        }
        candidates.add(node);
        if(nearLayer())nearCount++;
        if(submit)visible.add(node);
        return true;
    }

    boolean complete(long links,long builds) {
        ready=links==topology&&builds==info&&!stamped.isEmpty();
        return ready;
    }

    // A first new path must enter a previously rejected node. Every in-range rejection
    // is on edge, every out-of-range one on far. More incoming faces can only add outgoing
    // faces in Sodium's graph, and all predecessors are processed before their successors.
    // Thus a closed edge (and, after a move, a closed far ring) proves the candidates cover
    // the new traversal. False positives are allowed: an extra in-frustum, in-range section
    // is only drawn, never shown through an occluder.
    private boolean filter(Object view,BiPredicate<Object,Object> inside,BiPredicate<Object,Object> loose,
                           BiPredicate<Object,Object> range) {
        for(int i=0;i<edge.size();i++)if(inside.test(view,edge.get(i)))return false;
        if(range!=null) {
            for(int i=0;i<far.size();i++) {
                Object node=far.get(i);
                if(range.test(view,node)&&(inside.test(view,node)||loose.test(view,node)))return false;
            }
        }
        visible.clear();
        for(int i=0;i<candidates.size();i++) {
            Object node=candidates.get(i);
            if((range==null||range.test(view,node))
                    &&(inside.test(view,node)||(i<nearCount&&loose.test(view,node))))visible.add(node);
        }
        return true;
    }

    void reset() {
        stable=0;
        clearLists();
    }

    private void clearLists() {
        ready=false;
        displaced=false;
        nearCount=0;
        stamped.clear();
        candidates.clear();
        visible.clear();
        edge.clear();
        far.clear();
    }
}
