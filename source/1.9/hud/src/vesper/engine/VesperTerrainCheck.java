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
        layers();
        frustum();
        submission();
        System.out.println("Vesper terrain draw path verified.");
    }

    /** Records the GL-side calls of one submission; setup/error answers are scripted. */
    private static final class Recorder implements VesperTerrainPlan.Gpu {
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
     * Solid + cutout in one frame: each layer list is planned on its own (index 0 of each stays vanilla, nothing lost or
     * duplicated), and the single ChunkSection uniform write maps every region of every layer to its own slot.
     */
    private static void layers() {
        check(VesperTerrainPlan.LAYERS.equals(List.of("solid", "cutout")), "solid and cutout only; translucent stays vanilla");
        check(VesperTerrainPlan.LAYERS.get(VesperTerrainPlan.SOLID).equals("solid")
                && VesperTerrainPlan.LAYERS.get(VesperTerrainPlan.CUTOUT).equals("cutout"), "layer indices");
        // Gating: nothing before the solid hook, cutout only once its own list went through the hook.
        check(VesperTerrainPlan.mayPlan(VesperTerrainPlan.SOLID, true, true, 2), "solid after its hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.SOLID, false, false, 50), "solid before its hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, true, false, 50), "cutout before its own hook");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, false, true, 50), "cutout before the solid hook");
        check(VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, true, true, 2), "cutout after both hooks");
        check(!VesperTerrainPlan.mayPlan(VesperTerrainPlan.CUTOUT, true, true, 1), "index 0 alone stays vanilla");
        check(!VesperTerrainPlan.mayPlan(2, true, true, 50) && !VesperTerrainPlan.mayPlan(-1, true, true, 50), "other layers refused");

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

    public static void main(String[] args) {
        run(new EngineMixinPlugin());
    }
}
