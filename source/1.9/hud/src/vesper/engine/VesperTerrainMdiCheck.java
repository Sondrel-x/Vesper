package vesper.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Unit check for the vesperterrain MDI path (no game, no GL): switch parsing, capability decision, command encoding,
 * that the indirect commands draw exactly the sections stage 1 would draw (same counts and base vertices, region by
 * region), temporal-coherence reuse decisions, ring segment choice, and the submission sequence (VAO and index buffer
 * bound before every indirect draw, indirect binding always reset, GL errors and refused setup are failures).
 */
public final class VesperTerrainMdiCheck {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("vesperterrain mdi: " + what);
    }

    static void run() {
        switchParsing();
        capability();
        encoding();
        sameSectionsAsStageOne();
        coherence();
        ring();
        capacity();
        submission();
        upload();
        System.out.println("Vesper terrain MDI verified.");
    }

    private static void switchParsing() {
        String key = VesperTerrainMdi.KEY, old = System.getProperty(key);
        try {
            check(key.equals("vesper.engine.vesperterrain.mdi"), "switch key");
            System.clearProperty(key);
            check(!VesperTerrainMdi.requested(), "off by default");
            System.setProperty(key, "yes");
            check(!VesperTerrainMdi.requested(), "only exactly true enables");
            System.setProperty(key, "true");
            check(VesperTerrainMdi.requested(), "true enables");
        } finally {
            if (old == null) System.clearProperty(key); else System.setProperty(key, old);
        }
    }

    private static void capability() {
        check(VesperTerrainMdi.mode(false, false, false, false) == VesperTerrainMdi.Mode.NONE, "GL < 4.3 falls back");
        check(VesperTerrainMdi.mode(false, false, true, true) == VesperTerrainMdi.Mode.NONE, "storage alone is not MDI");
        check(VesperTerrainMdi.mode(true, false, false, false) == VesperTerrainMdi.Mode.ORPHAN, "4.3 without storage orphans");
        check(VesperTerrainMdi.mode(false, true, false, false) == VesperTerrainMdi.Mode.ORPHAN, "ARB MDI orphans");
        check(VesperTerrainMdi.mode(true, false, true, false) == VesperTerrainMdi.Mode.PERSISTENT, "4.4 maps persistently");
        check(VesperTerrainMdi.mode(false, true, false, true) == VesperTerrainMdi.Mode.PERSISTENT, "ARB storage maps persistently");
    }

    private static ByteBuffer buffer(int bytes) { return ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder()); }

    private static void encoding() {
        check(VesperTerrainMdi.COMMAND_BYTES == 20, "DrawElementsIndirectCommand is 20 bytes");
        ByteBuffer dst = buffer(64);
        check(VesperTerrainMdi.encode(new int[]{6, 600}, new int[]{0, 416}, dst, 4), "encode two commands");
        int[] expect = {6, 1, 0, 0, 0, 600, 1, 0, 416, 0};
        for (int i = 0; i < expect.length; i++) check(dst.getInt(4 + i * 4) == expect[i], "command word " + i);
        check(dst.getInt(0) == 0 && dst.getInt(44) == 0, "nothing written outside the commands");
        check(VesperTerrainMdi.encode(new int[0], new int[0], dst, 0), "empty plan encodes");
        // Refusals leave dst untouched.
        ByteBuffer clean = buffer(64);
        check(!VesperTerrainMdi.encode(new int[]{6}, new int[]{0, 1}, clean, 0), "length mismatch refused");
        check(!VesperTerrainMdi.encode(new int[]{6, 0}, new int[]{0, 1}, clean, 0), "zero count refused");
        check(!VesperTerrainMdi.encode(new int[]{6}, new int[]{-1}, clean, 0), "negative base refused");
        check(!VesperTerrainMdi.encode(new int[]{6, 6, 6}, new int[]{0, 1, 2}, clean, 8), "overflow refused");
        check(!VesperTerrainMdi.encode(new int[]{6}, new int[]{0}, clean, -4), "negative offset refused");
        ByteBuffer wrong = ByteBuffer.allocate(64).order(ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN
                ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        check(!VesperTerrainMdi.encode(new int[]{6}, new int[]{0}, wrong, 0), "non-native order refused");
        for (int i = 0; i < 64; i++) check(clean.get(i) == 0, "refused encode wrote nothing");
        check(VesperTerrainMdi.offset(0, 0) == 0 && VesperTerrainMdi.offset(100, 3) == 160, "command offsets");
    }

    private static VesperTerrainPlan.Candidate candidate(int index, int sx, int sy, int sz, int base, int quads, Object matrix) {
        return new VesperTerrainPlan.Candidate(index, VesperTerrainPlan.place(sx, sy, sz), sx, sy, sz, base, quads * 4,
                quads * 6, sx * 16 + 5, sy * 16 + 6, sz * 16 + 7, 1f, matrix, 256, 256);
    }

    /** A plan over three regions (one culled by the visibility test) plus vanilla-kept and faded sections. */
    private static VesperTerrainPlan.Result plan(int shiftBase) {
        Object matrix = new Object();
        List<VesperTerrainPlan.Candidate> c = new ArrayList<>();
        int at = 1;
        for (int i = 0; i < 5; i++) c.add(candidate(at++, i, 0, 0, i * 100 + (i == 2 ? shiftBase : 0), 10 + i, matrix));
        for (int i = 0; i < 3; i++) c.add(candidate(at++, 8 + i, 0, 0, 1000 + i * 100, 20, matrix));
        for (int i = 0; i < 2; i++) c.add(candidate(at++, 16 + i, 0, 0, 3000 + i * 100, 30, matrix)); // culled region
        // Faded-in section stays vanilla.
        c.add(new VesperTerrainPlan.Candidate(at++, VesperTerrainPlan.place(1, 1, 0), 1, 1, 0, 5000, 40, 60,
                21, 22, 7, 0.5f, matrix, 256, 256));
        return VesperTerrainPlan.plan(at + 1, c, (x0, y0, z0, x1, y1, z1) -> x0 < 16 * 16, new Object());
    }

    private static void sameSectionsAsStageOne() {
        var r = plan(0);
        check(r.regions().size() == 2 && r.culled() == 1, "two drawn regions, one culled");
        ByteBuffer dst = buffer(r.counts().length * VesperTerrainMdi.COMMAND_BYTES);
        check(VesperTerrainMdi.encode(r.counts(), r.bases(), dst, 0), "encode plan");
        // Stage 1 draws section i of a run with counts[i]/bases[i]; MDI draws command i of its region's slice.
        Set<Integer> stageOne = new TreeSet<>(), mdi = new TreeSet<>();
        for (var run : r.runs()) {
            var region = r.regions().get(run.region());
            check(run.first() >= region.first() && run.first() + run.length() <= region.first() + region.length(),
                    "stage-1 run inside its region");
            for (int i = run.first(); i < run.first() + run.length(); i++) check(stageOne.add(i), "stage-1 section once");
        }
        for (var region : r.regions())
            for (int i = region.first(); i < region.first() + region.length(); i++) {
                check(mdi.add(i), "MDI section once");
                int p = i * VesperTerrainMdi.COMMAND_BYTES;
                check(dst.getInt(p) == r.counts()[i] && dst.getInt(p + 4) == 1 && dst.getInt(p + 8) == 0
                        && dst.getInt(p + 12) == r.bases()[i] && dst.getInt(p + 16) == 0, "command " + i + " = stage-1 draw");
            }
        check(stageOne.equals(mdi), "MDI draws exactly stage 1's sections");
        check(mdi.size() == r.counts().length && mdi.size() == 8, "every drawn section has one command");
    }

    private static void coherence() {
        var cache = new VesperTerrainMdi.Cache();
        var a = plan(0);
        check(!cache.matches(a.counts(), a.bases(), 1), "empty cache never matches");
        cache.store(a.counts(), a.bases(), 0, 1);
        var same = plan(0);
        check(cache.matches(same.counts(), same.bases(), 1), "unchanged plan reuses commands");
        check(!cache.matches(same.counts(), same.bases(), 2), "recreated buffer rebuilds");
        var moved = plan(4); // one section moved in the arena
        check(!cache.matches(moved.counts(), moved.bases(), 1), "moved section rebuilds");
        int[] counts = a.counts().clone();
        cache.store(counts, a.bases(), 1, 1);
        counts[0] += 6;
        check(cache.matches(a.counts(), a.bases(), 1), "cache keeps its own copy");
        check(cache.segment == 1, "cache remembers the segment");
        int[] fewer = Arrays.copyOf(a.counts(), a.counts().length - 1), fewerB = Arrays.copyOf(a.bases(), a.bases().length - 1);
        check(!cache.matches(fewer, fewerB, 1), "a section leaving rebuilds");
        cache.clear();
        check(!cache.matches(a.counts(), a.bases(), 1), "cleared cache rebuilds");
    }

    private static void ring() {
        int ring = VesperTerrainMdi.RING;
        check(VesperTerrainMdi.nextSegment(-1, ring, s -> true) == 0, "first write to segment 0");
        check(VesperTerrainMdi.nextSegment(0, ring, s -> true) == 1, "round robin");
        check(VesperTerrainMdi.nextSegment(ring - 1, ring, s -> true) == 0, "wraps");
        check(VesperTerrainMdi.nextSegment(0, ring, s -> s != 1) == 2, "skips a busy segment");
        check(VesperTerrainMdi.nextSegment(0, ring, s -> s == 0) == -1, "never the current segment; all busy = stage 1");
        check(VesperTerrainMdi.nextSegment(0, 1, s -> true) == -1, "a single segment cannot rotate");
    }

    private static void capacity() {
        check(VesperTerrainMdi.capacityFor(0, 0) == 4096, "minimum capacity");
        check(VesperTerrainMdi.capacityFor(5000, 4096) == 8192, "doubles");
        check(VesperTerrainMdi.capacityFor(100, 16384) == 16384, "never shrinks");
        check(VesperTerrainMdi.capacityFor(Integer.MAX_VALUE, 0) == -1, "absurd plan refused");
    }

    private static class Recorder implements VesperTerrainMdi.Gpu {
        final List<String> calls = new ArrayList<>();
        boolean refuseSetup;
        int pendingError;
        public void clearErrors() { calls.add("clear"); }
        public void uniform(int region) { calls.add("uniform " + region); }
        public boolean setup() { calls.add("setup"); return !refuseSetup; }
        public void bindVertices() { calls.add("vao"); }
        public void bindIndices() { calls.add("ibo"); }
        public void bindIndirect() { calls.add("indirect"); }
        public void multiDrawIndirect(long offset, int drawCount) { calls.add("mdi " + offset + "x" + drawCount); }
        public void unbindIndirect() { calls.add("unbind"); }
        public int error() { calls.add("error"); return pendingError; }
    }

    private static void submission() {
        var r = plan(0);
        var gpu = new Recorder();
        long base = 2L * 4096 * VesperTerrainMdi.COMMAND_BYTES; // segment 2
        check(VesperTerrainMdi.submit(r, base, gpu, true) == 2, "one MDI call per region");
        var r0 = r.regions().get(0);
        var r1 = r.regions().get(1);
        check(gpu.calls.equals(List.of("clear",
                "uniform 0", "setup", "vao", "ibo", "indirect", "mdi " + (base + r0.first() * 20L) + "x" + r0.length(),
                "uniform 1", "setup", "vao", "ibo", "indirect", "mdi " + (base + r1.first() * 20L) + "x" + r1.length(),
                "unbind", "error")), "submission order " + gpu.calls);
        gpu = new Recorder();
        VesperTerrainMdi.submit(r, 0, gpu, false);
        check(!gpu.calls.contains("clear") && !gpu.calls.contains("error"), "no GL error queries after the check frames");
        check(gpu.calls.get(gpu.calls.size() - 1).equals("unbind"), "indirect binding reset");
        var failing = new Recorder();
        failing.pendingError = 0x502;
        boolean threw = false;
        try { VesperTerrainMdi.submit(r, 0, failing, true); }
        catch (VesperTerrainPlan.SubmitFailure f) { threw = f.getMessage().contains("0x502"); }
        check(threw && failing.calls.contains("unbind"), "GL error is a failure (caller redraws with stage 1)");
        var refused = new Recorder();
        refused.refuseSetup = true;
        threw = false;
        try { VesperTerrainMdi.submit(r, 0, refused, true); }
        catch (VesperTerrainPlan.SubmitFailure f) { threw = true; }
        check(threw && refused.calls.stream().noneMatch(c -> c.startsWith("mdi")) && refused.calls.contains("unbind"),
                "refused setup draws nothing and still unbinds");
        // Everything culled: nothing drawn, binding still reset.
        var none = VesperTerrainPlan.plan(3, List.of(candidate(1, 40, 0, 0, 0, 10, new Object())),
                (x0, y0, z0, x1, y1, z1) -> false, new Object());
        gpu = new Recorder();
        check(VesperTerrainMdi.submit(none, 0, gpu, false) == 0 && gpu.calls.equals(List.of("unbind")), "culled plan draws nothing");
    }

    private static class Uploader implements VesperTerrainMdi.Upload {
        final List<String> calls = new ArrayList<>();
        int segment, pendingError;
        public void clearErrors() { calls.add("clear"); }
        public int write() { calls.add("write"); return segment; }
        public int error() { calls.add("error"); return pendingError; }
    }

    /** Uploads are error-checked on their own, before submit's clearErrors, and a failure never reaches the cache. */
    private static void upload() {
        var ok = new Uploader();
        ok.segment = 2;
        check(VesperTerrainMdi.upload(ok) == 2 && ok.calls.equals(List.of("clear", "write", "error")),
                "upload drains, writes, then checks " + ok.calls);
        var busy = new Uploader();
        busy.segment = -1;
        check(VesperTerrainMdi.upload(busy) == -1 && busy.calls.contains("error"), "busy ring still checked (fence inserted)");
        // The caller's sequence: cache stored only from upload's return; an upload error throws past the store.
        var r = plan(0);
        var cache = new VesperTerrainMdi.Cache();
        var oom = new Uploader();
        oom.pendingError = 0x505;
        boolean threw = false;
        try {
            int seg = VesperTerrainMdi.upload(oom);
            cache.store(r.counts(), r.bases(), seg, 1);
        } catch (VesperTerrainPlan.SubmitFailure f) { threw = f.getMessage().contains("0x505"); }
        check(threw, "GL_OUT_OF_MEMORY on upload is a failure");
        check(!cache.matches(r.counts(), r.bases(), 1), "failed upload never cached for reuse");
        // The error is consumed by upload's own check, so submit's draw check cannot be the one that hides it.
        var failBusy = new Uploader();
        failBusy.segment = -1;
        failBusy.pendingError = 0x502;
        threw = false;
        try { VesperTerrainMdi.upload(failBusy); } catch (VesperTerrainPlan.SubmitFailure f) { threw = true; }
        check(threw, "an error from a refused write (failed fence) is still a failure");
    }
}
