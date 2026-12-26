package vesper.engine;

import com.google.gson.JsonObject;

/**
 * entityglow: answer MinecraftClient.hasOutline(entity) once per entity per world-render pass.
 *
 * Cost path (1.21.11, intermediary): hasOutline (class_310.method_27022) is
 *   entity.isGlowing() || player != null && player.isSpectator() && spectatorOutlinesKey.isPressed() && type == PLAYER
 * and LivingEntity overrides isGlowing (class_1309.method_5851, a 30-byte method) as
 *   super.isGlowing() || !this.P() && this.hasStatusEffect(StatusEffects.GLOWING)
 * so a non-glowing living entity can pay the shared-flag read plus a status-effect map lookup on each call. Normal-play
 * JFR puts this at ~1.5% of the render thread. The memo only saves repeat calls within one pass: hits/misses in
 * vesper-engine.json show how many calls per entity per pass there really are (hits ~ 0 means no saving).
 *
 * Exactness: the answer is cached only inside GameRenderer.renderWorld on the thread that opened the window, keyed by a
 * per-pass epoch. Everything the answer depends on (shared glowing flag, status effects, spectator game mode, the outline
 * key) changes only outside that window: packets and ticks run before it in MinecraftClient.render, GLFW key polling runs
 * after it. The window is closed at the end of renderWorld and again at the start of every client frame, so a cancelled
 * or failed renderWorld can never leave it open across a tick. Calls outside the window, from other threads, or on
 * objects without the per-entity slot run vanilla. If any mixin does not apply the window never opens: fail-open.
 *
 * On by default with Sodium only (AutoRules); there are no conclusive results yet for its effect. In the 1.21.11 class
 * files hasOutline has one caller, EntityRenderer.updateRenderState (class_897.method_62354), once per entity. Sodium 0.8.12 adds a second one
 * (SodiumWorldRenderer.isEntityVisible), which is the repeat the memo can answer. VulkanMod 0.6.8 has none, so there every
 * call would be a miss: that is why an earlier VulkanMod run reported 0 hits.
 */
public final class EntityGlow {
    private EntityGlow() {}

    /** Implemented on Entity by the entityglow mixin: (epoch << 1) | answer, 0 = never cached. */
    public interface Slot {
        long vesper$glowStamp();
        void vesper$glowStamp(long stamp);
    }

    public static final int MISS = -1;

    private static long nextEpoch = 1;
    private static long epoch;          // 0 = window closed
    private static Thread owner;

    // Approximate counters (plain fields, render-thread hot path).
    static long hits, misses, outside, frames;

    /** Start of a world-render pass: a fresh epoch makes every earlier answer stale. */
    public static void open() {
        if (failed) return;
        owner = Thread.currentThread();
        epoch = nextEpoch++;
        frames++;
    }

    /** End of the pass (and start of each client frame): no answers until the next pass. */
    public static void close() {
        epoch = 0;
    }

    /** Cached answer (0 or 1) for this pass, or MISS to let vanilla decide. */
    public static int lookup(Object entity) {
        if (failed) return MISS;
        long e = epoch;
        if (e == 0 || Thread.currentThread() != owner) { outside++; return MISS; }
        try {
            if (!(entity instanceof Slot slot)) { outside++; return MISS; }
            long stamp = slot.vesper$glowStamp();
            if (stamp >>> 1 == e) { hits++; return (int) (stamp & 1); }
            misses++;
        } catch (RuntimeException | LinkageError error) {
            ModuleGuard.fail("entityglow", "outline memo failed", error);
        }
        return MISS;
    }

    /** Checked by open, lookup and store: from the first failure on every call runs the game's own check. */
    private static volatile boolean failed;
    static void stop() { failed = true; epoch = 0; }

    /** Remember vanilla's answer for the rest of this pass. */
    public static void store(Object entity, boolean outline) {
        if (failed) return;
        long e = epoch;
        try {
            if (e == 0 || Thread.currentThread() != owner || !(entity instanceof Slot slot)) return;
            slot.vesper$glowStamp(e << 1 | (outline ? 1 : 0));
        } catch (RuntimeException | LinkageError error) {
            ModuleGuard.fail("entityglow", "outline memo failed", error);
        }
    }

    /** Engaged only once the world-pass hook opened at least one window (passes > 0). */
    static Modules.State report(JsonObject entry, Modules.State state) {
        entry.addProperty("hits", hits);
        entry.addProperty("misses", misses);
        entry.addProperty("outsideWindow", outside);
        entry.addProperty("passes", frames);
        if (frames == 0) return new Modules.State(false, "awaiting world render pass hook");
        return state;
    }
}
