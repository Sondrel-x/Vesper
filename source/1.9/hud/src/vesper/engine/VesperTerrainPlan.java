package vesper.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Pure planning logic for the vesperterrain draw path (no Minecraft or GL types, unit-checked by VesperTerrainCheck).
 *
 * Regions are 8x4x8 sections (128x64x128 blocks). A section's solid or cutout vertices are copied into the arena with their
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
     * Layers Vesper takes over, in vanilla's draw order inside the OPAQUE group's render pass (1.21.11 has no separate
     * cutout-mipped layer: mipmapping is part of the CUTOUT pipeline). Translucent and tripwire stay vanilla (sorting).
     */
    static final List<String> LAYERS=List.of("solid","cutout");
    static final int SOLID=0, CUTOUT=1;

    /**
     * Whether a layer may be planned this frame. Nothing is taken before the draw hook proved it runs for that layer's
     * own list (a missed draw would drop those sections), and never before the solid hook (the first one) was seen.
     * Index 0 stays vanilla, so a list needs at least two draws.
     */
    static boolean mayPlan(int layer, boolean solidHookSeen, boolean layerHookSeen, int listSize) {
        if (layer<0||layer>=LAYERS.size()) return false;
        return solidHookSeen&&layerHookSeen&&listSize>=2;
    }

    /**
     * All layers' region uniforms go into one ChunkSection write per frame. Returns where each layer's regions start in
     * that write (null result = layer not planned, zero regions); the last element is the total.
     */
    static int[] uniformOffsets(List<Result> perLayer) {
        int[] at=new int[perLayer.size()+1];
        for (int l=0; l<perLayer.size(); l++) {
            Result r=perLayer.get(l);
            at[l+1]=at[l]+(r==null?0:r.regions().size());
        }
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
     * One solid or cutout draw vanilla would issue this frame, with what the arena knows about its section.
     * x/y/z/visibility/matrix/atlas come from the ChunkSectionsValue vanilla wrote for it.
     */
    record Candidate(int index, Placement place, int sectionX, int sectionY, int sectionZ, int baseVertex, int vertices,
                     int count, int x, int y, int z, float visibility, Object matrix, int atlasW, int atlasH) {}

    record Region(long key, int x, int y, int z, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                  int first, int length) {}
    record Run(int region, int first, int length) {}

    /** keep: list indices still drawn by vanilla (ascending). counts/bases are grouped per region, region order. */
    record Result(int[] keep, List<Region> regions, int[] counts, int[] bases, List<Run> runs, int taken,
                  int culled, int rejectedFade, int rejectedShape, int rejectedOffset) {}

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
        LinkedHashMap<Long,List<Candidate>> groups=new LinkedHashMap<>();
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
            groups.computeIfAbsent(c.place().region(),k->new ArrayList<>()).add(c);
        }
        List<Region> regions=new ArrayList<>();
        int total=0, culled=0;
        for (List<Candidate> g:groups.values()) total+=g.size();
        int[] counts=new int[total], bases=new int[total];
        int at=0;
        for (List<Candidate> g:groups.values()) {
            Placement p=g.get(0).place();
            int minX=Integer.MAX_VALUE, minY=Integer.MAX_VALUE, minZ=Integer.MAX_VALUE;
            int maxX=Integer.MIN_VALUE, maxY=Integer.MIN_VALUE, maxZ=Integer.MIN_VALUE;
            for (Candidate c:g) {
                minX=Math.min(minX,c.sectionX()*16); maxX=Math.max(maxX,c.sectionX()*16+16);
                minY=Math.min(minY,c.sectionY()*16); maxY=Math.max(maxY,c.sectionY()*16+16);
                minZ=Math.min(minZ,c.sectionZ()*16); maxZ=Math.max(maxZ,c.sectionZ()*16+16);
            }
            if (visibility!=null&&!visibility.visible(minX,minY,minZ,maxX,maxY,maxZ)) { culled++; continue; }
            int first=at;
            for (Candidate c:g) { counts[at]=c.count(); bases[at]=c.baseVertex(); at++; }
            regions.add(new Region(p.region(), p.originX()+cx, p.originY()+cy, p.originZ()+cz,
                    minX,minY,minZ,maxX,maxY,maxZ, first, at-first));
        }
        if (at!=total) { counts=Arrays.copyOf(counts,at); bases=Arrays.copyOf(bases,at); }
        // Split each region into multi-draw runs of at most TerrainBatch.LIMIT sections (Codex's batcher).
        List<Run> runs=new ArrayList<>();
        TerrainBatch batch=new TerrainBatch();
        for (int r=0; r<regions.size(); r++) {
            Region region=regions.get(r);
            int ri=r;
            TerrainBatch.Sink sink=(first,length)->runs.add(new Run(ri,region.first()+first,length));
            for (int i=region.first(); i<region.first()+region.length(); i++)
                batch.add(sink,true,regionToken,0,regionToken,regionToken,regionToken,bases[i],0,counts[i],region);
            batch.finish(sink);
        }
        int keepCount=0;
        for (int i=0; i<listSize; i++) if (!taken[i]) keepCount++;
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
}
