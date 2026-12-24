package vesper.engine;

import java.util.List;
import java.util.function.Predicate;

/**
 * Other mods that provide overlapping work, checked by Fabric mod id once at startup (mixin selection and the
 * environment record). A loaded mod is only "loaded": it does not prove that the mod, or the Vesper hook it gates,
 * engaged. Engagement is shown by each hook's own counters (module counters in vesper-engine.json, the "Vesper particle
 * hook" log line). Plain Java with no game or loader classes, so the mixin plugins can call it before any game class
 * loads. Every id here is a fabric.mod.json id taken from the pinned catalog (src/PresetMetadata.java) or from another
 * mod's declared Fabric breaks list (distanthorizons is in Iris's); none is guessed.
 */
public final class ProviderPolicy {
    private ProviderPolicy() {}

    /** Reported as loaded/not loaded in vesper-engine.json (environment.providersLoaded). Never required. */
    public static final List<String> IDS = List.of(
        "sodium","vulkanmod","iris","nvidium","voxy","distanthorizons",
        "scalablelux","krypton","c2me","lithium","ferritecore","immediatelyfast","modernfix","badoptimizations","vmp",
        "entityculling","moreculling","sodium-extra","sodiumrelief","dynamic_fps","particle_core","exordium","threadtweak");

    /**
     * Mods under which the Sodium particle section query is not tested: VulkanMod and Nvidium replace Sodium's terrain
     * renderer (its section visibility is not what is drawn), Iris adds shader and shadow passes the query was never
     * measured in, and Particle Core does its own particle culling. Embeddium is not listed: it is a NeoForge mod, and
     * Sodium's own fabric.mod.json breaks it.
     */
    static final List<String> PARTICLE_CONFLICTS = List.of("vulkanmod","nvidium","iris","particle_core");

    /** Null when the particle hook may be applied, else why not ("requires Sodium", "conflicts with iris"). */
    public static String particleBlocker(Predicate<String> has) {
        if(!has.test("sodium"))return "requires Sodium";
        for(String id:PARTICLE_CONFLICTS)if(has.test(id))return "conflicts with "+id;
        return null;
    }

    public static boolean canTestParticles(Predicate<String> has) {
        return particleBlocker(has)==null;
    }

    /** Two distant-terrain (LOD) providers: neither one's request budget describes what is drawn. */
    public static boolean multipleLods(Predicate<String> has) {
        return has.test("voxy") && has.test("distanthorizons");
    }

    // What the render mixin plugin decided for the particle hook, for the run log. Written once at mixin selection.
    private static volatile String particleSelection = "not recorded";
    public static void recordParticleSelection(String what) { if(what!=null)particleSelection=what; }
    public static String particleSelection() { return particleSelection; }
}
