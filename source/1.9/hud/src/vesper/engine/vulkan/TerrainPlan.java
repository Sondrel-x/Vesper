package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * vkterrain's GPU-side bookkeeping, pure Java (TerrainScene owns the Vulkan buffers; this decides what goes where):
 *
 *   vertex arena   section meshes, sub-allocated in whole vertices, positions rebased from section-local to
 *                  region-local blocks (8x4x8-section regions, the terrain contract's and M16's region shape), so every
 *                  section of a region draws with one region-origin push constant.
 *   index buffer   uint32: the shared quad pattern (0,1,2,2,3,0)+4q for MAX_QUADS quads, then a sorted-index arena for
 *                  TRANSLUCENT meshes. A re-sort or re-upload takes a fresh span; nothing the GPU may still read is
 *                  rewritten.
 *   frees          deferred: a span released while frame N is being prepared is reused only from frame N+FRAMES on,
 *                  when every command buffer that could reference it has completed (the scene prepares frame N only
 *                  after waiting for the fence of frame N-FRAMES).
 *   commands       one VkDrawIndexedIndirectCommand per visible section (indexCount, 1, firstIndex, vertexOffset,
 *                  command index or 0) and one fade value per command;
 *                  SOLID/CUTOUT grouped per region (first-seen order), TRANSLUCENT kept in the producer's draw order
 *                  (blend order) with a new draw wherever the region changes. One vkCmdDrawIndexedIndirect per Draw.
 *                  Regions outside the camera frustum are skipped.
 */
public final class TerrainPlan{
    public static final int RX=8, RY=4, RZ=8;
    public static final int MAX_QUADS=1<<16, SHARED_INDICES=MAX_QUADS*6, INTS_PER_COMMAND=5;

    /** First-fit allocator over [0, capacity) in units; frees wait in quarantine until their frame has retired. */
    static final class Spans{
        private final long capacity;
        private final TreeMap<Long,Long> free=new TreeMap<>();   // start -> length, coalesced
        private final ArrayDeque<long[]> quarantine=new ArrayDeque<>();   // {start, length, releasedAtFrame}
        private long used, peak;
        Spans(long capacity){
            if(capacity<=0)throw new IllegalArgumentException("capacity "+capacity);
            this.capacity=capacity;
            free.put(0L,capacity);
        }
        long allocate(long n){
            if(n<=0)throw new IllegalArgumentException("span "+n);
            for(Map.Entry<Long,Long> e:free.entrySet()){
                if(e.getValue()<n)continue;
                long start=e.getKey(), len=e.getValue();
                free.remove(start);
                if(len>n)free.put(start+n,len-n);
                used+=n;
                peak=Math.max(peak,used);
                return start;
            }
            return -1;
        }
        void release(long start,long n,long frame){quarantine.add(new long[]{start,n,frame});}
        /** Frees every quarantined span released at or before `frame`. */
        void retire(long frame){
            while(!quarantine.isEmpty()&&quarantine.peekFirst()[2]<=frame){
                long[] q=quarantine.pollFirst();
                insert(q[0],q[1]);
                used-=q[1];
            }
        }
        private void insert(long start,long n){
            Map.Entry<Long,Long> lo=free.floorEntry(start);
            if(lo!=null&&lo.getKey()+lo.getValue()==start){start=lo.getKey();n+=lo.getValue();free.remove(lo.getKey());}
            Long hiLen=free.get(start+n);
            if(hiLen!=null){free.remove(start+n);n+=hiLen;}
            free.put(start,n);
        }
        long used(){return used;}
        long peak(){return peak;}
        long capacity(){return capacity;}
        int quarantined(){return quarantine.size();}
    }

    /** One drawable section layer: where its vertices (in vertices) and, for TRANSLUCENT, sorted indices start. */
    public record Slot(long key,int vertices,int indexCount,long baseVertex,long sortedFirst){
        public long firstIndex(){return sortedFirst<0?0:SHARED_INDICES+sortedFirst;}
    }
    /** One vkCmdDrawIndexedIndirect: count commands from command index `first`, all one region of one layer. */
    public record Draw(int layer,long region,float offsetX,float offsetY,float offsetZ,int first,int count){}

    public static final int FRAMES=SwapchainPlan.FRAMES_IN_FLIGHT;

    private final Spans vertices, sorted;
    private final List<HashMap<Long,Slot>> slots=new ArrayList<>();
    private long frame;
    // ---- counters ----
    public long uploads, uploadsFull, uploadsTooBig, drops, resorts, resortsRefused, frames, commands, draws, regionsDrawn,
            regionsCulled, missing, sectionsDrawn;
    public int lastCommands, lastDraws, lastRegions, lastCulled, lastMissing;

