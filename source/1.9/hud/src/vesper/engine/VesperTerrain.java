package vesper.engine;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.*;
import java.util.function.BiConsumer;
import net.minecraft.class_10859;
import net.minecraft.class_10860;
import net.minecraft.class_10866;
import net.minecraft.class_10867;
import net.minecraft.class_10896;
import net.minecraft.class_11282;
import net.minecraft.class_11515;
import net.minecraft.class_11517;
import net.minecraft.class_11532;
import net.minecraft.class_238;
import net.minecraft.class_4076;
import net.minecraft.class_4604;
import net.minecraft.class_9799;
import net.minecraft.class_9801;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL32C;

/**
 * M16 stage 1/1b: Vesper owns opaque (SOLID) and alpha-tested (CUTOUT) section submission in the STANDALONE profile.
 *
 * Vanilla still meshes off-thread and still uploads every section into its own buffers (so any failure, on any frame,
 * falls back to vanilla's list unchanged). On the render thread each SOLID and CUTOUT upload is mirrored into one arena
 * vertex buffer managed by TerrainArena (both layers use the BLOCK vertex format), positions rebased to an 8x4x8-section
 * region origin. Each frame, after vanilla built its SectionRenderState, fully faded-in sections that have a live mirror
 * of that layer are taken out of vanilla's list for the layer and grouped per region; inside vanilla's own
 * drawMultipleIndexed call for that list the remaining vanilla draws run first, then one glMultiDrawElementsBaseVertex
 * per region run, after Blaze3D's own setupRenderPass bound the pipeline and uniforms, the renderer's VertexBufferManager
 * bound the arena's vertex layout (as drawObjectWithRenderPass does for every vanilla draw), and vanilla's quad index
 * buffer was bound into that VAO. The region draws therefore run with exactly the pipeline vanilla set for the layer
 * (CUTOUT: vanilla's alpha-cutout shader and blend/depth state) and the block atlas and sampler vanilla bound on the pass;
 * only vertex positions change, by whole-block offsets that are exact in float. Tripwire stays vanilla.
 * A failed submission (refused setup, GL error) redraws the taken sections with vanilla the same frame. GL errors are
 * checked on every submission, not only the first frames: an unseen error would leave holes with nothing to fall back.
 *
 * Stage 1c, TRANSLUCENT (own switch -Dvesper.engine.vesperterrain.translucent=true, off by default): translucent vertices go
 * into the same arena, and each section's sorted quad indices (vanilla's sort result, from the built buffer and from
 * every later ChunkRenderData.uploadIndexBuffer resort) are mirrored, widened to int, into one index buffer. Vanilla
 * keeps deciding when to resort (camera crossing a section, rebuilds); Vesper never sorts. The translucent list is not
 * edited: inside vanilla's drawMultipleIndexed for it, Vesper walks vanilla's own draw order (the list or the reversed
 * view vanilla passes, learnt when the hook is first seen) and turns each stretch of consecutive same-region sections
 * into one multi-draw at that place, every other section staying a vanilla call at its own place. Blend order, depth
 * order and pipeline state are therefore vanilla's (see VesperTerrainPlan.planOrdered for why regions are not re-sorted).
 * Translucent-only trouble (index buffer unavailable, skipped hook) turns just the translucent path off; a GL error
 * turns the whole module off, as for solid/cutout. The resort hook is optional (require=0), so translucent is only
 * mirrored once EngineMixinPlugin verified in ChunkRenderData's transformed bytecode that uploadIndexBuffer calls it.
 * Failures may be recorded from any thread (atomically, reason only); mirrors, plans and arena handles are only ever
 * changed on the render thread, which undoes a recorded failure at the next plan.
 *
 * Each region's block AABB is tested against the frustum vanilla passed to WorldRenderer.updateCamera this frame (only
 * when it is fresh and sits at the camera position renderBlockLayers draws from); a region outside it is not drawn.
 * Region AABBs of the last frame and a visibility callback (for the later HiZ pass) are exposed below.
 * Any GL error, reflection failure or skipped draw hook switches the module to vanilla for the rest of the session.
 * Render thread only; the report reads plain counters.
 */
public final class VesperTerrain {
    private VesperTerrain(){}
    public static final String ID=VesperTerrainPlan.ID;
    static final String ARENA_MB_KEY="vesper.vesperterrain.arenaMb";
    /** Stage 1c switch: the translucent layer is only taken over with -Dvesper.engine.vesperterrain.translucent=true. */
    static final String TRANSLUCENT_KEY=VesperTerrainPlan.TRANSLUCENT_KEY;
    static final boolean TRANSLUCENT_ON=VesperTerrainPlan.translucentRequested();
    static final int MISSED_PLAN_LIMIT=3, FENCE_LIMIT=8, SWEEP_FRAMES=64;
    private static final int SOLID=VesperTerrainPlan.SOLID, CUTOUT=VesperTerrainPlan.CUTOUT,
            TRANSLUCENT=VesperTerrainPlan.TRANSLUCENT, OPAQUE=VesperTerrainPlan.OPAQUE_LAYERS;

    // ---- counters (vesper-engine.json) ----
    static long frames, plansBuilt, plansExecuted, missedPlans, sectionsTaken, vanillaSolidDraws, regionsDrawn,
            multiDraws, regionsCulled, rejectedFade, rejectedShape, rejectedOffset, noMirror, planSkips,
            uploads, uploadBytes, uploadsSkipped, arenaFull, frameFallbacks, glChecks, retired,
            cutoutUploads, cutoutPlans, cutoutDraws, cutoutSectionsTaken, vanillaCutoutDraws, frustumPlans, frustumSkips,
            translucentUploads, translucentPlans, translucentExecuted, translucentDraws, translucentDrawsReplaced,
            translucentVanillaCalls, translucentRegionsDrawn, translucentNoMirror, translucentMissedPlans,
            translucentFallbacks, translucentGlChecks, resorts, resortsDropped;
    static int lastRegions, lastTaken, lastVanilla, lastCutoutTaken, lastTranslucentTaken, lastTranslucentDraws,
            peakLive, missedInRow, translucentMissedInRow;
    static volatile String failure;
    static String translucentFailure() { return TRANSLUCENT_FAILURE.get(); }
    static volatile boolean drawHookSeen, cutoutHookSeen, translucentHookSeen, translucentReversed;

    /** Index = VesperTerrainPlan.SOLID / CUTOUT / TRANSLUCENT. */
    private static final class_11515[] LAYERS={class_11515.field_60923, class_11515.field_60925, class_11515.field_60926};
    private static int layerIndex(class_11515 layer) {
        if (layer==LAYERS[SOLID]) return SOLID;
        if (layer==LAYERS[CUTOUT]) return CUTOUT;
        if (layer==LAYERS[TRANSLUCENT]&&translucentAllowed()) return TRANSLUCENT;
        return -1;
    }
    /** Translucent switch on, no translucent failure, and the resort hook verified in ChunkRenderData's bytecode. */
    private static boolean translucentAllowed() {
        return TRANSLUCENT_ON&&translucentFailure()==null&&VesperTerrainPlan.resortHookInstalled;
    }

