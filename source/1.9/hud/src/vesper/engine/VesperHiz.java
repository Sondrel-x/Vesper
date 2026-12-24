package vesper.engine;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.textures.GpuTexture;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.*;
import net.minecraft.class_10868;
import net.minecraft.class_11282;
import net.minecraft.class_11531;
import net.minecraft.class_276;
import net.minecraft.class_631;
import net.minecraft.class_761;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;

/**
 * M17 increment 1: hierarchical-Z occlusion for the Vesper terrain path (STANDALONE, off by default).
 *
 * Right after the OPAQUE block-layer group of a frame is drawn (SectionRenderState.renderSection RETURN), a GL 4.3
 * compute shader reduces that frame's main depth buffer (solid + cutout terrain only: entities and translucency come
 * later) to T x T tiles of max/min depth in a shader storage buffer, fenced. A few frames later, when the fence has
 * signalled, the tiles are read back and the rest of the pyramid is built on the CPU (VesperHizCull.Pyramid). During
 * vesperterrain's planning the region visibility callback (VesperTerrain.setVisibility) tests each frustum-visible region
 * AABB against the newest pyramid, reprojected with the exact view that produced it (projection captured where
 * GameRenderer writes it, block-layer rotation and camera from renderBlockLayers). Camera travel, block changes and
 * fading sections since that depth frame are handled by VesperHizCull's guards. No GL 4.3 = module off.
 *
 * A region the callback rejects is taken out of vanilla's list and never submitted by either path (stage-1 multi-draw
 * or MDI), for the solid, cutout and translucent layers alike: hidden regions cost neither CPU submission nor GPU work.
 *
 * The world -> clip mapping is verified in game, not assumed: the section ModelView vanilla writes and the camera term
 * vesperterrain's region uniforms carry must reproduce P*R*(p - camera) (VesperHizCull.transformMatches) before any
 * region is culled; a mismatch switches the module off for the session.
 *
 * World replacement, renderer reload and chunk unload bump the depth Epoch: the current pyramid and every pending
 * readback from before are discarded, and (like a block change) guards cover the keep window while stale meshes clear.
 *
 * Every raw GL binding touched by the build/readback (program, active texture unit, its 2D texture and sampler, SSBO
 * generic binding and indexed binding 0 including its range offset and size) is saved and restored, so Blaze3D's
 * cached GL state stays true and another renderer's ranged binding survives. Render thread only.
 */
public final class VesperHiz {
    private VesperHiz(){}
    public static final String ID=VesperHizCull.ID;
    static final int UNIT=15, RING=3, MAX_FADING=512, MAX_PENDING_FRAMES=16, MAX_CHANGES=1024;
    /** Recorded block changes stay as guards this long (async re-meshing may lag the change by several frames). */
    static final long KEEP_NS=3_000_000_000L;
    static final int KEEP_FRAMES=180;
    /** Marker in the merged handler name of the block-change hook (proves the guard's hook applied). */
    static final String CHANGE_HANDLER="vesperhiz$changed";
    /** Markers of the depth invalidation hooks (world replacement, renderer reload, chunk unload). */
    static final String WORLD_HANDLER="vesperhiz$world", RELOAD_HANDLER="vesperhiz$reload", UNLOAD_HANDLER="vesperhiz$unloaded",
            CHUNK_DATA_HANDLER="vesperhiz$chunkdata", DISTANCE_HANDLER="vesperhiz$distance";

    // ---- counters (vesper-engine.json) ----
    static long frames, regionsTested, regionsHizCulled, falseCullGuardHits, regionsUntested, pyramidsBuilt, pyramidsRead,
            pyramidsDropped, buildSkips, framesWithPyramid, framesWithoutPyramid, changedBlocks, changeOverflows,
            fadingBoxes, transformChecks, glChecks, pyramidNanos, invalidations, chunkUnloads, staleReadbacks;
    static int lastTile, lastGridW, lastGridH;
    static volatile String failure;
    static boolean installed, projectionSeen, depthHookSeen, transformVerified, gl43;

