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

    static final class Stats {
        volatile String failure;
        long framesReused,framesFiltered,fullTraversals,captures,sectionsReplayed;
        long topology,info,position,section,distance,occlusion,frustum,gap,unsupported;

        Modules.State report(JsonObject entry,Modules.State state) {
            entry.addProperty("framesReused",framesReused);
            entry.addProperty("framesFiltered",framesFiltered);
            entry.addProperty("fullTraversals",fullTraversals);
            entry.addProperty("captures",captures);
            entry.addProperty("sectionsReplayed",sectionsReplayed);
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
            entry.add("invalidations",reasons);
            if(failure!=null)return new Modules.State(false,failure);
            if(fullTraversals==0)return new Modules.State(false,"awaiting Sodium culler");
            return state;
        }
    }

    enum Action { FULL, CAPTURE, FILTER, REUSE }
    // Wait for a quiet graph. Building the margin while flying or streaming is wasted work.
    private static final int WARMUP=4;
    private int stable;
    private long topology,info;
    private double x,y,z;
    private float distance;
    private boolean occlusion,ready;
    private final float[] lastPlanes=new float[24];
    int frame,layer;
    final ArrayList<Object> stamped=new ArrayList<>(),visible=new ArrayList<>();
    private final ArrayList<Object> candidates=new ArrayList<>(),edge=new ArrayList<>();
    private int nearCount;

    private static int section(double v) { return (int)Math.floor(v/16); }

    Action begin(Stats stats,int next,long links,long builds,double cx,double cy,double cz,
                 float radius,boolean cull,float[] planes,Object view,BiPredicate<Object,Object> inside,
                 BiPredicate<Object,Object> loose) {
        boolean changed=stable==0;
        if(!changed) {
            if(next!=frame+1) { stats.gap++; changed=true; }
            if(topology!=links) { stats.topology++; changed=true; }
            if(info!=builds) { stats.info++; changed=true; }
            if(x!=cx||y!=cy||z!=cz) {
                if(section(x)!=section(cx)||section(y)!=section(cy)||section(z)!=section(cz))stats.section++;
                else stats.position++;
                changed=true;
            }
            if(distance!=radius) { stats.distance++; changed=true; }
            if(occlusion!=cull) { stats.occlusion++; changed=true; }
        }
        if(changed)reset();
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
        if(ready&&Arrays.equals(planes,lastPlanes))return Action.REUSE;
        System.arraycopy(planes,0,lastPlanes,0,planes.length);
        if(ready) {
            if(filter(view,inside,loose))return Action.FILTER;
            stats.frustum++;
            // A fast turn can escape the margin on every frame. Hand it straight back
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
        if(!inRange)return false;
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
    // is on edge. More incoming faces can only add outgoing faces in Sodium's graph,
    // and all predecessors are processed before their successors. Thus a closed edge
    // proves the candidates cover the new traversal. False positives are allowed.
    private boolean filter(Object view,BiPredicate<Object,Object> inside,BiPredicate<Object,Object> loose) {
        for(int i=0;i<edge.size();i++)if(inside.test(view,edge.get(i)))return false;
        visible.clear();
        for(int i=0;i<candidates.size();i++) {
            Object node=candidates.get(i);
            if(inside.test(view,node)||(i<nearCount&&loose.test(view,node)))visible.add(node);
        }
        return true;
    }

    void reset() {
        stable=0;
        clearLists();
    }

    private void clearLists() {
        ready=false;
        nearCount=0;
        stamped.clear();
        candidates.clear();
        visible.clear();
        edge.clear();
    }
}