    public TerrainPlan(long vertexCapacity,long sortedCapacity){
        vertices=new Spans(vertexCapacity);
        sorted=new Spans(sortedCapacity);
        for(int l=0;l<TerrainFeed.LAYERS;l++)slots.add(new HashMap<>());
    }

    /** Start of frame `n` (its fence has signalled): spans released by frames <= n-FRAMES are reusable. */
    public void beginFrame(long n){
        frame=n;
        vertices.retire(n-FRAMES);
        sorted.retire(n-FRAMES);
    }
    public long frame(){return frame;}

    /** Places a mesh (replacing the section layer's previous slot); null when it does not fit (the section is dropped). */
    public Slot place(long key,int layer,int vertexCount,int indexCount){
        drop(key,layer);
        boolean translucent=layer==TerrainFeed.TRANSLUCENT;
        if(!translucent&&indexCount/6>MAX_QUADS){uploadsTooBig++;return null;}
        long base=vertices.allocate(vertexCount);
        if(base<0){uploadsFull++;return null;}
        long first=-1;
        if(translucent){
            first=sorted.allocate(indexCount);
            if(first<0){vertices.release(base,vertexCount,frame);uploadsFull++;return null;}
        }
        Slot s=new Slot(key,vertexCount,indexCount,base,first);
        slots.get(layer).put(key,s);
        uploads++;
        return s;
    }

    /**
     * A translucent re-sort: a fresh sorted-index span for the section (same count), the old one released (the GPU may
     * still read it). Null when there is no such translucent slot, the count differs, or the arena is full (then the
     * section is dropped: its old order would otherwise stay forever).
     */
    public Slot resort(long key,int indexCount){
        Slot s=slots.get(TerrainFeed.TRANSLUCENT).get(key);
        if(s==null)return null;
        if(s.indexCount()!=indexCount||s.sortedFirst()<0){drop(key,TerrainFeed.TRANSLUCENT);resortsRefused++;return null;}
        long first=sorted.allocate(indexCount);
        if(first<0){drop(key,TerrainFeed.TRANSLUCENT);uploadsFull++;return null;}
        sorted.release(s.sortedFirst(),s.indexCount(),frame);
        Slot fresh=new Slot(key,s.vertices(),indexCount,s.baseVertex(),first);
        slots.get(TerrainFeed.TRANSLUCENT).put(key,fresh);
        resorts++;
        return fresh;
    }

    public boolean drop(long key,int layer){
        Slot s=slots.get(layer).remove(key);
        if(s==null)return false;
        vertices.release(s.baseVertex(),s.vertices(),frame);
        if(s.sortedFirst()>=0)sorted.release(s.sortedFirst(),s.indexCount(),frame);
        drops++;
        return true;
    }

    public Slot slot(long key,int layer){return slots.get(layer).get(key);}
    public int slots(){int n=0;for(HashMap<Long,Slot> m:slots)n+=m.size();return n;}
    public long vertexUnitsUsed(){return vertices.used();}
    public long vertexUnitsPeak(){return vertices.peak();}
    public long vertexUnitsCapacity(){return vertices.capacity();}
    public long sortedUnitsUsed(){return sorted.used();}
    int quarantined(){return vertices.quarantined()+sorted.quarantined();}

    // ---------------------------------------------------------------- keys and regions
    public static int keyX(long key){return (int)(key>>42);}
    public static int keyY(long key){return (int)(key<<44>>44);}
    public static int keyZ(long key){return (int)(key<<22>>42);}
    public static long sectionKey(int x,int y,int z){
        return (((long)x&0x3FFFFFL)<<42)|((long)y&0xFFFFFL)|(((long)z&0x3FFFFFL)<<20);
    }
    public static long regionOf(long key){
        return sectionKey(Math.floorDiv(keyX(key),RX),Math.floorDiv(keyY(key),RY),Math.floorDiv(keyZ(key),RZ));
    }
    /** Section origin minus region origin, in blocks: what is added to every section-local position. */
    public static int dx(long key){return Math.floorMod(keyX(key),RX)*16;}
    public static int dy(long key){return Math.floorMod(keyY(key),RY)*16;}
    public static int dz(long key){return Math.floorMod(keyZ(key),RZ)*16;}