    // ---- render-thread state ----
    /** indices/indexCount: TRANSLUCENT only (mirrored sorted quad indices, int); null/0 for solid and cutout. */
    private record Entry(int layer, TerrainArena.Handle handle, VesperTerrainPlan.Placement place, int sx, int sy, int sz,
                         int vertices, TerrainArena.Handle indices, int indexCount) {}
    private record Fence(long serial, GpuFence fence) {}
    /** One layer's planning result before anything in vanilla's state is edited. */
    private record Staged(List<Object> keep, List<Object> taken, VesperTerrainPlan.Result result,
                          class_11282.class_12294 ref, String uniform) {}
    /** The translucent plan: vanilla's list (never edited) walked in vanilla's draw order. */
    private record StagedOrdered(List<Object> list, boolean reversed, VesperTerrainPlan.Ordered ordered,
                                 class_11282.class_12294 ref, String uniform) {}
    private static final class Plan {
        final int layer;
        final class_11532 state;
        final List<Object> list;        // SOLID/CUTOUT: drawsPerLayer[layer] now (vanilla's minus taken); TRANSLUCENT: vanilla's list
        final List<Object> taken;       // vanilla's objects we took, original order (fallback); null for TRANSLUCENT
        final VesperTerrainPlan.Result result;
        final GpuBufferSlice[] regionSlices;
        final String uniform;
        final long serial;
        VesperTerrainPlan.Ordered ordered; // TRANSLUCENT only
        boolean reversed;                  // TRANSLUCENT: vanilla draws the list back to front
        boolean executed;
        Plan(int layer, class_11532 state, List<Object> list, List<Object> taken, VesperTerrainPlan.Result result,
             GpuBufferSlice[] regionSlices, String uniform, long serial) {
            this.layer=layer; this.state=state; this.list=list; this.taken=taken; this.result=result;
            this.regionSlices=regionSlices; this.uniform=uniform; this.serial=serial;
        }
    }
    private static final Plan[] plans=new Plan[LAYERS.length];
    private static final IdentityHashMap<GpuBuffer,Entry> MIRRORS=new IdentityHashMap<>();
    private static final ArrayDeque<Fence> FENCES=new ArrayDeque<>();
    private static TerrainArena arena, indexArena;
    private static GpuBuffer arenaBuffer, indexBuffer;
    private static long indexArenaMb;
    private static int stride=-1, posOffset=-1;
    private static VertexFormat format;
    private static ByteBuffer scratch, indexScratch;
    private static IntBuffer counts, bases;
    private static PointerBuffer offsets, indexOffsets;
    private static Entry pendingUpload;
    // ChunkRenderData.upload in progress for this section (an index upload nested in it is part of that upload).
    private static boolean uploadActive;
    private static long uploadSection;
    private static class_11282.class_12294[] capturedValues;
    private static GpuBufferSlice[] capturedSlices;
    private static boolean planning;
    private static long serial;
    private static volatile VesperTerrainPlan.Visibility visibility;
    private static volatile List<VesperTerrainPlan.Region> lastRegionList=List.of();
    // Frame frustum (WorldRenderer.updateCamera) and the camera position renderBlockLayers draws from.
    private static class_4604 frameFrustum;
    private static double frustumX, frustumY, frustumZ, cameraX, cameraY, cameraZ;

    // ---- frustum (HEAD of WorldRenderer.updateCamera, render thread) ----
    /** The frustum vanilla culls this frame's section list with; regions are culled against it from their AABBs. */
    public static void frustum(class_4604 frustum) {
        if (frustum==null||failure!=null) { frameFrustum=null; return; }
        frameFrustum=frustum;
        // Snapshot the position now: vanilla may move a copy (or this object) back afterwards, which only widens it.
        frustumX=frustum.method_62343(); frustumY=frustum.method_62344(); frustumZ=frustum.method_62345();
    }

    // ---- public API for the HiZ pass ----
    /** Called once per region per frame before submission (after the frustum test); false skips the region. */
    public static void setVisibility(VesperTerrainPlan.Visibility callback) { visibility=callback; }
    /** Regions submitted (or culled) in the last planned frame, with block-space AABBs. Immutable snapshot. */
    public static List<VesperTerrainPlan.Region> lastRegions() { return lastRegionList; }
    public static boolean active() { return failure==null; }

    /**
     * Any thread. Only records the reason (atomically); every reader checks failure before touching render-thread
     * state, and release() runs on the render thread at the next plan.
     */
    static void fail(String why) {
        synchronized (FAIL_LOCK) {
            if (failure!=null) return;
            failure=why;
        }
        System.err.println("Vesper engine: vesperterrain back to vanilla: "+why);
    }
    private static final Object FAIL_LOCK=new Object();

    /**
     * Translucent-only failure, any thread: solid/cutout continue. Only the reason is recorded here (atomically); the
     * translucent plan and mirrors are dropped on the render thread by dropTranslucent() at the next plan. Until then
     * translucentAllowed() is false, so no translucent upload, resort or draw uses them (a planned translucent list is
     * drawn whole by vanilla).
     */
    static void translucentFail(String why) {
        if (TRANSLUCENT_FAILURE.record(why)) {
            System.err.println("Vesper engine: vesperterrain translucent back to vanilla: "+why);
        }
    }
    private static final VesperTerrainPlan.Latch TRANSLUCENT_FAILURE=new VesperTerrainPlan.Latch();

    /** Render thread: undo a recorded translucent failure once (plan, mirrors, index-arena handles). */
    private static void dropTranslucent() {
        if (!TRANSLUCENT_FAILURE.takeCleanup()) return;
        plans[TRANSLUCENT]=null;
        if (pendingUpload!=null&&pendingUpload.layer()==TRANSLUCENT) { retire(pendingUpload); pendingUpload=null; }
        var it=MIRRORS.values().iterator();
        while (it.hasNext()) {
            Entry e=it.next();
            if (e.layer()==TRANSLUCENT) { retire(e); it.remove(); }
        }
    }

