package vesper.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Pure planning logic for the vesperterrain draw path (no Minecraft or GL types, unit-checked by VesperTerrainCheck).
 *
 * Regions are 8x4x8 sections (128x64x128 blocks). A section's solid, cutout or translucent vertices are copied into the arena with their
 * positions rebased from the section origin to the region origin (+dx,+dy,+dz blocks), so every section of a region
 * can share one ChunkSection uniform whose integer position is the region origin (plus vanilla's per-frame camera
 * term). That makes a region one glMultiDrawElementsBaseVertex call over vanilla's shared quad index buffer.
 */
final class VesperTerrainPlan {
    private VesperTerrainPlan(){}
    /** Module metadata lives here (no Minecraft types) so Modules never loads the GL glue in VesperTerrain. */
    static final String ID="vesperterrain";
    /** Mods that replace or wrap vanilla's section renderer. */
    static final Set<String> CONFLICTS=Set.of("sodium","vulkanmod","iris","nvidium","optifabric","canvas");
    static final int RX=8, RY=4, RZ=8;
    /**
     * Layers Vesper takes over (1.21.11 has no separate cutout-mipped layer: mipmapping is part of the CUTOUT pipeline).
     * SOLID and CUTOUT draw inside the OPAQUE group's pass and their lists are edited (taken sections removed).
     * TRANSLUCENT (stage 1c, own switch, off by default) draws in the TRANSLUCENT group's pass and its list is never
     * edited: Vesper replays vanilla's exact draw order (planOrdered). Tripwire stays vanilla.
     */
    static final List<String> LAYERS=List.of("solid","cutout","translucent");
    static final int SOLID=0, CUTOUT=1, TRANSLUCENT=2;
    /** Layers planned on the edited-list path (SOLID, CUTOUT); TRANSLUCENT follows them in the uniform write. */
    static final int OPAQUE_LAYERS=2;
    /** Stage 1c switch, on top of the module switch: translucent stays vanilla unless this is exactly "true". */
    static final String TRANSLUCENT_KEY="vesper.engine.vesperterrain.translucent";
    static boolean translucentRequested() { return Boolean.getBoolean(TRANSLUCENT_KEY); }

    /**
     * Whether a layer may be planned this frame. Nothing is taken before the draw hook proved it runs for that layer's
     * own list (a missed draw would drop those sections), and never before the solid hook (the first one) was seen.
     * Index 0 stays vanilla, so a list needs at least two draws.
     */
    static boolean mayPlan(int layer, boolean solidHookSeen, boolean layerHookSeen, int listSize) {
        if (layer<0||layer>=LAYERS.size()) return false;
        return solidHookSeen&&layerHookSeen&&listSize>=2;
    }

    /** ChunkRenderData (intermediary) and its uploadIndexBuffer method: where vanilla writes a translucent re-sort. */
    static final String RESORT_OWNER="net/minecraft/class_11516", RESORT_METHOD="method_72030", RESORT_HANDLER="vesper$resort";
    /**
     * Set once by EngineMixinPlugin.postApply after it read ChunkRenderData's transformed bytecode: true only if
     * uploadIndexBuffer really calls UploadMixin's resort handler. The injection is require=0 (fail-open), so without
     * this a missing hook would leave mirrored translucent indices stale after the camera moves while the translucent
     * path stays on. ChunkRenderData is transformed when it loads, before any of its upload methods can run, so the
     * flag is final before the first translucent upload is seen.
     */
    static volatile boolean resortHookInstalled;

    /**
     * Whether a method body (the owner/name of every method call in ChunkRenderData.uploadIndexBuffer, in order) calls
     * the mixin's resort handler: a call on the target class itself to vesper$resort or to Mixin's renamed copy of it
     * (handler$xxx000$vesper$resort).
     */
    static boolean callsResortHandler(List<String> owners, List<String> names) {
        if (owners==null||names==null||owners.size()!=names.size()) return false;
        for (int i=0; i<owners.size(); i++) {
            String name=names.get(i);
            if (RESORT_OWNER.equals(owners.get(i))&&name!=null
                    &&(name.equals(RESORT_HANDLER)||name.endsWith("$"+RESORT_HANDLER))) return true;
        }
        return false;
    }

