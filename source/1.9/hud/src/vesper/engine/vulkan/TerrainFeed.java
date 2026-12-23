package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * vkterrain's handoff from the game's render thread (producer: terraincontract's section meshes and frame lists, the
 * frustum camera, the block atlas) to the Vulkan presenter thread (consumer: TerrainScene). Pure Java, thread-safe.
 *
 * Mesh uploads and drops are queued in order; the producer's bytes are valid only during its call, so they are copied
 * here (bounded by maxQueuedBytes: an upload past the cap is refused, counted and turned into a drop, so a stale mesh is
 * never drawn). The visible-section lists, the camera and the atlas are latest-wins snapshots.
 *
 * Section keys use vanilla's packed layout (TerrainContract.sectionKey: 22 bits x, 20 bits y, 22 bits z).
 */
public final class TerrainFeed{
    public static final int SOLID=0, CUTOUT=1, TRANSLUCENT=2, LAYERS=3;
    public static final String[] LAYER_NAMES={"solid","cutout","translucent"};

    /** Vertex layout in bytes: stride and the offsets of position (float3), color (ubyte4), uv0 (float2), uv2 (short2). */
    public record Layout(int stride,int position,int color,int uv0,int uv2){
        public Layout{
            if(stride<=0||stride%4!=0)throw new IllegalArgumentException("stride "+stride);
            check(position,12,stride,"position");
            check(color,4,stride,"color");
            check(uv0,8,stride,"uv0");
            check(uv2,4,stride,"uv2");
        }
        private static void check(int offset,int bytes,int stride,String what){
            if(offset<0||offset%4!=0||offset+bytes>stride)throw new IllegalArgumentException(what+" at "+offset+" of "+stride);
        }
    }

    /** One section layer's mesh: section-local positions; sortedIndices (native int32) only for TRANSLUCENT. */
    public record Upload(long key,int layer,int vertices,int indexCount,ByteBuffer vertexBytes,ByteBuffer sortedIndices){}
    public record Drop(long key,int layer){}
    /** A translucent re-sort: the section's new sorted indices (same count), native int32. */
    public record Resort(long key,int indexCount,ByteBuffer sortedIndices){}
    /**
     * The game camera from its culling frustum: clip = projection * view for camera-relative positions (OpenGL clip
     * space, column-major float[16], as JOML's Matrix4f.get(float[])); x/y/z = the camera position in blocks.
     */
    public record Camera(float[] clip,double x,double y,double z){
        public Camera{
            Objects.requireNonNull(clip);
            if(clip.length!=16)throw new IllegalArgumentException("clip matrix needs 16 floats");
            clip=clip.clone();
        }
    }
    /** One producer frame: per layer, visible section keys in the producer's draw order (null = layer not published). */
    public record View(long serial,long[][] layers,Camera camera){}
    /** The block atlas, RGBA8, mip chain: widths[i] x heights[i] texels at offsets[i] in pixels (tightly packed). */
    public record Atlas(long version,int[] widths,int[] heights,long[] offsets,ByteBuffer pixels){
        public int levels(){return widths.length;}
    }

    private final long maxQueuedBytes;
    private final ConcurrentLinkedQueue<Object> ops=new ConcurrentLinkedQueue<>();
    private final AtomicLong queuedBytes=new AtomicLong();
    private volatile Layout layout;
    private volatile Camera camera;
    private volatile View view;
    private volatile Atlas atlas;
    private final AtomicLong atlasVersions=new AtomicLong();

    // ---- counters (producer side) ----
    public final AtomicLong uploads=new AtomicLong(), uploadBytes=new AtomicLong(), drops=new AtomicLong(), resorts=new AtomicLong(),
            refusedFormat=new AtomicLong(), refusedShape=new AtomicLong(), refusedQueueFull=new AtomicLong(),
            views=new AtomicLong(), cameras=new AtomicLong(), atlases=new AtomicLong();

    public TerrainFeed(long maxQueuedBytes){this.maxQueuedBytes=Math.max(1,maxQueuedBytes);}

    // ---- producer (render thread) ----
    public void layout(Layout l){layout=l;}
    public Layout layout(){return layout;}

    /**
     * One section layer's upload. stride/positionOffset: the producer's vertex format (must match layout());
     * vertices from vertexBytes.position(); sortedInts: native int indices (TRANSLUCENT only). False = not queued (a drop
     * is queued instead, so the scene stops drawing that section's old mesh).
     */
    public boolean upload(long key,int layer,int stride,int positionOffset,int vertices,int indexCount,ByteBuffer vertexBytes,ByteBuffer sortedInts){
        Layout l=layout;
        if(layer<0||layer>=LAYERS){refusedShape.incrementAndGet();return false;}
        if(l==null||stride!=l.stride()||positionOffset!=l.position()){refusedFormat.incrementAndGet();drop(key,layer);return false;}
        boolean sorted=layer==TRANSLUCENT;
        long bytes=(long)vertices*stride;
        if(!shapeOk(vertices,indexCount)||vertexBytes==null||vertexBytes.remaining()<bytes
                ||sorted&&(sortedInts==null||sortedInts.remaining()<(long)indexCount*4)||bytes>Integer.MAX_VALUE){
            refusedShape.incrementAndGet();
            drop(key,layer);
            return false;
        }
        long total=bytes+(sorted?(long)indexCount*4:0);
        if(queuedBytes.addAndGet(total)>maxQueuedBytes){
            queuedBytes.addAndGet(-total);
            refusedQueueFull.incrementAndGet();
            drop(key,layer);
            return false;
        }
        ByteBuffer v=copy(vertexBytes,(int)bytes);
        ByteBuffer i=sorted?copy(sortedInts,indexCount*4):null;
        ops.add(new Upload(key,layer,vertices,indexCount,v,i));
        uploads.incrementAndGet();
        uploadBytes.addAndGet(total);
        return true;
    }