    // ---- render-thread state ----
    private static final class Slot {
        int buffer;
        long capacity, fence, serial, generation;
        boolean pending;
        int screenW, screenH, tile, gw, gh;
        double[] pv;
        double camX, camY, camZ;
        List<double[]> fading=List.of();
        boolean fadingOverflow;
    }
    private record Change(long nanos, long frame, double[] box) {}
    private static final Slot[] ring=new Slot[RING];
    static { for (int i=0; i<RING; i++) ring[i]=new Slot(); }
    private static final ArrayDeque<Change> changes=new ArrayDeque<>();
    /** Everything stays guarded: lost changes (overflow, off-thread), world replacement, off-thread invalidation. */
    private static final VesperHizCull.Quiet quiet=new VesperHizCull.Quiet(KEEP_NS,KEEP_FRAMES);
    /** Set by an invalidation requested off the render thread; applied at the next frame start. */
    private static volatile boolean invalidateRequested;
    private static final VesperHizCull.Epoch epoch=new VesperHizCull.Epoch();
    private static long frameGeneration;
    private static volatile Thread renderThread;
    private static int program, infoLocation, sampler;
    private static boolean released;
    private static FloatBuffer readBuffer;
    private static float[] projection;
    // This frame (set at renderBlockLayers HEAD, read by the region callback during the same call's planning).
    private static double cameraX, cameraY, cameraZ, eyeX, eyeY, eyeZ;
    private static double[] framePv;
    private static boolean frameReady, capturing;
    private static List<double[]> changedNow=List.of();
    private static boolean changeOverflowNow;
    private static List<double[]> frameFading=new ArrayList<>();
    private static boolean frameFadingOverflow;
    private static long builtFrame=-1;
    private static VesperHizCull.Frame current;
    // Previous frame's transform inputs, verified against the region list vesperterrain built from that frame.
    private static double[] frameRot, frameMv;
    private static double prevCamX, prevCamY, prevCamZ;
    private static List<VesperTerrainPlan.Region> seenRegions=List.of();

    static void fail(String why) {
        if (failure==null) {
            failure=why;
            current=null;
            System.err.println("Vesper engine: vesperhiz off: "+why);
        }
    }

    private static double[] toDouble(Matrix4fc m) {
        float[] f=m.get(new float[16]);
        double[] d=new double[16];
        for (int i=0; i<16; i++) d[i]=f[i];
        return d;
    }

    // ---- projection (GameRenderer.renderWorld writes the world projection) ----
    public static void projection(Matrix4f m) {
        if (failure!=null||m==null) return;
        projection=m.get(new float[16]);
        projectionSeen=true;
    }

    // ---- block changes (WorldRenderer.updateBlock HEAD) ----
    public static void blockChanged(int x, int y, int z) {
        if (failure!=null) return;
        if (Thread.currentThread()!=renderThread) { quiet.request(); changeOverflows++; return; }
        changedBlocks++;
        if (changes.size()>=MAX_CHANGES) { quiet.request(); changeOverflows++; return; }
        changes.addLast(new Change(System.nanoTime(),frames,new double[]{x,y,z,x+1,y+1,z+1}));
    }

    // ---- depth invalidation (WorldRenderer.setWorld / reload, ClientChunkManager.unload) ----
    /** World replaced or renderer reloaded: no old depth, pending readback or recorded change applies any more. */
    public static void worldChanged() {
        if (failure!=null) return;
        if (Thread.currentThread()!=renderThread) { requestInvalidate(); return; }
        changes.clear();
        invalidate(true);
    }

    /** A client chunk was dropped: its blocks vanish without per-block notifications. */
    public static void chunkUnloaded(int cx, int cz) {
        if (failure!=null) return;
        chunkUnloads++;
        if (Thread.currentThread()!=renderThread) { requestInvalidate(); return; }
        invalidate(false);
        // The unloaded sections' meshes may still be drawn (and so in newer depth) until they are cleared.
        if (changes.size()>=MAX_CHANGES) { quiet.request(); changeOverflows++; return; }
        changes.addLast(new Change(System.nanoTime(),frames,VesperHizCull.chunkColumn(cx,cz)));
    }

    private static void requestInvalidate() { invalidateRequested=true; }

    /**
     * Render thread: discard the pyramid and (via the generation) every readback in flight. guardAll: also guard
     * everything for the keep window (world replacement / unknown scope); a chunk unload guards only its column.
     */
    private static void invalidate(boolean guardAll) {
        epoch.invalidate();
        invalidations++;
        current=null;
        frameReady=false;
        if (guardAll) quiet.request();
    }