    /**
     * Translucent gating on top of mayPlan: mirrored indices only stay in vanilla's order if every re-sort reaches
     * Vesper, so nothing is taken unless the resort hook was verified installed.
     */
    static boolean mayPlanTranslucent(boolean solidHookSeen, boolean translucentHookSeen, boolean resortHook, int listSize) {
        return resortHook&&mayPlan(TRANSLUCENT,solidHookSeen,translucentHookSeen,listSize);
    }

    /**
     * Thread-safe failure latch: records the first reason only. Callers on any thread may record; whatever the failure
     * must undo (mirrors, plans, arena handles) is undone later on the render thread, never by the recording thread.
     */
    static final class Latch {
        private final java.util.concurrent.atomic.AtomicReference<String> why=new java.util.concurrent.atomic.AtomicReference<>();
        private volatile boolean cleaned;
        /** True only for the call that recorded the failure. */
        boolean record(String reason) { return why.compareAndSet(null,reason==null?"unknown":reason); }
        String get() { return why.get(); }
        /** Render thread: true exactly once after a failure was recorded (the moment to undo its state). */
        boolean takeCleanup() {
            if (cleaned||why.get()==null) return false;
            cleaned=true;
            return true;
        }
    }

    /**
     * All layers' region uniforms go into one ChunkSection write per frame. Returns where each layer's regions start in
     * that write (null result = layer not planned, zero regions); the last element is the total.
     */
    static int[] uniformOffsets(List<Result> perLayer) {
        int[] regions=new int[perLayer.size()];
        for (int l=0; l<perLayer.size(); l++) regions[l]=perLayer.get(l)==null?0:perLayer.get(l).regions().size();
        return uniformOffsets(regions);
    }
    /** Same, from each layer's region count (0 = layer not planned). */
    static int[] uniformOffsets(int... regionsPerLayer) {
        int[] at=new int[regionsPerLayer.length+1];
        for (int l=0; l<regionsPerLayer.length; l++) at[l+1]=at[l]+regionsPerLayer[l];
        return at;
    }

    record Placement(long region, int originX, int originY, int originZ, int dx, int dy, int dz) {}

    /** Region of a section (section coordinates); origin in blocks; dx/dy/dz = section origin minus region origin. */
    static Placement place(int sx, int sy, int sz) {
        int rx=Math.floorDiv(sx,RX), ry=Math.floorDiv(sy,RY), rz=Math.floorDiv(sz,RZ);
        return new Placement(key(rx,ry,rz), rx*RX*16, ry*RY*16, rz*RZ*16,
                (sx-rx*RX)*16, (sy-ry*RY)*16, (sz-rz*RZ)*16);
    }
    /** 22 bits x, 20 bits y, 22 bits z: covers +-30M blocks horizontally and the full build height. */
    static long key(int rx, int ry, int rz) {
        return ((long)(rx&0x3FFFFF)<<42)|((long)(ry&0xFFFFF)<<22)|(rz&0x3FFFFF);
    }

    /**
     * Adds (dx,dy,dz) to the float3 position of each vertex in place. data: native order, vertices*stride bytes from 0.
     * Returns false (data untouched) when the layout cannot hold a float3 at posOffset.
     */
    static boolean rebase(ByteBuffer data, int vertices, int stride, int posOffset, float dx, float dy, float dz) {
        if (vertices<0||stride<=0||posOffset<0||posOffset+12>stride) return false;
        if ((long)vertices*stride>data.capacity()) return false;
        if (data.order()!=ByteOrder.nativeOrder()) return false;
        if (dx==0&&dy==0&&dz==0) return true;
        for (int v=0, at=posOffset; v<vertices; v++, at+=stride) {
            data.putFloat(at, data.getFloat(at)+dx);
            data.putFloat(at+4, data.getFloat(at+4)+dy);
            data.putFloat(at+8, data.getFloat(at+8)+dz);
        }
        return true;
    }

    /** HiZ hook: false culls the whole region this frame (its sections are not drawn by anyone). Bounds in blocks. */
    @FunctionalInterface
    public interface Visibility { boolean visible(int minX, int minY, int minZ, int maxX, int maxY, int maxZ); }

