package vesper.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Unit check for vesperterrain (no game, no GL): module gating, region placement, vertex rebasing, and that the planner
 * never loses or duplicates a section: every list index is either kept for vanilla or drawn exactly once by a region run
 * whose uniform reproduces the section's vanilla position. The submission sequence binds the arena VAO before every
 * multi-draw, and a refused setup or GL error is a failure that makes the draw hook redraw with vanilla the same frame.
 * Screen-identical output needs the game (see NEXT).
 */
public final class VesperTerrainCheck {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("vesperterrain: " + what);
    }

    static void run(EngineMixinPlugin plugin) {
        modules(plugin);
        placement();
        rebase();
        planner();
        compactRuns();
        layers();
        frustum();
        submission();
        translucentSwitch();
        orientation();
        widen();
        ordered();
        orderedSubmission();
        System.out.println("Vesper terrain draw path verified.");
    }

    /** Records the GL-side calls of one submission; setup/error answers are scripted. */
    private static class Recorder implements VesperTerrainPlan.Gpu {
        final List<String> calls = new ArrayList<>();
        boolean refuseSetup;
        int pendingError;
        public void clearErrors() { calls.add("clear"); }
        public void uniform(int region) { calls.add("uniform " + region); }
        public boolean setup() { calls.add("setup"); return !refuseSetup; }
        public void bindVertices() { calls.add("vao"); }
        public void bindIndices() { calls.add("ibo"); }
        public void multiDraw(int first, int length) { calls.add("draw " + first + "+" + length); }
        public int error() { calls.add("error"); return pendingError; }
    }

    private static void submission() {
        Object matrix = new Object(), token = new Object();
        var r = VesperTerrainPlan.plan(8, List.of(
                candidate(1, 0, 0, 0, 0, 600, 5, 6, 7, 1f, matrix),
                candidate(6, 9, 0, 0, 416, 12, 5, 6, 7, 1f, matrix),
                candidate(7, 5, 1, 2, 424, 18, 5, 6, 7, 1f, matrix)), null, token);
        // Every multi-draw follows setup -> arena VAO bind (VertexBufferManager) -> index bind; never a stale VAO.
        var gpu = new Recorder();
        check(VesperTerrainPlan.submit(r, gpu, true) == 2, "two runs submitted");
        check(gpu.calls.equals(List.of("clear", "uniform 0", "setup", "vao", "ibo", "draw 0+2",
                "uniform 1", "setup", "vao", "ibo", "draw 2+1", "error")), "submission order " + gpu.calls);
        gpu = new Recorder();
        VesperTerrainPlan.submit(r, gpu, false);
        check(!gpu.calls.contains("clear") && !gpu.calls.contains("error"), "no GL error queries after the check frames");
        for (int i = 0; i < gpu.calls.size(); i++)
            if (gpu.calls.get(i).startsWith("draw"))
                check(gpu.calls.get(i - 1).equals("ibo") && gpu.calls.get(i - 2).equals("vao") && gpu.calls.get(i - 3).equals("setup"),
                        "VAO bound before draw " + i);
        // A GL error after the draws is a failure, not a success.
        var failing = new Recorder();
        failing.pendingError = 0x502;
        boolean threw = false;
        try { VesperTerrainPlan.submit(r, failing, true); }
        catch (VesperTerrainPlan.SubmitFailure f) { threw = f.getMessage().contains("0x502"); }
        check(threw, "GL error reported as failure");
        var refused = new Recorder();
        refused.refuseSetup = true;
        threw = false;
        try { VesperTerrainPlan.submit(r, refused, true); }
        catch (VesperTerrainPlan.SubmitFailure f) { threw = true; }
        check(threw && !refused.calls.contains("vao") && refused.calls.stream().noneMatch(c -> c.startsWith("draw")), "refused setup draws nothing");
        // The draw hook redraws the taken sections with vanilla the same frame on any failure, and only then.
        int[] fallbacks = {0};
        check(VesperTerrainPlan.drawOrFallback(() -> true, () -> fallbacks[0]++) && fallbacks[0] == 0, "success: no fallback");
        check(!VesperTerrainPlan.drawOrFallback(() -> false, () -> fallbacks[0]++) && fallbacks[0] == 1, "false: vanilla redraw");
        var err = new Recorder();
        err.pendingError = 0x500;
        check(!VesperTerrainPlan.drawOrFallback(() -> VesperTerrainPlan.submit(r, err, true) >= 0, () -> fallbacks[0]++)
                && fallbacks[0] == 2, "GL error: vanilla redraw");
        check(!VesperTerrainPlan.drawOrFallback(() -> { throw new IllegalStateException("reflection"); }, () -> fallbacks[0]++)
                && fallbacks[0] == 3, "exception: vanilla redraw");
    }

    private static void modules(EngineMixinPlugin plugin) {
        String master = "vesper.engine", key = master + "." + VesperTerrainPlan.ID;
        Module m = Modules.module(VesperTerrainPlan.ID).orElseThrow();
        check(!m.defaultOn(), "off by default");
        System.clearProperty(key);
        check(!Modules.state(m, id -> false).on(), "off without a switch");
        System.setProperty(key, "auto");
        check(!Modules.state(m, id -> false).on(), "auto stays off (unverified rule)");
        System.setProperty(key, "on");
        check(Modules.state(m, id -> false).on(), "forced on in standalone");
        for (String mod : VesperTerrainPlan.CONFLICTS)
            check(Modules.state(m, mod::equals).equals(new Modules.State(false, "conflicts with " + mod)), "refused with " + mod);
        System.setProperty(master, "off");
        check(!Modules.state(m, id -> false).on(), "master off");
        System.clearProperty(master);
        System.clearProperty(key);
        String mixin = "vesper.engine.mixin.vesperterrain.DrawMixin";
        check(plugin.applies(mixin, Map.of(VesperTerrainPlan.ID, new Modules.State(true, "explicit on"))), "mixin applies when on");
        check(!plugin.applies(mixin, Map.of(VesperTerrainPlan.ID, new Modules.State(false, "explicit off"))), "mixin skipped when off");
    }

    private static void placement() {
        var p = VesperTerrainPlan.place(0, 0, 0);
        check(p.originX() == 0 && p.dx() == 0 && p.dy() == 0 && p.dz() == 0, "origin section");
        p = VesperTerrainPlan.place(7, 3, 7);
        check(p.equals(new VesperTerrainPlan.Placement(p.region(), 0, 0, 0, 112, 48, 112)), "far corner of region 0");
        check(VesperTerrainPlan.place(8, 0, 0).region() != p.region(), "next region");
        // Negative coordinates floor, never truncate toward zero.
        p = VesperTerrainPlan.place(-1, -4, -9);
        check(p.originX() == -128 && p.dx() == 112, "negative x");
        check(p.originY() == -64 && p.dy() == 0, "negative y (build floor is section -4)");
        check(p.originZ() == -256 && p.dz() == 112, "negative z");
        Set<Long> keys = new HashSet<>();
        for (int x = -40; x < 40; x += 8) for (int y = -4; y < 20; y += 4) for (int z = -40; z < 40; z += 8)
            check(keys.add(VesperTerrainPlan.place(x, y, z).region()), "region keys unique");
        // Every section of a region maps to the same key and stays inside 128x64x128 blocks.
        Random random = new Random(16);
        for (int i = 0; i < 10000; i++) {
            int sx = random.nextInt(4_000_000) - 2_000_000, sy = random.nextInt(48) - 4, sz = random.nextInt(4_000_000) - 2_000_000;
            var q = VesperTerrainPlan.place(sx, sy, sz);
            check(q.originX() + q.dx() == sx * 16 && q.originY() + q.dy() == sy * 16 && q.originZ() + q.dz() == sz * 16, "rebase sums");
            check(q.dx() >= 0 && q.dx() < 128 && q.dy() >= 0 && q.dy() < 64 && q.dz() >= 0 && q.dz() < 128, "inside region");
            check(VesperTerrainPlan.place(Math.floorDiv(sx, 8) * 8, Math.floorDiv(sy, 4) * 4, Math.floorDiv(sz, 8) * 8).region() == q.region(), "same key");
        }
    }

    private static void rebase() {
        int stride = 28, vertices = 5, pos = 0;
        ByteBuffer data = ByteBuffer.allocateDirect(stride * vertices).order(ByteOrder.nativeOrder());
        for (int v = 0; v < vertices; v++) {
            data.putFloat(v * stride, v + 0.0625f);
            data.putFloat(v * stride + 4, 16f - v);
            data.putFloat(v * stride + 8, v * 0.5f);
            data.putInt(v * stride + 12, 0xCAFEBABE); // colour etc. must stay untouched
        }
        check(VesperTerrainPlan.rebase(data, vertices, stride, pos, 112, 48, 16), "rebased");
        for (int v = 0; v < vertices; v++) {
            check(data.getFloat(v * stride) == v + 0.0625f + 112, "x");
            check(data.getFloat(v * stride + 4) == 16f - v + 48, "y");
            check(data.getFloat(v * stride + 8) == v * 0.5f + 16, "z");
            check(data.getInt(v * stride + 12) == 0xCAFEBABE, "other attributes untouched");
        }
        check(!VesperTerrainPlan.rebase(data, vertices, stride, 20, 1, 1, 1), "position past the stride");
        check(!VesperTerrainPlan.rebase(data, vertices + 1, stride, 0, 1, 1, 1), "more vertices than bytes");
        ByteBuffer swapped = ByteBuffer.allocateDirect(stride).order(
                ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        check(!VesperTerrainPlan.rebase(swapped, 1, stride, 0, 1, 1, 1), "foreign byte order refused");
    }

    private static VesperTerrainPlan.Candidate candidate(int index, int sx, int sy, int sz, int base, int count, int camX,
                                                         int camY, int camZ, float visibility, Object matrix) {
        return new VesperTerrainPlan.Candidate(index, VesperTerrainPlan.place(sx, sy, sz), sx, sy, sz, base, count / 6 * 4,
                count, sx * 16 - camX, sy * 16 - camY, sz * 16 - camZ, visibility, matrix, 1024, 512);
    }

    private static void compactRuns() {
        Object matrix = new Object(), token = new Object();
        var draws = new ArrayList<VesperTerrainPlan.Candidate>();
        for (int i = 0; i < 257; i++)
            draws.add(candidate(i + 1, i % 8, i / 8 % 4, i / 32 % 8, i * 4, 6, 0, 0, 0, 1f, matrix));
        var full = new VesperTerrainPlan.Run(0, 0, 256);
        var r = VesperTerrainPlan.plan(257, draws.subList(0, 256), null, token);
        check(r.runs().equals(List.of(full)), "256 draws fill one run");
        r = VesperTerrainPlan.plan(258, draws, null, token);
        check(r.runs().equals(List.of(full, new VesperTerrainPlan.Run(0, 256, 1))), "257th draw starts a run");
        r = VesperTerrainPlan.plan(258, draws, null, null);
        check(r.runs().size() == 257, "unknown binding never batches");
        for (int i = 0; i < 257; i++)
            check(r.runs().get(i).equals(new VesperTerrainPlan.Run(0, i, 1)), "singleton offset");

        var mixed = List.of(
                candidate(3, 9, 0, 0, 40, 6, 0, 0, 0, 1f, matrix),
                candidate(2, -1, 0, 0, 20, 6, 0, 0, 0, 1f, matrix),
                candidate(4, 0, 0, 0, 60, 12, 0, 0, 0, 1f, matrix),
                candidate(1, 8, 0, 0, 80, 18, 0, 0, 0, 1f, matrix),
                candidate(2, 1, 0, 0, 100, 6, 0, 0, 0, 1f, matrix));
        r = VesperTerrainPlan.plan(6, mixed, (x, y, z, xx, yy, zz) -> x >= 0, token);
        check(r.culled() == 1 && r.taken() == 4 && r.rejectedShape() == 1
                && Arrays.equals(r.keep(), new int[]{0, 5}), "culled index stays taken across duplicate");
        check(Arrays.equals(r.bases(), new int[]{40, 80, 60}) && Arrays.equals(r.counts(), new int[]{6, 18, 12}),
                "visible regions and members retain encounter order");
        check(r.regions().size() == 2 && r.regions().get(0).minX() == 128 && r.regions().get(0).maxX() == 160
                && r.runs().equals(List.of(new VesperTerrainPlan.Run(0, 0, 2), new VesperTerrainPlan.Run(1, 2, 1))),
                "revisited bounds and compact region offsets");
    }

    private static void planner() {
        Object matrix = new Object(), token = new Object();
        // Index 0 always stays vanilla; empty input changes nothing.
        var r = VesperTerrainPlan.plan(3, List.of(), null, token);
        check(Arrays.equals(r.keep(), new int[]{0, 1, 2}) && r.taken() == 0 && r.runs().isEmpty(), "nothing taken");
        r = VesperTerrainPlan.plan(2, List.of(candidate(0, 0, 0, 0, 0, 6, 0, 0, 0, 1f, matrix)), null, token);
        check(r.taken() == 0 && r.rejectedShape() == 1, "index 0 refused");
        // Fading sections, malformed counts and disagreeing camera terms stay vanilla.
        List<VesperTerrainPlan.Candidate> c = List.of(
                candidate(1, 0, 0, 0, 0, 600, 5, 6, 7, 1f, matrix),
                candidate(2, 1, 0, 0, 400, 6, 5, 6, 7, 0.5f, matrix),       // fading in
                candidate(3, 2, 0, 0, 404, 7, 5, 6, 7, 1f, matrix),         // not whole quads
                candidate(4, 3, 0, 0, 408, 6, 9, 6, 7, 1f, matrix),         // camera term disagrees
                candidate(5, 4, 0, 0, 412, 6, 5, 6, 7, 1f, new Object()),   // different matrix
                candidate(6, 9, 0, 0, 416, 12, 5, 6, 7, 1f, matrix),        // second region
                candidate(7, 5, 1, 2, 424, 18, 5, 6, 7, 1f, matrix));       // back in region 0
        r = VesperTerrainPlan.plan(8, c, null, token);
        check(Arrays.equals(r.keep(), new int[]{0, 2, 3, 4, 5}), "kept " + Arrays.toString(r.keep()));
        check(r.taken() == 3 && r.rejectedFade() == 1 && r.rejectedShape() == 1 && r.rejectedOffset() == 2, "reasons");
        check(r.regions().size() == 2, "two regions in first-seen order");
        var r0 = r.regions().get(0);
        check(r0.length() == 2 && r0.x() == -5 && r0.y() == -6 && r0.z() == -7, "region 0 uniform = origin - camera");
        check(r0.minX() == 0 && r0.maxX() == 96 && r0.minY() == 0 && r0.maxY() == 32 && r0.minZ() == 0 && r0.maxZ() == 48, "region 0 AABB");
        var r1 = r.regions().get(1);
        check(r1.x() == 128 - 5 && r1.length() == 1 && r1.first() == 2, "region 1 uniform");
        check(Arrays.equals(r.counts(), new int[]{600, 18, 12}) && Arrays.equals(r.bases(), new int[]{0, 424, 416}), "draw arrays");
        check(r.runs().equals(List.of(new VesperTerrainPlan.Run(0, 0, 2), new VesperTerrainPlan.Run(1, 2, 1))), "runs " + r.runs());
        // The visibility callback culls whole regions and sees their AABB.
        List<int[]> asked = new ArrayList<>();
        r = VesperTerrainPlan.plan(8, c, (a, b, d, e, f, g) -> { asked.add(new int[]{a, b, d, e, f, g}); return a != 0; }, token);
        check(asked.size() == 2 && r.culled() == 1 && r.regions().size() == 1 && r.regions().get(0).first() == 0, "culled region 0");
        check(Arrays.equals(r.counts(), new int[]{12}) && r.runs().equals(List.of(new VesperTerrainPlan.Run(0, 0, 1))), "remaining run");
        check(r.taken() == 3, "culled sections are not handed back to vanilla");
        // Big regions split into runs of at most TerrainBatch.LIMIT; randomized lists never lose or duplicate a draw.
        Random random = new Random(1611);
        for (int pass = 0; pass < 200; pass++) {
            int n = 2 + random.nextInt(1500);
            List<VesperTerrainPlan.Candidate> list = new ArrayList<>();
            for (int i = 1; i < n; i++) {
                if (random.nextInt(10) == 0) continue; // no mirror
                int sx = random.nextInt(24) - 12, sy = random.nextInt(8) - 4, sz = random.nextInt(24) - 12;
                float vis = random.nextInt(20) == 0 ? 0.25f : 1f;
                list.add(candidate(i, sx, sy, sz, i * 4, 6 * (1 + random.nextInt(50)), 100, 64, -100, vis, matrix));
            }
            r = VesperTerrainPlan.plan(n, list, null, token);
            boolean[] seen = new boolean[n];
            for (int k : r.keep()) { check(!seen[k], "kept once"); seen[k] = true; }
            check(seen[0], "index 0 kept");
            int drawn = 0;
            Map<Integer, VesperTerrainPlan.Candidate> byBase = new HashMap<>();
            for (var cand : list) byBase.put(cand.baseVertex(), cand);
            for (var run : r.runs()) {
                check(run.length() >= 1 && run.length() <= TerrainBatch.LIMIT, "run length");
                var region = r.regions().get(run.region());
                check(run.first() >= region.first() && run.first() + run.length() <= region.first() + region.length(), "run inside region");
                for (int i = run.first(); i < run.first() + run.length(); i++) {
                    var cand = byBase.get(r.bases()[i]);
                    check(cand != null && !seen[cand.index()] && cand.count() == r.counts()[i], "drawn once");
                    seen[cand.index()] = true;
                    drawn++;
                    // Region uniform + rebased vertex offset == the section's own vanilla uniform.
                    check(region.x() + cand.place().dx() == cand.x() && region.y() + cand.place().dy() == cand.y()
                            && region.z() + cand.place().dz() == cand.z(), "position preserved");
                    check(region.key() == cand.place().region(), "right region");
                }
            }
            for (boolean s : seen) check(s, "every draw kept or drawn");
            check(drawn == r.taken() && drawn + r.keep().length == n, "counts add up");
        }
    }

    /**
     * Translucent needs the (require=0) resort injection: an unavailable hook must keep translucent vanilla even after
     * every draw hook was seen, and the bytecode check must only accept a call to the handler on ChunkRenderData.
     */
    private static void resortHook() {
        String owner = VesperTerrainPlan.RESORT_OWNER;
        check(VesperTerrainPlan.callsResortHandler(List.of("java/nio/ByteBuffer", owner),
                List.of("remaining", "handler$zza000$vesper$resort")), "renamed resort handler found");
        check(VesperTerrainPlan.callsResortHandler(List.of(owner), List.of("vesper$resort")), "plain resort handler found");
        check(!VesperTerrainPlan.callsResortHandler(List.of(), List.of()), "empty method: hook unavailable");
        check(!VesperTerrainPlan.callsResortHandler(List.of(owner, "com/mojang/blaze3d/systems/CommandEncoder"),
                List.of("method_72034", "writeToBuffer")), "vanilla body only: hook unavailable");
        check(!VesperTerrainPlan.callsResortHandler(List.of("net/minecraft/class_11517"), List.of("handler$zza000$vesper$resort")),
                "handler on another class refused");
        check(!VesperTerrainPlan.callsResortHandler(List.of(owner), List.of("handler$zza000$vesper$resortX")),
                "other handler names refused");
        check(!VesperTerrainPlan.callsResortHandler(List.of(owner), List.of("a", "b")) && !VesperTerrainPlan.callsResortHandler(null, null),
                "malformed input refused");
        check(!VesperTerrainPlan.mayPlanTranslucent(true, true, false, 50), "no translucent takeover without the resort hook");
        check(VesperTerrainPlan.mayPlanTranslucent(true, true, true, 2), "translucent with the resort hook and both draw hooks");
        check(!VesperTerrainPlan.mayPlanTranslucent(false, true, true, 50) && !VesperTerrainPlan.mayPlanTranslucent(true, false, true, 50)
                && !VesperTerrainPlan.mayPlanTranslucent(true, true, true, 1), "resort hook does not bypass draw-hook gating");
    }

    /** Failures recorded from several threads keep the first reason, and the render thread cleans up exactly once. */
    private static void failureLatch() {
        var latch = new VesperTerrainPlan.Latch();
        check(latch.get() == null && !latch.takeCleanup(), "no failure: nothing to clean");
        int threads = 8;
        var wins = new java.util.concurrent.atomic.AtomicInteger();
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            String why = "worker " + t;
            pool[t] = new Thread(() -> {
                try { start.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                if (latch.record(why)) wins.incrementAndGet();
            });
            pool[t].start();
        }
        start.countDown();
        for (Thread t : pool) {
            try { t.join(10_000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        check(wins.get() == 1 && latch.get() != null && latch.get().startsWith("worker "), "exactly one failure recorded");
        String first = latch.get();
        check(!latch.record("later") && first.equals(latch.get()), "later failures do not replace the first");
        check(latch.takeCleanup() && !latch.takeCleanup(), "cleanup taken exactly once");
    }

    /**
     * Solid + cutout in one frame: each layer list is planned on its own (index 0 of each stays vanilla, nothing lost or
     * duplicated), and the single ChunkSection uniform write maps every region of every layer to its own slot.
     */
    private static void layers() {
        check(VesperTerrainPlan.LAYERS.equals(List.of("solid", "cutout", "translucent")), "solid, cutout, translucent; tripwire stays vanilla");
        check(VesperTerrainPlan.LAYERS.get(VesperTerrainPlan.SOLID).equals("solid")
                && VesperTerrainPlan.LAYERS.get(VesperTerrainPlan.CUTOUT).equals("cutout")
                && VesperTerrainPlan.LAYERS.get(VesperTerrainPlan.TRANSLUCENT).equals("translucent"), "layer indices");
        check(VesperTerrainPlan.OPAQUE_LAYERS == 2 && VesperTerrainPlan.TRANSLUCENT == VesperTerrainPlan.OPAQUE_LAYERS,
                "translucent follows the edited-list layers");
        // Gating: nothing before the solid hook, cutout only once its own list went through the hook.
        check(VesperTerrainPlan.mayPlan(VesperTerrainPlan.SOLID, true, true, 2), "solid after its hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.SOLID, false, false, 50), "solid before its hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, true, false, 50), "cutout before its own hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, false, true, 50), "cutout before the solid hook");
        check(VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, true, true, 2), "cutout after both hooks");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, true, true, 1), "index 0 alone stays vanilla");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.TRANSLUCENT, true, false, 50), "translucent before its own hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.TRANSLUCENT, false, true, 50), "translucent before the solid hook");
        check(VesperTerrainPlan.mayPlan(VesperTerrainPlan.TRANSLUCENT, true, true, 2), "translucent after both hooks");
        check(!VesperTerrainPlan.mayPlan(3, true, true, 50) && !VesperTerrainPlan.mayPlan(-1, true, true, 50), "other layers refused");
        check(Arrays.equals(VesperTerrainPlan.uniformOffsets(3, 0, 5), new int[]{0, 3, 3, 8}), "uniform offsets from region counts");
        resortHook();
        failureLatch();

        Object matrix = new Object(), token = new Object();
        Random random = new Random(1623);
        int culledTotal = 0;
        for (int pass = 0; pass < 100; pass++) {
            List<VesperTerrainPlan.Result> results = new ArrayList<>();
            List<List<VesperTerrainPlan.Candidate>> inputs = new ArrayList<>();
            List<List<int[]>> rejected = new ArrayList<>();
            int[] sizes = new int[VesperTerrainPlan.LAYERS.size()];
            for (int l = 0; l < sizes.length; l++) {
                int n = 2 + random.nextInt(600);
                sizes[l] = n;
                List<VesperTerrainPlan.Candidate> list = new ArrayList<>();
                for (int i = 1; i < n; i++) {
                    if (random.nextInt(8) == 0) continue;
                    int sx = random.nextInt(32) - 16, sy = random.nextInt(8) - 4, sz = random.nextInt(32) - 16;
                    // Bases are unique across layers (one arena holds both).
                    list.add(candidate(i, sx, sy, sz, (l * 100_000 + i) * 4, 6 * (1 + random.nextInt(40)), 37, 70, -12, 1f, matrix));
                }
                inputs.add(list);
                // A layer that is not planned this frame (empty list or hook not seen) contributes no uniforms.
                // Rejected region AABBs are recorded so every undrawn section can be traced to one of them.
                List<int[]> rejectedBoxes = new ArrayList<>();
                rejected.add(rejectedBoxes);
                results.add(pass % 7 == l ? null : VesperTerrainPlan.plan(n, list, (a, b, c, d, e, f) -> {
                    if (a != 64) return true;
                    rejectedBoxes.add(new int[]{a, b, c, d, e, f});
                    return false;
                }, token));
            }
            int[] offsets = VesperTerrainPlan.uniformOffsets(results);
            check(offsets.length == sizes.length + 1 && offsets[0] == 0, "offset shape");
            int total = 0;
            for (int l = 0; l < sizes.length; l++) {
                var r = results.get(l);
                check(offsets[l] == total, "layer " + l + " starts after the previous layer's regions");
                if (r == null) continue;
                total += r.regions().size();
                // Each layer on its own: every list index kept or drawn exactly once, positions preserved.
                boolean[] seen = new boolean[sizes[l]];
                for (int k : r.keep()) seen[k] = true;
                check(seen[0], "layer " + l + " index 0 kept");
                Map<Integer, VesperTerrainPlan.Candidate> byBase = new HashMap<>();
                Map<Integer, VesperTerrainPlan.Candidate> byIndex = new HashMap<>();
                for (var cand : inputs.get(l)) { byBase.put(cand.baseVertex(), cand); byIndex.put(cand.index(), cand); }
                List<int[]> boxes = rejected.get(l);
                check(r.culled() == boxes.size(), "layer " + l + " one culled count per rejected region");
                for (var run : r.runs()) {
                    var region = r.regions().get(run.region());
                    // The combined uniform slot for this run is offsets[l] + run.region(), inside this layer's range.
                    int slot = offsets[l] + run.region();
                    check(slot >= offsets[l] && slot < offsets[l] + r.regions().size(), "uniform slot in layer range");
                    for (int i = run.first(); i < run.first() + run.length(); i++) {
                        var cand = byBase.get(r.bases()[i]);
                        check(cand != null && !seen[cand.index()], "layer " + l + " drawn once");
                        seen[cand.index()] = true;
                        check(!inAny(boxes, cand), "layer " + l + " no drawn section inside a rejected region");
                        check(region.x() + cand.place().dx() == cand.x() && region.y() + cand.place().dy() == cand.y()
                                && region.z() + cand.place().dz() == cand.z(), "layer " + l + " position preserved");
                    }
                }
                // Every section that is neither kept nor drawn must be a candidate inside a rejected region's AABB, and
                // that region must be the section's own (same region key as some rejected box's sections).
                Set<Long> rejectedRegions = new HashSet<>();
                for (int[] b : boxes) rejectedRegions.add(VesperTerrainPlan.place(b[0] >> 4, b[1] >> 4, b[2] >> 4).region());
                check(rejectedRegions.size() == boxes.size(), "layer " + l + " rejected boxes are distinct regions");
                culledTotal += boxes.size();
                for (int i = 0; i < seen.length; i++) {
                    if (seen[i]) continue;
                    var cand = byIndex.get(i);
                    check(cand != null, "layer " + l + " undrawn index " + i + " was a candidate");
                    check(inAny(boxes, cand) && rejectedRegions.contains(cand.place().region()),
                            "layer " + l + " undrawn index " + i + " belongs to a rejected region");
                }
                check(r.keep().length + r.taken() == sizes[l], "layer " + l + " counts add up");
            }
            check(offsets[sizes.length] == total, "total uniform slots");
        }
        check(culledTotal > 0, "region culling exercised");
    }

    /** Whether the candidate's section (block-space 16^3 box) lies inside one of the rejected region AABBs. */
    private static boolean inAny(List<int[]> boxes, VesperTerrainPlan.Candidate c) {
        int x0 = c.sectionX() * 16, y0 = c.sectionY() * 16, z0 = c.sectionZ() * 16;
        for (int[] b : boxes)
            if (x0 >= b[0] && y0 >= b[1] && z0 >= b[2] && x0 + 16 <= b[3] && y0 + 16 <= b[4] && z0 + 16 <= b[5]) return true;
        return false;
    }

    /**
     * Frame-frustum culling: the frustum is used only when fresh and at the exact camera position of the block-layer
     * pass, and it composes with the HiZ callback (a region is drawn only if both pass).
     */
    private static void frustum() {
        check(VesperTerrainPlan.frustumUsable(true, 10.5, 64.25, -3.0, 10.5, 64.25, -3.0), "fresh frustum at the camera");
        check(!VesperTerrainPlan.frustumUsable(false, 10.5, 64.25, -3.0, 10.5, 64.25, -3.0), "stale frustum refused");
        check(!VesperTerrainPlan.frustumUsable(true, 10.5, 64.25, -3.0, 10.5, 64.25, -2.0), "frustum elsewhere (debug capture) refused");
        check(VesperTerrainPlan.both(null, null) == null, "no tests: draw everything");
        VesperTerrainPlan.Visibility west = (a, b, c, d, e, f) -> d <= 0, low = (a, b, c, d, e, f) -> e <= 64;
        check(VesperTerrainPlan.both(west, null) == west && VesperTerrainPlan.both(null, low) == low, "single test unchanged");
        var both = VesperTerrainPlan.both(west, low);
        check(both.visible(-16, 0, 0, 0, 16, 16), "both pass");
        check(!both.visible(0, 0, 0, 16, 16, 16) && !both.visible(-16, 64, 0, 0, 80, 16), "either rejects");
        // Through the planner: regions rejected by the combined test are culled, the rest drawn.
        Object matrix = new Object(), token = new Object();
        var r = VesperTerrainPlan.plan(4, List.of(
                candidate(1, -1, 0, 0, 0, 6, 5, 6, 7, 1f, matrix),     // region x<0: drawn
                candidate(2, 9, 0, 0, 40, 6, 5, 6, 7, 1f, matrix),     // region x>0: culled by west
                candidate(3, -1, 5, 0, 80, 6, 5, 6, 7, 1f, matrix)),   // y above 64: culled by low
                both, token);
        check(r.culled() == 2 && r.regions().size() == 1 && r.taken() == 3 && r.keep().length == 1, "combined culling " + r);
    }

    // ---- translucent (stage 1c) ----

    /** The translucent path has its own switch on top of the module switch, off unless exactly "true". */
    private static void translucentSwitch() {
        String key = VesperTerrainPlan.TRANSLUCENT_KEY;
        check(key.equals("vesper.engine.vesperterrain.translucent"), "translucent switch key");
        String before = System.getProperty(key);
        try {
            System.clearProperty(key);
            check(!VesperTerrainPlan.translucentRequested(), "translucent off by default");
            System.setProperty(key, "auto");
            check(!VesperTerrainPlan.translucentRequested(), "translucent auto stays off");
            System.setProperty(key, "true");
            check(VesperTerrainPlan.translucentRequested(), "translucent on when requested");
        } finally {
            if (before == null) System.clearProperty(key); else System.setProperty(key, before);
        }
    }

    /** The draw hook recognises vanilla's translucent list in its own order or as a reversed view, nothing else. */
    private static void orientation() {
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < 5; i++) list.add(new Object());
        check(VesperTerrainPlan.orientation(list, list) == 0, "same list");
        check(VesperTerrainPlan.orientation(new ArrayList<>(list), list) == 0, "same order, other list");
        check(VesperTerrainPlan.orientation(list.reversed(), list) == 1, "reversed view");
        List<Object> reversedCopy = new ArrayList<>(list);
        Collections.reverse(reversedCopy);
        check(VesperTerrainPlan.orientation(reversedCopy, list) == 1, "reversed copy");
        List<Object> swapped = new ArrayList<>(list);
        Collections.swap(swapped, 1, 2);
        check(VesperTerrainPlan.orientation(swapped, list) == -1, "reordered list");
        check(VesperTerrainPlan.orientation(list.subList(0, 4), list) == -1, "shorter list");
        check(VesperTerrainPlan.orientation(new LinkedHashSet<>(list), list) == -1, "not a list");
        List<Object> foreign = new ArrayList<>(list);
        foreign.set(4, new Object());
        check(VesperTerrainPlan.orientation(foreign, list) == -1, "other objects");
    }

    /** Vanilla's sorted indices (2 or 4 bytes, native order) become 4-byte indices; anything odd is refused. */
    private static void widen() {
        int[] quads = {0, 1, 2, 2, 3, 0, 4, 5, 6, 6, 7, 4};
        ByteBuffer shorts = ByteBuffer.allocateDirect(4 + quads.length * 2).order(ByteOrder.nativeOrder());
        shorts.putInt(0xDEAD); // junk before the indices: reading starts at position()
        for (int q : quads) shorts.putShort((short) q);
        shorts.position(4);
        ByteBuffer dst = ByteBuffer.allocateDirect(256).order(ByteOrder.nativeOrder());
        check(VesperTerrainPlan.widenIndices(shorts, 12, 2, 8, dst), "short indices widened");
        check(dst.position() == 0 && dst.limit() == 48, "dst holds exactly the indices");
        for (int i = 0; i < quads.length; i++) check(dst.getInt(i * 4) == quads[i], "index " + i);
        check(shorts.position() == 4, "source untouched");
        ByteBuffer ints = ByteBuffer.allocateDirect(quads.length * 4).order(ByteOrder.nativeOrder());
        for (int q : quads) ints.putInt(q + 100);
        ints.flip();
        check(VesperTerrainPlan.widenIndices(ints, 12, 4, 108, dst) && dst.getInt(44) == 104, "int indices copied");
        check(!VesperTerrainPlan.widenIndices(ints, 12, 4, 107, dst), "index past the section's vertices refused");
        check(!VesperTerrainPlan.widenIndices(shorts, 7, 2, 8, dst), "not whole quads refused");
        check(!VesperTerrainPlan.widenIndices(shorts, 18, 2, 8, dst), "source too short refused");
        check(!VesperTerrainPlan.widenIndices(shorts, 12, 3, 8, dst), "unknown index size refused");
        check(!VesperTerrainPlan.widenIndices(null, 12, 2, 8, dst), "no sorted buffer refused");
        check(!VesperTerrainPlan.widenIndices(shorts, 12, 2, 8, ByteBuffer.allocateDirect(40).order(ByteOrder.nativeOrder())), "dst too small refused");
        ByteBuffer foreign = ByteBuffer.allocateDirect(256).order(
                ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        check(!VesperTerrainPlan.widenIndices(shorts, 12, 2, 8, foreign), "foreign dst order refused");
        // Index size: the declared type when it fits the buffer exactly, else the other size if that fits exactly.
        check(VesperTerrainPlan.indexSize(24, 12, 2) == 2 && VesperTerrainPlan.indexSize(48, 12, 4) == 4, "declared size fits");
        check(VesperTerrainPlan.indexSize(48, 12, 2) == 4 && VesperTerrainPlan.indexSize(24, 12, 4) == 2, "exact size wins over a wrong declaration");
        check(VesperTerrainPlan.indexSize(64, 12, 2) == 2 && VesperTerrainPlan.indexSize(30, 12, -1) == -1, "no exact fit: declared");
        // Short indices are unsigned: 0xFFFF is vertex 65535, not -1.
        ByteBuffer high = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 6; i++) high.putShort((short) 0xFFFF);
        high.flip();
        check(VesperTerrainPlan.widenIndices(high, 6, 2, 65536, dst) && dst.getInt(0) == 65535, "unsigned short index");
    }

    private static VesperTerrainPlan.Candidate tcand(int p, int sx, int sy, int sz, float visibility, Object matrix) {
        var c = candidate(p, sx, sy, sz, p * 100, 6 * (p + 1), 5, 6, 7, visibility, matrix);
        return new VesperTerrainPlan.Candidate(c.index(), c.place(), c.sectionX(), c.sectionY(), c.sectionZ(), c.baseVertex(),
                c.vertices(), c.count(), c.x(), c.y(), c.z(), c.visibility(), c.matrix(), c.atlasW(), c.atlasH(), p * 1000L);
    }

    private static List<VesperTerrainPlan.Segment> segments(int... triples) {
        List<VesperTerrainPlan.Segment> out = new ArrayList<>();
        for (int i = 0; i < triples.length; i += 3) out.add(new VesperTerrainPlan.Segment(triples[i], triples[i + 1], triples[i + 2]));
        return out;
    }

    /** The A A B _ B B A A draw order of the hand-written cases (regions A = x 0..127, B = x 128..255). */
    private static List<VesperTerrainPlan.Candidate> aabbaa(Object matrix, float fadeAt2) {
        return List.of(tcand(1, 0, 0, 0, 1f, matrix), tcand(2, 1, 0, 0, fadeAt2, matrix), tcand(3, 8, 0, 0, 1f, matrix),
                tcand(5, 9, 0, 0, 1f, matrix), tcand(6, 10, 0, 0, 1f, matrix), tcand(7, 2, 0, 0, 1f, matrix),
                tcand(8, 3, 0, 0, 1f, matrix));
    }

    /**
     * Region ordering for translucent: the submission order is vanilla's draw order, exactly. Stretches of consecutive
     * same-region sections become one multi-draw at their place; every other section stays a vanilla call in place.
     */
    private static void ordered() {
        Object matrix = new Object(), token = new Object();
        // Hand case: positions 0..8 = vanilla, A, A, B, (no mirror), B, B, A, A.
        var o = VesperTerrainPlan.planOrdered(9, aabbaa(matrix, 1f), null, token);
        check(o.base().regions().size() == 2 && o.base().regions().get(0).key() == VesperTerrainPlan.place(0, 0, 0).region(), "regions A then B");
        check(Arrays.equals(o.order(), new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8}), "order is vanilla's " + Arrays.toString(o.order()));
        check(o.segments().equals(segments(-1, 0, 1, 0, 1, 2, 1, 3, 1, -1, 4, 1, 1, 5, 2, 0, 7, 2)), "segments " + o.segments());
        check(o.vesperSegments() == 4 && o.vanillaSegments() == 2 && o.base().taken() == 7, "segment counts");
        check(o.counts()[0] == 0 && o.counts()[4] == 0 && o.counts()[1] == 12 && o.counts()[3] == 24, "counts aligned with order");
        check(o.bases()[5] == 500 && o.bases()[4] == 0 && o.indexBytes()[7] == 7000 && o.indexBytes()[0] == 0, "bases/index offsets aligned");
        // A region A section that is fading in stays a vanilla call at its own place, splitting A's stretch.
        o = VesperTerrainPlan.planOrdered(9, aabbaa(matrix, 0.5f), null, token);
        check(o.segments().equals(segments(-1, 0, 1, 0, 1, 1, -1, 2, 1, 1, 3, 1, -1, 4, 1, 1, 5, 2, 0, 7, 2)), "fading section in place " + o.segments());
        check(o.base().rejectedFade() == 1 && o.base().taken() == 6, "fade counted");
        // A culled region's sections vanish from the order; nothing else moves.
        o = VesperTerrainPlan.planOrdered(9, aabbaa(matrix, 1f), (a, b, c, d, e, f) -> a < 128, token);
        check(Arrays.equals(o.order(), new int[]{0, 1, 2, 4, 7, 8}), "culled B dropped " + Arrays.toString(o.order()));
        check(o.segments().equals(segments(-1, 0, 1, 0, 1, 2, -1, 3, 1, 0, 4, 2)), "segments after culling " + o.segments());
        check(o.base().culled() == 1 && o.base().taken() == 7 && o.base().regions().size() == 1, "culled region counted, still taken");
        // A long same-region stretch splits at the batch limit and stays in order.
        List<VesperTerrainPlan.Candidate> longRun = new ArrayList<>();
        int limit = TerrainBatch.LIMIT;
        for (int p = 1; p <= limit + 5; p++) longRun.add(tcand(p, p % 8, 0, (p / 8) % 8, 1f, matrix));
        o = VesperTerrainPlan.planOrdered(limit + 6, longRun, null, token);
        check(o.segments().equals(segments(-1, 0, 1, 0, 1, limit, 0, 1 + limit, 5)), "batch split " + o.segments());
        // Nothing to take: one vanilla call for the whole list.
        o = VesperTerrainPlan.planOrdered(4, List.of(), null, token);
        check(o.segments().equals(segments(-1, 0, 4)) && o.base().taken() == 0, "untouched list");

        // Randomised: order is a subsequence of vanilla's order with only culled sections removed; every section is
        // drawn exactly once (vanilla call or its own region's multi-draw) at its vanilla place, positions preserved.
        Random random = new Random(1641);
        int culledSeen = 0, splitsSeen = 0;
        for (int pass = 0; pass < 300; pass++) {
            int n = 2 + random.nextInt(pass % 10 == 0 ? 1200 : 300);
            List<VesperTerrainPlan.Candidate> list = new ArrayList<>();
            Map<Integer, VesperTerrainPlan.Candidate> byPos = new HashMap<>();
            // Walk the space in short coherent steps (as vanilla's traversal does) so stretches form and break; every
            // tenth pass stays in one region with every section mirrored, so stretches pass the batch limit.
            boolean still = pass % 10 == 0;
            int sx = 0, sy = 0, sz = 0;
            for (int p = 1; p < n; p++) {
                if (!still && random.nextInt(3) == 0) { sx += random.nextInt(5) - 2; sy = Math.floorMod(sy + random.nextInt(3) - 1, 8) - 4; sz += random.nextInt(5) - 2; }
                if (!still && random.nextInt(9) == 0) continue; // no mirror
                float fade = !still && random.nextInt(25) == 0 ? 0.5f : 1f;
                var c = tcand(p, sx, sy, sz, fade, matrix);
                list.add(c);
                byPos.put(p, c);
            }
            int parity = random.nextInt(2);
            VesperTerrainPlan.Visibility test = pass % 3 == 0 ? null : (a, b, c, d, e, f) -> Math.floorMod(a >> 7, 2) != parity || Math.floorMod(c >> 7, 3) != 0;
            o = VesperTerrainPlan.planOrdered(n, list, test, token);
            var base = o.base();
            boolean[] kept = new boolean[n];
            for (int k : base.keep()) kept[k] = true;
            check(kept[0] && o.order().length > 0 && o.order()[0] == 0 && o.segments().get(0).region() == -1, "position 0 first, vanilla");
            for (int k = 1; k < o.order().length; k++) check(o.order()[k] > o.order()[k - 1], "vanilla order kept");
            Set<Integer> inOrder = new HashSet<>();
            for (int p : o.order()) inOrder.add(p);
            Set<Long> drawnKeys = new HashSet<>();
            for (var r : base.regions()) drawnKeys.add(r.key());
            for (int p = 0; p < n; p++) {
                if (inOrder.contains(p)) continue;
                var c = byPos.get(p);
                check(!kept[p] && c != null && !drawnKeys.contains(c.place().region()), "only culled-region sections leave the order");
                culledSeen++;
            }
            int next = 0, vesper = 0, vanilla = 0;
            VesperTerrainPlan.Segment previous = null;
            for (var s : o.segments()) {
                check(s.first() == next && s.length() > 0, "segments tile the order");
                next += s.length();
                if (previous != null)
                    check(previous.region() != s.region() || s.region() >= 0 && previous.length() == TerrainBatch.LIMIT, "stretches maximal");
                if (previous != null && previous.region() == s.region()) splitsSeen++;
                if (s.region() < 0) {
                    vanilla++;
                    for (int k = s.first(); k < s.first() + s.length(); k++)
                        check(kept[o.order()[k]] && o.counts()[k] == 0 && o.bases()[k] == 0 && o.indexBytes()[k] == 0, "vanilla segment holds kept sections");
                } else {
                    vesper++;
                    check(s.length() <= TerrainBatch.LIMIT, "segment within the batch limit");
                    var region = base.regions().get(s.region());
                    for (int k = s.first(); k < s.first() + s.length(); k++) {
                        int p = o.order()[k];
                        var c = byPos.get(p);
                        check(!kept[p] && c != null && c.place().region() == region.key(), "region segment holds its own taken sections");
                        check(o.counts()[k] == c.count() && o.bases()[k] == c.baseVertex() && o.indexBytes()[k] == c.indexByte(), "draw arrays aligned");
                        check(region.x() + c.place().dx() == c.x() && region.y() + c.place().dy() == c.y()
                                && region.z() + c.place().dz() == c.z(), "position preserved");
                    }
                }
                previous = s;
            }
            check(next == o.order().length && vesper == o.vesperSegments() && vanilla == o.vanillaSegments(), "segment totals");
            check(base.keep().length + base.taken() == n, "counts add up");
        }
        check(culledSeen > 0 && splitsSeen > 0, "culling and batch splits exercised");

        // Why regions are not re-sorted by center (evidence, plain geometry): camera at the origin, region A = x,z in
        // [0,128), region B = x in [128,256), z in [0,128). A's center is nearer, yet A's corner section (x 112..128,
        // z 112..128) is farther than B's near section (x 128..144, z 0..16). Back-to-front blending needs the A section
        // first; a region-center sort would draw B (farther center) first and blend the two in the wrong order.
        double aCenter = Math.hypot(64, 64), bCenter = Math.hypot(192, 64);
        double aSection = Math.hypot(120, 120), bSection = Math.hypot(136, 8);
        check(aCenter < bCenter && aSection > bSection, "region-center sort reorders interleaved sections");
    }

    /** Scripted OrderedGpu: refuse the k-th setup, report an error on the k-th check, throw on the k-th multi-draw. */
    private static final class OrderedRecorder extends Recorder implements VesperTerrainPlan.OrderedGpu {
        int setups, errors, draws, refuseSetupAt = -1, errorAt = -1, throwAt = -1;
        @Override public boolean setup() { calls.add("setup"); return ++setups != refuseSetupAt; }
        @Override public int error() { calls.add("error"); return ++errors == errorAt ? 0x502 : 0; }
        @Override public void multiDraw(int first, int length) {
            calls.add("draw " + first + "+" + length);
            if (++draws == throwAt) throw new IllegalStateException("boom");
        }
        public void vanilla(int first, int length) { calls.add("vanilla " + first + "+" + length); }
    }

    /**
     * Translucent submission walks the segments in order; a failing region segment and every later one are drawn by
     * vanilla in place, so each section is drawn exactly once and the order never changes.
     */
    private static void orderedSubmission() {
        Object matrix = new Object(), token = new Object();
        var o = VesperTerrainPlan.planOrdered(9, aabbaa(matrix, 1f), null, token);
        List<String> region0 = List.of("clear", "uniform 0", "setup", "vao", "ibo");
        var gpu = new OrderedRecorder();
        var drawn = VesperTerrainPlan.drawOrdered(o, gpu, true);
        List<String> expected = new ArrayList<>(List.of("vanilla 0+1"));
        expected.addAll(region0); expected.addAll(List.of("draw 1+2", "error"));
        expected.addAll(List.of("clear", "uniform 1", "setup", "vao", "ibo", "draw 3+1", "error", "vanilla 4+1"));
        expected.addAll(List.of("clear", "uniform 1", "setup", "vao", "ibo", "draw 5+2", "error"));
        expected.addAll(region0); expected.addAll(List.of("draw 7+2", "error"));
        check(gpu.calls.equals(expected), "ordered submission " + gpu.calls);
        check(drawn.draws() == 4 && drawn.vanillaCalls() == 2 && drawn.failure() == null, "ordered counts " + drawn);
        // Refused setup on the second region segment: it and every later region segment go to vanilla, in place.
        gpu = new OrderedRecorder();
        gpu.refuseSetupAt = 2;
        drawn = VesperTerrainPlan.drawOrdered(o, gpu, true);
        expected = new ArrayList<>(List.of("vanilla 0+1"));
        expected.addAll(region0); expected.addAll(List.of("draw 1+2", "error", "clear", "uniform 1", "setup",
                "vanilla 3+1", "vanilla 4+1", "vanilla 5+2", "vanilla 7+2"));
        check(gpu.calls.equals(expected), "refused setup " + gpu.calls);
        check(drawn.draws() == 1 && drawn.vanillaCalls() == 5 && drawn.failure().contains("refused"), "refused counts " + drawn);
        // GL error after the first region draw: GL ignored that draw, so vanilla draws those sections in place.
        gpu = new OrderedRecorder();
        gpu.errorAt = 1;
        drawn = VesperTerrainPlan.drawOrdered(o, gpu, true);
        expected = new ArrayList<>(List.of("vanilla 0+1"));
        expected.addAll(region0); expected.addAll(List.of("draw 1+2", "error",
                "vanilla 1+2", "vanilla 3+1", "vanilla 4+1", "vanilla 5+2", "vanilla 7+2"));
        check(gpu.calls.equals(expected), "GL error " + gpu.calls);
        check(drawn.draws() == 0 && drawn.vanillaCalls() == 6 && drawn.failure().contains("0x502"), "GL error counts " + drawn);
        // An exception (no GL checks after the check frames): same in-place fallback, no error queries.
        gpu = new OrderedRecorder();
        gpu.throwAt = 2;
        drawn = VesperTerrainPlan.drawOrdered(o, gpu, false);
        check(gpu.calls.equals(List.of("vanilla 0+1", "uniform 0", "setup", "vao", "ibo", "draw 1+2",
                "uniform 1", "setup", "vao", "ibo", "draw 3+1", "vanilla 3+1", "vanilla 4+1", "vanilla 5+2", "vanilla 7+2")), "exception " + gpu.calls);
        check(drawn.draws() == 1 && drawn.failure().contains("boom"), "exception counts " + drawn);
        // Randomised: with a refusal at any segment, the issued draws and vanilla calls tile the order exactly once.
        Random random = new Random(1652);
        for (int pass = 0; pass < 200; pass++) {
            int n = 2 + random.nextInt(400);
            List<VesperTerrainPlan.Candidate> list = new ArrayList<>();
            int sx = 0, sz = 0;
            for (int p = 1; p < n; p++) {
                if (random.nextInt(4) == 0) { sx += random.nextInt(9) - 4; sz += random.nextInt(9) - 4; }
                if (random.nextInt(6) != 0) list.add(tcand(p, sx, 0, sz, 1f, matrix));
            }
            o = VesperTerrainPlan.planOrdered(n, list, null, token);
            gpu = new OrderedRecorder();
            gpu.refuseSetupAt = random.nextInt(o.vesperSegments() + 2);
            drawn = VesperTerrainPlan.drawOrdered(o, gpu, random.nextBoolean());
            int next = 0;
            for (String c : gpu.calls) {
                if (!c.startsWith("draw ") && !c.startsWith("vanilla ")) continue;
                String[] range = c.substring(c.indexOf(' ') + 1).split("\\+");
                check(Integer.parseInt(range[0]) == next, "drawn once, in order: " + c);
                next += Integer.parseInt(range[1]);
            }
            check(next == o.order().length, "every ordered section drawn");
            check((drawn.failure() == null) == (gpu.refuseSetupAt < 1 || gpu.refuseSetupAt > o.vesperSegments()), "failure iff refused");
        }
    }

    public static void main(String[] args) {
        run(new EngineMixinPlugin());
    }
}