    // ---- frame start (WorldRenderer.renderBlockLayers HEAD) ----
    public static void beginBlockLayers(Matrix4fc matrix, double x, double y, double z) {
        renderThread=Thread.currentThread();
        if (failure!=null) { release(); return; }
        frameReady=false;
        capturing=false;
        try {
            frames++;
            if (invalidateRequested) { invalidateRequested=false; invalidate(true); }
            frameGeneration=epoch.stamp();
            if (!installed&&!install()) return;
            // vesperterrain's failure is final: no one asks about regions any more, so stop building pyramids.
            if (!VesperTerrain.active()) { fail("vesperterrain stopped"); return; }
            cameraX=x; cameraY=y; cameraZ=z;
            verify();
            if (failure!=null) return;
            prevCamX=x; prevCamY=y; prevCamZ=z;
            frameRot=toDouble(matrix);
            frameMv=null;
            framePv=null;
            if (projection!=null) {
                double[] p=new double[16];
                for (int i=0; i<16; i++) p[i]=projection[i];
                double[] pv=VesperHizCull.mul(p,frameRot);
                double[] eye=VesperHizCull.eyeOffset(pv);
                double[] model=VesperHizCull.depthModel(pv);
                if (model!=null&&!VesperHizCull.glDepthConvention(model)) {
                    fail("unexpected depth convention (implied near plane "+VesperHizCull.impliedNear(model)+")");
                    return;
                }
                if (model!=null&&eye!=null) {
                    framePv=pv;
                    eyeX=x+eye[0]; eyeY=y+eye[1]; eyeZ=z+eye[2];
                }
            }
            poll();
            if (failure!=null) return;
            long now=System.nanoTime();
            while (!changes.isEmpty()) {
                Change c=changes.peekFirst();
                if (VesperHizCull.retained(c.nanos(),c.frame(),now,frames,KEEP_NS,KEEP_FRAMES)) break;
                changes.removeFirst();
            }
            List<double[]> boxes=new ArrayList<>(changes.size());
            for (Change c:changes) boxes.add(c.box());
            changedNow=boxes;
            changeOverflowNow=quiet.active(now,frames);
            frameFading=new ArrayList<>();
            frameFadingOverflow=false;
            capturing=true;
            frameReady=framePv!=null;
            if (frameReady&&current!=null) framesWithPyramid++;
            else framesWithoutPyramid++;
        } catch (Throwable t) {
            frameReady=false;
            fail("frame setup failed: "+t);
        }
    }

    /** First frame on the render thread: capabilities, guard hook, then register the region callback. */
    private static boolean install() {
        if (!VesperTerrain.active()) return false;
        gl43=GL.getCapabilities().OpenGL43;
        if (!gl43) { fail("OpenGL 4.3 compute shaders unavailable (HiZ off)"); return false; }
        for (String handler:new String[]{CHANGE_HANDLER,WORLD_HANDLER,RELOAD_HANDLER})
            if (!merged(class_761.class,handler)) { fail(handler+" hook not applied (guard unavailable)"); return false; }
        for (String handler:new String[]{UNLOAD_HANDLER,CHUNK_DATA_HANDLER,DISTANCE_HANDLER})
            if (!merged(class_631.class,handler)) { fail(handler+" hook not applied (guard unavailable)"); return false; }
        VesperTerrain.setVisibility(VesperHiz::visible);
        installed=true;
        return true;
    }

    private static boolean merged(Class<?> target, String handler) {
        for (var m:target.getDeclaredMethods()) if (m.getName().contains(handler)) return true;
        return false;
    }

    /**
     * When vesperterrain built a new region list in the previous frame's plan, its camera term K must agree with that
     * frame's section ModelView and camera (P*R*(p - camera) is what the shader computes).
     */
    private static void verify() {
        List<VesperTerrainPlan.Region> regions=VesperTerrain.lastRegions();
        if (regions==seenRegions) return; // List.copyOf per plan: a new instance = built by the previous frame's plan
        seenRegions=regions;
        // frameRot/frameMv/prevCam* still hold the previous frame here (frameRot is replaced right after this call).
        if (regions.isEmpty()||frameMv==null||frameRot==null) return;
        var r=regions.get(0);
        long[] k=VesperHizCull.cameraTerm(r.minX(),r.minY(),r.minZ(),r.x(),r.y(),r.z());
        transformChecks++;
        if (VesperHizCull.transformMatches(frameRot,frameMv,prevCamX,prevCamY,prevCamZ,k[0],k[1],k[2]))
            transformVerified=true;
        else fail("section transform does not match projection*rotation*(position-camera)");
    }