    /** A region is drawn only if every test passes; null tests are skipped (both null = draw everything). */
    static Visibility both(Visibility a, Visibility b) {
        if (a==null) return b;
        if (b==null) return a;
        return (x0,y0,z0,x1,y1,z1)->a.visible(x0,y0,z0,x1,y1,z1)&&b.visible(x0,y0,z0,x1,y1,z1);
    }

    /**
     * Whether the frustum captured at WorldRenderer.updateCamera may cull this frame's regions: it must have been
     * captured since the last plan (fresh) and placed at exactly the camera position renderBlockLayers draws from.
     * A stale frustum, or vanilla's debug-captured frustum (frozen elsewhere), fails this and the frame is not culled.
     */
    static boolean frustumUsable(boolean fresh, double fx, double fy, double fz, double cx, double cy, double cz) {
        return fresh&&fx==cx&&fy==cy&&fz==cz;
    }

    /**
     * One draw vanilla would issue this frame, with what the arena knows about its section.
     * x/y/z/visibility/matrix/atlas come from the ChunkSectionsValue vanilla wrote for it. indexByte: where the
     * section's mirrored sorted indices start in the translucent index buffer (0 for solid/cutout: shared quad indices).
     */
    record Candidate(int index, Placement place, int sectionX, int sectionY, int sectionZ, int baseVertex, int vertices,
                     int count, int x, int y, int z, float visibility, Object matrix, int atlasW, int atlasH,
                     long indexByte) {
        Candidate(int index, Placement place, int sectionX, int sectionY, int sectionZ, int baseVertex, int vertices,
                  int count, int x, int y, int z, float visibility, Object matrix, int atlasW, int atlasH) {
            this(index,place,sectionX,sectionY,sectionZ,baseVertex,vertices,count,x,y,z,visibility,matrix,atlasW,atlasH,0L);
        }
    }

    record Region(long key, int x, int y, int z, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                  int first, int length) {}
    record Run(int region, int first, int length) {}

    /** keep: list indices still drawn by vanilla (ascending). counts/bases are grouped per region, region order. */
    record Result(int[] keep, List<Region> regions, int[] counts, int[] bases, List<Run> runs, int taken,
                  int culled, int rejectedFade, int rejectedShape, int rejectedOffset) {}

    // Accumulate bounds in encounter order, before deciding which regions to emit.
    private static final class Bucket {
        final Placement place;
        final ArrayList<Candidate> members=new ArrayList<>();
        int minX=Integer.MAX_VALUE, minY=Integer.MAX_VALUE, minZ=Integer.MAX_VALUE;
        int maxX=Integer.MIN_VALUE, maxY=Integer.MIN_VALUE, maxZ=Integer.MIN_VALUE;
        boolean visible;

        Bucket(Placement place) { this.place=place; }

        void add(Candidate c) {
            members.add(c);
            int x=c.sectionX()*16, y=c.sectionY()*16, z=c.sectionZ()*16;
            minX=Math.min(minX,x); maxX=Math.max(maxX,x+16);
            minY=Math.min(minY,y); maxY=Math.max(maxY,y+16);
            minZ=Math.min(minZ,z); maxZ=Math.max(maxZ,z+16);
        }
    }

