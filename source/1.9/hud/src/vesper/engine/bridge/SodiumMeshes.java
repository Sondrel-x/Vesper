package vesper.engine.bridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import vesper.engine.bridge.TerrainBridge.MeshSink;

/**
 * Sodium's section meshes as the terrain contract's MeshSink sees them: decoded vertices, sorted translucent indices,
 * removals, and per frame the visible sections of each layer in Sodium's draw order. No Sodium type here (SodiumBridge
 * reads those), so the unit check drives it with fakes. Render thread only.
 *
 * Remembers per section which layers have a mesh and the last translucent indices: Sodium can rebuild a mesh and keep the
 * indices it uploaded before, and the sink needs them again then.
 */
final class SodiumMeshes{
    static final int TRANSLUCENT=2, LAYERS=3;

    /** Where a translucent mesh's index order comes from. */
    enum Order{
        /** Explicit sorted indices come with this result. */ SORTED,
        /** Sodium draws it with its shared quad pattern. */ SHARED,
        /** Sodium keeps the order it already has. */ KEEP,
        /** Nothing said (treated as SHARED, and counted). */ UNKNOWN
    }
    /** The visible sections of the current frame, front to back or (reverse) in translucent draw order. */
    interface Visible{void each(boolean reverse,LongConsumer section);}

    private static final class Entry{
        int layers;
        /** Vertices of the translucent mesh, and its sorted indices (null = shared pattern). */
        int vertices, maxIndex;
        ByteBuffer indices;
        /** Whether Sodium ever told us this mesh's order. */
        boolean ordered;
    }

    private final Supplier<MeshSink> sinks;
    private final Map<Long,Entry> known=new HashMap<>();
    private MeshSink sink;
    private ByteBuffer scratch, shared=SodiumMesh.quadIndices(256);
    private long serial;
    // Refuse oversized inputs via the hook failure path before allocating native storage.
    private static final int MAX_SECTIONS=131072, MAX_VERTICES=1<<20, MAX_INDEX_BYTES=128<<20;
    private int indexBytes;
    int retainedBytes(){return indexBytes;}
    private long[][] sent;
    private final long[][] lists=new long[LAYERS][256];
    private final int[] counts=new int[LAYERS];

    long uploads, uploadBytes, drops, resorts, refusedShape, orderUnknown, frames, framesRepeated, sectionsPublished;
    int lastSections, lastUnknown, peakSections;

    SodiumMeshes(Supplier<MeshSink> sinks){this.sinks=sinks;}

    // Terminal failure: abandon cached buffers without calling the failing sink.
    void discard(){
        known.clear();
        indexBytes=0;
        sink=null;
        sent=null;
        scratch=shared=null;
    }

    int known(){return known.size();}

    /** The current sink, or null. A sink seen for the first time holds nothing, so neither do we. */
    private MeshSink sink(){
        MeshSink s=sinks.get();
        if(s!=sink){
            sink=s;
            known.clear();
            indexBytes=0;
            sent=null;
        }
        return s;
    }
    boolean wanted(){return sink()!=null;}

    /** A finished section build: per layer Sodium's vertex bytes, or null when the layer is empty now. */
    void built(long key,IntFunction<ByteBuffer> layers,Order order,ByteBuffer sorted){
        MeshSink s=sink();
        if(s==null)return;
        Entry e=known.computeIfAbsent(key,k->{
            if(known.size()>=MAX_SECTIONS)throw new IllegalStateException("section limit");
            return new Entry();
        });
        for(int layer=0;layer<LAYERS;layer++){
            ByteBuffer raw=layers.apply(layer);
            int vertices=raw==null?-1:SodiumMesh.vertices(raw.remaining());
            if(raw!=null&&raw.remaining()>0&&vertices<0)refusedShape++;
            if(vertices<0){
                drop(s,key,e,layer);
                continue;
            }
            if(vertices>MAX_VERTICES)throw new IllegalStateException("vertex limit");
            int bytes=Math.multiplyExact(vertices,SodiumMesh.STRIDE);
            if(scratch==null||scratch.capacity()<bytes)
                scratch=ByteBuffer.allocateDirect(Math.max(bytes,1<<18)).order(ByteOrder.nativeOrder());
            scratch.clear();
            SodiumMesh.decode(raw,vertices,scratch);
            scratch.limit(bytes);
            ByteBuffer indices=null;
            if(layer==TRANSLUCENT){
                e.vertices=vertices;
                order(e,order,sorted);
                indices=indices(e);
            }
            s.uploaded(key,layer,SodiumMesh.STRIDE,SodiumMesh.POSITION,vertices,
                    indices==null?vertices/4*6:indices.remaining()/4,scratch,indices);
            e.layers|=1<<layer;
            uploads++;
            uploadBytes+=bytes;
        }
        if(e.layers==0)known.remove(key);
        peakSections=Math.max(peakSections,known.size());
    }

