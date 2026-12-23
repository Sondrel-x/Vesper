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
import net.minecraft.class_4076;
import net.minecraft.class_9801;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL32C;

/**
 * M16 stage 1: Vesper owns opaque (SOLID layer) section submission in the STANDALONE profile.
 *
 * Vanilla still meshes off-thread and still uploads every section into its own buffers (so any failure, on any frame,
 * falls back to vanilla's list unchanged). On the render thread each SOLID upload is mirrored into one arena vertex
 * buffer managed by TerrainArena, positions rebased to an 8x4x8-section region origin. Each frame, after vanilla built
 * its SectionRenderState, fully faded-in sections that have a live mirror are taken out of vanilla's SOLID list and
 * grouped per region; inside vanilla's own SOLID drawMultipleIndexed call the remaining vanilla draws run first, then
 * one glMultiDrawElementsBaseVertex per region run, after Blaze3D's own setupRenderPass bound the pipeline and uniforms,
 * the renderer's VertexBufferManager bound the arena's vertex layout (as drawObjectWithRenderPass does for every vanilla
 * draw), and vanilla's quad index buffer was bound into that VAO. Cutout, translucent and tripwire stay vanilla.
 * A failed submission (refused setup, GL error while checking) redraws the taken sections with vanilla the same frame.
 *
 * Region AABBs of the last frame and a visibility callback (for the later HiZ pass) are exposed below.
 * Any GL error, reflection failure or skipped draw hook switches the module to vanilla for the rest of the session.
 * Render thread only; the report reads plain counters.
 */
public final class VesperTerrain {
    private VesperTerrain(){}
    public static final String ID=VesperTerrainPlan.ID;
    static final String ARENA_MB_KEY="vesper.vesperterrain.arenaMb";
    static final int MISSED_PLAN_LIMIT=3, GL_CHECK_FRAMES=240, FENCE_LIMIT=8, SWEEP_FRAMES=64;

    // ---- counters (vesper-engine.json) ----
    static long frames, plansBuilt, plansExecuted, missedPlans, sectionsTaken, vanillaSolidDraws, regionsDrawn,
            multiDraws, regionsCulled, rejectedFade, rejectedShape, rejectedOffset, noMirror, planSkips,
            uploads, uploadBytes, uploadsSkipped, arenaFull, offThreadUploads, frameFallbacks, glChecks, retired;
    static int lastRegions, lastTaken, lastVanilla, peakLive, missedInRow;
    static volatile String failure;
    static volatile boolean drawHookSeen;

    // ---- render-thread state ----
    private record Entry(TerrainArena.Handle handle, VesperTerrainPlan.Placement place, int sx, int sy, int sz,
                         int vertices) {}
    private record Fence(long serial, GpuFence fence) {}
    private static final class Plan {
        final class_11532 state;
        final List<Object> list;        // the list now in drawsPerLayer[SOLID] (vanilla's minus taken)
        final List<Object> taken;       // vanilla's objects we took, original order (fallback)
        final VesperTerrainPlan.Result result;
        final GpuBufferSlice[] regionSlices;
        final String uniform;
        final long serial;
        boolean executed;
        Plan(class_11532 state, List<Object> list, List<Object> taken, VesperTerrainPlan.Result result,
             GpuBufferSlice[] regionSlices, String uniform, long serial) {
            this.state=state; this.list=list; this.taken=taken; this.result=result;
            this.regionSlices=regionSlices; this.uniform=uniform; this.serial=serial;
        }
    }
    private static final IdentityHashMap<GpuBuffer,Entry> MIRRORS=new IdentityHashMap<>();
    private static final ArrayDeque<Fence> FENCES=new ArrayDeque<>();
    private static TerrainArena arena;
    private static GpuBuffer arenaBuffer;
    private static int stride=-1, posOffset=-1;
    private static VertexFormat format;
    private static ByteBuffer scratch;
    private static IntBuffer counts, bases;
    private static PointerBuffer offsets;
    private static Entry pendingUpload;
    private static class_11282.class_12294[] capturedValues;
    private static GpuBufferSlice[] capturedSlices;
    private static boolean planning;
    private static Plan plan;
    private static long serial;
    private static volatile VesperTerrainPlan.Visibility visibility;
    private static volatile List<VesperTerrainPlan.Region> lastRegionList=List.of();

