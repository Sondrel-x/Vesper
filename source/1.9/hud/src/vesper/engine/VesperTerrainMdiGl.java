package vesper.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL40C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GL44C;

/**
 * GL side of VesperTerrainMdi: one draw-indirect buffer per opaque layer, created with raw GL (Blaze3D has no indirect
 * buffer usage). It is only ever bound to GL_DRAW_INDIRECT_BUFFER, a target Blaze3D never binds or caches, and that
 * binding is reset to 0 after each layer, so Blaze3D's own buffer bookkeeping is never disturbed.
 *
 * PERSISTENT (GL 4.4 / ARB_buffer_storage): immutable storage of RING segments, mapped once (write, persistent,
 * coherent). A rebuild writes the next segment whose fence signaled; the fence of the segment being left is inserted at
 * that moment, after every earlier command that read it. No free segment: that layer-frame is drawn by stage 1.
 * ORPHAN: one segment; a rebuild re-specifies the store (glBufferData with no data) before writing it, so the driver
 * hands out fresh memory instead of waiting for the GPU to finish the old commands.
 * Reused commands are never written, so a reuse frame costs no buffer traffic in either mode. Render thread only.
 */
final class VesperTerrainMdiGl {
    private VesperTerrainMdiGl(){}
    private static final int CHECK_FRAMES=240;

    private static final class Layer {
        int buffer, capacity; // capacity: commands per segment
        int ring=1;
        ByteBuffer mapped;    // PERSISTENT only
        final long[] fences=new long[VesperTerrainMdi.RING];
        long generation;
        final VesperTerrainMdi.Cache cache=new VesperTerrainMdi.Cache();
    }
    private static final Layer[] LAYERS=new Layer[VesperTerrainMdi.LAYERS];
    private static VesperTerrainMdi.Mode mode;
    private static ByteBuffer scratch;
    private static long generations;

