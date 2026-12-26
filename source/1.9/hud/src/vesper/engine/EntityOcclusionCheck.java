package vesper.engine;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;

/**
 * Pure checks for entityocclusion: an entity is culled only inside a usable entity pass, only when every section its
 * grown box touches is a reachable-but-not-reached section, and every guard (stale list, debug frustum capture, empty
 * list, camera section missing, world height, view-distance edge, huge boxes, bad boxes, other threads, a changed list,
 * frame-order violation) leaves vanilla's answer standing. Also: report honesty and module/mixin selection.
 */
final class EntityOcclusionCheck {
    private EntityOcclusionCheck() {}
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("entityocclusion: " + what); }

    public static void main(String[] args) { run(new EngineMixinPlugin()); }

    static final int VD = 12, BOTTOM = -4, TOP = 19; // overworld: y -64..319
    // Camera at block (8, 70, 8): section (0, 4, 0).
    static final double CX = 8, CY = 70, CZ = 8;
    static final int[][] VISIBLE = {{0, 4, 0}, {1, 4, 0}, {0, 3, 0}, {3, 3, 3}, {-1, 4, -1}};

    /** One frame as the hooks drive it: updateCamera (with applyFrustum inside), then the entity pass begins. */
    static void frame(boolean applyFrustum, int[][] visible) {
        EntityOcclusion.cameraStarting();
        if (applyFrustum) EntityOcclusion.listChanged(true);
        EntityOcclusion.cameraUpdated();
        pass(visible);
    }
    static void pass(int[][] visible) {
        if (EntityOcclusion.begin(visible.length, VD, BOTTOM, TOP, false)) {
            for (int[] s : visible) EntityOcclusion.addVisible(s[0], s[1], s[2]);
            EntityOcclusion.filled(visible.length);
        }
        if (visible.length > 0) {
            EntityOcclusion.spot(visible[0][0], visible[0][1], visible[0][2]);
            int[] last = visible[visible.length - 1];
            EntityOcclusion.spot(last[0], last[1], last[2]);
        }
    }
    /** A 0.6 x 1.8 x 0.6 mob standing at block (bx, by, bz), tested with margin for shadow radius 0.5. */
    static boolean mobHidden(double bx, double by, double bz) {
        return EntityOcclusion.hidden(bx - 0.3, by, bz - 0.3, bx + 0.3, by + 1.8, bz + 0.3, EntityOcclusion.margin(0.5f), CX, CY, CZ);
    }

    static void run(EngineMixinPlugin plugin) {
        try {
            sets();
            frames();
            module(plugin);
        } finally {
            EntityOcclusion.resetForCheck();
        }
        System.out.println("Vesper entity occlusion culling verified.");
    }

    static void sets() {
        var set = new EntityOcclusion.SectionSet();
        check(!set.contains(0, 0, 0) && set.size() == 0, "empty set");
        for (int x = -40; x < 40; x++) for (int z = -40; z < 40; z++) set.add(x, (x ^ z) & 15, z); // forces growth
        check(set.size() == 6400, "size after growth");
        for (int x = -40; x < 40; x++) for (int z = -40; z < 40; z++) {
            check(set.contains(x, (x ^ z) & 15, z), "member " + x + "," + z);
            check(!set.contains(x, ((x ^ z) & 15) + 16, z), "non-member " + x + "," + z);
        }
        set.add(5, 5, 5);
        set.add(5, 5, 5);
        check(set.size() == 6401, "duplicates counted once");
        // The one coordinate triple whose packed key equals the empty marker.
        check(EntityOcclusion.SectionSet.key(-2097152, 0, 0) == Long.MIN_VALUE, "sentinel triple");
        check(!set.contains(-2097152, 0, 0), "sentinel absent");
        set.add(-2097152, 0, 0);
        check(set.contains(-2097152, 0, 0) && set.size() == 6402, "sentinel stored");
        check(set.contains(-1, -4, -1) == false, "negative absent");
        set.add(-1, -4, -1);
        check(set.contains(-1, -4, -1), "negative coordinates");
        set.clear();
        check(set.size() == 0 && !set.contains(5, 5, 5) && !set.contains(-2097152, 0, 0), "clear");
    }

    static void frames() {
        EntityOcclusion.resetForCheck();
        Modules.State requested = new Modules.State(true, "explicit on");
        check(!EntityOcclusion.report(new JsonObject(), requested).on(), "no hooks yet: not engaged");
        check(!EntityOcclusion.active(), "inactive before any pass");
        check(!mobHidden(56, 70, 56), "no culling outside a pass");

        // A normal frame: list rebuilt, entity in an unreached section (3,4,3) is hidden.
        frame(true, VISIBLE);
        check(EntityOcclusion.rebuilds == 1, "rebuilt on applyFrustum");
        check(EntityOcclusion.active(), "active inside the pass");
        check(mobHidden(56, 70, 56), "mob in unreached section is hidden");
        check(!mobHidden(24, 70, 8), "mob in reached section (1,4,0) is drawn");
        check(!mobHidden(8, 70, 8), "mob in the camera section is drawn");
        // Box itself in (2,4,0) but within margin of reached (1,4,0): drawn.
        check(!mobHidden(32.5, 70, 8), "margin reaching a reached section keeps the mob");
        // Below: (3,3,3) is reached, (3,4,3) is not; a mob standing at y=64.2 grows down into (3,3,3): drawn.
        check(!mobHidden(56, 64.2, 56), "margin below reaching a reached section keeps the mob");
        check(mobHidden(56, 66, 40), "hidden when the grown box touches only unreached sections");
        // Guards: world height, view-distance edge, huge boxes, bad boxes.
        check(!mobHidden(56, 318.5, 56), "box above world height is left to vanilla");
        check(!mobHidden(56, -64.5, 56), "box below world height is left to vanilla");
        check(!mobHidden(8 + 16 * 11, 70, 8), "near the view-distance edge is left to vanilla");
        check(mobHidden(8 + 16 * 9, 70, 8), "inside the view distance is culled");
        check(!EntityOcclusion.hidden(0, 0, 0, 200, 200, 200, 1, CX, CY, CZ), "huge box left to vanilla");
        check(!EntityOcclusion.hidden(Double.NaN, 70, 56, 57, 71, 57, 1, CX, CY, CZ), "NaN box left to vanilla");
        check(!EntityOcclusion.hidden(56, 70, 56, 56, 70, 56, 1, CX, CY, CZ), "zero-size box left to vanilla");
        check(!EntityOcclusion.hidden(57, 70, 56, 56, 71, 57, 1, CX, CY, CZ), "inverted box left to vanilla");
        // Another thread never culls.
        boolean[] other = {true};
        Thread t = new Thread(() -> other[0] = mobHidden(56, 70, 56));
        t.start();
        try { t.join(); } catch (InterruptedException e) { throw new AssertionError(e); }
        check(!other[0], "other thread never culls");
        // Name tags: a hidden entity whose label vanilla would draw (through terrain) is kept, and counted as such.
        check(!EntityOcclusion.cull(true, false), "labelled entity (player name tag) is kept");
        check(!EntityOcclusion.cull(true, true), "labelled exempt entity is kept");
        check(EntityOcclusion.labelKept == 2 && EntityOcclusion.exempt == 0 && EntityOcclusion.entitiesCulled == 0, "label counted before exempt");
        check(!EntityOcclusion.cull(false, true), "exempt entity is kept");
        check(EntityOcclusion.exempt == 1 && EntityOcclusion.entitiesCulled == 0, "exempt counted");
        check(EntityOcclusion.cull(false, false), "unlabelled, non-exempt hidden entity is culled");
        EntityOcclusion.end();
        check(!EntityOcclusion.active() && !mobHidden(56, 70, 56), "no culling after the pass ends");
        check(EntityOcclusion.framesActive == 1 && EntityOcclusion.lastCulled == 1, "frame counters");

        // Report honesty: hooks seen and a usable frame -> engaged, with the proof counters.
        JsonObject entry = new JsonObject();
        check(EntityOcclusion.report(entry, requested).equals(requested), "engaged after a usable frame");
        for (String k : List.of("entitiesCulledByOcclusion", "blockEntitiesCulled", "entitiesChecked", "entitiesLabelKept", "framesActive", "rebuilds"))
            check(entry.has(k), "report has " + k);
        check(entry.get("entitiesCulledByOcclusion").getAsLong() == 1 && entry.get("blockEntitiesCulled").getAsLong() == 0, "report values");
        check(entry.get("entitiesLabelKept").getAsLong() == 2 && entry.get("entitiesExempt").getAsLong() == 1, "report label/exempt values");
        // EngineReport wires the module's report: same honesty through the registry path.
        var viaReport = EngineReport.json(Map.of(EntityOcclusion.ID, requested), null, null, null).getAsJsonObject("modules").getAsJsonObject(EntityOcclusion.ID);
        check(viaReport.get("state").getAsString().equals("on") && viaReport.has("entitiesCulledByOcclusion"), "EngineReport includes entityocclusion counters");
        var unhooked = EngineReport.json(Map.of(EntityOcclusion.ID, new Modules.State(false, "default")), null, null, null).getAsJsonObject("modules").getAsJsonObject(EntityOcclusion.ID);
        check(!unhooked.has("entitiesCulledByOcclusion") && unhooked.get("state").getAsString().equals("off"), "EngineReport leaves an off module bare");

        // Unchanged list (no applyFrustum, same size): no rebuild, still usable.
        frame(false, VISIBLE);
        check(EntityOcclusion.rebuilds == 1 && EntityOcclusion.active() && mobHidden(56, 70, 56), "reuse unchanged set");
        EntityOcclusion.end();
        // List size changed without the frustum hook: rebuilt.
        int[][] more = {{0, 4, 0}, {1, 4, 0}, {0, 3, 0}, {3, 3, 3}, {-1, 4, -1}, {3, 4, 3}};
        frame(false, more);
        check(EntityOcclusion.rebuilds == 2 && !mobHidden(56, 70, 56), "size change rebuilds; (3,4,3) now reached");
        EntityOcclusion.end();
        // reload/setWorld: rebuilt even at the same size.
        EntityOcclusion.listChanged(false);
        frame(false, VISIBLE);
        check(EntityOcclusion.rebuilds == 3 && mobHidden(56, 70, 56), "reset rebuilds");
        EntityOcclusion.end();

        // Stale: entity pass without updateCamera first.
        pass(VISIBLE);
        check(!EntityOcclusion.active() && !mobHidden(56, 70, 56), "pass without updateCamera never culls");
        EntityOcclusion.end();
        // Debug frustum capture.
        EntityOcclusion.cameraStarting(); EntityOcclusion.cameraUpdated();
        EntityOcclusion.begin(VISIBLE.length, VD, BOTTOM, TOP, true);
        check(!EntityOcclusion.active(), "captured frustum never culls");
        EntityOcclusion.end();
        // Empty list (another renderer drew terrain, or nothing reached yet).
        frame(true, new int[0][]);
        check(!EntityOcclusion.active(), "empty list never culls");
        EntityOcclusion.end();
        // Spot check fails (list changed under us without any hook): no culling this frame.
        frame(true, VISIBLE);
        check(EntityOcclusion.active(), "active before spot failure");
        EntityOcclusion.spot(9, 9, 9);
        check(!EntityOcclusion.active() && !mobHidden(56, 70, 56), "spot failure stops culling");
        EntityOcclusion.end();
        // Refill that does not match the list size (duplicate entries): not used.
        EntityOcclusion.cameraStarting(); EntityOcclusion.listChanged(true); EntityOcclusion.cameraUpdated();
        check(EntityOcclusion.begin(3, VD, BOTTOM, TOP, false), "refill requested");
        EntityOcclusion.addVisible(0, 4, 0); EntityOcclusion.addVisible(0, 4, 0); EntityOcclusion.addVisible(1, 4, 0);
        EntityOcclusion.filled(3);
        check(!EntityOcclusion.active(), "short refill not used");
        EntityOcclusion.end();
        // Camera section not in the set: whole frame left to vanilla.
        frame(true, new int[][]{{1, 4, 0}, {0, 3, 0}});
        check(!mobHidden(56, 70, 56), "camera section missing: no culling");
        EntityOcclusion.end();
        check(EntityOcclusion.framesCamera >= 1, "camera guard counted");
        check(EntityOcclusion.failure == null, "no failure so far");

        // Frame order violated: applyFrustum after the entity pass of the same frame -> vanilla for the session.
        frame(true, VISIBLE);
        EntityOcclusion.end();
        EntityOcclusion.listChanged(true);
        check(EntityOcclusion.failure != null, "late applyFrustum fails the module");
        frame(true, VISIBLE);
        check(!EntityOcclusion.active() && !mobHidden(56, 70, 56), "no culling after failure");
        EntityOcclusion.end();
        check(!EntityOcclusion.report(new JsonObject(), requested).on(), "failure reported as not engaged");

        // Missing hooks are reported as such.
        EntityOcclusion.resetForCheck();
        EntityOcclusion.cameraStarting(); EntityOcclusion.cameraUpdated();
        check(EntityOcclusion.report(new JsonObject(), requested).reason().contains("applyFrustum"), "missing frustum hook named");
        EntityOcclusion.resetForCheck();
        frame(true, VISIBLE);
        EntityOcclusion.end();
        EntityOcclusion.entityHookSeen = false;
        check(EntityOcclusion.report(new JsonObject(), requested).reason().contains("shouldRender"), "missing entity hook named");
        check(EntityOcclusion.margin(Float.NaN) == EntityOcclusion.MARGIN && EntityOcclusion.margin(100f) == EntityOcclusion.MARGIN + EntityOcclusion.MAX_SHADOW,
                "margin clamps shadow radius");
    }

    static void module(EngineMixinPlugin plugin) {
        Module m = EntityOcclusion.MODULE;
        check(m.id().equals(EntityOcclusion.ID) && !m.defaultOn(), "off by default");
        // Registered: discoverable, frozen at startup, and given an auto rule that is off in both setups.
        check(Modules.module(EntityOcclusion.ID).orElse(null) == m, "registered in Modules.ALL");
        check(Modules.STARTUP.containsKey(m.id()), "startup decision recorded");
        check(AutoRules.TABLE.containsKey(m.id()) && !AutoRules.TABLE.get(m.id()).anywhere(), "auto rule present and off");
        String key = "vesper.engine." + m.id(), saved = System.getProperty(key), master = System.getProperty("vesper.engine");
        try {
            System.clearProperty("vesper.engine");
            System.clearProperty(key);
            check(!Modules.state(m, id -> false).on(), "auto is off");
            System.setProperty(key, "on");
            check(Modules.state(m, id -> false).equals(new Modules.State(true, "explicit on")), "explicit on");
            for (String mod : EntityOcclusion.CONFLICTS)
                check(Modules.state(m, mod::equals).equals(new Modules.State(false, "conflicts with " + mod)), "refused with " + mod);
            System.setProperty("vesper.engine", "off");
            check(!Modules.state(m, id -> false).on(), "master off");
        } finally {
            if (saved == null) System.clearProperty(key); else System.setProperty(key, saved);
            if (master == null) System.clearProperty("vesper.engine"); else System.setProperty("vesper.engine", master);
        }
        var on = new Modules.State(true, "explicit on");
        for (String name : new String[]{"WorldRendererMixin", "EntityRendererMixin"}) {
            String mixin = "vesper.engine.mixin.entityocclusion." + name;
            check(plugin.applies(mixin, Map.of(m.id(), on)), name + " applies when on");
            check(!plugin.applies(mixin, Map.of(m.id(), new Modules.State(false, "default"))), name + " skipped when off");
            // Follows the startup decision (the package is a known module, never skipped as unknown).
            check(plugin.shouldApplyMixin("net.minecraft.class_761", mixin) == Modules.STARTUP.get(m.id()).on(), name + " follows startup");
        }
    }
}