    /**
     * A translucent section's re-sort (indices only; the vertices stay). False = not queued: the section's translucent
     * mesh is dropped instead (an out-of-date blend order is better than none, but a refused one must not linger).
     */
    public boolean resort(long key,int indexCount,ByteBuffer sortedInts){
        long bytes=(long)indexCount*4;
        if(indexCount<=0||indexCount%6!=0||sortedInts==null||sortedInts.remaining()<bytes||bytes>Integer.MAX_VALUE){
            refusedShape.incrementAndGet();
            drop(key,TRANSLUCENT);
            return false;
        }
        if(queuedBytes.addAndGet(bytes)>maxQueuedBytes){
            queuedBytes.addAndGet(-bytes);
            refusedQueueFull.incrementAndGet();
            drop(key,TRANSLUCENT);
            return false;
        }
        ops.add(new Resort(key,indexCount,copy(sortedInts,(int)bytes)));
        resorts.incrementAndGet();
        return true;
    }

    /** The producer freed (or replaced with nothing) a section layer's mesh. */
    public void drop(long key,int layer){
        if(layer<0||layer>=LAYERS)return;
        ops.add(new Drop(key,layer));
        drops.incrementAndGet();
    }

    /** Same shape rules as the terrain contract: whole quads, indices for whole quads only. */
    public static boolean shapeOk(int vertices,int indexCount){
        return vertices>0&&vertices%4==0&&indexCount>0&&indexCount%6==0&&(long)indexCount/6*4<=vertices;
    }

    private static ByteBuffer copy(ByteBuffer src,int bytes){
        ByteBuffer out=ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        ByteBuffer s=src.duplicate();
        s.limit(s.position()+bytes);
        out.put(s);
        out.flip();
        return out;
    }

    public void camera(Camera c){camera=c;cameras.incrementAndGet();}
    public Camera camera(){return camera;}

    /** The producer's visible lists for one frame, paired with the latest camera (no camera yet = not published). */
    public boolean view(long serial,long[] solid,long[] cutout,long[] translucent){
        Camera c=camera;
        if(c==null)return false;
        view=new View(serial,new long[][]{solid==null?null:solid.clone(),cutout==null?null:cutout.clone(),
                translucent==null?null:translucent.clone()},c);
        views.incrementAndGet();
        return true;
    }

    /** A new block atlas readback (replaces any earlier one not yet taken). */
    public void atlas(int[] widths,int[] heights,ByteBuffer pixels){
        if(widths.length==0||widths.length!=heights.length)throw new IllegalArgumentException("atlas levels");
        long[] offsets=new long[widths.length];
        long at=0;
        for(int i=0;i<widths.length;i++){
            if(widths[i]<=0||heights[i]<=0)throw new IllegalArgumentException("atlas level "+i+" is empty");
            offsets[i]=at;
            at+=(long)widths[i]*heights[i];
        }
        if(pixels.remaining()<at*4)throw new IllegalArgumentException("atlas pixels: "+pixels.remaining()+" bytes for "+at+" texels");
        atlas=new Atlas(atlasVersions.incrementAndGet(),widths.clone(),heights.clone(),offsets,pixels);
        atlases.incrementAndGet();
    }

    // ---- consumer (presenter thread) ----
    /** Takes every queued upload/drop in order. */
    public List<Object> drain(){
        List<Object> out=new ArrayList<>();
        Object op;
        while((op=ops.poll())!=null){
            out.add(op);
            if(op instanceof Upload u)
                queuedBytes.addAndGet(-(u.vertexBytes().capacity()+(u.sortedIndices()!=null?u.sortedIndices().capacity():0)));
            else if(op instanceof Resort r)queuedBytes.addAndGet(-r.sortedIndices().capacity());
        }
        return out;
    }
    public View latestView(){return view;}
    /** The latest atlas if newer than `have` (by version), else null. */
    public Atlas atlasNewerThan(long have){
        Atlas a=atlas;
        return a!=null&&a.version()>have?a:null;
    }
    /** The atlas the scene has uploaded: the feed lets go of its pixels if no newer readback arrived meanwhile. */
    public void atlasTaken(long version){
        Atlas a=atlas;
        if(a!=null&&a.version()==version)atlas=new Atlas(version,a.widths(),a.heights(),a.offsets(),ByteBuffer.allocate(0));
    }
    public long queuedBytes(){return queuedBytes.get();}
}