    /**
     * Draws one opaque layer's regions with MDI. Returns the number of MDI calls, or -1 when nothing was drawn and
     * the caller must submit the layer with stage 1's multi-draw (switch off, unsupported, ring busy, failure).
     * Called from VesperTerrain.submit after its stage-1 Gpu (uniforms, setup, VAO, index buffer) was built.
     */
    static int submit(int layer, VesperTerrainPlan.Result r, VesperTerrainPlan.Gpu base, int glType, boolean check) {
        if (!VesperTerrainMdi.ON) return -1;
        if (VesperTerrainMdi.failure!=null||layer<0||layer>=LAYERS.length) { VesperTerrainMdi.fallbacks++; return -1; }
        Layer L=null;
        try {
            if (mode==null) probe();
            if (mode==VesperTerrainMdi.Mode.NONE) { VesperTerrainMdi.fallbacks++; return -1; }
            int n=r.counts().length;
            L=ensure(layer,n);
            if (L==null) { VesperTerrainMdi.fallbacks++; return -1; }
            int segment;
            if (L.cache.matches(r.counts(),r.bases(),L.generation)) {
                segment=L.cache.segment;
                VesperTerrainMdi.commandsReused++;
            } else {
                segment=write(L,r);
                if (segment<0) { VesperTerrainMdi.fallbacks++; return -1; }
                L.cache.store(r.counts(),r.bases(),segment,L.generation);
                VesperTerrainMdi.commandRebuilds++;
                VesperTerrainMdi.commandsWritten+=n;
            }
            long segmentBase=(long)segment*L.capacity*VesperTerrainMdi.COMMAND_BYTES;
            boolean verify=check||VesperTerrainMdi.layersDrawn<CHECK_FRAMES;
            int buffer=L.buffer;
            int calls=VesperTerrainMdi.submit(r,segmentBase,new VesperTerrainMdi.Gpu() {
                public void clearErrors() { base.clearErrors(); }
                public void uniform(int region) { base.uniform(region); }
                public boolean setup() { return base.setup(); }
                public void bindVertices() { base.bindVertices(); }
                public void bindIndices() { base.bindIndices(); }
                public void bindIndirect() { GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,buffer); }
                public void multiDrawIndirect(long offset, int drawCount) {
                    GL43C.glMultiDrawElementsIndirect(GL11C.GL_TRIANGLES,glType,offset,drawCount,0);
                }
                public void unbindIndirect() { GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,0); }
                public int error() { return base.error(); }
            },verify);
            if (verify) VesperTerrainMdi.glChecks++;
            VesperTerrainMdi.mdiCalls+=calls;
            VesperTerrainMdi.layersDrawn++;
            return calls;
        } catch (VesperTerrainPlan.SubmitFailure f) {
            return failed(L,f.getMessage());
        } catch (RuntimeException|LinkageError e) {
            return failed(L,"MDI draw failed: "+e);
        }
    }

    private static int failed(Layer L, String why) {
        if (L!=null) L.cache.clear();
        VesperTerrainMdi.fallbacks++;
        VesperTerrainMdi.fail(why);
        return -1;
    }

    private static void probe() {
        var caps=GL.getCapabilities();
        mode=VesperTerrainMdi.mode(caps.OpenGL43,caps.GL_ARB_multi_draw_indirect,caps.OpenGL44,caps.GL_ARB_buffer_storage);
        VesperTerrainMdi.mode=mode.name().toLowerCase();
        if (mode==VesperTerrainMdi.Mode.NONE) VesperTerrainMdi.fail("GL 4.3 / ARB_multi_draw_indirect unavailable");
    }

    /** The layer's buffer, (re)created when it cannot hold n commands per segment; null = cannot. */
    private static Layer ensure(int layer, int n) {
        Layer L=LAYERS[layer];
        if (L!=null&&L.buffer!=0&&L.capacity>=n) return L;
        int cap=VesperTerrainMdi.capacityFor(n,L==null?0:L.capacity);
        if (cap<0) return null;
        if (L!=null) { free(L); VesperTerrainMdi.grows++; }
        L=new Layer();
        LAYERS[layer]=L;
        L.capacity=cap;
        L.generation=++generations;
        L.buffer=GL15C.glGenBuffers();
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,L.buffer);
        try {
            if (mode==VesperTerrainMdi.Mode.PERSISTENT) {
                long bytes=(long)cap*VesperTerrainMdi.COMMAND_BYTES*VesperTerrainMdi.RING;
                int flags=GL30C.GL_MAP_WRITE_BIT|GL44C.GL_MAP_PERSISTENT_BIT|GL44C.GL_MAP_COHERENT_BIT;
                GL44C.glBufferStorage(GL40C.GL_DRAW_INDIRECT_BUFFER,bytes,flags);
                ByteBuffer map=GL30C.glMapBufferRange(GL40C.GL_DRAW_INDIRECT_BUFFER,0,bytes,flags);
                if (map!=null) {
                    L.mapped=map.order(ByteOrder.nativeOrder());
                    L.ring=VesperTerrainMdi.RING;
                    return L;
                }
                // Mapping refused: orphaning from now on (an immutable store cannot be re-specified, so start over).
                GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,0);
                GL15C.glDeleteBuffers(L.buffer);
                mode=VesperTerrainMdi.Mode.ORPHAN;
                VesperTerrainMdi.mode="orphan (persistent map refused)";
                L.buffer=GL15C.glGenBuffers();
                GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,L.buffer);
            }
            GL15C.glBufferData(GL40C.GL_DRAW_INDIRECT_BUFFER,(long)cap*VesperTerrainMdi.COMMAND_BYTES,GL15C.GL_STREAM_DRAW);
            L.ring=1;
            return L;
        } finally {
            GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,0);
        }
    }

    /** Encodes r's commands into a segment the GPU is not reading; returns it, or -1 (ring busy / bad plan). */
    private static int write(Layer L, VesperTerrainPlan.Result r) {
        int n=r.counts().length;
        if (L.mapped!=null) {
            int current=L.cache.segment;
            if (current>=0) fence(L,current); // after every command so far that read it
            int next=VesperTerrainMdi.nextSegment(current,L.ring,s->signaled(L,s));
            if (next<0) { VesperTerrainMdi.ringStalls++; return -1; }
            if (L.fences[next]!=0) { GL32C.glDeleteSync(L.fences[next]); L.fences[next]=0; }
            int at=(int)((long)next*L.capacity*VesperTerrainMdi.COMMAND_BYTES);
            return VesperTerrainMdi.encode(r.counts(),r.bases(),L.mapped,at)?next:-1;
        }
        int bytes=n*VesperTerrainMdi.COMMAND_BYTES;
        if (scratch==null||scratch.capacity()<bytes)
            scratch=ByteBuffer.allocateDirect(Math.max(bytes,1<<16)).order(ByteOrder.nativeOrder());
        if (!VesperTerrainMdi.encode(r.counts(),r.bases(),scratch,0)) return -1;
        scratch.limit(bytes).position(0);
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,L.buffer);
        try {
            GL15C.glBufferData(GL40C.GL_DRAW_INDIRECT_BUFFER,(long)L.capacity*VesperTerrainMdi.COMMAND_BYTES,GL15C.GL_STREAM_DRAW);
            GL15C.glBufferSubData(GL40C.GL_DRAW_INDIRECT_BUFFER,0,scratch);
        } finally {
            GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER,0);
            scratch.clear();
        }
        return 0;
    }

    private static void fence(Layer L, int segment) {
        if (L.fences[segment]!=0) GL32C.glDeleteSync(L.fences[segment]);
        L.fences[segment]=GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE,0);
    }

    private static boolean signaled(Layer L, int segment) {
        long f=L.fences[segment];
        if (f==0) return true;
        int s=GL32C.glClientWaitSync(f,0,0L);
        return s==GL32C.GL_ALREADY_SIGNALED||s==GL32C.GL_CONDITION_SATISFIED;
    }

    private static void free(Layer L) {
        for (int i=0; i<L.fences.length; i++) if (L.fences[i]!=0) { GL32C.glDeleteSync(L.fences[i]); L.fences[i]=0; }
        if (L.buffer!=0) GL15C.glDeleteBuffers(L.buffer); // also unmaps a persistent mapping
        L.buffer=0;
        L.mapped=null;
        L.cache.clear();
    }

    /** VesperTerrain.release (render thread, module failed): drop every indirect buffer. */
    static void release() {
        try {
            for (int i=0; i<LAYERS.length; i++) if (LAYERS[i]!=null) { free(LAYERS[i]); LAYERS[i]=null; }
        } catch (RuntimeException|LinkageError ignored) {
        }
    }
}
