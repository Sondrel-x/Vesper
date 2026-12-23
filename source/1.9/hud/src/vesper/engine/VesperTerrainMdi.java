package vesper.engine;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

/**
 * M16/M17: multi-draw-indirect submission for the Vesper terrain path (SOLID and CUTOUT), behind its own switch
 * -Dvesper.engine.vesperterrain.mdi=true (off by default, needs the vesperterrain module on).
 *
 * Pure logic, no Minecraft or GL types (unit-checked by VesperTerrainMdiCheck); VesperTerrainMdiGl owns the GL buffers.
 *
 * What changes against stage 1: stage 1 hands every region's section counts and base vertices to
 * glMultiDrawElementsBaseVertex as client arrays, so the driver reads (and copies) them on every call of every frame.
 * Here each layer's whole plan is encoded once into a GL draw-indirect buffer as DrawElementsIndirectCommand records
 * (count, instanceCount=1, firstIndex=0, baseVertex, baseInstance=0; firstIndex is 0 because opaque sections share
 * vanilla's quad index buffer exactly as in stage 1), and each region is one glMultiDrawElementsIndirect over its slice
 * of that buffer. When the next frame's plan for the layer has the same counts and base vertices (same sections, same
 * arena places, same region grouping and culling) nothing is written at all: the commands already on the GPU are
 * reused (temporal coherence).
 *
 * Why one call per region and not one per layer: every region needs its own ChunkSection uniform (region origin) and
 * vanilla's terrain shaders read it from a uniform block, not per draw (no gl_DrawID / baseInstance input). A single
 * call per layer needs per-draw region data in the shader, which is not vanilla's pipeline; the indirect buffer layout
 * here (one layer's commands contiguous, region slices in order) is already what such a call would consume.
 *
 * Fallbacks: GL below 4.3 without ARB_multi_draw_indirect, a GL error after an MDI layer (while checking), an
 * exception from the GL side, or no free ring segment: the layer is drawn by stage 1's multi-draw the same frame.
 * Errors and exceptions also switch MDI off for the session (stage 1 continues); a busy ring only skips one frame.
 * Opaque sections drawn twice in one frame (MDI draws that did run before an error, then stage 1) draw identical
 * fragments at identical depth, so the image does not change; the same reasoning covers stage 1's own vanilla redraw.
 * Render thread only.
 */
final class VesperTerrainMdi {
    private VesperTerrainMdi(){}
    static final String KEY="vesper.engine.vesperterrain.mdi";
    static boolean requested() { return Boolean.getBoolean(KEY); }
    static final boolean ON=requested();

    /** DrawElementsIndirectCommand: 5 x uint32. */
    static final int COMMAND_INTS=5, COMMAND_BYTES=COMMAND_INTS*4;
    /** Ring segments in persistent-mapped mode: a rebuild never writes a segment the GPU may still read. */
    static final int RING=3;
    static final int LAYERS=VesperTerrainPlan.OPAQUE_LAYERS;

    // ---- counters (vesper-engine.json, under vesperterrain.mdi) ----
    static long mdiCalls, commandsReused, commandRebuilds, fallbacks, layersDrawn, commandsWritten, ringStalls,
            glChecks, grows;
    static String mode="unprobed";
    static volatile String failure;

    // ---- capability decision ----
    enum Mode { NONE, ORPHAN, PERSISTENT }

    /**
     * Indirect multi-draw needs GL 4.3 or ARB_multi_draw_indirect (draw-indirect buffers come with both). Persistent
     * mapping additionally needs GL 4.4 or ARB_buffer_storage; otherwise the buffer is re-specified (orphaned) on each
     * rebuild so the driver never waits for the GPU to finish reading the old commands.
     */
    static Mode mode(boolean gl43, boolean arbMultiDrawIndirect, boolean gl44, boolean arbBufferStorage) {
        if (!gl43&&!arbMultiDrawIndirect) return Mode.NONE;
        return gl44||arbBufferStorage?Mode.PERSISTENT:Mode.ORPHAN;
    }

