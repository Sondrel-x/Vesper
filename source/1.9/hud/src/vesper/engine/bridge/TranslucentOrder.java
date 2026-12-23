package vesper.engine.bridge;

import java.util.*;
import vesper.engine.bridge.TerrainContract.Layer;

/**
 * The direction vanilla really draws its translucent list in. renderBlockLayers returns the list in one order and
 * SectionRenderState may hand drawMultipleIndexed the list itself or a reversed view (far sections first); blend order
 * is the draw order, so the contract must publish that one, not the list's.
 *
 * Learned from the draw calls (the whole list, or the segments the M16 path passes to vanilla: each walks the list
 * monotonically, ascending = LIST, descending = REVERSED). Until a direction is seen, a translucent list of two or more
 * sections is not published at all (the replay never runs on a guessed blend order). For VERIFY_FRAMES frames after
 * that every draw is re-checked; a draw against the known direction is a flip (the caller stops the replay).
 *
 * Pure Java, one thread (the render thread in the game).
 */
final class TranslucentOrder {
    static final int UNKNOWN=-1, LIST=0, REVERSED=1;
    static final int VERIFY_FRAMES=240;

    private int order=UNKNOWN;
    private IdentityHashMap<Object,Integer> index;
    private long lastFrame=Long.MIN_VALUE;
    /** frames: frames in which a draw showed a direction; flips: draws against the known one; unordered: lists withheld. */
    long frames, flips, unordered;

    int order() { return order; }
    String name() { return order==LIST?"list":order==REVERSED?"reversed":"unknown"; }

    /** Whether this frame's list is being watched (cheap test before a draw hook builds anything). */
    boolean watching() { return index!=null; }
    /** Whether a token belongs to this frame's watched translucent list. */
    boolean watches(Object token) { return index!=null&&token!=null&&index.containsKey(token); }

    /** Whether capturing this same list again would change nothing: not watched, and its order is known or irrelevant. */
    boolean settled(List<?> translucent) {
        return index==null&&(translucent==null||translucent.size()<2||order!=UNKNOWN&&frames>=VERIFY_FRAMES);
    }

    /**
     * Frame capture: remembers this frame's translucent tokens while the direction is unknown or still verified, and
     * returns the draws with TRANSLUCENT in draw order (reversed when vanilla draws it reversed; left out while the
     * direction is unknown). Lists of 0 or 1 sections have no order and pass unchanged.
     */
    Map<Layer,? extends List<?>> capture(Map<Layer,? extends List<?>> draws) {
        index=null;
        List<?> t=draws.get(Layer.TRANSLUCENT);
        if (t==null||t.size()<2) return draws;
        if (order==UNKNOWN||frames<VERIFY_FRAMES) index=indexOf(t);
        if (order==LIST) return draws;
        EnumMap<Layer,List<?>> out=new EnumMap<>(Layer.class);
        out.putAll(draws);
        if (order==UNKNOWN) {
            out.remove(Layer.TRANSLUCENT);
            unordered++;
        } else {
            List<Object> r=new ArrayList<>(t);
            Collections.reverse(r);
            out.put(Layer.TRANSLUCENT,r);
        }
        return out;
    }

    /**
     * One draw call's tokens (in the order it draws them) in frame `frame`. Collections that are not a monotonic walk
     * of the watched list (other layers, single sections) say nothing. true = this draw contradicts the known direction
     * (which is then replaced by the observed one).
     */
    boolean drawn(List<?> tokens, long frame) {
        if (index==null||tokens==null||tokens.size()<2) return false;
        int d=direction(tokens,index);
        if (d<0) return false;
        if (frame!=lastFrame) { lastFrame=frame; frames++; }
        if (order==UNKNOWN) { order=d; return false; }
        if (d==order) return false;
        flips++;
        order=d;
        return true;
    }

    /** Token to list position; null when fewer than two distinct tokens or a token repeats (no usable order). */
    static IdentityHashMap<Object,Integer> indexOf(List<?> list) {
        IdentityHashMap<Object,Integer> m=new IdentityHashMap<>(list.size()*2);
        int i=0;
        for (Object o:list) {
            if (o!=null&&m.put(o,i)!=null) return null;
            i++;
        }
        return m.size()<2?null:m;
    }

    /** LIST if every token is in the index at strictly rising positions, REVERSED if strictly falling, else UNKNOWN. */
    static int direction(List<?> tokens, Map<Object,Integer> index) {
        int prev=-1, dir=UNKNOWN, n=0;
        for (Object o:tokens) {
            Integer at=o==null?null:index.get(o);
            if (at==null) return UNKNOWN;
            if (n>0) {
                if (at==prev) return UNKNOWN;
                int d=at>prev?LIST:REVERSED;
                if (dir==UNKNOWN) dir=d;
                else if (d!=dir) return UNKNOWN;
            }
            prev=at;
            n++;
        }
        return dir;
    }
}