    /** A translucent re-sort without new vertices. */
    void sorted(long key,Order order,ByteBuffer sorted){
        MeshSink s=sink();
        if(s==null||order==Order.KEEP||order==Order.UNKNOWN)return;
        Entry e=known.get(key);
        if(e==null||(e.layers&1<<TRANSLUCENT)==0)return;
        int before=indices(e).remaining();
        order(e,order,sorted);
        ByteBuffer now=indices(e);
        // A sink's re-sort keeps the index count; another count cannot be shown until the section is built again.
        if(now.remaining()!=before){
            refusedShape++;
            drop(s,key,e,TRANSLUCENT);
            if(e.layers==0)known.remove(key);
            return;
        }
        s.resorted(key,now.remaining()/4,now);
        resorts++;
    }

    void removed(long key){
        MeshSink s=sink();
        if(s==null)return;
        Entry e=known.remove(key);
        if(e!=null)for(int layer=0;layer<LAYERS;layer++)drop(s,key,e,layer);
    }

    /** Sodium threw its whole renderer away (world change, reload). */
    void clear(){
        for(Long key:known.keySet().toArray(new Long[0]))removed(key);
        discard();
    }

    private void drop(MeshSink s,long key,Entry e,int layer){
        if((e.layers&1<<layer)==0)return;
        e.layers&=~(1<<layer);
        if(layer==TRANSLUCENT){
            if(e.indices!=null)indexBytes-=e.indices.remaining();
            e.vertices=0;e.indices=null;e.ordered=false;
        }
        s.dropped(key,layer);
        drops++;
    }

    private void order(Entry e,Order order,ByteBuffer sorted){
        if(e.indices!=null)indexBytes-=e.indices.remaining();
        updateOrder(e,order,sorted);
        if(e.indices!=null)indexBytes+=e.indices.remaining();
    }
    private void updateOrder(Entry e,Order order,ByteBuffer sorted){
        switch(order){
            case SORTED->{
                int bytes=sorted==null?0:sorted.remaining();
                if(bytes==0||bytes%24!=0||bytes/24*4>e.vertices){refusedShape++;e.indices=null;return;}
                if(bytes>MAX_INDEX_BYTES-indexBytes)throw new IllegalStateException("index cache limit");
                ByteBuffer data=sorted.duplicate().order(ByteOrder.nativeOrder());
                e.maxIndex=-1;
                while(data.hasRemaining()){
                    int index=data.getInt();
                    e.maxIndex=Math.max(index,e.maxIndex);
                    if(index<0||index>=e.vertices)throw new IllegalArgumentException("invalid vertex index");
                }
                e.indices=ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).put(sorted.duplicate()).flip();
                e.ordered=true;
            }
            case SHARED->{e.indices=null;e.ordered=true;}
            case KEEP->{
                if(!e.ordered)orderUnknown++;   // uploaded before the sink was there
                else if(e.indices!=null&&(e.maxIndex>=e.vertices||e.indices.remaining()/24*4>e.vertices)){refusedShape++;e.indices=null;}
            }
            case UNKNOWN->{orderUnknown++;e.indices=null;}
        }
    }
    /** The entry's translucent indices, valid until the next call. */
    private ByteBuffer indices(Entry e){
        if(e.indices!=null)return e.indices.duplicate().order(ByteOrder.nativeOrder());
        int bytes=e.vertices/4*24;
        if(shared==null||shared.capacity()<bytes)shared=SodiumMesh.quadIndices(Integer.highestOneBit(e.vertices/4)<<1);
        return shared.duplicate().order(ByteOrder.nativeOrder()).limit(bytes);
    }

    /** One rendered frame. The lists are compared by content: Sodium edits its list objects in place. */
    void frame(Visible visible){
        MeshSink s=sink();
        if(s==null)return;
        Arrays.fill(counts,0);
        int[] seen=new int[2];
        visible.each(false,key->{
            seen[0]++;
            Entry e=known.get(key);
            if(e==null){seen[1]++;return;}
            if((e.layers&1)!=0)add(0,key);
            if((e.layers&2)!=0)add(1,key);
        });
        visible.each(true,key->{
            Entry e=known.get(key);
            if(e!=null&&(e.layers&1<<TRANSLUCENT)!=0)add(TRANSLUCENT,key);
        });
        lastSections=seen[0];
        lastUnknown=seen[1];
        frames++;
        serial++;
        for(int n:counts)sectionsPublished+=n;
        if(same()&&s.repeated(serial)){framesRepeated++;return;}
        long[][] now=new long[LAYERS][];
        for(int i=0;i<LAYERS;i++)now[i]=Arrays.copyOf(lists[i],counts[i]);
        s.visible(serial,now[0],now[1],now[2]);
        sent=now;
    }
    private void add(int layer,long key){
        if(counts[layer]>=MAX_SECTIONS)throw new IllegalStateException("visible section limit");
        if(counts[layer]==lists[layer].length)lists[layer]=Arrays.copyOf(lists[layer],counts[layer]*2);
        lists[layer][counts[layer]++]=key;
    }
    private boolean same(){
        if(sent==null)return false;
        for(int i=0;i<LAYERS;i++)if(!Arrays.equals(sent[i],0,sent[i].length,lists[i],0,counts[i]))return false;
        return true;
    }
}
