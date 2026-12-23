package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * entityocclusion (M16 stage 2, option A): skip entities that lie wholly inside sections vanilla's section occlusion
 * graph did not reach this frame, i.e. sections whose terrain vanilla does not draw either.
 *
 * Evidence (1.21.11, intermediary; yarn mapping): WorldRenderer.fillEntityRenderStates(camera, frustum, tickCounter,
 * state) (class_761.method_72917) walks every client entity and asks EntityRenderManager.shouldRender (class_898.
 * method_3950 -> EntityRenderer.method_3933), which is a distance + frustum test only: an entity behind a hill or in a
 * cave under the player passes and gets its render state extracted and its model submitted. The section graph already
 * knows those sections are hidden: WorldRenderer.applyFrustum (method_38551) fills WorldRenderer.builtChunks
 * (field_45616) with every graph-reached section inside the frustum (ChunkRenderingDataPreparer.collectChunks walks the
 * octree of graph nodes; empty sections are graph nodes too, the renderer skips their empty layers later).
 *
 * Block entities: no saving, so no hook. fillBlockEntityRenderStates(camera, tickProgress, state) (method_74314) takes no
 * frustum because it walks builtChunks itself: vanilla already draws only the block entities of graph-visible sections
 * (plus the global "no culling" ones such as beacons, which must never be culled). blockEntitiesCulled is reported as 0
 * with that reason rather than adding a hook that would cull nothing.
 *
 * Exactness: the visible set is exactly the section list vanilla draws terrain from this frame. An entity is culled
 * only if its renderer's own culling box (EntityRenderer.getBoundingBox, the box vanilla frustum-tests), grown by
 * MARGIN plus its shadow radius (name tag, shadow, vanilla's own 0.5 growth), touches no section in that set, every
 * touched section lies inside world height and well inside the view distance (sections the graph could have reached),
 * the camera's own section is in the set, and the box spans at most MAX_SECTIONS sections. Never culled: entities the
 * renderer says cannot be culled (ignoreCameraFrustum and renderer overrides), entities whose name tag the renderer would
 * draw (EntityRenderer.hasLabel: player names and visible custom names use the see-through text layer, so vanilla shows
 * them through terrain), glowing or outlined entities, leashed
 * entities, vehicles and passengers, the camera entity and local player, the crosshair target, fishing bobbers (their
 * line reaches the player). Renderers that add their own reasons to draw (guardian and end-crystal beams) OR them onto
 * the base result we change, so those still draw. Rendering only: no tick, AI, sound or network code is touched.
 *
 * Fail-open: the set is used only on frames where WorldRenderer.updateCamera ran before the entity pass, no debug
 * frustum capture is active, the list is non-empty, and a spot check of the list's first and last sections passes; it is
 * rebuilt whenever applyFrustum ran (or reload/setWorld, or the list size changed). Any exception, any missing hook, any
 * call off the thread that opened the pass: vanilla's answer stands. Off by default. Not used with renderers that
 * replace vanilla's section graph (Sodium culls entities with its own graph; VulkanMod, Iris, Nvidium, Canvas, OptiFabric).
 * Pure Java (no Minecraft classes): the game-facing half is EntityOcclusionHook and the entityocclusion mixins.
 */
public final class EntityOcclusion {
    private EntityOcclusion() {}

    public static final String ID = "entityocclusion";
    /** Renderers that replace vanilla's section graph (builtChunks is empty or not what is drawn). Sodium culls entities itself. */
    static final Set<String> CONFLICTS = Set.of("sodium", "vulkanmod", "iris", "nvidium", "optifabric", "canvas");
    /** The registry entry: Modules.ALL, AutoRules.TABLE, EngineReport and EngineCheck (via EntityOcclusionCheck). 1.21.11 only. */
    public static final Module MODULE = new Module(ID, "Entity occlusion culling (vanilla section graph)", CONFLICTS, false, Optional.empty());

    /** Blocks added on every side of the renderer's culling box (vanilla grows it by 0.5; name tags sit ~0.5 above). */
    static final double MARGIN = 1.0;
    static final double MAX_SHADOW = 4.0;
    /** Boxes touching more sections than this (bosses, huge displays) are left to vanilla. */
    static final int MAX_SECTIONS = 64;
    /** Sections within this many sections of the view-distance edge are never treated as hidden (graph edge, storage wrap). */
    static final int VIEW_SLACK = 2;

    // ---- counters (vesper-engine.json); render thread, plain fields ----
    static long frames, framesActive, framesStale, framesCaptured, framesEmpty, framesCamera, framesSpotFailed,
            rebuilds, rebuildNanos, rebuildMaxNanos, checked, entitiesCulled, exempt, labelKept, outOfRange, tooLarge, badBox;
    static int lastCulled, peakCulled, lastVisible;
    static volatile boolean cameraHookSeen, frustumHookSeen, fillHookSeen, entityHookSeen;
    static volatile String failure;

    // ---- per-frame state ----
    private static final SectionSet VISIBLE = new SectionSet();
    private static boolean listDirty = true, cameraFresh, active;
    private static int lastListSize = -1, viewDistance, bottomSection, topSection, cameraState, frameCulled;
    private static Thread owner;

    // ---- hooks (render thread) ----
    /** HEAD of WorldRenderer.updateCamera: a new frame's section work starts. */
    public static void cameraStarting() { passSinceCamera = false; }
    /** RETURN of WorldRenderer.updateCamera: this frame's section list is final. */
    public static void cameraUpdated() { cameraHookSeen = true; cameraFresh = true; passSinceCamera = false; }
    /**
     * RETURN of WorldRenderer.applyFrustum (and reload/setWorld): builtChunks may hold different sections now. The
     * design assumes applyFrustum runs inside updateCamera, before the entity pass; if it ever runs after the entity
     * pass of the same frame, that pass used a list that was not final: switch to vanilla for the session.
     */
    public static void listChanged(boolean fromFrustum) {
        listDirty = true;
        if (!fromFrustum) return;
        frustumHookSeen = true;
        if (passSinceCamera) fail("applyFrustum ran after the entity pass (section list not final when entities were tested)");
    }
    private static boolean passSinceCamera;

    /**
     * HEAD of fillEntityRenderStates. Returns true when the caller must refill the set: addVisible for every list entry,
     * then filled(listSize). Afterwards the caller spot-checks with contains.
     */
    public static boolean begin(int listSize, int viewDistance, int bottomSection, int topSection, boolean captured) {
        fillHookSeen = true;
        active = false;
        frameCulled = 0;
        cameraState = 0;
        frames++;
        boolean fresh = cameraFresh;
        cameraFresh = false;
        if (failure != null) return false;
        if (!fresh || !frustumHookSeen) { framesStale++; return false; }
        if (captured) { framesCaptured++; listDirty = true; return false; }
        if (listSize <= 0) { framesEmpty++; listDirty = true; return false; }
        EntityOcclusion.viewDistance = viewDistance;
        EntityOcclusion.bottomSection = bottomSection;
        EntityOcclusion.topSection = topSection;
        owner = Thread.currentThread();
        if (listDirty || listSize != lastListSize) {
            VISIBLE.clear();
            listDirty = true; // until filled() confirms the refill
            rebuildStart = System.nanoTime();
            return true;
        }
        active = true;
        return false;
    }
    private static long rebuildStart;

    public static void addVisible(int sx, int sy, int sz) { VISIBLE.add(sx, sy, sz); }

    /** End of a refill: usable only if every list entry landed in the set (sections are unique in the list). */
    public static void filled(int listSize) {
        long took = System.nanoTime() - rebuildStart;
        rebuilds++;
        rebuildNanos += took;
        rebuildMaxNanos = Math.max(rebuildMaxNanos, took);
        if (VISIBLE.size() != listSize) { framesSpotFailed++; return; }
        listDirty = false;
        lastListSize = listSize;
        lastVisible = listSize;
        active = true;
    }

    /** Spot check of a list entry against the set; a miss means the set is stale: no culling this frame, refill next. */
    public static void spot(int sx, int sy, int sz) {
        if (active && !VISIBLE.contains(sx, sy, sz)) { active = false; listDirty = true; framesSpotFailed++; }
    }

    /** RETURN of fillEntityRenderStates. */
    public static void end() {
        passSinceCamera = true;
        if (active) {
            framesActive++;
            if (cameraState == 2) framesCamera++;
        }
        active = false;
        lastCulled = frameCulled;
        peakCulled = Math.max(peakCulled, frameCulled);
    }

    /** Cheap gate for the entity hook: inside this frame's usable entity pass, on the thread that opened it. */
    public static boolean active() {
        entityHookSeen = true;
        return active && failure == null && Thread.currentThread() == owner;
    }

    /** Growth applied to the renderer's culling box: MARGIN plus the shadow radius (capped). */
    public static double margin(float shadowRadius) {
        double s = shadowRadius > 0 && shadowRadius < Float.POSITIVE_INFINITY ? Math.min(shadowRadius, MAX_SHADOW) : 0;
        return MARGIN + s;
    }

    /**
     * True when the renderer's culling box (block coordinates), grown by margin, lies wholly in sections the graph
     * could have reached but did not. Camera position = the x/y/z vanilla passes to shouldRender.
     */
    public static boolean hidden(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                 double margin, double camX, double camY, double camZ) {
        if (!active()) return false;
        checked++;
        if (!finite(minX, minY, minZ, maxX, maxY, maxZ) || !finite(camX, camY, camZ, margin, 0, 0)
                || maxX < minX || maxY < minY || maxZ < minZ || (maxX - minX) + (maxY - minY) + (maxZ - minZ) == 0) {
            badBox++;
            return false;
        }
        int cx = section(camX), cy = section(camY), cz = section(camZ);
        if (cameraState == 0) {
            // The camera's section is the graph's start: if it is in world height it must be in the set.
            boolean inWorld = cy >= bottomSection && cy <= topSection;
            cameraState = !inWorld || VISIBLE.contains(cx, cy, cz) ? 1 : 2;
        }
        if (cameraState != 1) return false;
        int x0 = section(minX - margin), y0 = section(minY - margin), z0 = section(minZ - margin);
        int x1 = section(maxX + margin), y1 = section(maxY + margin), z1 = section(maxZ + margin);
        long count = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (count > MAX_SECTIONS || count <= 0) { tooLarge++; return false; }
        if (y0 < bottomSection || y1 > topSection) { outOfRange++; return false; }
        long lim = viewDistance - VIEW_SLACK;
        if (lim <= 0) { outOfRange++; return false; }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                long dx = x - cx, dz = z - cz;
                if (dx * dx + dz * dz > lim * lim) { outOfRange++; return false; }
            }
        }
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++)
                    if (VISIBLE.contains(x, y, z)) return false;
        return true;
    }

    /**
     * The entity passed hidden(): true to cull. Kept when the renderer would draw its label (name tags are drawn
     * through terrain: player names, visible custom names, the targeted mob's name) or when it is one we never cull
     * (glowing, leashed, passenger, target...). Labels take precedence so the counters show why players stayed.
     */
    public static boolean cull(boolean labelled, boolean exemptEntity) {
        if (labelled) { labelKept++; return false; }
        if (exemptEntity) { exempt++; return false; }
        entitiesCulled++;
        frameCulled++;
        return true;
    }

    /** Any thread: switch to vanilla for the rest of the session. */
    public static void fail(String why) {
        synchronized (EntityOcclusion.class) {
            if (failure != null) return;
            failure = why;
        }
        active = false;
        System.err.println("Vesper engine: entityocclusion back to vanilla: " + why);
    }

    private static int section(double v) { return Math.floorDiv((int) Math.floor(Math.max(-3.0e7, Math.min(3.0e7, v))), 16); }
    private static boolean finite(double a, double b, double c, double d, double e, double f) {
        return Double.isFinite(a) && Double.isFinite(b) && Double.isFinite(c) && Double.isFinite(d) && Double.isFinite(e) && Double.isFinite(f);
    }

    // ---- report ----
    static Modules.State report(JsonObject entry, Modules.State state) {
        entry.addProperty("entitiesCulledByOcclusion", entitiesCulled);
        entry.addProperty("blockEntitiesCulled", 0);
        entry.addProperty("blockEntities", "not hooked: vanilla fillBlockEntityRenderStates already walks only graph-visible sections");
        // Entities that passed vanilla's frustum test inside a usable frame and were tested against the visible set.
        entry.addProperty("entitiesChecked", checked);
        entry.addProperty("entitiesExempt", exempt);
        // Hidden by the graph but kept because vanilla would draw their name tag (drawn through terrain).
        entry.addProperty("entitiesLabelKept", labelKept);
        entry.addProperty("entitiesOutOfRange", outOfRange);
        entry.addProperty("entitiesTooLarge", tooLarge);
        entry.addProperty("entitiesBadBox", badBox);
        entry.addProperty("culledLastFrame", lastCulled);
        entry.addProperty("peakCulledInFrame", peakCulled);
        entry.addProperty("frames", frames);
        entry.addProperty("framesActive", framesActive);
        entry.addProperty("framesStale", framesStale);
        entry.addProperty("framesCaptured", framesCaptured);
        entry.addProperty("framesEmptyList", framesEmpty);
        entry.addProperty("framesCameraNotVisible", framesCamera);
        entry.addProperty("framesSpotFailed", framesSpotFailed);
        entry.addProperty("visibleSectionsLast", lastVisible);
        // Cost of the per-frame snapshot (only when applyFrustum changed the list).
        entry.addProperty("rebuilds", rebuilds);
        entry.addProperty("rebuildMsTotal", rebuildNanos / 1e6);
        entry.addProperty("rebuildMaxUs", rebuildMaxNanos / 1e3);
        entry.addProperty("cameraHookSeen", cameraHookSeen);
        entry.addProperty("frustumHookSeen", frustumHookSeen);
        entry.addProperty("fillHookSeen", fillHookSeen);
        entry.addProperty("entityHookSeen", entityHookSeen);
        if (failure != null) {
            entry.addProperty("failure", failure);
            return new Modules.State(false, "fell back to vanilla: " + failure);
        }
        if (!cameraHookSeen) return new Modules.State(false, "awaiting WorldRenderer.updateCamera hook");
        if (!frustumHookSeen) return new Modules.State(false, "awaiting WorldRenderer.applyFrustum hook");
        if (!fillHookSeen) return new Modules.State(false, "awaiting entity render-state pass hook");
        if (!entityHookSeen) return new Modules.State(false, "awaiting EntityRenderer.shouldRender hook");
        if (framesActive == 0) return new Modules.State(false, "no usable frames");
        return state;
    }

    /** Test seam: forget all per-session state (EntityOcclusionCheck only). */
    static void resetForCheck() {
        frames = framesActive = framesStale = framesCaptured = framesEmpty = framesCamera = framesSpotFailed = 0;
        rebuilds = rebuildNanos = rebuildMaxNanos = checked = entitiesCulled = exempt = labelKept = outOfRange = tooLarge = badBox = 0;
        lastCulled = peakCulled = lastVisible = 0;
        cameraHookSeen = frustumHookSeen = fillHookSeen = entityHookSeen = false;
        failure = null;
        VISIBLE.clear();
        listDirty = true; cameraFresh = false; active = false; passSinceCamera = false;
        lastListSize = -1; cameraState = 0; frameCulled = 0; owner = null;
    }

    /** Open-addressing set of section coordinates (no boxing, no fastutil dependency). */
    static final class SectionSet {
        private static final long EMPTY = Long.MIN_VALUE;
        private long[] keys = filled(1 << 12);
        private int size;
        private boolean hasEmptyKey;

        static long key(int x, int y, int z) {
            return ((long) (x & 0x3FFFFF) << 42) | ((long) (z & 0x3FFFFF) << 20) | (y & 0xFFFFF);
        }
        private static long[] filled(int n) { long[] a = new long[n]; Arrays.fill(a, EMPTY); return a; }
        private static int slot(long k, int mask) {
            long h = k * 0x9E3779B97F4A7C15L;
            return (int) (h ^ (h >>> 32)) & mask;
        }
        int size() { return size; }
        void clear() {
            if (size == 0 && !hasEmptyKey) return;
            Arrays.fill(keys, EMPTY);
            size = 0;
            hasEmptyKey = false;
        }
        void add(int x, int y, int z) {
            long k = key(x, y, z);
            if (k == EMPTY) { if (!hasEmptyKey) { hasEmptyKey = true; size++; } return; }
            if ((size + 1) * 2 > keys.length) grow();
            int mask = keys.length - 1;
            for (int i = slot(k, mask); ; i = (i + 1) & mask) {
                long cur = keys[i];
                if (cur == k) return;
                if (cur == EMPTY) { keys[i] = k; size++; return; }
            }
        }
        boolean contains(int x, int y, int z) {
            long k = key(x, y, z);
            if (k == EMPTY) return hasEmptyKey;
            int mask = keys.length - 1;
            for (int i = slot(k, mask); ; i = (i + 1) & mask) {
                long cur = keys[i];
                if (cur == k) return true;
                if (cur == EMPTY) return false;
            }
        }
        private void grow() {
            long[] old = keys;
            keys = filled(old.length * 2);
            int mask = keys.length - 1;
            for (long k : old) {
                if (k == EMPTY) continue;
                int i = slot(k, mask);
                while (keys[i] != EMPTY) i = (i + 1) & mask;
                keys[i] = k;
            }
        }
    }
}
