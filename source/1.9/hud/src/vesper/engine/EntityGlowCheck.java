package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Map;

/**
 * Pure checks for the entityglow memo: it answers only inside a world-render pass on the opening thread, and any change
 * to what vanilla would answer (glowing effect added or removed, spectator outline key pressed or released) is picked up
 * at the next pass because every pass gets a fresh epoch.
 */
final class EntityGlowCheck {
    private EntityGlowCheck() {}
    static final class Fake implements EntityGlow.Slot {
        long stamp;
        public long vesper$glowStamp() { return stamp; }
        public void vesper$glowStamp(long s) { stamp = s; }
    }
    /** Stand-in for vanilla hasOutline: entity glowing (flag or effect) || spectator key held and entity is a player. */
    static final class World {
        boolean effect, keyHeld, spectator;
        int vanillaCalls;
        boolean vanilla(boolean isPlayer) { vanillaCalls++; return effect || spectator && keyHeld && isPlayer; }
    }
    /** What the mixin pair does: HEAD lookup, otherwise vanilla then RETURN store. */
    static boolean hasOutline(Object entity, World w, boolean isPlayer) {
        int c = EntityGlow.lookup(entity);
        if (c != EntityGlow.MISS) return c == 1;
        boolean r = w.vanilla(isPlayer);
        EntityGlow.store(entity, r);
        return r;
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("entityglow: " + what); }
    static void run(EngineMixinPlugin plugin) {
        long h0 = EntityGlow.hits, m0 = EntityGlow.misses;
        World w = new World();
        Fake cow = new Fake(), player = new Fake();

        // Report honesty: before any world-render pass the hook has not engaged, so an "on" request reports off.
        Modules.State requested = new Modules.State(true, "explicit on");
        if (EntityGlow.frames == 0)
            check(!EntityGlow.report(new JsonObject(), requested).on(), "no pass yet reports not engaged");

        // Outside a pass: always vanilla, nothing cached.
        EntityGlow.close();
        check(!hasOutline(cow, w, false) && !hasOutline(cow, w, false) && w.vanillaCalls == 2, "closed window runs vanilla");
        check(cow.stamp == 0, "closed window stores nothing");

        // Inside a pass: vanilla once per entity, then cached.
        EntityGlow.open();
        w.vanillaCalls = 0;
        check(!hasOutline(cow, w, false) && !hasOutline(cow, w, false) && !hasOutline(cow, w, false), "pass answers");
        check(w.vanillaCalls == 1, "one vanilla call per entity per pass");
        check(EntityGlow.hits - h0 == 2 && EntityGlow.misses - m0 == 1, "hit/miss counters");
        EntityGlow.close();
        JsonObject entry = new JsonObject();
        check(EntityGlow.report(entry, requested).equals(requested), "engaged after a pass");
        check(entry.get("passes").getAsLong() > 0, "passes counter reported");

        // Glowing effect added between passes: next pass sees it; removed: the pass after sees that.
        w.effect = true;
        check(hasOutline(cow, w, false), "closed window after effect added is vanilla (true)");
        EntityGlow.open();
        check(hasOutline(cow, w, false) && hasOutline(cow, w, false), "effect added picked up at next pass");
        EntityGlow.close();
        w.effect = false;
        EntityGlow.open();
        check(!hasOutline(cow, w, false), "effect removed picked up at next pass");
        EntityGlow.close();

        // Spectator outline key: only players, follows the key at pass granularity.
        w.spectator = true; w.keyHeld = true;
        EntityGlow.open();
        check(hasOutline(player, w, true) && !hasOutline(cow, w, false), "spectator key outlines players only");
        check(hasOutline(player, w, true), "spectator answer cached within the pass");
        EntityGlow.close();
        w.keyHeld = false;
        EntityGlow.open();
        check(!hasOutline(player, w, true), "key release picked up at next pass");
        EntityGlow.close();

        // A window left open by a cancelled pass is closed at the next client frame (close() at render HEAD);
        // a fresh open never reuses an older epoch even without a close in between.
        EntityGlow.open();
        check(!hasOutline(cow, w, false), "pass A");
        w.effect = true;
        EntityGlow.open();
        check(hasOutline(cow, w, false), "re-open without close still invalidates");
        EntityGlow.close();
        w.effect = false;

        // Other threads and non-slot objects never hit.
        EntityGlow.open();
        hasOutline(cow, w, false);
        int[] other = new int[1];
        Thread t = new Thread(() -> other[0] = EntityGlow.lookup(cow));
        t.start();
        try { t.join(); } catch (InterruptedException e) { throw new AssertionError(e); }
        check(other[0] == EntityGlow.MISS, "other thread misses");
        check(EntityGlow.lookup(new Object()) == EntityGlow.MISS, "non-slot objects fall through");
        EntityGlow.close();

        // One call per entity per pass, as with VulkanMod: nothing to reuse, so auto leaves the module off there.
        long before = EntityGlow.hits;
        for (int pass = 0; pass < 3; pass++) {
            EntityGlow.open();
            hasOutline(cow, w, false);
            hasOutline(player, w, true);
            EntityGlow.close();
        }
        check(EntityGlow.hits == before, "single calls never hit");

        // Mixin selection follows the module state; on by default with Sodium only.
        Module mod = Modules.ALL.stream().filter(x -> x.id().equals("entityglow")).findFirst().orElseThrow();
        check(mod.defaultOn(), "on by default");
        for (String name : new String[]{"EntityStampMixin", "OutlineMixin", "WorldPassMixin"}) {
            String mixin = "vesper.engine.mixin.entityglow." + name;
            check(plugin.applies(mixin, Map.of("entityglow", new Modules.State(true, "explicit on"))), "applies when on");
            check(!plugin.applies(mixin, Map.of("entityglow", new Modules.State(false, "default"))), "skipped when off");
        }
        String saved = System.getProperty("vesper.engine.entityglow");
        try {
            System.clearProperty("vesper.engine.entityglow");
            check(!Modules.state(mod, id -> false).on(), "auto is off without Sodium or VulkanMod");
            check(Modules.state(mod, "sodium"::equals).on() && !Modules.state(mod, "vulkanmod"::equals).on(), "auto is on with Sodium only");
            System.setProperty("vesper.engine.entityglow", "on");
            check(Modules.state(mod, id -> false).on(), "explicit on");
        } finally {
            if (saved == null) System.clearProperty("vesper.engine.entityglow");
            else System.setProperty("vesper.engine.entityglow", saved);
        }
        System.out.println("Vesper entity outline memo verified.");
    }
}