    // ---- section uniforms (DynamicUniforms.writeChunkSections RETURN): ModelView + fading sections ----
    public static void chunkSections(class_11282.class_12294[] values) {
        if (!capturing||failure!=null) return;
        capturing=false; // vanilla's write is the first one after renderBlockLayers HEAD
        try {
            if (values==null) return;
            if (values.length>0&&values[0]!=null) frameMv=toDouble(values[0].comp_5182());
            for (var v:values) {
                if (v==null||v.comp_5186()==1.0f) continue;
                if (frameFading.size()>=MAX_FADING) { frameFadingOverflow=true; break; }
                // x = section origin - K with K within one block of the camera: widen by a block each side.
                double fx=v.comp_5183()+cameraX, fy=v.comp_5184()+cameraY, fz=v.comp_5185()+cameraZ;
                frameFading.add(new double[]{Math.floor(fx)-1,Math.floor(fy)-1,Math.floor(fz)-1,
                        Math.ceil(fx)+17,Math.ceil(fy)+17,Math.ceil(fz)+17});
                fadingBoxes++;
            }
        } catch (RuntimeException|LinkageError e) {
            fail("section uniform capture failed: "+e);
        }
    }

    public static void endBlockLayers() { capturing=false; }

    // ---- region callback (vesperterrain planning, after its frustum test) ----
    static boolean visible(int x0, int y0, int z0, int x1, int y1, int z1) {
        VesperHizCull.Frame f=current;
        if (failure!=null||!epoch.usable(f)||!epoch.accepts(frameGeneration)||!frameReady||!transformVerified) {
            regionsUntested++;
            return true;
        }
        try {
            regionsTested++;
            int r=VesperHizCull.test(f,frames,eyeX,eyeY,eyeZ,changedNow,changeOverflowNow,x0,y0,z0,x1,y1,z1);
            if (r==VesperHizCull.CULLED) { regionsHizCulled++; return false; }
            if (r==VesperHizCull.GUARDED) falseCullGuardHits++;
            return true;
        } catch (RuntimeException e) {
            fail("region test failed: "+e);
            return true;
        }
    }

    // ---- depth pyramid (SectionRenderState.renderSection RETURN) ----
    public static void afterGroup(class_11531 group) {
        if (failure!=null||group!=class_11531.field_61022) return;
        depthHookSeen=true;
        if (!installed||!frameReady||builtFrame==frames||!epoch.accepts(frameGeneration)) return;
        builtFrame=frames;
        long t0=System.nanoTime();
        try {
            build(group);
        } catch (Throwable t) {
            fail("pyramid build failed: "+t);
        }
        pyramidNanos+=System.nanoTime()-t0;
    }

