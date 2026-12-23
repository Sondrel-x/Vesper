package vesper.engine;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.class_1297;
import net.minecraft.class_1536;
import net.minecraft.class_310;
import net.minecraft.class_4076;
import net.minecraft.class_638;
import net.minecraft.class_746;
import net.minecraft.class_761;
import net.minecraft.class_846;
import net.minecraft.class_9817;

/**
 * Game-facing half of entityocclusion (1.21.11 intermediary names, checked against the 1.21.11 yarn mapping).
 * WorldRenderer fields are read by reflection, once per frame, so a missing or renamed field only switches the module
 * to vanilla (it can never stop the game from starting, as a failed @Shadow would).
 */
public final class EntityOcclusionHook {
    private EntityOcclusionHook() {}

    private static final MethodHandle BUILT_CHUNKS, VIEW_DISTANCE, WORLD, CAPTURED_FRUSTUM;
    private static final String INIT_FAILURE;
    static {
        MethodHandle list = null, view = null, world = null, captured = null;
        String failure = null;
        try {
            var lookup = MethodHandles.lookup();
            list = getter(lookup, "field_45616");      // ObjectArrayList<BuiltChunk> builtChunks
            view = getter(lookup, "field_4062");       // int viewDistance (chunks)
            world = getter(lookup, "field_4085");      // ClientWorld world
            captured = getter(lookup, "field_4056");   // Frustum capturedFrustum (debug frustum capture)
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failure = e.toString();
        }
        BUILT_CHUNKS = list; VIEW_DISTANCE = view; WORLD = world; CAPTURED_FRUSTUM = captured;
        INIT_FAILURE = failure;
    }
    private static MethodHandle getter(MethodHandles.Lookup lookup, String name) throws ReflectiveOperationException {
        Field f = class_761.class.getDeclaredField(name);
        f.setAccessible(true);
        return lookup.unreflectGetter(f);
    }

    /** HEAD of WorldRenderer.fillEntityRenderStates: snapshot builtChunks into the visible set when it changed. */
    public static void beginPass(class_761 renderer) {
        if (INIT_FAILURE != null) { EntityOcclusion.fail("WorldRenderer fields unavailable: " + INIT_FAILURE); return; }
        try {
            List<?> list = (List<?>) BUILT_CHUNKS.invoke(renderer);
            int viewDistance = (int) VIEW_DISTANCE.invoke(renderer);
            class_638 world = (class_638) WORLD.invoke(renderer);
            boolean captured = CAPTURED_FRUSTUM.invoke(renderer) != null;
            int n = list == null || world == null ? 0 : list.size();
            int bottom = world == null ? 0 : Math.floorDiv(world.method_31607(), 16);
            int top = world == null ? 0 : Math.floorDiv(world.method_31600(), 16);
            if (EntityOcclusion.begin(n, viewDistance, bottom, top, captured)) {
                for (int i = 0; i < n; i++) {
                    long p = ((class_846.class_851) list.get(i)).method_62975();
                    EntityOcclusion.addVisible(class_4076.method_18686(p), class_4076.method_18689(p), class_4076.method_18690(p));
                }
                EntityOcclusion.filled(n);
            }
            if (n > 0) {
                spot(list.get(0));
                spot(list.get(n - 1));
            }
        } catch (Throwable t) {
            EntityOcclusion.fail("visible section snapshot failed: " + t);
        }
    }
    private static void spot(Object chunk) {
        long p = ((class_846.class_851) chunk).method_62975();
        EntityOcclusion.spot(class_4076.method_18686(p), class_4076.method_18689(p), class_4076.method_18690(p));
    }

    /**
     * Entities that are never culled even when their sections are hidden: anything drawn through or across walls
     * (outline/glow), tethered to something that may be visible (leash, fishing line), mounted or carrying riders,
     * the camera entity, the local player and the crosshair target.
     */
    public static boolean exempt(class_1297 entity) {
        if (entity instanceof class_746 || entity instanceof class_1536) return true;
        if (entity.method_5765() || entity.method_5782()) return true;             // hasVehicle, hasPassengers
        if (entity instanceof class_9817 leashable && leashable.method_60953()) return true; // isLeashed
        if (entity.method_5851()) return true;                                      // isGlowing
        class_310 client = class_310.method_1551();
        if (client == null) return true;
        if (entity == client.method_1560() || entity == client.field_1692) return true; // camera entity, targetedEntity
        return client.method_27022(entity);                                         // hasOutline (spectator highlight, glow)
    }
}
