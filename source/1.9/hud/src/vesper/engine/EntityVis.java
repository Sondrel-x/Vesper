package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Map;

/**
 * entityvis: per-entity renderer cache for the per-frame entity visibility pass.
 *
 * Measured (FPS Boost, normal play, JFR): EntityRenderDispatcher.getRenderer is 3.1% of the render thread, almost all
 * from shouldRender. Each call runs a pattern-matching type switch (players, mannequins) and then a hash lookup by
 * EntityType. An entity's type never changes, so the answer only changes when the renderer table is rebuilt (resource
 * reload assigns a new map). The cache stores (table, renderer) and is valid only while the dispatcher still holds that
 * exact table instance: reloads invalidate it with no event hook. Players and mannequins are never cached (their
 * renderer follows the skin model). On by default with Sodium and VulkanMod (AutoRules); there are no
 * conclusive results yet for its effect.
 */
public final class EntityVis {
    private EntityVis() {}

    /** Immutable pair, published by a single reference write: readers on any thread see a consistent pair. */
    public record Entry(Map<?,?> table, Object renderer) {}

    /** Implemented on Entity by the entityvis mixin. */
    public interface Slot {
        Entry vesper$renderer();
        void vesper$renderer(Entry entry);
    }

    // Approximate counters (plain fields, render-thread hot path; exact counts are not needed).
    static long hits, misses, uncacheable;

    /** Cached renderer for this entity and table, or null to let vanilla decide. */
    public static Object lookup(Object entity, Map<?,?> table) {
        if (failed) return null;
        try {
            if (!(entity instanceof Slot slot)) { uncacheable++; return null; }
            Entry e = slot.vesper$renderer();
            if (e != null && e.table() == table) { hits++; return e.renderer(); }
            misses++;
            return null;
        } catch (RuntimeException | LinkageError e) {
            ModuleGuard.fail("entityvis", "renderer cache failed", e);
            return null;
        }
    }

    public static void store(Object entity, Map<?,?> table, Object renderer) {
        if (failed) return;
        try {
            if (renderer != null && table != null && entity instanceof Slot slot) slot.vesper$renderer(new Entry(table, renderer));
        } catch (RuntimeException | LinkageError e) {
            ModuleGuard.fail("entityvis", "renderer cache failed", e);
        }
    }

    private static volatile boolean failed;
    static void stop() { failed = true; }

    static void report(JsonObject entry) {
        entry.addProperty("hits", hits);
        entry.addProperty("misses", misses);
        entry.addProperty("uncacheable", uncacheable);
    }
}