    /**
     * Groups candidates into regions. Index 0 always stays vanilla, so vanilla still issues its own call for the list
     * and the pass state (pipeline, textures, index buffer) is exactly vanilla's before the region draws follow.
     * Candidates that are fading in (visibility != 1), malformed, or whose camera term disagrees stay vanilla.
     */
    static Result plan(int listSize, List<Candidate> candidates, Visibility visibility, Object regionToken) {
        boolean[] taken=new boolean[Math.max(0,listSize)];
        int fade=0, shape=0, offset=0;
        Candidate ref=null;
        int cx=0, cy=0, cz=0;
        LinkedHashMap<Long,Bucket> groups=new LinkedHashMap<>();
        Bucket last=null;
        int accepted=0;
        for (Candidate c:candidates) {
            if (c.index()<=0||c.index()>=listSize||taken[c.index()]) { shape++; continue; }
            if (c.visibility()!=1.0f) { fade++; continue; }
            if (c.count()<=0||c.count()%6!=0||c.baseVertex()<0||c.vertices()<=0
                    ||(long)c.count()/6*4>c.vertices()) { shape++; continue; }
            int ox=c.x()-c.sectionX()*16, oy=c.y()-c.sectionY()*16, oz=c.z()-c.sectionZ()*16;
            if (ref==null) { ref=c; cx=ox; cy=oy; cz=oz; }
            else if (ox!=cx||oy!=cy||oz!=cz||!Objects.equals(ref.matrix(),c.matrix())
                    ||ref.atlasW()!=c.atlasW()||ref.atlasH()!=c.atlasH()) { offset++; continue; }
            taken[c.index()]=true;
            accepted++;
            long key=c.place().region();
            if (last==null||last.place.region()!=key) {
                last=groups.get(key);
                if (last==null) { last=new Bucket(c.place()); groups.put(key,last); }
            }
            last.add(c);
        }
        // Validated members share a binding within a region. Unknown bindings stay singletons.
        int limit=regionToken==null?1:TerrainBatch.LIMIT;
        int total=0, culled=0, runCount=0;
        for (Bucket g:groups.values()) {
            g.visible=visibility==null||visibility.visible(g.minX,g.minY,g.minZ,g.maxX,g.maxY,g.maxZ);
            if (!g.visible) { culled++; continue; }
            total+=g.members.size();
            runCount+=Math.ceilDiv(g.members.size(),limit);
        }
        List<Region> regions=new ArrayList<>(groups.size()-culled);
        List<Run> runs=new ArrayList<>(runCount);
        int[] counts=new int[total], bases=new int[total];
        int at=0;
        for (Bucket g:groups.values()) {
            if (!g.visible) continue;
            Placement p=g.place;
            int first=at, ri=regions.size();
            for (int i=0; i<g.members.size(); i++) {
                Candidate c=g.members.get(i);
                counts[at]=c.count(); bases[at++]=c.baseVertex();
            }
            regions.add(new Region(p.region(),p.originX()+cx,p.originY()+cy,p.originZ()+cz,
                    g.minX,g.minY,g.minZ,g.maxX,g.maxY,g.maxZ,first,at-first));
            while (first<at) {
                int length=Math.min(at-first,limit);
                runs.add(new Run(ri,first,length));
                first+=length;
            }
        }
        int keepCount=taken.length-accepted;
        int[] keep=new int[keepCount];
        for (int i=0, k=0; i<listSize; i++) if (!taken[i]) keep[k++]=i;
        int takenCount=listSize-keepCount;
        return new Result(keep, List.copyOf(regions), counts, bases, List.copyOf(runs), takenCount, culled, fade, shape, offset);
    }

    /** The GL side of one region submission (VesperTerrain wires Blaze3D + LWJGL; VesperTerrainCheck records calls). */
    interface Gpu {
        /** Drain stale GL errors so the check after the draws only sees ours. */
        void clearErrors();
        void uniform(int region);
        /** Blaze3D's setupRenderPass: pipeline state, program, uniforms, samplers. false = refused. */
        boolean setup();
        /**
         * Bind the arena's vertex layout through the renderer's VertexBufferManager (what drawObjectWithRenderPass does
         * before every vanilla draw). Without it the multi-draw reads whatever VAO the last vanilla draw left bound.
         */
        void bindVertices();
        /** Vanilla's quad index buffer, after the VAO bind (the element binding is VAO state). */
        void bindIndices();
        void multiDraw(int first, int length);
        /** First pending GL error, 0 = none. */
        int error();
    }

    /** Thrown by submit; the message becomes the module's failure reason. */
    static final class SubmitFailure extends RuntimeException {
        SubmitFailure(String why) { super(why,null,false,false); }
    }

    /**
     * Issues every run of r. Returns the number of multi-draws on success; throws SubmitFailure when setup is refused
     * or (check) a GL error follows the draws. Any failure means the caller must redraw the taken sections with
     * vanilla in the same frame and count nothing as executed.
     */
    static int submit(Result r, Gpu gpu, boolean check) {
        if (check) gpu.clearErrors();
        int last=-1, draws=0;
        for (Run run:r.runs()) {
            if (run.region()!=last) { gpu.uniform(run.region()); last=run.region(); }
            if (!gpu.setup()) throw new SubmitFailure("setupRenderPass refused the region draw");
            gpu.bindVertices();
            gpu.bindIndices();
            gpu.multiDraw(run.first(),run.length());
            draws++;
        }
        if (check) {
            int error=gpu.error();
            if (error!=0) throw new SubmitFailure("GL error 0x"+Integer.toHexString(error)+" after region draws");
        }
        return draws;
    }