    private static void build(class_11531 group) {
        class_276 framebuffer=group.method_72168();
        GpuTexture depth=framebuffer==null?null:framebuffer.method_30278();
        if (!(depth instanceof class_10868 texture)) { buildSkips++; return; }
        int width=depth.getWidth(0), height=depth.getHeight(0);
        if (width<=0||height<=0) { buildSkips++; return; }
        Slot slot=null;
        for (Slot s:ring) if (!s.pending) { slot=s; break; }
        if (slot==null) { pyramidsDropped++; return; }
        if (!ensureProgram()) return;
        int tile=VesperHizCull.tileSize(width), gw=VesperHizCull.grid(width,tile), gh=VesperHizCull.grid(height,tile);
        long bytes=(long)gw*gh*8;
        // Checked on every build: a refused resize or dispatch leaves an earlier frame's tiles in the slot, which must
        // never be read back under this frame's view.
        VesperHizCull.drainErrors(GL11C::glGetError);
        int prevProgram=GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        int prevActive=GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        int prevSsbo=GL11C.glGetInteger(GL43C.GL_SHADER_STORAGE_BUFFER_BINDING);
        int prevSsbo0=GL30C.glGetIntegeri(GL43C.GL_SHADER_STORAGE_BUFFER_BINDING,0);
        // A glBindBufferRange binding reports its offset and size; glBindBufferBase reports 0 / 0.
        long prevSsbo0Start=GL32C.glGetInteger64i(GL43C.GL_SHADER_STORAGE_BUFFER_START,0);
        long prevSsbo0Size=GL32C.glGetInteger64i(GL43C.GL_SHADER_STORAGE_BUFFER_SIZE,0);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0+UNIT);
        int prevTexture=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int prevSampler=GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
        long fence=0;
        try {
            if (slot.buffer==0) slot.buffer=GL15C.glGenBuffers();
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER,slot.buffer);
            if (slot.capacity<bytes) {
                slot.capacity=0; // the old store is gone; the new one counts only once GL accepted it
                int refused=VesperHizCull.checked(GL11C::glGetError,
                        ()->GL15C.glBufferData(GL43C.GL_SHADER_STORAGE_BUFFER,bytes,GL15C.GL_STREAM_READ));
                if (refused!=GL11C.GL_NO_ERROR) {
                    fail("GL error 0x"+Integer.toHexString(refused)+" allocating the depth pyramid buffer");
                    return;
                }
                slot.capacity=bytes;
            }
            GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER,0,slot.buffer);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,texture.method_68427());
            GL33C.glBindSampler(UNIT,sampler);
            GL20C.glUseProgram(program);
            GL20C.glUniform4i(infoLocation,width,height,tile/8,gw);
            GL43C.glDispatchCompute(gw,gh,1);
            GL42C.glMemoryBarrier(GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);
            fence=GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE,0);
        } finally {
            GL20C.glUseProgram(prevProgram);
            GL33C.glBindSampler(UNIT,prevSampler);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,prevTexture);
            GL13C.glActiveTexture(prevActive);
            restoreIndexed(prevSsbo0,prevSsbo0Start,prevSsbo0Size);
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER,prevSsbo);
        }
        glChecks++;
        int error=GL11C.glGetError();
        if (error!=GL11C.GL_NO_ERROR) {
            if (fence!=0) GL32C.glDeleteSync(fence);
            fail("GL error 0x"+Integer.toHexString(error)+" building the depth pyramid");
            return;
        }
        if (fence==0) { fail("depth pyramid fence unavailable"); return; }
        slot.fence=fence;
        slot.pending=true;
        slot.serial=frames;
        slot.generation=frameGeneration;
        slot.screenW=width; slot.screenH=height; slot.tile=tile; slot.gw=gw; slot.gh=gh;
        slot.pv=framePv.clone();
        slot.camX=cameraX; slot.camY=cameraY; slot.camZ=cameraZ;
        slot.fading=List.copyOf(frameFading);
        slot.fadingOverflow=frameFadingOverflow;
        pyramidsBuilt++;
        lastTile=tile; lastGridW=gw; lastGridH=gh;
    }

    /** Indexed SSBO binding 0 exactly as found: a ranged binding keeps its offset and size (VesperHizCull.rangedRestore). */
    private static void restoreIndexed(int buffer, long start, long size) {
        if (VesperHizCull.rangedRestore(buffer,size))
            GL30C.glBindBufferRange(GL43C.GL_SHADER_STORAGE_BUFFER,0,buffer,start,size);
        else GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER,0,buffer);
    }

    /** Signalled slots: read the newest one back into the current frame, free them all. */
    private static void poll() {
        Slot newest=null;
        boolean[] release=new boolean[RING];
        for (int i=0; i<RING; i++) {
            Slot s=ring[i];
            if (!s.pending) continue;
            int r=GL32C.glClientWaitSync(s.fence,0,0L);
            if (r==GL32C.GL_WAIT_FAILED) { fail("depth pyramid fence wait failed"); return; }
            boolean done=r==GL32C.GL_ALREADY_SIGNALED||r==GL32C.GL_CONDITION_SATISFIED;
            if (done) {
                release[i]=true;
                // Captured before a world change / chunk unload: never read back.
                if (!epoch.accepts(s.generation)) staleReadbacks++;
                else if (newest==null||s.serial>newest.serial) newest=s;
            } else if (frames-s.serial>MAX_PENDING_FRAMES) {
                // Never signalled in time: give the slot back (GL orders the next dispatch after the old one).
                release[i]=true;
                pyramidsDropped++;
            }
        }
        long t0=System.nanoTime();
        try {
            if (newest!=null&&(!epoch.usable(current)||newest.serial>current.serial)) read(newest);
        } finally {
            for (int i=0; i<RING; i++) {
                if (!release[i]) continue;
                GL32C.glDeleteSync(ring[i].fence);
                ring[i].fence=0;
                ring[i].pending=false;
            }
            if (newest!=null) pyramidNanos+=System.nanoTime()-t0;
        }
    }

    private static void read(Slot s) {
        int n=s.gw*s.gh;
        if (readBuffer==null||readBuffer.capacity()<n*2)
            readBuffer=ByteBuffer.allocateDirect(Math.max(n*2,1<<16)*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        readBuffer.clear().limit(n*2);
        int prev=GL11C.glGetInteger(GL43C.GL_SHADER_STORAGE_BUFFER_BINDING), error;
        try {
            error=VesperHizCull.checked(GL11C::glGetError,()->{
                GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER,s.buffer);
                GL15C.glGetBufferSubData(GL43C.GL_SHADER_STORAGE_BUFFER,0L,readBuffer);
            });
        } finally {
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER,prev);
        }
        // A failed copy leaves the previous readback in readBuffer: old depth that must not get this slot's view.
        if (error!=GL11C.GL_NO_ERROR) {
            fail("GL error 0x"+Integer.toHexString(error)+" reading back the depth pyramid");
            return;
        }
        float[] max=new float[n], min=new float[n];
        for (int i=0; i<n; i++) { max[i]=readBuffer.get(2*i); min[i]=readBuffer.get(2*i+1); }
        var pyramid=new VesperHizCull.Pyramid(s.screenW,s.screenH,s.tile,s.gw,s.gh,max,min);
        current=new VesperHizCull.Frame(pyramid,s.pv,s.camX,s.camY,s.camZ,s.serial,s.generation,s.fading,s.fadingOverflow);
        pyramidsRead++;
    }

    private static final String SHADER="""
            #version 430
            layout(local_size_x=8, local_size_y=8) in;
            layout(binding=%d) uniform sampler2D depthTex;
            layout(std430, binding=0) writeonly buffer Tiles { vec2 tiles[]; };
            // x,y = depth size in pixels, z = pixels per thread per axis (tile = 8*z), w = tiles per row
            uniform ivec4 info;
            shared float smax[64];
            shared float smin[64];
            void main() {
                ivec2 tile=ivec2(gl_WorkGroupID.xy);
                ivec2 l=ivec2(gl_LocalInvocationID.xy);
                int k=info.z;
                float mx=0.0, mn=1.0;
                for (int j=0; j<k; j++) for (int i=0; i<k; i++) {
                    ivec2 p=tile*(8*k)+ivec2(i*8+l.x, j*8+l.y);
                    if (p.x<info.x && p.y<info.y) {
                        float d=texelFetch(depthTex,p,0).r;
                        mx=max(mx,d);
                        mn=min(mn,d);
                    }
                }
                uint idx=gl_LocalInvocationIndex;
                smax[idx]=mx;
                smin[idx]=mn;
                barrier();
                for (uint s=32u; s>0u; s>>=1u) {
                    if (idx<s) {
                        smax[idx]=max(smax[idx],smax[idx+s]);
                        smin[idx]=min(smin[idx],smin[idx+s]);
                    }
                    barrier();
                }
                if (idx==0u) tiles[tile.y*info.w+tile.x]=vec2(smax[0],smin[0]);
            }
            """.formatted(UNIT);

    /** Compiles the reduction shader once; any failure switches the module off (fallback = vanilla culling only). */
    private static boolean ensureProgram() {
        if (program!=0) return true;
        int shader=GL20C.glCreateShader(GL43C.GL_COMPUTE_SHADER);
        if (shader==0) { fail("compute shader unavailable"); return false; }
        GL20C.glShaderSource(shader,SHADER);
        GL20C.glCompileShader(shader);
        if (GL20C.glGetShaderi(shader,GL20C.GL_COMPILE_STATUS)==GL11C.GL_FALSE) {
            String log=GL20C.glGetShaderInfoLog(shader);
            GL20C.glDeleteShader(shader);
            fail("compute shader did not compile: "+log.strip());
            return false;
        }
        int p=GL20C.glCreateProgram();
        GL20C.glAttachShader(p,shader);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(shader);
        if (GL20C.glGetProgrami(p,GL20C.GL_LINK_STATUS)==GL11C.GL_FALSE) {
            String log=GL20C.glGetProgramInfoLog(p);
            GL20C.glDeleteProgram(p);
            fail("compute program did not link: "+log.strip());
            return false;
        }
        int location=GL20C.glGetUniformLocation(p,"info");
        if (location<0) { GL20C.glDeleteProgram(p); fail("compute program has no info uniform"); return false; }
        int s=GL33C.glGenSamplers();
        GL33C.glSamplerParameteri(s,GL11C.GL_TEXTURE_MIN_FILTER,GL11C.GL_NEAREST);
        GL33C.glSamplerParameteri(s,GL11C.GL_TEXTURE_MAG_FILTER,GL11C.GL_NEAREST);
        GL33C.glSamplerParameteri(s,GL14C.GL_TEXTURE_COMPARE_MODE,GL11C.GL_NONE);
        program=p;
        infoLocation=location;
        sampler=s;
        return true;
    }

    /**
     * Render thread, at the first frame start after a failure: frees the fences, tile buffers, program and sampler once.
     * Nothing uses them again (every entry point returns while failure is set) and no binding of ours is left in place.
     */
    private static void release() {
        if (released) return;
        released=true;
        changes.clear();
        readBuffer=null;
        try {
            for (Slot s:ring) {
                if (s.fence!=0) { GL32C.glDeleteSync(s.fence); s.fence=0; }
                s.pending=false;
                if (s.buffer!=0) { GL15C.glDeleteBuffers(s.buffer); s.buffer=0; s.capacity=0; }
            }
            if (program!=0) { GL20C.glDeleteProgram(program); program=0; }
            if (sampler!=0) { GL33C.glDeleteSamplers(sampler); sampler=0; }
        } catch (RuntimeException|LinkageError e) {
            System.err.println("Vesper engine: vesperhiz release failed: "+e);
        }
    }

    // ---- report ----
    static Modules.State report(JsonObject entry, Modules.State state) {
        entry.addProperty("frames",frames);
        // Region AABBs vesperterrain asked about (after its frustum test) that were tested against a pyramid.
        entry.addProperty("regionsTested",regionsTested);
        entry.addProperty("regionsHizCulled",regionsHizCulled);
        // The pyramid alone would have culled these; a disocclusion guard (camera travel, near camera, changed block,
        // fading section, age) kept them visible.
        entry.addProperty("falseCullGuardHits",falseCullGuardHits);
        entry.addProperty("regionsUntested",regionsUntested);
        // CPU ms per read-back pyramid: dispatch submission + readback copy + upper levels (GPU time not included).
        entry.addProperty("pyramidMs",pyramidsRead==0?0.0:pyramidNanos/1e6/pyramidsRead);
        entry.addProperty("pyramidMsTotal",pyramidNanos/1e6);
        entry.addProperty("pyramidsBuilt",pyramidsBuilt);
        entry.addProperty("pyramidsRead",pyramidsRead);
        entry.addProperty("pyramidsDropped",pyramidsDropped);
        entry.addProperty("buildSkips",buildSkips);
        entry.addProperty("framesWithPyramid",framesWithPyramid);
        entry.addProperty("framesWithoutPyramid",framesWithoutPyramid);
        entry.addProperty("tilePx",lastTile);
        entry.addProperty("gridW",lastGridW);
        entry.addProperty("gridH",lastGridH);
        entry.addProperty("changedBlocks",changedBlocks);
        entry.addProperty("changeOverflows",changeOverflows);
        entry.addProperty("fadingBoxes",fadingBoxes);
        // Depth generations discarded (world change / reload / chunk unload) and readbacks dropped as stale.
        entry.addProperty("invalidations",invalidations);
        entry.addProperty("chunkUnloads",chunkUnloads);
        entry.addProperty("staleReadbacks",staleReadbacks);
        entry.addProperty("transformChecks",transformChecks);
        entry.addProperty("transformVerified",transformVerified);
        entry.addProperty("projectionSeen",projectionSeen);
        entry.addProperty("depthHookSeen",depthHookSeen);
        entry.addProperty("gl43",gl43);
        entry.addProperty("glChecks",glChecks);
        if (failure!=null) {
            entry.addProperty("failure",failure);
            return new Modules.State(false,"fell back to no occlusion culling: "+failure);
        }
        if (!VesperTerrain.active()) return new Modules.State(false,"vesperterrain not active");
        if (!installed) return new Modules.State(false,"awaiting first block-layer frame");
        if (!projectionSeen) return new Modules.State(false,"awaiting projection hook");
        if (!depthHookSeen) return new Modules.State(false,"awaiting opaque depth hook");
        if (pyramidsRead==0) return new Modules.State(false,"no depth pyramid read back");
        if (!transformVerified) return new Modules.State(false,"section transform not verified");
        if (regionsTested==0) return new Modules.State(false,"no regions tested");
        return state;
    }
}
