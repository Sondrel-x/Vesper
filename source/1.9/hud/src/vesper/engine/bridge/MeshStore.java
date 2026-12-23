package vesper.engine.bridge;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import vesper.engine.bridge.TerrainContract.Frame;
import vesper.engine.bridge.TerrainContract.Layer;
import vesper.engine.bridge.TerrainContract.LayerView;
import vesper.engine.bridge.TerrainContract.SectionMesh;

/**
 * The published meshes of one producer: one SectionMesh per (section, layer), each tied to the producer's own token
 * (on the M16 path: vanilla's GPU vertex buffer for that section and layer, which is what vanilla's draw lists name).
 * A frame is built by resolving the producer's draw list tokens to section keys.
 *
 * Confined to one thread (the render thread in the game): the first caller owns it, any other thread is refused.
 * onRemove sees every entry that leaves the store other than by replacement (sweep, token reuse, removeToken).
 */
public final class MeshStore {
    public record Entry(SectionMesh mesh, Object token) {}

    private final EnumMap<Layer,HashMap<Long,Entry>> byLayer=new EnumMap<>(Layer.class);
    private final IdentityHashMap<Object,Entry> byToken=new IdentityHashMap<>();
    private final Consumer<Entry> onRemove;
    private Thread owner;
    private long version;

    public MeshStore(Consumer<Entry> onRemove) {
        this.onRemove=onRemove==null?e->{}:onRemove;
        for (Layer l:Layer.values()) byLayer.put(l,new HashMap<>());
    }

    private void checkOwner() {
        Thread t=Thread.currentThread();
        if (owner==null) owner=t;
        else if (owner!=t) throw new IllegalStateException("mesh store used from "+t.getName()+", owned by "+owner.getName());
    }

    /** Publishes (or replaces) the mesh of a section and layer. Returns the entry it replaced, or null. */
    public Entry put(SectionMesh mesh, Object token) {
        checkOwner();
        Objects.requireNonNull(mesh);
        Objects.requireNonNull(token);
        Entry e=new Entry(mesh,token);
        HashMap<Long,Entry> layer=byLayer.get(mesh.layer());
        Entry old=layer.put(mesh.key(),e);
        if (old!=null&&old.token()!=token&&byToken.get(old.token())==old) byToken.remove(old.token());
        Entry previous=byToken.put(token,e);
        if (previous!=null&&previous!=old) {
            // The producer reused this token for another section or layer: that older mesh is gone.
            HashMap<Long,Entry> other=byLayer.get(previous.mesh().layer());
            if (other.get(previous.mesh().key())==previous) other.remove(previous.mesh().key());
            onRemove.accept(previous);
        }
        version++;
        return old;
    }

    public Entry get(Layer layer, long key) { checkOwner(); return byLayer.get(layer).get(key); }
    public Entry byToken(Object token) { checkOwner(); return byToken.get(token); }

    /** Drops the mesh tied to a token (the producer freed it). */
    public boolean removeToken(Object token) {
        checkOwner();
        Entry e=byToken.remove(token);
        if (e==null) return false;
        HashMap<Long,Entry> layer=byLayer.get(e.mesh().layer());
        if (layer.get(e.mesh().key())==e) layer.remove(e.mesh().key());
        version++;
        onRemove.accept(e);
        return true;
    }

    /** Drops every mesh whose token the producer no longer holds (e.g. vanilla closed that buffer). */
    public int sweep(Predicate<Object> dead) {
        checkOwner();
        List<Object> gone=new ArrayList<>();
        for (Object t:byToken.keySet()) if (dead.test(t)) gone.add(t);
        for (Object t:gone) removeToken(t);
        return gone.size();
    }

    public int size() { return byToken.size(); }
    public int size(Layer layer) { return byLayer.get(layer).size(); }
    public long version() { return version; }

    /**
     * One frame: per layer, the producer's draws (tokens, in draw order) resolved to section keys. A null list means the
     * layer was not drawn by this producer this frame (no view); a token without a mesh of that layer is counted as
     * unknown, never dropped silently.
     */
    public Frame frame(long serial, String producer, String submitter, Map<Layer,? extends List<?>> draws) {
        checkOwner();
        List<LayerView> views=new ArrayList<>();
        for (Layer l:Layer.values()) {
            List<?> d=draws.get(l);
            if (d==null) continue;
            long[] keys=new long[d.size()];
            int n=0, unknown=0;
            for (Object t:d) {
                Entry e=t==null?null:byToken.get(t);
                if (e==null||e.mesh().layer()!=l) { unknown++; continue; }
                keys[n++]=e.mesh().key();
            }
            if (n!=keys.length) keys=Arrays.copyOf(keys,n);
            views.add(new LayerView(l,keys,TerrainContract.regions(keys),unknown));
        }
        return new Frame(serial,producer,submitter,List.copyOf(views));
    }
}