    /** Draw-hook decision: true when the regions were submitted; otherwise fallback ran (taken sections via vanilla). */
    static boolean drawOrFallback(java.util.function.BooleanSupplier submit, Runnable fallback) {
        boolean ok;
        try { ok=submit.getAsBoolean(); }
        catch (RuntimeException e) { ok=false; }
        if (!ok) fallback.run();
        return ok;
    }

    // ---- translucent (stage 1c) ----

    /**
     * Which order a translucent draw call walks the planned list in: 0 = the list's own order, 1 = reversed (vanilla
     * may hand drawMultipleIndexed a reversed view so the far sections blend first), -1 = a different collection.
     * Element identity only; list must be RandomAccess.
     */
    static int orientation(Collection<?> objects, List<?> list) {
        if (objects==list) return 0;
        if (!(objects instanceof List<?> o)||list==null||o.size()!=list.size()) return -1;
        int n=list.size(), i=0;
        boolean same=true, reversed=true;
        for (Object x:o) {
            if (same&&x!=list.get(i)) same=false;
            if (reversed&&x!=list.get(n-1-i)) reversed=false;
            if (!same&&!reversed) return -1;
            i++;
        }
        return same?0:1;
    }

    /**
     * Copies vanilla's sorted quad indices (native order, 2- or 4-byte, from src.position()) into dst as 4-byte indices
     * from 0, so every mirrored translucent section shares one index type in the multi-draw. Every index must address
     * one of the section's own vertices (the arena neighbours belong to other sections). false = do not mirror.
     */
    static boolean widenIndices(ByteBuffer src, int count, int indexSize, int vertices, ByteBuffer dst) {
        if (src==null||dst==null||count<=0||count%6!=0||vertices<=0||(indexSize!=2&&indexSize!=4)) return false;
        if ((long)count*indexSize>src.remaining()||(long)count*4>dst.capacity()||dst.order()!=ByteOrder.nativeOrder())
            return false;
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder());
        int at=s.position();
        dst.clear();
        for (int i=0; i<count; i++) {
            int v=indexSize==2?(s.getShort(at+i*2)&0xFFFF):s.getInt(at+i*4);
            if (v<0||v>=vertices) return false;
            dst.putInt(i*4,v);
        }
        dst.limit(count*4).position(0);
        return true;
    }

    /**
     * Index size (2 or 4 bytes) of a sorted buffer of count indices holding exactly `bytes` bytes. The declared type
     * wins when it fits exactly; the other size is used only when it fits exactly and the declared one does not.
     * Otherwise the declared size (widenIndices then still refuses a buffer that is too short).
     */
    static int indexSize(long bytes, int count, int declared) {
        if ((long)count*declared==bytes) return declared;
        int other=declared==2?4:declared==4?2:-1;
        if (other>0&&(long)count*other==bytes) return other;
        return declared;
    }

    /** A stretch of the final draw order: region >= 0 is one multi-draw of that region, -1 is one vanilla call. */
    record Segment(int region, int first, int length) {}

    /**
     * Translucent plan in vanilla's draw order. Candidate.index is the DRAW position (0 = drawn first), not the list
     * index. order: draw positions in submission order (culled positions dropped, nothing else moved); counts, bases and
     * indexBytes are aligned with order (0 for vanilla positions). segments cover order exactly once, in order.
     */
    record Ordered(Result base, int[] order, int[] counts, int[] bases, long[] indexBytes, List<Segment> segments,
                   int vesperSegments, int vanillaSegments) {}

    /**
     * Translucent surfaces blend (and write depth) in draw order, so any reordering across sections can change the
     * image wherever two of them overlap on screen. Sorting regions back-to-front by their center would reorder
     * sections of neighbouring regions whose distance ranges interleave (a 128-block region's far sections can be
     * farther than the next region's near ones), so this keeps vanilla's order exactly: each maximal stretch of
     * consecutive draws that share one region (and pass the same checks as solid/cutout) becomes one multi-draw, every
     * other draw stays a vanilla call at its own place, and within a stretch the sections keep vanilla's order. Each
     * section's own quad order is vanilla's sort result (mirrored sorted indices), so the image is vanilla's.
     * Draw position 0 always stays vanilla (vanilla's own drawMultipleIndexed sets up the pass first).
     */
    static Ordered planOrdered(int listSize, List<Candidate> candidates, Visibility visibility, Object regionToken) {
        Result base=plan(listSize,candidates,visibility,regionToken);
        int n=Math.max(0,listSize);
        Map<Long,Integer> regionAt=new HashMap<>();
        for (int r=0; r<base.regions().size(); r++) regionAt.put(base.regions().get(r).key(),r);
        Candidate[] at=new Candidate[n];
        for (Candidate c:candidates)
            if (c.index()>=0&&c.index()<n&&at[c.index()]==null) at[c.index()]=c; // plan() takes the first of duplicates
        boolean[] kept=new boolean[n];
        for (int k:base.keep()) kept[k]=true;
        final int culled=-2;
        int[] tag=new int[n];
        int m=0;
        for (int p=0; p<n; p++) {
            if (kept[p]) { tag[p]=-1; m++; continue; }
            Integer r=regionAt.get(at[p].place().region());
            tag[p]=r==null?culled:r;
            if (r!=null) m++;
        }
        int[] order=new int[m], counts=new int[m], bases=new int[m];
        long[] indexBytes=new long[m];
        List<Segment> segments=new ArrayList<>();
        int vesper=0, vanilla=0, start=0;
        for (int p=0, k=0; p<n; p++) {
            if (tag[p]==culled) continue;
            boolean split=k>start&&(tag[order[k-1]]!=tag[p]||tag[p]>=0&&k-start==TerrainBatch.LIMIT);
            if (split) {
                int t=tag[order[start]];
                segments.add(new Segment(t,start,k-start));
                if (t>=0) vesper++; else vanilla++;
                start=k;
            }
            order[k]=p;
            if (tag[p]>=0) { counts[k]=at[p].count(); bases[k]=at[p].baseVertex(); indexBytes[k]=at[p].indexByte(); }
            k++;
        }
        if (m>start) {
            int t=tag[order[start]];
            segments.add(new Segment(t,start,m-start));
            if (t>=0) vesper++; else vanilla++;
        }
        return new Ordered(base,order,counts,bases,indexBytes,List.copyOf(segments),vesper,vanilla);
    }

    /** Gpu plus the vanilla call for a vanilla segment (positions order[first..first+length) in that order). */
    interface OrderedGpu extends Gpu {
        void vanilla(int first, int length);
    }

    /** draws: multi-draws issued; vanillaCalls: vanilla calls made (incl. fallbacks); failure: null = none. */
    record Drawn(int draws, int vanillaCalls, String failure) {}

    /**
     * Walks the segments in order. A region segment that fails (refused setup, GL error, exception) is drawn by vanilla
     * at its own place instead, and so is every later region segment: a GL error means the failed draw was not executed
     * (GL ignores erroring commands), so nothing is drawn twice and the order stays vanilla's. Errors thrown by a
     * vanilla call propagate unchanged, as they would without Vesper.
     */
    static Drawn drawOrdered(Ordered o, OrderedGpu gpu, boolean check) {
        String failure=null;
        int draws=0, calls=0;
        for (Segment s:o.segments()) {
            if (s.region()>=0&&failure==null) {
                try {
                    if (check) gpu.clearErrors();
                    gpu.uniform(s.region());
                    if (!gpu.setup()) throw new SubmitFailure("setupRenderPass refused the translucent region draw");
                    gpu.bindVertices();
                    gpu.bindIndices();
                    gpu.multiDraw(s.first(),s.length());
                    if (check) {
                        int error=gpu.error();
                        if (error!=0) throw new SubmitFailure("GL error 0x"+Integer.toHexString(error)+" after translucent region draw");
                    }
                    draws++;
                    continue;
                } catch (SubmitFailure f) {
                    failure=f.getMessage();
                } catch (RuntimeException|LinkageError e) {
                    failure="translucent region draw failed: "+e;
                }
            }
            gpu.vanilla(s.first(),s.length());
            calls++;
        }
        return new Drawn(draws,calls,failure);
    }
}
