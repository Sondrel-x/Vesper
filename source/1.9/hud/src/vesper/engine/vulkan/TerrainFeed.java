package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * vkterrain's handoff from the game's render thread (producer: terraincontract's section meshes and frame lists, the
 * frustum camera, the block atlas) to the Vulkan presenter thread (consumer: TerrainScene). Pure Java, thread-safe.
 *
 * Mesh uploads and drops are queued in order; the producer's bytes are valid only during its call, so they are copied
 * here (bounded by maxQueuedBytes: an upload past the cap is refused, counted and turned into a drop, so a stale mesh is
 * never drawn). The visible-section lists, the camera and the atlas are latest-wins snapshots.
 *
 * close() ends the feed for good (the consumer is gone: presenter ended, failed or the window was closed): every later
 * producer call is a no-op and everything queued is released, so nothing accumulates without a consumer. Before the
 * first vertex layout no upload can have been queued, so drops and re-sorts are not queued either.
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
     * space, column-major float[16], as JOML's Matrix4f.get(float[])); x/y/z = the camera position in blocks; light = what
     * lights this same frame.
     */
    public record Camera(float[] clip,double x,double y,double z,Light light){
        public Camera{
            Objects.requireNonNull(clip);
            Objects.requireNonNull(light);
            if(clip.length!=16)throw new IllegalArgumentException("clip matrix needs 16 floats");
            clip=clip.clone();
        }
        public Camera(float[] clip,double x,double y,double z){this(clip,x,y,z,Light.APPROXIMATE);}
    }
    /**
     * lightmap: the game's 16x16 light texture, RGBA8, column = block light, row = sky light. fog: the first eight floats of
     * the game's fog uniforms: colour (red, green, blue, strength), environmental start and end (distance from the camera),
     * render distance start and end (the larger of horizontal and vertical distance).
     */
    public record Light(byte[] lightmap,float[] fog){
        public static final int SIZE=16, BYTES=SIZE*SIZE*4, FOG=8;
        /** Without the game's values: brighter with the larger of both light levels, no time of day, no fog. */
        public static final Light APPROXIMATE=approximate();
        public Light{
            if(lightmap.length!=BYTES)throw new IllegalArgumentException("light texture of "+lightmap.length+" bytes");
            if(fog.length!=FOG)throw new IllegalArgumentException(fog.length+" fog values");
            for(float f:fog)if(Float.isNaN(f))throw new IllegalArgumentException("fog value is not a number");
            lightmap=lightmap.clone();
            fog=fog.clone();
        }
        private static Light approximate(){
            byte[] map=new byte[BYTES];
            for(int i=0;i<SIZE*SIZE;i++){
                byte level=(byte)Math.round(255*(0.1f+0.9f*Math.max(i%SIZE,i/SIZE)/(SIZE-1)));
                map[4*i]=map[4*i+1]=map[4*i+2]=level;
                map[4*i+3]=(byte)255;
            }
            float none=Float.MAX_VALUE;
            return new Light(map,new float[]{0,0,0,0,none,none,none,none});
        }
    }
    /** How far sections have faded in: 0 (all fog colour) up to, not including, 1. A section not in here is fully visible. */
    public record Fades(Map<Long,Float> sections){
        public static final Fades NONE=new Fades(Map.of());
        public float of(long key){return sections.isEmpty()?1f:sections.getOrDefault(key,1f);}
    }
    /**
     * One producer frame: per layer, visible section keys in the producer's draw order (null = layer not published), with
     * the camera and the fades of that same frame.
     */
    public record View(long serial,long[][] layers,Camera camera,Fades fades){
        public View(long serial,long[][] layers,Camera camera){this(serial,layers,camera,Fades.NONE);}
    }
    /** The block atlas, RGBA8, mip chain: widths[i] x heights[i] texels at offsets[i] in pixels (tightly packed). */
    public record Atlas(long version,int[] widths,int[] heights,long[] offsets,ByteBuffer pixels){
        public int levels(){return widths.length;}
    }

    private final long maxQueuedBytes;
    private final LinkedBlockingQueue<Object> ops=new LinkedBlockingQueue<>(65536);
    private final AtomicLong queuedBytes=new AtomicLong();
    private volatile Layout layout;
    private volatile Camera camera;
    private volatile View view;
    private final AtomicReference<Atlas> atlas=new AtomicReference<>();
    private final AtomicLong atlasVersions=new AtomicLong();
    private volatile boolean closed;

    // ---- counters (producer side) ----
    public final AtomicLong uploads=new AtomicLong(), uploadBytes=new AtomicLong(), drops=new AtomicLong(), resorts=new AtomicLong(),
            refusedFormat=new AtomicLong(), refusedShape=new AtomicLong(), refusedQueueFull=new AtomicLong(), refusedClosed=new AtomicLong(),
            fadeFrames=new AtomicLong(), fadesMissing=new AtomicLong(), fadesStale=new AtomicLong(), fadesUnknown=new AtomicLong(),
            views=new AtomicLong(), viewsRepeated=new AtomicLong(), cameras=new AtomicLong(), atlases=new AtomicLong();

    public TerrainFeed(long maxQueuedBytes){this.maxQueuedBytes=Math.max(1,maxQueuedBytes);}

    // Single producer. Never lose a drop silently: VkTerrain faults and stops the
    // session if a stalled consumer exhausts the operation budget (including zero-byte drops).
    public boolean full(){return ops.remainingCapacity()==0;}
    private void requireRoom(){
        if(full())throw new IllegalStateException("terrain operation limit reached");
    }

    // ---- producer (render thread) ----
    public void layout(Layout l){layout=l;}
    public Layout layout(){return layout;}

    /**
     * One section layer's upload. stride/positionOffset: the producer's vertex format (must match layout());
     * vertices from vertexBytes.position(); sortedInts: native int indices (TRANSLUCENT only). False = not queued (a drop
     * is queued instead, so the scene stops drawing that section's old mesh).
     */
    public boolean upload(long key,int layer,int stride,int positionOffset,int vertices,int indexCount,ByteBuffer vertexBytes,ByteBuffer sortedInts){
        if(closed){refusedClosed.incrementAndGet();return false;}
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
        requireRoom();
        if(total>maxQueuedBytes-queuedBytes.get()){
            refusedQueueFull.incrementAndGet();
            drop(key,layer);
            return false;
        }
        ByteBuffer v=copy(vertexBytes,(int)bytes);
        ByteBuffer i=sorted?copy(sortedInts,indexCount*4):null;
        queuedBytes.addAndGet(total);
        ops.add(new Upload(key,layer,vertices,indexCount,v,i));
        uploads.incrementAndGet();
        uploadBytes.addAndGet(total);
        if(closed)release();   // closed while this call ran: nothing may stay queued
        return true;
    }

    /**
     * A translucent section's re-sort (indices only; the vertices stay). False = not queued: the section's translucent
     * mesh is dropped instead (an out-of-date blend order is better than none, but a refused one must not linger).
     */
    public boolean resort(long key,int indexCount,ByteBuffer sortedInts){
        if(closed){refusedClosed.incrementAndGet();return false;}
        if(layout==null)return false;   // no upload was ever queued: nothing to re-sort
        long bytes=(long)indexCount*4;
        if(indexCount<=0||indexCount%6!=0||sortedInts==null||sortedInts.remaining()<bytes||bytes>Integer.MAX_VALUE){
            refusedShape.incrementAndGet();
            drop(key,TRANSLUCENT);
            return false;
        }
        requireRoom();
        if(bytes>maxQueuedBytes-queuedBytes.get()){
            refusedQueueFull.incrementAndGet();
            drop(key,TRANSLUCENT);
            return false;
        }
        Resort resort=new Resort(key,indexCount,copy(sortedInts,(int)bytes));
        queuedBytes.addAndGet(bytes);
        ops.add(resort);
        resorts.incrementAndGet();
        if(closed)release();
        return true;
    }

    /**
     * The producer freed (or replaced with nothing) a section layer's mesh. Not queued once closed, nor before the first
     * layout (no upload can have been queued then, so there is nothing to drop and the queue must not grow).
     */
    public void drop(long key,int layer){
        if(layer<0||layer>=LAYERS||closed||layout==null)return;
        requireRoom();
        ops.add(new Drop(key,layer));
        drops.incrementAndGet();
        if(closed)release();
    }

    /**
     * The consumer is gone for good: every later producer call is a no-op, and the queued meshes, the visible lists and
     * the atlas pixels are released now. Any thread; idempotent.
     */
    public void close(){
        closed=true;
        release();
        view=null;
        pendingFades=null;
        atlas.set(null);
    }
    public boolean closed(){return closed;}
    /**
     * The consumer lost its GPU copy and started again empty: forget everything queued and held (the producer sends it
     * all again), keep the vertex layout. Render thread, like every producer call.
     */
    public void restart(){
        release();
        view=null;
        pendingFades=null;
        atlas.set(null);
    }
    private void release(){
        // Shutdown can follow allocation failure. Discard without allocating a drain list.
        Object op;
        while((op=ops.poll())!=null)releaseBytes(op);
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

    private record PendingFades(long serial,Fades fades){}
    /** Fades waiting for the view of their frame: at most one frame's. */
    private volatile PendingFades pendingFades;

    /**
     * The fades of the frame that is published next, with the same serial. A value outside 0 to 1 is counted as unknown;
     * unknown: how many more the producer could not tell. Unknown sections are drawn fully visible.
     */
    public void fades(long serial,long[] sections,float[] visibility,int unknown){
        if(closed)return;
        if(sections.length!=visibility.length)throw new IllegalArgumentException(sections.length+" sections with "+visibility.length+" fade values");
        Map<Long,Float> map=sections.length==0?Map.of():new HashMap<>(sections.length*2);
        int bad=unknown;
        for(int i=0;i<sections.length;i++){
            float v=visibility[i];
            if(!(v>=0))bad++;
            else if(v<1)map.put(sections[i],v);
        }
        if(bad>0)fadesUnknown.addAndGet(bad);
        pendingFades=new PendingFades(serial,map.isEmpty()?Fades.NONE:new Fades(map));
        if(closed)pendingFades=null;
    }
    /** The waiting fades if they are this frame's, else none (everything fully visible). Never used for a second frame. */
    private Fades takeFades(long serial){
        PendingFades p=pendingFades;
        pendingFades=null;
        if(p==null)fadesMissing.incrementAndGet();
        else if(p.serial()!=serial)fadesStale.incrementAndGet();
        else{
            fadeFrames.incrementAndGet();
            return p.fades();
        }
        return Fades.NONE;
    }

    /** The producer's visible lists for one frame, paired with the latest camera (no camera yet = not published). */
    public boolean view(long serial,long[] solid,long[] cutout,long[] translucent){
        Camera c=camera;
        if(c==null||closed)return false;
        if(!publish(new View(serial,new long[][]{solid==null?null:solid.clone(),cutout==null?null:cutout.clone(),
                translucent==null?null:translucent.clone()},c,takeFades(serial))))return false;
        views.incrementAndGet();
        return true;
    }

    /**
     * The same visible lists as the last view() for a new frame: pairs them with the latest camera and fades without copying them
     * (a View's arrays are never written after publishing). False = no lists are held (none yet, no camera, closed): the
     * producer must send them with view().
     */
    public boolean viewAgain(long serial){
        Camera c=camera;
        View last=view;
        if(c==null||last==null||closed)return false;
        if(!publish(new View(serial,last.layers(),c,takeFades(serial))))return false;
        viewsRepeated.incrementAndGet();
        return true;
    }

    private boolean publish(View v){
        view=v;
        if(!closed)return true;
        view=null;   // closed while this call ran: nothing may stay held
        return false;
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
        if(closed)return;
        atlas.set(new Atlas(atlasVersions.incrementAndGet(),widths.clone(),heights.clone(),offsets,pixels));
        atlases.incrementAndGet();
        if(closed)atlas.set(null);
    }

    // ---- consumer (presenter thread) ----
    /** Takes every queued upload/drop in order. */
    public List<Object> drain(){
        List<Object> out=new ArrayList<>();
        Object op;
        while((op=ops.poll())!=null){
            out.add(op);
            releaseBytes(op);
        }
        return out;
    }
    private void releaseBytes(Object op){
            if(op instanceof Upload u)
                queuedBytes.addAndGet(-(u.vertexBytes().capacity()+(u.sortedIndices()!=null?u.sortedIndices().capacity():0)));
            else if(op instanceof Resort r)queuedBytes.addAndGet(-r.sortedIndices().capacity());
    }
    public View latestView(){return view;}
    /** The latest atlas if newer than `have` (by version), else null. */
    public Atlas atlasNewerThan(long have){
        Atlas a=atlas.get();
        return a!=null&&a.version()>have?a:null;
    }
    /**
     * The atlas the scene has uploaded: the feed lets go of its pixels if no newer readback arrived meanwhile. Compare
     * and set: a readback published between the read and the release is never overwritten (it stays for the next frame).
     */
    public void atlasTaken(long version){
        while(true){
            Atlas a=atlas.get();
            if(a==null||a.version()!=version||a.pixels().capacity()==0)return;
            if(atlas.compareAndSet(a,new Atlas(version,a.widths(),a.heights(),a.offsets(),ByteBuffer.allocate(0))))return;
        }
    }
    public long queuedBytes(){return queuedBytes.get();}
}