    // ---- command encoding ----
    /**
     * Writes one DrawElementsIndirectCommand per section into dst (native order) from byte `at`. Returns false (dst
     * untouched) when the arrays disagree, a count/base is negative, or dst is too small.
     */
    static boolean encode(int[] counts, int[] bases, ByteBuffer dst, int at) {
        if (counts==null||bases==null||dst==null||counts.length!=bases.length||at<0) return false;
        if (dst.order()!=ByteOrder.nativeOrder()) return false;
        if ((long)at+(long)counts.length*COMMAND_BYTES>dst.capacity()) return false;
        for (int i=0; i<counts.length; i++) if (counts[i]<=0||bases[i]<0) return false;
        for (int i=0, p=at; i<counts.length; i++, p+=COMMAND_BYTES) {
            dst.putInt(p,counts[i]);    // count
            dst.putInt(p+4,1);          // instanceCount
            dst.putInt(p+8,0);          // firstIndex: shared quad index buffer, as stage 1
            dst.putInt(p+12,bases[i]);  // baseVertex
            dst.putInt(p+16,0);         // baseInstance
        }
        return true;
    }

    /** Byte offset of command `first` in a layer's commands that start at segmentBase. */
    static long offset(long segmentBase, int first) { return segmentBase+(long)first*COMMAND_BYTES; }

    // ---- temporal coherence: one cache per layer ----
    /**
     * What the GPU currently holds for a layer: the counts/bases it was encoded from and where (segment) it lives.
     * Reuse is decided on content only: the indirect commands depend on nothing else (the arena VAO, index buffer and
     * uniforms are bound per frame as in stage 1).
     */
    static final class Cache {
        int[] counts, bases;
        int segment=-1;
        long generation=-1; // buffer generation the commands were written into (a grown/recreated buffer is empty)
        boolean matches(int[] c, int[] b, long gen) {
            return segment>=0&&generation==gen&&Arrays.equals(counts,c)&&Arrays.equals(bases,b);
        }
        void store(int[] c, int[] b, int seg, long gen) { counts=c.clone(); bases=b.clone(); segment=seg; generation=gen; }
        void clear() { counts=null; bases=null; segment=-1; generation=-1; }
    }

    // ---- ring (persistent mode) ----
    /** Answers whether a segment's last fence signaled (no fence = free). */
    interface Fences { boolean free(int segment); }

    /**
     * The segment a rebuild may write: the next one after `current` (round robin) whose fence signaled, never the
     * current one (the GPU may still read it for an earlier frame). -1 = all busy: draw this frame with stage 1.
     * "No fence" may only mean "never drawn from": a segment that was drawn from must hold a real fence, so a fence
     * that could not be created is a failure (VesperTerrainMdiGl.fence), never an empty slot.
     */
    static int nextSegment(int current, int ring, Fences fences) {
        if (ring<2) return -1;
        for (int k=1; k<ring; k++) {
            int s=Math.floorMod(current+k,ring);
            if (fences.free(s)) return s;
        }
        return -1;
    }

    /** Commands per segment after growing to hold `needed` (power of two, at least 4096). */
    static int capacityFor(int needed, int current) {
        int cap=Math.max(4096,current);
        while (cap<needed&&cap<(1<<26)) cap<<=1;
        return cap>=needed?cap:-1;
    }

    // ---- command upload ----
    /** The GL side of one command rebuild (VesperTerrainMdiGl; the check records). */
    interface Upload {
        void clearErrors();
        /** Writes the commands; returns the segment written, or -1 when refused before writing (ring busy, bad plan). */
        int write();
        int error();
    }

    /**
     * Runs one command rebuild with its own GL error check, on every rebuild and not only on check frames: an upload
     * that failed (GL_OUT_OF_MEMORY from glBufferData/glBufferSubData, a failed fence) leaves the GPU copy invalid, and
     * the caller caches whatever it writes, so a failure here must never reach the cache or the draws. Pending errors
     * are drained first so an earlier, unrelated error is not blamed on the upload. submit's own clearErrors only
     * covers the draws that follow and therefore cannot conceal an upload error. Returns write()'s segment (-1 = not
     * written, draw with stage 1); throws VesperTerrainPlan.SubmitFailure on a GL error, even when write() returned -1
     * (a fence may have been inserted). Costs one error drain and one glGetError per rebuild; reuse frames call nothing.
     */
    static int upload(Upload u) {
        u.clearErrors();
        int segment=u.write();
        int error=u.error();
        if (error!=0) throw new VesperTerrainPlan.SubmitFailure("GL error 0x"+Integer.toHexString(error)+" while writing MDI commands");
        return segment;
    }