    /**
     * Copies `vertices` vertices from src (at its position) to dst at byte `at`, adding (dx,dy,dz) to each float3
     * position; every other byte is copied unchanged. Both buffers native order.
     */
    public static void copyRebased(ByteBuffer src,ByteBuffer dst,int at,int vertices,TerrainFeed.Layout layout,int dx,int dy,int dz){
        int stride=layout.stride(), pos=layout.position(), from=src.position(), bytes=vertices*stride;
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder());
        ByteBuffer d=dst.duplicate().order(ByteOrder.nativeOrder());
        d.put(at,s,from,bytes);
        if(dx==0&&dy==0&&dz==0)return;
        for(int v=0,p=at+pos;v<vertices;v++,p+=stride){
            d.putFloat(p,d.getFloat(p)+dx);
            d.putFloat(p+4,d.getFloat(p+4)+dy);
            d.putFloat(p+8,d.getFloat(p+8)+dz);
        }
    }

    // ---------------------------------------------------------------- frustum
    /**
     * Frustum planes of an OpenGL clip matrix (column-major), each (a,b,c,d) with a*x+b*y+c*z+d >= 0 inside, for
     * camera-relative positions: left, right, bottom, top, near, far.
     */
    public static float[][] planes(float[] m){
        float[] r0={m[0],m[4],m[8],m[12]}, r1={m[1],m[5],m[9],m[13]}, r2={m[2],m[6],m[10],m[14]}, r3={m[3],m[7],m[11],m[15]};
        return new float[][]{add(r3,r0,1),add(r3,r0,-1),add(r3,r1,1),add(r3,r1,-1),add(r3,r2,1),add(r3,r2,-1)};
    }
    private static float[] add(float[] a,float[] b,float sign){
        return new float[]{a[0]+sign*b[0],a[1]+sign*b[1],a[2]+sign*b[2],a[3]+sign*b[3]};
    }
    /** AABB (camera-relative) against the planes: false only when wholly outside one plane. */
    public static boolean visible(float[][] planes,double x0,double y0,double z0,double x1,double y1,double z1){
        for(float[] p:planes){
            double x=p[0]>=0?x1:x0, y=p[1]>=0?y1:y0, z=p[2]>=0?z1:z0;
            if(p[0]*x+p[1]*y+p[2]*z+p[3]<0)return false;
        }
        return true;
    }

    /**
     * OpenGL clip space (y up, z in [-w,w]) to Vulkan's (y down, z in [0,w]): rows (x, -y, (z+w)/2, w). With y flipped,
     * counter-clockwise front faces stay counter-clockwise in Vulkan's framebuffer coordinates.
     */
    public static float[] vulkanClip(float[] gl){
        float[] out=new float[16];
        for(int c=0;c<4;c++){
            out[c*4]=gl[c*4];
            out[c*4+1]=-gl[c*4+1];
            out[c*4+2]=0.5f*(gl[c*4+2]+gl[c*4+3]);
            out[c*4+3]=gl[c*4+3];
        }
        return out;
    }

    /** a * b, column-major. */
    public static float[] mul(float[] a,float[] b){
        float[] out=new float[16];
        for(int col=0;col<4;col++)for(int row=0;row<4;row++){
            double sum=0;
            for(int k=0;k<4;k++)sum+=(double)a[k*4+row]*b[col*4+k];
            out[col*4+row]=(float)sum;
        }
        return out;
    }
    /**
     * Whether a culling frustum's clip matrix was made with this view rotation. A perspective projection's w is the
     * distance along the view direction (-z), whatever its field of view, so the two rows must be opposite.
     */
    public static boolean sameView(float[] frustumClip,float[] modelView){
        for(int col=0;col<4;col++)if(!(Math.abs(frustumClip[col*4+3]+modelView[col*4+2])<=1e-3f))return false;
        return true;
    }

    /**
     * Width over height of the image a clip matrix (projection * rotation) is made for: how much stronger its y row scales
     * than its x row. Single elements say nothing, because the rotation mixes the columns. `last` when it has no scale.
     */
    public static float aspect(float[] m,float last){
        double x=Math.sqrt(m[0]*m[0]+m[4]*m[4]+m[8]*m[8]), y=Math.sqrt(m[1]*m[1]+m[5]*m[5]+m[9]*m[9]);
        double a=y/x;
        return x>0&&y>0&&a>1e-3&&a<1e3?(float)a:last;
    }

    // ---------------------------------------------------------------- commands
    /**
     * A frame's indirect commands (INTS_PER_COMMAND ints each) and the draws over them. fades: one value per command, how
     * far its section has faded in (1 = fully). Arrays are reused by the next build and may be longer than commandCount.
     */
    public record Built(int[] commands,int commandCount,List<Draw> draws,float[] fades){}
    private float[] fades=new float[1024];
    public int lastFading;
    public long sectionsFaded;

    /**
     * Builds the frame for a view: per layer in SOLID, CUTOUT, TRANSLUCENT order, visible sections with a slot become
     * commands; regions outside the frustum are skipped; sections without a slot are counted missing. Fades never change
     * which sections are drawn, nor their order.
     *
     * indexed: a command's firstInstance is its own index, so that one draw over many commands reads each section's value
     * from a per-instance attribute (needs drawIndirectFirstInstance). Otherwise it is 0, and the attribute has to be bound
     * at the command's value before every command.
     */
    public Built build(TerrainFeed.View view,int[] scratch,boolean indexed){
        int[] cmd=scratch!=null?scratch:new int[1024*INTS_PER_COMMAND];
        int n=0, culled=0, miss=0, regions=0, fading=0;
        List<Draw> out=new ArrayList<>();
        TerrainFeed.Camera cam=view.camera();
        float[][] planes=planes(cam.clip());
        for(int layer=0;layer<TerrainFeed.LAYERS;layer++){
            long[] keys=layer<view.layers().length?view.layers()[layer]:null;
            if(keys==null)continue;
            HashMap<Long,Slot> live=slots.get(layer);
            // Region bounds over every visible section of this layer (so a translucent run is tested with its whole region).
            HashMap<Long,int[]> bounds=new HashMap<>();
            for(long k:keys){
                int[] b=bounds.computeIfAbsent(regionOf(k),r->new int[]{Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE,
                        Integer.MIN_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE});
                b[0]=Math.min(b[0],keyX(k)*16); b[1]=Math.min(b[1],keyY(k)*16); b[2]=Math.min(b[2],keyZ(k)*16);
                b[3]=Math.max(b[3],keyX(k)*16+16); b[4]=Math.max(b[4],keyY(k)*16+16); b[5]=Math.max(b[5],keyZ(k)*16+16);
            }
            HashMap<Long,Boolean> seen=new HashMap<>();
            // Groups in draw order: SOLID/CUTOUT one group per region; TRANSLUCENT one per run of the same region.
            List<long[]> groups=new ArrayList<>();      // {region}
            List<List<Long>> members=new ArrayList<>();
            if(layer!=TerrainFeed.TRANSLUCENT){
                LinkedHashMap<Long,List<Long>> byRegion=new LinkedHashMap<>();
                for(long k:keys)byRegion.computeIfAbsent(regionOf(k),r->new ArrayList<>()).add(k);
                for(Map.Entry<Long,List<Long>> e:byRegion.entrySet()){groups.add(new long[]{e.getKey()});members.add(e.getValue());}
            }else{
                long run=0;
                List<Long> current=null;
                for(long k:keys){
                    long r=regionOf(k);
                    if(current==null||r!=run){current=new ArrayList<>();groups.add(new long[]{r});members.add(current);run=r;}
                    current.add(k);
                }
            }
            for(int g=0;g<groups.size();g++){
                long region=groups.get(g)[0];
                List<Long> ks=members.get(g);
                double ox=(double)keyX(region)*RX*16, oy=(double)keyY(region)*RY*16, oz=(double)keyZ(region)*RZ*16;
                Boolean vis=seen.get(region);
                if(vis==null){
                    int[] b=bounds.get(region);
                    vis=visible(planes,b[0]-cam.x(),b[1]-cam.y(),b[2]-cam.z(),b[3]-cam.x(),b[4]-cam.y(),b[5]-cam.z());
                    seen.put(region,vis);
                    if(!vis)culled++;
                }
                if(!vis)continue;
                int start=n;
                for(long k:ks){
                    Slot s=live.get(k);
                    if(s==null){miss++;continue;}
                    if((n+1)*INTS_PER_COMMAND>cmd.length)cmd=Arrays.copyOf(cmd,Math.max(cmd.length*2,(n+1)*INTS_PER_COMMAND));
                    int at=n*INTS_PER_COMMAND;
                    cmd[at]=s.indexCount();
                    cmd[at+1]=1;
                    cmd[at+2]=(int)s.firstIndex();
                    cmd[at+3]=(int)s.baseVertex();
                    cmd[at+4]=indexed?n:0;
                    if(n==fades.length)fades=Arrays.copyOf(fades,n*2);
                    fades[n]=view.fades().of(k);
                    if(fades[n]<1)fading++;
                    n++;
                }
                if(n>start){
                    out.add(new Draw(layer,region,(float)(ox-cam.x()),(float)(oy-cam.y()),(float)(oz-cam.z()),start,n-start));
                    regions++;
                }
            }
        }
        frames++;
        commands+=n;
        draws+=out.size();
        regionsDrawn+=regions;
        regionsCulled+=culled;
        missing+=miss;
        sectionsDrawn+=n;
        lastCommands=n;
        lastDraws=out.size();
        lastRegions=regions;
        lastCulled=culled;
        lastMissing=miss;
        lastFading=fading;
        sectionsFaded+=fading;
        return new Built(cmd,n,List.copyOf(out),fades);
    }
    public Built build(TerrainFeed.View view,int[] scratch){return build(view,scratch,false);}
}