    // ---- reflection into Blaze3D's GL backend (fail-open) ----
    private static final class Gl {
        static final MethodHandle SETUP, ENCODER, PIPELINE, BUFFER_ID, BACKEND, VERTEX_MANAGER, SETUP_BUFFER;
        static {
            try {
                var lookup=MethodHandles.lookup();
                Method setup=class_10860.class.getDeclaredMethod("method_68351",class_10866.class,Collection.class);
                setup.setAccessible(true);
                SETUP=lookup.unreflect(setup);
                // GlCommandEncoder.backend -> GlBackend.getVertexBufferManager() -> VertexBufferManager.setupBuffer(
                // format, GlGpuBuffer): the VAO bind drawObjectWithRenderPass (method_68353) does before each draw.
                Field backend=class_10860.class.getDeclaredField("field_57844");
                backend.setAccessible(true);
                BACKEND=lookup.unreflectGetter(backend);
                Method manager=backend.getType().getDeclaredMethod("method_68402");
                manager.setAccessible(true);
                VERTEX_MANAGER=lookup.unreflect(manager);
                Method setupBuffer=manager.getReturnType().getDeclaredMethod("method_68428",VertexFormat.class,class_10859.class);
                setupBuffer.setAccessible(true);
                SETUP_BUFFER=lookup.unreflect(setupBuffer); // abstract: invoke dispatches to the Default/ARB manager
                Field encoder=class_10866.class.getDeclaredField("field_57877");
                encoder.setAccessible(true);
                ENCODER=lookup.unreflectGetter(encoder);
                Field pipeline=class_10866.class.getDeclaredField("field_57868");
                pipeline.setAccessible(true);
                PIPELINE=lookup.unreflectGetter(pipeline);
                Field id=class_10859.class.getDeclaredField("field_57842");
                id.setAccessible(true);
                BUFFER_ID=lookup.unreflectGetter(id);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static RenderPipeline pipeline(int layer) { return LAYERS[layer].method_72020(); }

    // ---- uploads (ChunkRenderData.upload, render thread) ----
    /**
     * HEAD of ChunkRenderData.upload(layer, built, sectionPos): mirror SOLID and CUTOUT vertices into the arena, and
     * (translucent switch on) TRANSLUCENT vertices plus the built buffer's sorted quad indices.
     */
    public static void beforeUpload(class_11515 layer, class_9801 built, long sectionPos) {
        int l=layerIndex(layer);
        // A mirror can only stay in sync if every write of a mirrored layer is seen on the render thread. Off-thread:
        // record the failure only; no render-thread state (mirrors, plans, arenas, upload tracking) is touched here.
        if (offThread(l,"upload")) return;
        uploadActive=true;
        uploadSection=sectionPos;
        if (l<0||failure!=null) return;
        try {
            if (pendingUpload!=null) { retire(pendingUpload); pendingUpload=null; }
            var params=built.method_60822();
            VertexFormat f=params.comp_749();
            int vertices=params.comp_750();
            if (params.comp_752()!=VertexFormat.class_5596.field_27382||vertices<=0) { uploadsSkipped++; return; }
            if (!ensureArena(f,l)) { uploadsSkipped++; return; }
            ByteBuffer src=built.method_60818();
            long bytes=(long)vertices*stride;
            if (bytes>Integer.MAX_VALUE||src.remaining()<bytes) { uploadsSkipped++; return; }
            // TRANSLUCENT: vanilla's sort result for this mesh, widened to int and range-checked before anything is taken.
            ByteBuffer sortedIndices=null;
            int indexCount=0;
            if (l==TRANSLUCENT) {
                if (indexArena==null||indexBuffer==null) { uploadsSkipped++; return; }
                ByteBuffer sorted=built.method_60821();
                indexCount=params.comp_751();
                VertexFormat.class_5595 type=params.comp_753();
                if (sorted==null||type==null||indexCount<=0||(long)indexCount*4>Integer.MAX_VALUE) { uploadsSkipped++; return; }
                ByteBuffer dst=indexScratch(indexCount*4);
                int size=VesperTerrainPlan.indexSize(sorted.remaining(),indexCount,indexSize(type));
                if (!VesperTerrainPlan.widenIndices(sorted,indexCount,size,vertices,dst)) { uploadsSkipped++; return; }
                sortedIndices=dst;
            }
            Optional<TerrainArena.Handle> h=arena.allocate(bytes,1);
            if (h.isEmpty()) { arenaFull++; return; }
            TerrainArena.Handle ih=null;
            if (sortedIndices!=null) {
                Optional<TerrainArena.Handle> got=indexArena.allocate((long)indexCount*4,1);
                if (got.isEmpty()) { arena.retire(h.get(),serial); arenaFull++; return; }
                ih=got.get();
            }
            int sx=class_4076.method_18686(sectionPos), sy=class_4076.method_18689(sectionPos), sz=class_4076.method_18690(sectionPos);
            var place=VesperTerrainPlan.place(sx,sy,sz);
            ByteBuffer data=scratch((int)bytes);
            data.put(0,src,src.position(),(int)bytes);
            if (!VesperTerrainPlan.rebase(data,vertices,stride,posOffset,place.dx(),place.dy(),place.dz())) {
                arena.retire(h.get(),serial);
                if (ih!=null) indexArena.retire(ih,serial);
                uploadsSkipped++;
                return;
            }
            data.limit((int)bytes).position(0);
            var encoder=RenderSystem.getDevice().createCommandEncoder();
            encoder.writeToBuffer(arenaBuffer.slice(h.get().vertices().offset(),bytes),data);
            if (ih!=null) encoder.writeToBuffer(indexBuffer.slice(ih.vertices().offset(),(long)indexCount*4),sortedIndices);
            pendingUpload=new Entry(l,h.get(),place,sx,sy,sz,vertices,ih,indexCount);
            uploads++;
            if (l==CUTOUT) cutoutUploads++;
            if (l==TRANSLUCENT) translucentUploads++;
            uploadBytes+=bytes+(long)indexCount*4;
        } catch (RuntimeException|LinkageError e) {
            if (l==TRANSLUCENT) translucentFail("translucent upload mirror failed: "+e);
            else fail(VesperTerrainPlan.LAYERS.get(l)+" upload mirror failed: "+e);
        }
    }

    /**
     * True when called off the render thread (the caller must return at once). For a mirrored layer the failure is
     * recorded (translucent: translucent path only); cleanup happens on the render thread at the next plan.
     */
    private static boolean offThread(int l, String what) {
        boolean off;
        try { off=!RenderSystem.isOnRenderThread(); }
        catch (RuntimeException|LinkageError e) { fail("render thread check failed: "+e); return true; }
        if (!off) return false;
        if (l>=0&&failure==null) {
            OFF_THREAD.incrementAndGet();
            if (l==TRANSLUCENT) translucentFail("off-thread translucent "+what);
            else fail("off-thread "+VesperTerrainPlan.LAYERS.get(l)+" "+what);
        }
        return true;
    }
    private static final java.util.concurrent.atomic.AtomicLong OFF_THREAD=new java.util.concurrent.atomic.AtomicLong();

    private static int indexSize(VertexFormat.class_5595 type) {
        return type==VertexFormat.class_5595.field_27372?2:type==VertexFormat.class_5595.field_27373?4:-1;
    }

    /**
     * HEAD of ChunkRenderData.uploadIndexBuffer(layer, buffer, sectionPos): vanilla re-sorted a translucent section
     * (camera crossed into another section, or a rebuild). The section's mirrored indices are overwritten in place with
     * vanilla's new order (same section, same quad count); anything unexpected drops the mirror so the section goes
     * back to vanilla. GL orders the write after every earlier draw that read the old indices, as for vanilla's own
     * in-place index write.
     */
    public static void beforeIndexUpload(Object renderData, class_11515 layer, class_9799.class_9800 buffer, long sectionPos) {
        if (layer!=LAYERS[TRANSLUCENT]||!translucentAllowed()||failure!=null) return;
        if (offThread(TRANSLUCENT,"resort")) return; // records only; mirrors are dropped on the render thread
        if (arena==null||indexBuffer==null) return;
        if (uploadActive&&uploadSection==sectionPos) return; // part of upload(): its mirror already holds these indices
        try {
            class_10896 buffers=((class_11517)renderData).method_72034(layer);
            GpuBuffer vb=buffers==null?null:buffers.method_68540();
            Entry e=vb==null?null:MIRRORS.get(vb);
            if (e==null) return;
            ByteBuffer src=buffer==null?null:buffer.method_60817();
            ByteBuffer dst=indexScratch(e.indexCount()*4);
            int size=src==null?-1:VesperTerrainPlan.indexSize(src.remaining(),e.indexCount(),indexSize(buffers.method_68547()));
            if (e.indices()==null||buffers.method_68546()!=e.indexCount()
                    ||!VesperTerrainPlan.widenIndices(src,e.indexCount(),size,e.vertices(),dst)) {
                MIRRORS.remove(vb);
                retire(e);
                resortsDropped++;
                return;
            }
            RenderSystem.getDevice().createCommandEncoder()
                    .writeToBuffer(indexBuffer.slice(e.indices().vertices().offset(),(long)e.indexCount()*4),dst);
            resorts++;
        } catch (RuntimeException|LinkageError t) {
            translucentFail("translucent resort mirror failed: "+t);
        }
    }

    /** RETURN of ChunkRenderData.upload: key the mirror by vanilla's vertex buffer for this layer. */
    public static void afterUpload(Object renderData, class_11515 layer) {
        int l=layerIndex(layer);
        if (offThread(l,"upload")) return; // records only; render-thread state is left to the render thread
        uploadActive=false;
        if (l<0||arena==null) return;
        Entry entry=pendingUpload;
        pendingUpload=null;
        try {
            class_10896 buffers=((class_11517)renderData).method_72034(layer);
            GpuBuffer vb=buffers==null?null:buffers.method_68540();
            // The buffer's contents changed in any case: drop whatever mirror it had.
            if (vb!=null) { Entry old=MIRRORS.remove(vb); if (old!=null) retire(old); }
            if (entry==null) return;
            if (vb==null||failure!=null||entry.layer()!=l) { retire(entry); return; }
            MIRRORS.put(vb,entry);
            peakLive=Math.max(peakLive,MIRRORS.size());
        } catch (RuntimeException|LinkageError e) {
            if (entry!=null) retire(entry);
            if (l==TRANSLUCENT) translucentFail("translucent upload key failed: "+e);
            else fail(VesperTerrainPlan.LAYERS.get(l)+" upload key failed: "+e);
        }
    }

    private static void retire(Entry e) {
        if (arena!=null&&arena.retire(e.handle(),serial)) retired++;
        if (e.indices()!=null&&indexArena!=null) indexArena.retire(e.indices(),serial);
    }

    private static ByteBuffer scratch(int bytes) {
        if (scratch==null||scratch.capacity()<bytes)
            scratch=ByteBuffer.allocateDirect(Math.max(bytes,1<<20)).order(ByteOrder.nativeOrder());
        scratch.clear();
        return scratch;
    }

    private static ByteBuffer indexScratch(int bytes) {
        if (indexScratch==null||indexScratch.capacity()<bytes)
            indexScratch=ByteBuffer.allocateDirect(Math.max(bytes,1<<18)).order(ByteOrder.nativeOrder());
        indexScratch.clear();
        return indexScratch;
    }

    private static boolean ensureArena(VertexFormat f, int layer) {
        // One arena for every mirrored layer: the layer's pipeline must read exactly the arena's vertex layout.
        if (f!=pipeline(layer).getVertexFormat()) return false;
        if (arena!=null) return f==format;
        if (!f.contains(VertexFormatElement.POSITION)) return false;
        VertexFormatElement pos=VertexFormatElement.POSITION;
        if (pos.type()!=VertexFormatElement.Type.FLOAT||pos.count()!=3) return false;
        int size=f.getVertexSize(), off=f.getOffset(pos);
        if (size<=0||off<0||off+12>size) return false;
        long mb=Math.max(16,Math.min(1024,Long.getLong(ARENA_MB_KEY,256L)));
        long capacity=mb<<20;
        capacity-=capacity%size;
        try {
            arenaBuffer=RenderSystem.getDevice().createBuffer(()->"Vesper terrain arena",
                    GpuBuffer.USAGE_VERTEX|GpuBuffer.USAGE_COPY_DST,capacity);
        } catch (RuntimeException e) {
            fail("arena buffer ("+mb+" MiB) unavailable: "+e);
            return false;
        }
        // Indices come from vanilla's shared quad index buffer: the index pool only holds one placeholder byte per
        // handle (capacity >= the most handles the vertex pool can hold).
        arena=new TerrainArena(capacity,size,capacity/size+1,1);
        format=f;
        stride=size;
        posOffset=off;
        if (translucentAllowed()) { // switch on and resort hook verified: otherwise translucent stays vanilla
            // Sorted translucent indices (int): ~24 bytes per quad against ~128 vertex bytes, so a quarter of the vertex
            // arena is ample. Its own arena: the main arena's index pool only holds placeholders.
            long imb=Math.max(4,Math.min(256,mb/4));
            long icap=imb<<20;
            try {
                indexBuffer=RenderSystem.getDevice().createBuffer(()->"Vesper terrain translucent indices",
                        GpuBuffer.USAGE_INDEX|GpuBuffer.USAGE_COPY_DST,icap);
                indexArena=new TerrainArena(icap,4,icap/4+1,1);
                indexArenaMb=imb;
            } catch (RuntimeException e) {
                indexBuffer=null;
                translucentFail("translucent index buffer ("+imb+" MiB) unavailable: "+e);
            }
        }
        return true;
    }

    // ---- uniforms (DynamicUniforms.writeChunkSections) ----
    public static void beginBlockLayers(double x, double y, double z) {
        planning=true; capturedValues=null; capturedSlices=null;
        cameraX=x; cameraY=y; cameraZ=z;
    }
    public static void chunkSections(class_11282.class_12294[] values, GpuBufferSlice[] slices) {
        if (!planning) return;
        capturedValues=values;
        capturedSlices=slices;
    }

    // ---- planning (RETURN of WorldRenderer.renderBlockLayers) ----
    @SuppressWarnings({"unchecked","rawtypes"})
    public static void plan(class_11532 state) {
        // A recorded failure means vanilla draws everything from this frame on: the screen is its own again.
        if (failure!=null) vesper.engine.bridge.TerrainBridge.screenToVanilla(VesperTerrainPlan.ID);
        // terraincontract (M15.1) must see vanilla's full lists: when this RETURN handler runs before the contract's,
        // capture them here, before anything below edits a list (the hook captures once per frame, whoever is first).
        if (vesper.engine.bridge.TerrainBridge.enabled()) {
            try { vesper.engine.bridge.TerrainContractHook.frame(state); }
            catch (RuntimeException|LinkageError e) { vesper.engine.bridge.TerrainBridge.stop("frame capture from the planner failed: "+e); }
        }
        planning=false;
        class_11282.class_12294[] values=capturedValues;
        GpuBufferSlice[] slices=capturedSlices;
        capturedValues=null;
        capturedSlices=null;
        class_4604 frustum=frameFrustum;
        frameFrustum=null; // one plan per captured frustum: never reused on a later frame
        frames++;
        serial++;
        uploadActive=false; // uploads never span a frame's block-layer pass
        try {
            boolean any=false, missed=false;
            for (int l=0; l<OPAQUE; l++) {
                if (plans[l]==null) continue;
                any=true;
                if (!plans[l].executed) { missed=true; missedPlans++; }
                plans[l]=null;
            }
            if (any) {
                if (!missed) missedInRow=0;
                else if (++missedInRow>=MISSED_PLAN_LIMIT) fail("terrain draw hook skipped "+missedInRow+" planned frames in a row");
            }
            // The translucent list is never edited, so a skipped translucent hook loses nothing (vanilla drew it all);
            // repeated misses only turn the translucent path off.
            if (plans[TRANSLUCENT]!=null) {
                if (plans[TRANSLUCENT].executed) translucentMissedInRow=0;
                else {
                    translucentMissedPlans++;
                    if (++translucentMissedInRow>=MISSED_PLAN_LIMIT)
                        translucentFail("translucent draw hook skipped "+translucentMissedInRow+" planned frames in a row");
                }
                plans[TRANSLUCENT]=null;
            }
            // Failures recorded since the last plan (possibly off the render thread) are undone here, on it.
            dropTranslucent();
            if (failure!=null) { release(); return; }
            // One submitter at a time: without the on-screen claim nothing is taken out of vanilla's lists.
            if (!vesper.engine.bridge.TerrainBridge.holdsScreen(VesperTerrainPlan.ID)) { planSkips++; return; }
            if (arena==null) return;
            pollFences();
            if (frames%SWEEP_FRAMES==0) sweep();
            if (!drawHookSeen) return; // never take sections before the draw hook proved it runs
            if (state==null||values==null||slices==null||state.comp_5193()!=slices||values.length!=slices.length) {
                planSkips++;
                return;
            }
            EnumMap map=state.comp_4402();
            IdentityHashMap<GpuBufferSlice,Integer> index=new IdentityHashMap<>(slices.length*2);
            for (int i=0; i<slices.length; i++) index.put(slices[i],i);
            // Per-region frustum culling from the region AABBs (then the HiZ callback, when one is installed).
            VesperTerrainPlan.Visibility frustumTest=null;
            if (VesperTerrainPlan.frustumUsable(frustum!=null,frustumX,frustumY,frustumZ,cameraX,cameraY,cameraZ)) {
                class_4604 f=frustum;
                frustumTest=(x0,y0,z0,x1,y1,z1)->f.method_23093(new class_238(x0,y0,z0,x1,y1,z1));
                frustumPlans++;
            } else frustumSkips++;
            VesperTerrainPlan.Visibility test=VesperTerrainPlan.both(frustumTest,visibility);
            Staged[] staged=new Staged[OPAQUE];
            int[] regionCounts=new int[LAYERS.length];
            boolean anyStaged=false;
            for (int l=0; l<OPAQUE; l++) {
                boolean hook=l==SOLID?drawHookSeen:cutoutHookSeen;
                staged[l]=stage(l,map.get(LAYERS[l]),hook,values,slices,index,test);
                if (staged[l]!=null) { regionCounts[l]=staged[l].result().regions().size(); anyStaged=true; }
            }
            StagedOrdered translucent=stageTranslucent(map.get(LAYERS[TRANSLUCENT]),values,slices,index,test);
            if (translucent!=null) { regionCounts[TRANSLUCENT]=translucent.ordered().base().regions().size(); anyStaged=true; }
            if (!anyStaged) return;
            // Region uniforms, one write for every layer: a taken section's own ChunkSectionsValue (the planner checked
            // every taken section of the layer shares its matrix and atlas size) with the region origin and full
            // visibility.
            int[] offsets=VesperTerrainPlan.uniformOffsets(regionCounts);
            int total=offsets[LAYERS.length];
            GpuBufferSlice[] all=new GpuBufferSlice[0];
            int maxDraws=TerrainBatch.LIMIT; // a translucent segment is at most one batch
            if (total>0) {
                var rv=new class_11282.class_12294[total];
                for (int l=0; l<LAYERS.length; l++) {
                    class_11282.class_12294 ref;
                    List<VesperTerrainPlan.Region> regions;
                    if (l<OPAQUE) {
                        if (staged[l]==null) continue;
                        ref=staged[l].ref();
                        regions=staged[l].result().regions();
                        maxDraws=Math.max(maxDraws,staged[l].result().counts().length);
                    } else {
                        if (translucent==null) continue;
                        ref=translucent.ref();
                        regions=translucent.ordered().base().regions();
                    }
                    for (int r=0; r<regions.size(); r++) {
                        var region=regions.get(r);
                        rv[offsets[l]+r]=new class_11282.class_12294(ref.comp_5182(),region.x(),region.y(),region.z(),1.0f,
                                ref.comp_5187(),ref.comp_5188());
                    }
                }
                all=RenderSystem.getDynamicUniforms().method_76294(rv);
                if (all==null||all.length!=total) { planSkips++; return; }
            }
            ensureDrawBuffers(maxDraws);
            // Last step: nothing above may leave vanilla's lists half-edited.
            List<VesperTerrainPlan.Region> regionList=new ArrayList<>(total);
            int taken=0, kept=0;
            if (translucent!=null) {
                // The translucent list itself stays in drawsPerLayer untouched.
                var o=translucent.ordered();
                plans[TRANSLUCENT]=new Plan(TRANSLUCENT,state,translucent.list(),null,o.base(),
                        Arrays.copyOfRange(all,offsets[TRANSLUCENT],offsets[TRANSLUCENT+1]),translucent.uniform(),serial);
                plans[TRANSLUCENT].ordered=o;
                plans[TRANSLUCENT].reversed=translucent.reversed();
                translucentPlans++;
                lastTranslucentTaken=o.base().taken();
                lastTranslucentDraws=o.vesperSegments();
                regionsCulled+=o.base().culled();
                regionList.addAll(o.base().regions());
            } else { lastTranslucentTaken=0; lastTranslucentDraws=0; }
            for (int l=0; l<OPAQUE; l++) {
                Staged s=staged[l];
                if (s==null) continue;
                map.put(LAYERS[l],s.keep());
                plans[l]=new Plan(l,state,s.keep(),s.taken(),s.result(),
                        Arrays.copyOfRange(all,offsets[l],offsets[l+1]),s.uniform(),serial);
                plansBuilt++;
                if (l==VesperTerrainPlan.CUTOUT) { cutoutPlans++; lastCutoutTaken=s.result().taken(); }
                taken+=s.result().taken();
                kept+=s.keep().size();
                regionsCulled+=s.result().culled();
                regionList.addAll(s.result().regions());
            }
            if (staged[VesperTerrainPlan.CUTOUT]==null) lastCutoutTaken=0;
            lastRegions=regionList.size();
            lastTaken=taken;
            lastVanilla=kept;
            lastRegionList=List.copyOf(regionList);
        } catch (Throwable t) {
            Arrays.fill(plans,null);
            fail("planning failed: "+t);
        }
    }

    /** Plans one layer's list without touching it; null = nothing to take this frame. */
    @SuppressWarnings({"unchecked","rawtypes"})
    private static Staged stage(int layer, Object raw, boolean hookSeen, class_11282.class_12294[] values,
                                GpuBufferSlice[] slices, IdentityHashMap<GpuBufferSlice,Integer> index,
                                VesperTerrainPlan.Visibility test) {
        if (!(raw instanceof List<?> list)||!(list instanceof RandomAccess)) return null;
        if (!VesperTerrainPlan.mayPlan(layer,drawHookSeen,hookSeen,list.size())) return null;
        String[] uniformName={null};
        GpuBufferSlice[] got={null};
        RenderPass.class_10885 capture=(n,s)->{ uniformName[0]=n; got[0]=s; };
        List<VesperTerrainPlan.Candidate> candidates=new ArrayList<>();
        int[] valueAt=new int[list.size()];
        String name=null;
        for (int i=1; i<list.size(); i++) {
            var obj=(RenderPass.class_10884<Object>)list.get(i);
            Entry e=MIRRORS.get(obj.comp_3805());
            if (e==null||e.layer()!=layer||obj.comp_3806()!=null||obj.comp_3807()!=null||obj.comp_3804()!=0
                    ||obj.comp_3808()!=0||obj.comp_3810()==null) { noMirror++; continue; }
            got[0]=null;
            uniformName[0]=null;
            ((BiConsumer<Object,RenderPass.class_10885>)obj.comp_3810()).accept(slices,capture);
            Integer at=got[0]==null?null:index.get(got[0]);
            if (at==null||uniformName[0]==null||name!=null&&!name.equals(uniformName[0])) { planSkips++; continue; }
            name=uniformName[0];
            valueAt[i]=at;
            var v=values[at];
            candidates.add(new VesperTerrainPlan.Candidate(i,e.place(),e.sx(),e.sy(),e.sz(),
                    (int)(e.handle().vertices().offset()/stride),e.vertices(),obj.comp_3809(),
                    v.comp_5183(),v.comp_5184(),v.comp_5185(),v.comp_5186(),v.comp_5182(),v.comp_5187(),v.comp_5188()));
        }
        if (candidates.isEmpty()) return null;
        var result=VesperTerrainPlan.plan(list.size(),candidates,test,arenaBuffer);
        rejectedFade+=result.rejectedFade();
        rejectedShape+=result.rejectedShape();
        rejectedOffset+=result.rejectedOffset();
        if (result.taken()==0) return null;
        List<Object> keep=new ArrayList<>(result.keep().length);
        for (int i:result.keep()) keep.add(list.get(i));
        List<Object> taken=new ArrayList<>(result.taken());
        int firstTaken=-1;
        for (int i=0, k=0; i<list.size(); i++) {
            if (k<result.keep().length&&result.keep()[k]==i) { k++; continue; }
            if (firstTaken<0) firstTaken=i;
            taken.add(list.get(i));
        }
        return new Staged(keep,taken,result,values[valueAt[firstTaken]],name);
    }

    /**
     * Plans the translucent list in vanilla's draw order without touching it; null = nothing to take this frame.
     * Candidate indices are draw positions (position p is list index p, or n-1-p when vanilla draws the list reversed).
     */
    @SuppressWarnings({"unchecked","rawtypes"})
    private static StagedOrdered stageTranslucent(Object raw, class_11282.class_12294[] values, GpuBufferSlice[] slices,
                                                  IdentityHashMap<GpuBufferSlice,Integer> index,
                                                  VesperTerrainPlan.Visibility test) {
        if (!translucentAllowed()||indexBuffer==null||indexArena==null) return null;
        if (!(raw instanceof List<?> list)||!(list instanceof RandomAccess)) return null;
        if (!VesperTerrainPlan.mayPlanTranslucent(drawHookSeen,translucentHookSeen,VesperTerrainPlan.resortHookInstalled,
                list.size())) return null;
        int n=list.size();
        boolean reversed=translucentReversed;
        String[] uniformName={null};
        GpuBufferSlice[] got={null};
        RenderPass.class_10885 capture=(u,s)->{ uniformName[0]=u; got[0]=s; };
        List<VesperTerrainPlan.Candidate> candidates=new ArrayList<>();
        int[] valueAt=new int[n];
        String name=null;
        for (int p=1; p<n; p++) {
            var obj=(RenderPass.class_10884<Object>)list.get(reversed?n-1-p:p);
            Entry e=MIRRORS.get(obj.comp_3805());
            // Vanilla must draw this section from its own sorted index buffer, whole, with the count we mirrored.
            if (e==null||e.layer()!=TRANSLUCENT||e.indices()==null||obj.comp_3806()==null||obj.comp_3807()==null
                    ||obj.comp_3804()!=0||obj.comp_3808()!=0||obj.comp_3809()!=e.indexCount()||obj.comp_3810()==null) {
                translucentNoMirror++;
                continue;
            }
            got[0]=null;
            uniformName[0]=null;
            ((BiConsumer<Object,RenderPass.class_10885>)obj.comp_3810()).accept(slices,capture);
            Integer at=got[0]==null?null:index.get(got[0]);
            if (at==null||uniformName[0]==null||name!=null&&!name.equals(uniformName[0])) { planSkips++; continue; }
            name=uniformName[0];
            valueAt[p]=at;
            var v=values[at];
            candidates.add(new VesperTerrainPlan.Candidate(p,e.place(),e.sx(),e.sy(),e.sz(),
                    (int)(e.handle().vertices().offset()/stride),e.vertices(),obj.comp_3809(),
                    v.comp_5183(),v.comp_5184(),v.comp_5185(),v.comp_5186(),v.comp_5182(),v.comp_5187(),v.comp_5188(),
                    e.indices().vertices().offset()));
        }
        if (candidates.isEmpty()) return null;
        var ordered=VesperTerrainPlan.planOrdered(n,candidates,test,arenaBuffer);
        var result=ordered.base();
        rejectedFade+=result.rejectedFade();
        rejectedShape+=result.rejectedShape();
        rejectedOffset+=result.rejectedOffset();
        if (result.taken()==0) return null;
        int firstTaken=0;
        for (int k:result.keep()) { if (k!=firstTaken) break; firstTaken++; }
        return new StagedOrdered((List<Object>)list,reversed,ordered,values[valueAt[firstTaken]],name);
    }

    private static void ensureDrawBuffers(int n) {
        if (counts==null||counts.capacity()<n) {
            int cap=Math.max(n,4096);
            counts=ByteBuffer.allocateDirect(cap*4).order(ByteOrder.nativeOrder()).asIntBuffer();
            bases=ByteBuffer.allocateDirect(cap*4).order(ByteOrder.nativeOrder()).asIntBuffer();
            offsets=PointerBuffer.allocateDirect(Math.min(cap,TerrainBatch.LIMIT)); // all zero: firstIndex 0
        }
        if (indexOffsets==null) indexOffsets=PointerBuffer.allocateDirect(TerrainBatch.LIMIT); // translucent byte offsets
        counts.clear();
        bases.clear();
    }

    private static void pollFences() {
        while (!FENCES.isEmpty()&&FENCES.peekFirst().fence().awaitCompletion(0L)) {
            Fence f=FENCES.removeFirst();
            arena.complete(f.serial());
            if (indexArena!=null) indexArena.complete(f.serial());
            f.fence().close();
        }
        // This fence follows every command of frames < serial, including their region draws.
        if (FENCES.size()<FENCE_LIMIT&&serial>1)
            FENCES.addLast(new Fence(serial-1,RenderSystem.getDevice().createCommandEncoder().createFence()));
    }

    private static void sweep() {
        var it=MIRRORS.entrySet().iterator();
        while (it.hasNext()) {
            var e=it.next();
            if (e.getKey().isClosed()) { retire(e.getValue()); it.remove(); }
        }
    }

    /** After a failure, once no plan can still reference it: drop mirrors and the arena buffer. */
    private static void release() {
        if (arenaBuffer==null) return;
        // Each on its own: one close that throws must not leak the rest.
        for (Fence f:FENCES) closeQuietly(()->f.fence().close());
        FENCES.clear();
        MIRRORS.clear();
        GpuBuffer vertices=arenaBuffer, sorted=indexBuffer;
        arenaBuffer=null;
        arena=null;
        indexBuffer=null;
        indexArena=null;
        closeQuietly(vertices::close);
        if (sorted!=null) closeQuietly(sorted::close);
        if (VesperTerrainMdi.ON) VesperTerrainMdiGl.release();
    }
    private static void closeQuietly(Runnable close) {
        try { close.run(); } catch (RuntimeException ignored) {}
    }

    // ---- draw (wraps SectionRenderState.renderSection's drawMultipleIndexed) ----
    @FunctionalInterface
    public interface Vanilla { void draw(Collection<?> objects); }

    /**
     * Inside vanilla's drawMultipleIndexed for one layer list. SOLID/CUTOUT list of the planned state: draws vanilla's
     * (reduced) list, then that layer's region runs on the same pass, with the pipeline vanilla just set for the layer;
     * on any problem the taken objects are drawn by vanilla instead. TRANSLUCENT list (in the order vanilla passes it):
     * see drawTranslucent.
     */
    public static void draw(class_11532 state, RenderPass pass, Collection<?> objects, GpuBuffer indices,
                            VertexFormat.class_5595 type, Vanilla vanilla) {
        Plan p=null;
        for (Plan q:plans) {
            if (q==null||q.state!=state) continue;
            if (q.ordered==null?objects==q.list:VesperTerrainPlan.orientation(objects,q.list)==(q.reversed?1:0)) { p=q; break; }
        }
        if (p==null) {
            if (state!=null) noteHook(state,objects);
            vanilla.draw(objects);
            return;
        }
        if (p.ordered!=null) { drawTranslucent(p,pass,objects,vanilla); return; }
        Plan plan=p;
        vanilla.draw(objects);
        plan.executed=true;
        // Any failure (refused setup, GL error, reflection) redraws the taken sections with vanilla this same frame.
        if (!VesperTerrainPlan.drawOrFallback(()->plan.serial==serial&&failure==null&&submit(plan,pass,indices,type),
                ()->{ frameFallbacks++; vanilla.draw(plan.taken); }))
            return;
        plansExecuted++;
        sectionsTaken+=plan.result.taken();
        if (plan.layer==VesperTerrainPlan.CUTOUT) {
            cutoutSectionsTaken+=plan.result.taken();
            vanillaCutoutDraws+=plan.list.size();
        } else vanillaSolidDraws+=plan.list.size();
    }

    /** Records which layer lists the draw hook really sees (and the translucent draw order) before anything is taken. */
    private static void noteHook(class_11532 state, Collection<?> objects) {
        if (drawHookSeen&&cutoutHookSeen&&(translucentHookSeen||!TRANSLUCENT_ON)) return;
        var map=state.comp_4402();
        if (objects==map.get(LAYERS[SOLID])) drawHookSeen=true;
        else if (objects==map.get(LAYERS[CUTOUT])) cutoutHookSeen=true;
        else if (TRANSLUCENT_ON&&!translucentHookSeen&&map.get(LAYERS[TRANSLUCENT]) instanceof List<?> t
                && t instanceof RandomAccess&&t.size()>=2) {
            // Vanilla may pass the list itself or a reversed view (far sections first); both are recognised.
            int o=VesperTerrainPlan.orientation(objects,t);
            if (o>=0) { translucentHookSeen=true; translucentReversed=o==1; }
        }
    }

    /** What a region submission needs from the pass; null = leave this draw to vanilla. */
    private record Bound(class_10866 impl, class_10860 encoder, Object manager, VertexFormat format) {}

    private static Bound bind(RenderPass pass, int layer) throws Throwable {
        if (arenaBuffer==null||!(pass instanceof class_10866 impl)) return null;
        var compiled=(class_10867)Gl.PIPELINE.invoke(impl);
        // Wireframe debug or another mod swapped the pipeline: leave this frame to vanilla.
        if (compiled==null||compiled.comp_3801()!=pipeline(layer)) return null;
        if (compiled.comp_3801().getVertexFormatMode()!=VertexFormat.class_5596.field_27382) return null;
        VertexFormat vertexFormat=compiled.comp_3801().getVertexFormat();
        if (vertexFormat!=format) return null;
        var encoder=(class_10860)Gl.ENCODER.invoke(impl);
        Object manager=Gl.VERTEX_MANAGER.invoke(Gl.BACKEND.invoke(encoder));
        if (manager==null) return null;
        return new Bound(impl,encoder,manager,vertexFormat);
    }

    /**
     * The translucent list, inside vanilla's drawMultipleIndexed for it: walks the plan's segments in vanilla's draw
     * order, one vanilla call per vanilla segment (its sections in vanilla's order) and one multi-draw over the arena
     * and the mirrored sorted indices per region segment, at the same place in the order. If the pass is not as
     * expected nothing is replaced: vanilla draws the whole list. A failing region segment is drawn by vanilla in place
     * (VesperTerrainPlan.drawOrdered), so every section is drawn exactly once, in vanilla's order, on every frame.
     */
    private static void drawTranslucent(Plan plan, RenderPass pass, Collection<?> objects, Vanilla vanilla) {
        plan.executed=true;
        Bound bound=null;
        int indexId=0;
        try {
            if (plan.serial==serial&&failure==null&&translucentAllowed()&&indexBuffer!=null&&indexOffsets!=null
                    &&counts!=null&&plan.uniform!=null) {
                bound=bind(pass,TRANSLUCENT);
                if (bound!=null) indexId=(int)Gl.BUFFER_ID.invoke((class_10859)indexBuffer);
            }
        } catch (Throwable t) {
            bound=null;
            fail("translucent draw setup failed: "+t);
        }
        if (bound==null) {
            frameFallbacks++;
            translucentFallbacks++;
            vanilla.draw(objects);
            return;
        }
        var o=plan.ordered;
        List<Object> full=plan.list;
        int n=full.size();
        boolean reversed=plan.reversed;
        Bound b=bound;
        int ib=indexId;
        var arenaGl=(class_10859)arenaBuffer;
        GpuBuffer vertices=arenaBuffer, sortedIndices=indexBuffer;
        var drawn=VesperTerrainPlan.drawOrdered(o,new VesperTerrainPlan.OrderedGpu() {
            public void clearErrors() { for (int i=0; i<16&&GL11C.glGetError()!=GL11C.GL_NO_ERROR; i++) {} }
            public void uniform(int region) {
                // Blaze3D bookkeeping only (the GL binds follow below); vanilla's next call resets both per object.
                pass.setVertexBuffer(0,vertices);
                pass.setIndexBuffer(sortedIndices,VertexFormat.class_5595.field_27373);
                pass.setUniform(plan.uniform,plan.regionSlices[region]);
            }
            public boolean setup() { return invokeSetup(b.encoder(),b.impl()); }
            public void bindVertices() { invokeSetupBuffer(b.manager(),b.format(),arenaGl); }
            public void bindIndices() { GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER,ib); }
            public void multiDraw(int first, int length) {
                counts.clear(); counts.put(o.counts(),first,length).flip();
                bases.clear(); bases.put(o.bases(),first,length).flip();
                indexOffsets.clear();
                for (int i=0; i<length; i++) indexOffsets.put(o.indexBytes()[first+i]);
                indexOffsets.flip();
                GL32C.glMultiDrawElementsBaseVertex(GL11C.GL_TRIANGLES,counts,GL11C.GL_UNSIGNED_INT,indexOffsets,bases);
            }
            public int error() { return GL11C.glGetError(); }
            public void vanilla(int first, int length) {
                List<Object> segment=new ArrayList<>(length);
                for (int k=first; k<first+length; k++) {
                    int p=o.order()[k];
                    segment.add(full.get(reversed?n-1-p:p));
                }
                vanilla.draw(segment);
            }
        },true);
        translucentGlChecks++;
        translucentDraws+=drawn.draws();
        translucentVanillaCalls+=drawn.vanillaCalls();
        if (drawn.failure()!=null) {
            frameFallbacks++;
            translucentFallbacks++;
            fail(drawn.failure());
            return;
        }
        translucentExecuted++;
        translucentDrawsReplaced+=plan.result.taken();
        translucentRegionsDrawn+=plan.result.regions().size();
    }

    private static boolean submit(Plan p, RenderPass pass, GpuBuffer indices, VertexFormat.class_5595 type) {
        var r=p.result;
        if (r.runs().isEmpty()) return true; // everything taken was culled by the visibility callback
        if (indices==null||type==null||arenaBuffer==null||p.uniform==null) return false;
        try {
            Bound b=bind(pass,p.layer);
            if (b==null) return false;
            var impl=b.impl();
            var encoder=b.encoder();
            Object manager=b.manager();
            VertexFormat vertexFormat=b.format();
            var arenaGl=(class_10859)arenaBuffer;
            int glType=type==VertexFormat.class_5595.field_27372?GL11C.GL_UNSIGNED_SHORT:GL11C.GL_UNSIGNED_INT;
            int indexBuffer=(int)Gl.BUFFER_ID.invoke((class_10859)indices);
            counts.clear(); counts.put(r.counts()).flip();
            bases.clear(); bases.put(r.bases()).flip();
            pass.setVertexBuffer(0,arenaBuffer);
            pass.setIndexBuffer(indices,type);
            var gpu=new VesperTerrainPlan.Gpu() {
                public void clearErrors() { for (int i=0; i<16&&GL11C.glGetError()!=GL11C.GL_NO_ERROR; i++) {} }
                public void uniform(int region) { pass.setUniform(p.uniform,p.regionSlices[region]); }
                public boolean setup() { return invokeSetup(encoder,impl); }
                public void bindVertices() { invokeSetupBuffer(manager,vertexFormat,arenaGl); }
                public void bindIndices() { GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER,indexBuffer); }
                public void multiDraw(int first, int length) {
                    counts.limit(first+length).position(first);
                    bases.limit(first+length).position(first);
                    offsets.clear().limit(length);
                    GL32C.glMultiDrawElementsBaseVertex(GL11C.GL_TRIANGLES,counts,glType,offsets,bases);
                }
                public int error() { return GL11C.glGetError(); }
            };
            // MDI switch (-Dvesper.engine.vesperterrain.mdi=true): one indirect multi-draw per region from commands kept
            // on the GPU; -1 = not drawn that way (off, unsupported, ring busy, MDI failure): stage 1 draws the layer.
            int draws=VesperTerrainMdi.ON?VesperTerrainMdiGl.submit(p.layer,r,gpu,glType,true):-1;
            if (draws<0) draws=VesperTerrainPlan.submit(r,gpu,true);
            glChecks++;
            // Counted only once every run was issued and GL reported no error.
            multiDraws+=draws;
            if (p.layer==VesperTerrainPlan.CUTOUT) cutoutDraws+=draws;
            regionsDrawn+=r.regions().size();
            return true;
        } catch (VesperTerrainPlan.SubmitFailure f) {
            glChecks++;
            fail(f.getMessage());
            return false;
        } catch (Throwable t) {
            fail("region draw failed: "+t);
            return false;
        }
    }