    // ---- public API for the HiZ pass ----
    /** Called once per region per frame before submission; false skips the region. null = draw everything. */
    public static void setVisibility(VesperTerrainPlan.Visibility callback) { visibility=callback; }
    /** Regions submitted (or culled) in the last planned frame, with block-space AABBs. Immutable snapshot. */
    public static List<VesperTerrainPlan.Region> lastRegions() { return lastRegionList; }
    public static boolean active() { return failure==null; }

    static void fail(String why) {
        if (failure==null) {
            failure=why;
            System.err.println("Vesper engine: vesperterrain back to vanilla: "+why);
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

    private static RenderPipeline solidPipeline() { return class_11515.field_60923.method_72020(); }

    // ---- uploads (ChunkRenderData.upload, render thread) ----
    /** HEAD of ChunkRenderData.upload(layer, built, sectionPos): mirror SOLID vertices into the arena. */
    public static void beforeUpload(class_11515 layer, class_9801 built, long sectionPos) {
        if (layer!=class_11515.field_60923||failure!=null) return;
        try {
            // A mirror can only stay in sync if every SOLID write is seen on the render thread.
            if (!RenderSystem.isOnRenderThread()) { offThreadUploads++; fail("off-thread solid upload"); return; }
            if (pendingUpload!=null) { retire(pendingUpload); pendingUpload=null; }
            var params=built.method_60822();
            VertexFormat f=params.comp_749();
            int vertices=params.comp_750();
            if (params.comp_752()!=VertexFormat.class_5596.field_27382||vertices<=0) { uploadsSkipped++; return; }
            if (!ensureArena(f)) { uploadsSkipped++; return; }
            ByteBuffer src=built.method_60818();
            long bytes=(long)vertices*stride;
            if (bytes>Integer.MAX_VALUE||src.remaining()<bytes) { uploadsSkipped++; return; }
            Optional<TerrainArena.Handle> h=arena.allocate(bytes,1);
            if (h.isEmpty()) { arenaFull++; return; }
            int sx=class_4076.method_18686(sectionPos), sy=class_4076.method_18689(sectionPos), sz=class_4076.method_18690(sectionPos);
            var place=VesperTerrainPlan.place(sx,sy,sz);
            ByteBuffer data=scratch((int)bytes);
            data.put(0,src,src.position(),(int)bytes);
            if (!VesperTerrainPlan.rebase(data,vertices,stride,posOffset,place.dx(),place.dy(),place.dz())) {
                arena.retire(h.get(),serial);
                uploadsSkipped++;
                return;
            }
            data.limit((int)bytes).position(0);
            RenderSystem.getDevice().createCommandEncoder()
                    .writeToBuffer(arenaBuffer.slice(h.get().vertices().offset(),bytes),data);
            pendingUpload=new Entry(h.get(),place,sx,sy,sz,vertices);
            uploads++;
            uploadBytes+=bytes;
        } catch (RuntimeException|LinkageError e) {
            fail("solid upload mirror failed: "+e);
        }
    }

    /** RETURN of ChunkRenderData.upload: key the mirror by vanilla's vertex buffer for this layer. */
    public static void afterUpload(Object renderData, class_11515 layer) {
        if (layer!=class_11515.field_60923||arena==null) return;
        if (!RenderSystem.isOnRenderThread()) { fail("off-thread solid upload"); return; }
        Entry entry=pendingUpload;
        pendingUpload=null;
        try {
            class_10896 buffers=((class_11517)renderData).method_72034(layer);
            GpuBuffer vb=buffers==null?null:buffers.method_68540();
            // The buffer's contents changed in any case: drop whatever mirror it had.
            if (vb!=null) { Entry old=MIRRORS.remove(vb); if (old!=null) retire(old); }
            if (entry==null) return;
            if (vb==null||failure!=null) { retire(entry); return; }
            MIRRORS.put(vb,entry);
            peakLive=Math.max(peakLive,MIRRORS.size());
        } catch (RuntimeException|LinkageError e) {
            if (entry!=null) retire(entry);
            fail("solid upload key failed: "+e);
        }
    }

    private static void retire(Entry e) {
        if (arena!=null&&arena.retire(e.handle(),serial)) retired++;
    }

    private static ByteBuffer scratch(int bytes) {
        if (scratch==null||scratch.capacity()<bytes)
            scratch=ByteBuffer.allocateDirect(Math.max(bytes,1<<20)).order(ByteOrder.nativeOrder());
        scratch.clear();
        return scratch;
    }

    private static boolean ensureArena(VertexFormat f) {
        if (arena!=null) return f==format;
        if (f!=solidPipeline().getVertexFormat()) return false;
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
        return true;
    }

    // ---- uniforms (DynamicUniforms.writeChunkSections) ----
    public static void beginBlockLayers() { planning=true; capturedValues=null; capturedSlices=null; }
    public static void chunkSections(class_11282.class_12294[] values, GpuBufferSlice[] slices) {
        if (!planning) return;
        capturedValues=values;
        capturedSlices=slices;
    }

    // ---- planning (RETURN of WorldRenderer.renderBlockLayers) ----
    @SuppressWarnings({"unchecked","rawtypes"})
    public static void plan(class_11532 state) {
        planning=false;
        class_11282.class_12294[] values=capturedValues;
        GpuBufferSlice[] slices=capturedSlices;
        capturedValues=null;
        capturedSlices=null;
        frames++;
        serial++;
        try {
            if (plan!=null) {
                if (plan.executed) missedInRow=0;
                else {
                    missedPlans++;
                    if (++missedInRow>=MISSED_PLAN_LIMIT) fail("solid draw hook skipped "+missedInRow+" planned frames in a row");
                }
            }
            plan=null;
            if (failure!=null) { release(); return; }
            if (arena==null) return;
            pollFences();
            if (frames%SWEEP_FRAMES==0) sweep();
            if (!drawHookSeen) return; // never take sections before the draw hook proved it runs
            if (state==null||values==null||slices==null||state.comp_5193()!=slices||values.length!=slices.length) {
                planSkips++;
                return;
            }
            EnumMap map=state.comp_4402();
            Object raw=map.get(class_11515.field_60923);
            if (!(raw instanceof List<?> solid)||!(solid instanceof RandomAccess)||solid.size()<2) return;
            IdentityHashMap<GpuBufferSlice,Integer> index=new IdentityHashMap<>(slices.length*2);
            for (int i=0; i<slices.length; i++) index.put(slices[i],i);
            String[] uniformName={null};
            GpuBufferSlice[] got={null};
            RenderPass.class_10885 capture=(n,s)->{ uniformName[0]=n; got[0]=s; };
            List<VesperTerrainPlan.Candidate> candidates=new ArrayList<>();
            int[] valueAt=new int[solid.size()];
            String name=null;
            for (int i=1; i<solid.size(); i++) {
                var obj=(RenderPass.class_10884<Object>)solid.get(i);
                Entry e=MIRRORS.get(obj.comp_3805());
                if (e==null||obj.comp_3806()!=null||obj.comp_3807()!=null||obj.comp_3804()!=0||obj.comp_3808()!=0
                        ||obj.comp_3810()==null) { noMirror++; continue; }
                got[0]=null;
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
            if (candidates.isEmpty()) return;
            var result=VesperTerrainPlan.plan(solid.size(),candidates,visibility,arenaBuffer);
            rejectedFade+=result.rejectedFade();
            rejectedShape+=result.rejectedShape();
            rejectedOffset+=result.rejectedOffset();
            if (result.taken()==0) return;
            List<Object> keep=new ArrayList<>(result.keep().length);
            for (int i:result.keep()) keep.add(solid.get(i));
            List<Object> taken=new ArrayList<>(result.taken());
            int firstTaken=-1;
            for (int i=0, k=0; i<solid.size(); i++) {
                if (k<result.keep().length&&result.keep()[k]==i) { k++; continue; }
                if (firstTaken<0) firstTaken=i;
                taken.add(solid.get(i));
            }
            // Region uniforms: a taken section's own ChunkSectionsValue (the planner checked every taken section shares
            // its matrix and atlas size) with the region origin and full visibility.
            var ref=values[valueAt[firstTaken]];
            List<VesperTerrainPlan.Region> regions=result.regions();
            GpuBufferSlice[] regionSlices=new GpuBufferSlice[regions.size()];
            if (!regions.isEmpty()) {
                var rv=new class_11282.class_12294[regions.size()];
                for (int r=0; r<rv.length; r++) {
                    var region=regions.get(r);
                    rv[r]=new class_11282.class_12294(ref.comp_5182(),region.x(),region.y(),region.z(),1.0f,
                            ref.comp_5187(),ref.comp_5188());
                }
                regionSlices=RenderSystem.getDynamicUniforms().method_76294(rv);
                if (regionSlices==null||regionSlices.length!=rv.length) { planSkips++; return; }
                ensureDrawBuffers(result.counts().length);
            }
            map.put(class_11515.field_60923,keep); // last step: nothing above may leave vanilla's list half-edited
            plan=new Plan(state,keep,taken,result,regionSlices,name,serial);
            plansBuilt++;
            lastRegions=regions.size();
            lastTaken=result.taken();
            lastVanilla=keep.size();
            regionsCulled+=result.culled();
            lastRegionList=regions;
        } catch (Throwable t) {
            plan=null;
            fail("planning failed: "+t);
        }
    }

    private static void ensureDrawBuffers(int n) {
        if (counts==null||counts.capacity()<n) {
            int cap=Math.max(n,4096);
            counts=ByteBuffer.allocateDirect(cap*4).order(ByteOrder.nativeOrder()).asIntBuffer();
            bases=ByteBuffer.allocateDirect(cap*4).order(ByteOrder.nativeOrder()).asIntBuffer();
            offsets=PointerBuffer.allocateDirect(Math.min(cap,TerrainBatch.LIMIT)); // all zero: firstIndex 0
        }
        counts.clear();
        bases.clear();
    }

    private static void pollFences() {
        while (!FENCES.isEmpty()&&FENCES.peekFirst().fence().awaitCompletion(0L)) {
            Fence f=FENCES.removeFirst();
            arena.complete(f.serial());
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
        try {
            for (Fence f:FENCES) f.fence().close();
            FENCES.clear();
            MIRRORS.clear();
            arenaBuffer.close();
        } catch (RuntimeException ignored) {
        } finally {
            arenaBuffer=null;
            arena=null;
        }
    }

    // ---- draw (wraps SectionRenderState.renderSection's drawMultipleIndexed) ----
    @FunctionalInterface
    public interface Vanilla { void draw(Collection<?> objects); }

    /**
     * Inside vanilla's drawMultipleIndexed for one layer list. Draws vanilla's list, then (SOLID list of the planned
     * state only) the region runs on the same pass. On any problem the taken objects are drawn by vanilla instead.
     */
    public static void draw(class_11532 state, RenderPass pass, Collection<?> objects, GpuBuffer indices,
                            VertexFormat.class_5595 type, Vanilla vanilla) {
        Plan p=plan;
        if (p==null||p.state!=state||objects!=p.list) {
            if (!drawHookSeen&&state!=null&&objects==state.comp_4402().get(class_11515.field_60923)) drawHookSeen=true;
            vanilla.draw(objects);
            return;
        }
        vanilla.draw(objects);
        p.executed=true;
        // Any failure (refused setup, GL error, reflection) redraws the taken sections with vanilla this same frame.
        if (!VesperTerrainPlan.drawOrFallback(()->p.serial==serial&&failure==null&&submit(p,pass,indices,type),
                ()->{ frameFallbacks++; vanilla.draw(p.taken); }))
            return;
        plansExecuted++;
        sectionsTaken+=p.result.taken();
        vanillaSolidDraws+=p.list.size();
    }

    private static boolean submit(Plan p, RenderPass pass, GpuBuffer indices, VertexFormat.class_5595 type) {
        var r=p.result;
        if (r.runs().isEmpty()) return true; // everything taken was culled by the visibility callback
        if (indices==null||type==null||arenaBuffer==null||p.uniform==null) return false;
        if (!(pass instanceof class_10866 impl)) return false;
        boolean check=plansExecuted<GL_CHECK_FRAMES;
        try {
            var compiled=(class_10867)Gl.PIPELINE.invoke(impl);
            // Wireframe debug or another mod swapped the pipeline: leave this frame to vanilla.
            if (compiled==null||compiled.comp_3801()!=solidPipeline()) return false;
            if (compiled.comp_3801().getVertexFormatMode()!=VertexFormat.class_5596.field_27382) return false;
            VertexFormat vertexFormat=compiled.comp_3801().getVertexFormat();
            if (vertexFormat!=format) return false;
            var encoder=(class_10860)Gl.ENCODER.invoke(impl);
            Object manager=Gl.VERTEX_MANAGER.invoke(Gl.BACKEND.invoke(encoder));
            if (manager==null) return false;
            var arenaGl=(class_10859)arenaBuffer;
            int glType=type==VertexFormat.class_5595.field_27372?GL11C.GL_UNSIGNED_SHORT:GL11C.GL_UNSIGNED_INT;
            int indexBuffer=(int)Gl.BUFFER_ID.invoke((class_10859)indices);
            counts.clear(); counts.put(r.counts()).flip();
            bases.clear(); bases.put(r.bases()).flip();
            pass.setVertexBuffer(0,arenaBuffer);
            pass.setIndexBuffer(indices,type);
            int draws=VesperTerrainPlan.submit(r,new VesperTerrainPlan.Gpu() {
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
            },check);
            if (check) glChecks++;
            // Counted only once every run was issued and (while checking) GL reported no error.
            multiDraws+=draws;
            regionsDrawn+=r.regions().size();
            return true;
        } catch (VesperTerrainPlan.SubmitFailure f) {
            if (check) glChecks++;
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
        // Every taken section would have been one vanilla draw; drawsSubmitted is what Vesper issued instead.
        entry.addProperty("drawsSubmitted",multiDraws);
        entry.addProperty("vanillaDrawsReplaced",sectionsTaken);
        entry.addProperty("vanillaSolidDrawsKept",vanillaSolidDraws);
        entry.addProperty("sectionsLastFrame",lastTaken);
        entry.addProperty("vanillaLastFrame",lastVanilla);
        entry.addProperty("uploads",uploads);
        entry.addProperty("uploadBytes",uploadBytes);
        entry.addProperty("uploadsSkipped",uploadsSkipped);
        entry.addProperty("offThreadUploads",offThreadUploads);
        entry.addProperty("arenaFull",arenaFull);
        entry.addProperty("arenaMb",Math.max(16,Math.min(1024,Long.getLong(ARENA_MB_KEY,256L))));
        entry.addProperty("peakMirrors",peakLive);
        entry.addProperty("retired",retired);
        entry.addProperty("rejectedFade",rejectedFade);
        entry.addProperty("rejectedShape",rejectedShape);
        entry.addProperty("rejectedOffset",rejectedOffset);
        entry.addProperty("noMirror",noMirror);
        entry.addProperty("planSkips",planSkips);
        entry.addProperty("fallbacks",frameFallbacks+(failure==null?0:1));
        entry.addProperty("glChecks",glChecks);
        entry.addProperty("drawHookSeen",drawHookSeen);
        if (failure!=null) {
            entry.addProperty("failure",failure);
            return new Modules.State(false,"fell back to vanilla: "+failure);
        }
        if (!drawHookSeen) return new Modules.State(false,"awaiting solid draw hook");
        if (uploads==0) return new Modules.State(false,"awaiting solid uploads");
        if (plansExecuted==0||multiDraws==0) return new Modules.State(false,"no region draws submitted");
        return state;
    }
}