    // ---- submission ----
    /** The GL side of one MDI layer (VesperTerrainMdiGl wires LWJGL on top of stage 1's Gpu; the check records). */
    interface Gpu {
        void clearErrors();
        void uniform(int region);
        boolean setup();
        void bindVertices();
        void bindIndices();
        /** Bind the layer's draw-indirect buffer (after the VAO bind; not VAO state, but kept next to it). */
        void bindIndirect();
        void multiDrawIndirect(long offset, int drawCount);
        /** Leave GL_DRAW_INDIRECT_BUFFER at 0 again (vanilla never binds it). */
        void unbindIndirect();
        int error();
    }

    /**
     * One glMultiDrawElementsIndirect per region of r, in region order, over commands encoded at segmentBase in the
     * same order as r.counts(). Returns the number of MDI calls; throws VesperTerrainPlan.SubmitFailure when setup is
     * refused or (check) a GL error follows. The indirect binding is reset even when something throws. The commands
     * must already have passed upload(): the clearErrors here only scopes the draw check.
     */
    static int submit(VesperTerrainPlan.Result r, long segmentBase, Gpu gpu, boolean check) {
        List<VesperTerrainPlan.Region> regions=r.regions();
        if (check) gpu.clearErrors();
        int calls=0;
        try {
            for (int i=0; i<regions.size(); i++) {
                var region=regions.get(i);
                if (region.length()<=0) continue;
                gpu.uniform(i);
                if (!gpu.setup()) throw new VesperTerrainPlan.SubmitFailure("setupRenderPass refused the MDI region draw");
                gpu.bindVertices();
                gpu.bindIndices();
                gpu.bindIndirect();
                gpu.multiDrawIndirect(offset(segmentBase,region.first()),region.length());
                calls++;
            }
        } finally {
            gpu.unbindIndirect();
        }
        if (check) {
            int error=gpu.error();
            if (error!=0) throw new VesperTerrainPlan.SubmitFailure("GL error 0x"+Integer.toHexString(error)+" after MDI region draws");
        }
        return calls;
    }

    /** Records a session-wide MDI failure (stage 1 continues). True only for the first. */
    static boolean fail(String why) {
        if (failure!=null) return false;
        failure=why==null?"unknown":why;
        System.err.println("Vesper engine: vesperterrain MDI back to stage-1 multi-draw: "+failure);
        return true;
    }

    // ---- report ----
    /**
     * Engagement: "engaged" only after MDI calls really ran (mdiCalls > 0) with no failure. commandsReused counts
     * layer-frames drawn from commands already on the GPU (nothing written), commandRebuilds layer-frames that wrote
     * them, fallbacks layer-frames drawn by stage 1 instead (unsupported GL, ring busy, error).
     */
    static void report(JsonObject parent) {
        JsonObject m=new JsonObject();
        m.addProperty("enabled",ON);
        m.addProperty("state",state());
        m.addProperty("mode",mode);
        m.addProperty("mdiCalls",mdiCalls);
        m.addProperty("layersDrawn",layersDrawn);
        m.addProperty("commandsReused",commandsReused);
        m.addProperty("commandRebuilds",commandRebuilds);
        m.addProperty("commandsWritten",commandsWritten);
        m.addProperty("fallbacks",fallbacks);
        m.addProperty("ringStalls",ringStalls);
        m.addProperty("bufferGrows",grows);
        m.addProperty("glChecks",glChecks);
        if (failure!=null) m.addProperty("failure",failure);
        parent.add("mdi",m);
    }

    static String state() {
        if (!ON) return "off (-D"+KEY+"=true to enable)";
        if (failure!=null) return "stage-1 multi-draw: "+failure;
        if (mdiCalls==0) return "no MDI draws submitted";
        return "engaged";
    }
}