    private static boolean invokeSetup(class_10860 encoder, class_10866 impl) {
        try { return (boolean)Gl.SETUP.invoke(encoder,impl,(Collection<String>)List.<String>of()); }
        catch (RuntimeException|Error e) { throw e; }
        catch (Throwable t) { throw new IllegalStateException(t); }
    }

    private static void invokeSetupBuffer(Object manager, VertexFormat vertexFormat, class_10859 buffer) {
        try { Gl.SETUP_BUFFER.invoke(manager,vertexFormat,buffer); }
        catch (RuntimeException|Error e) { throw e; }
        catch (Throwable t) { throw new IllegalStateException(t); }
    }

    // ---- report ----
    static Modules.State report(JsonObject entry, Modules.State state) {
        entry.addProperty("frames",frames);
        entry.addProperty("plansBuilt",plansBuilt);
        entry.addProperty("plansExecuted",plansExecuted);
        entry.addProperty("missedPlans",missedPlans);
        entry.addProperty("regionsDrawn",regionsDrawn);
        entry.addProperty("regionsLastFrame",lastRegions);
        entry.addProperty("regionsCulled",regionsCulled);
        // Planned frames that culled against the frame frustum / that had no fresh, camera-matching frustum.
        entry.addProperty("frustumPlans",frustumPlans);
        entry.addProperty("frustumSkips",frustumSkips);
        // Every taken section would have been one vanilla draw; drawsSubmitted is what Vesper issued instead.
        entry.addProperty("drawsSubmitted",multiDraws);
        entry.addProperty("vanillaDrawsReplaced",sectionsTaken);
        entry.addProperty("vanillaSolidDrawsKept",vanillaSolidDraws);
        // CUTOUT subset of the totals above (drawsSubmitted / vanillaDrawsReplaced / uploads include it).
        entry.addProperty("cutoutDraws",cutoutDraws);
        entry.addProperty("cutoutPlans",cutoutPlans);
        entry.addProperty("cutoutDrawsReplaced",cutoutSectionsTaken);
        entry.addProperty("vanillaCutoutDrawsKept",vanillaCutoutDraws);
        entry.addProperty("cutoutSectionsLastFrame",lastCutoutTaken);
        entry.addProperty("cutoutUploads",cutoutUploads);
        entry.addProperty("cutoutHookSeen",cutoutHookSeen);
        entry.addProperty("sectionsLastFrame",lastTaken);
        entry.addProperty("vanillaLastFrame",lastVanilla);
        entry.addProperty("uploads",uploads);
        entry.addProperty("uploadBytes",uploadBytes);
        entry.addProperty("uploadsSkipped",uploadsSkipped);
        entry.addProperty("offThreadUploads",OFF_THREAD.get());
        entry.addProperty("arenaFull",arenaFull);
        entry.addProperty("arenaMb",Math.max(16,Math.min(1024,Long.getLong(ARENA_MB_KEY,256L))));
        entry.addProperty("peakMirrors",peakLive);
        entry.addProperty("retired",retired);
        entry.addProperty("rejectedFade",rejectedFade);
        entry.addProperty("rejectedShape",rejectedShape);
        entry.addProperty("rejectedOffset",rejectedOffset);
        entry.addProperty("noMirror",noMirror);
        entry.addProperty("planSkips",planSkips);
        entry.addProperty("fallbacks",frameFallbacks+(failure==null?0:1)+(translucentFailure()==null?0:1));
        entry.addProperty("glChecks",glChecks);
        entry.addProperty("drawHookSeen",drawHookSeen);
        // TRANSLUCENT (stage 1c): separate from the solid/cutout totals above except uploads/uploadBytes/regions*/
        // rejected*/planSkips/fallbacks, which include it. translucentDraws = multi-draws Vesper issued,
        // translucentDrawsReplaced = vanilla draws they replaced, translucentVanillaCalls = vanilla calls made for the
        // sections between them (interleaved to keep vanilla's order), resorts = vanilla re-sorts mirrored.
        entry.addProperty("translucentEnabled",TRANSLUCENT_ON);
        entry.addProperty("translucentState",translucentState());
        entry.addProperty("translucentHookSeen",translucentHookSeen);
        entry.addProperty("translucentReversed",translucentReversed);
        entry.addProperty("translucentPlans",translucentPlans);
        entry.addProperty("translucentPlansExecuted",translucentExecuted);
        entry.addProperty("translucentMissedPlans",translucentMissedPlans);
        entry.addProperty("translucentDraws",translucentDraws);
        entry.addProperty("translucentDrawsReplaced",translucentDrawsReplaced);
        entry.addProperty("translucentVanillaCalls",translucentVanillaCalls);
        entry.addProperty("translucentRegionsDrawn",translucentRegionsDrawn);
        entry.addProperty("translucentSectionsLastFrame",lastTranslucentTaken);
        entry.addProperty("translucentDrawsLastFrame",lastTranslucentDraws);
        entry.addProperty("translucentUploads",translucentUploads);
        entry.addProperty("translucentNoMirror",translucentNoMirror);
        entry.addProperty("translucentFallbacks",translucentFallbacks);
        entry.addProperty("translucentGlChecks",translucentGlChecks);
        entry.addProperty("resorts",resorts);
        entry.addProperty("resortsDropped",resortsDropped);
        entry.addProperty("indexArenaMb",indexArenaMb);
        if (translucentFailure()!=null) entry.addProperty("translucentFailure",translucentFailure());
        VesperTerrainMdi.report(entry); // "mdi": {state, mdiCalls, commandsReused, commandRebuilds, fallbacks, ...}
        if (failure!=null) {
            entry.addProperty("failure",failure);
            return new Modules.State(false,"fell back to vanilla: "+failure);
        }
        if (!drawHookSeen) return new Modules.State(false,"awaiting solid draw hook");
        if (uploads==0) return new Modules.State(false,"awaiting solid uploads");
        if (plansExecuted==0||multiDraws==0) return new Modules.State(false,"no region draws submitted");
        if (Boolean.getBoolean("vesper.bench.requireExtras") && TRANSLUCENT_ON && !"engaged".equals(translucentState()))
            return new Modules.State(false,translucentState());
        return state;
    }

    /** Engagement of the translucent path on its own ("engaged" only once region draws really ran). */
    private static String translucentState() {
        if (!TRANSLUCENT_ON) return "off (-D"+TRANSLUCENT_KEY+"=true to enable)";
        if (failure!=null) return "vanilla (module fell back)";
        if (!VesperTerrainPlan.resortHookInstalled&&translucentFailure()==null)
            return "vanilla: resort hook (ChunkRenderData.uploadIndexBuffer) not verified installed";
        if (translucentFailure()!=null) return "fell back to vanilla: "+translucentFailure();
        if (!translucentHookSeen) return "awaiting translucent draw hook";
        if (translucentUploads==0) return "awaiting translucent uploads";
        if (translucentExecuted==0||translucentDraws==0) return "no translucent region draws submitted";
        return "engaged";
    }
}
