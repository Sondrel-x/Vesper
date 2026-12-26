package vesper.engine;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;

/**
 * What "auto" means for each module, separately for the two supported setups: Sodium (OpenGL) and VulkanMod (Vulkan).
 * On means finished, reviewed and compatible with that setup. It is not a performance claim, and no reason may read
 * like one. Off rows carry the reason that vesper-engine.json and the settings screen show.
 */
final class AutoRules {
    private AutoRules() {}

    // Mixin selection precedes the GL context. Never assume a previous adapter is current.
    record Gpu(String vendor, String type) {
        static final Gpu UNKNOWN = new Gpu("unknown", "unknown");

        static Gpu classify(String vendor, String renderer) {
            String v = vendor.toLowerCase(Locale.ROOT);
            String r = renderer.toLowerCase(Locale.ROOT);
            if (v.contains("nvidia")) return new Gpu("NVIDIA", "unknown");
            if (v.contains("intel")) return new Gpu("Intel",
                    r.contains("uhd graphics") || r.contains("hd graphics") || r.contains("iris")
                            ? "integrated" : "unknown");
            if (v.contains("amd") || v.contains("advanced micro devices") || v.contains("ati technologies")) {
                boolean apu = r.contains("radeon") && (r.contains("ryzen") || r.contains("apu")
                        || r.equals("amd radeon(tm) graphics") || r.equals("amd radeon graphics"));
                return new Gpu("AMD", apu ? "integrated" : "unknown");
            }
            return UNKNOWN;
        }

        static Gpu previous() {
            try {
                var path = FabricLoader.getInstance().getGameDir().resolve("vesper-render.json");
                if (!Files.isRegularFile(path) || Files.size(path) > 65536) return UNKNOWN;
                var data = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                return classify(data.get("vendor").getAsString(), data.get("renderer").getAsString());
            } catch (Exception | LinkageError unavailable) {
                return UNKNOWN;
            }
        }
    }

    /** Diagnostic facts appended to every reason in square brackets. They never decide anything. */
    record Facts(int processors, Gpu previousGpu, Predicate<String> loaded) {
        Environment.Profile profile() { return Environment.classify(loaded); }
        String text() {
            return " [profile=" + profile().id + ", logical CPUs=" + processors
                    + ", previous GPU=" + previousGpu.vendor() + "/" + previousGpu.type() + "]";
        }
    }

    static final String SCREEN = "videosettings";
    static final String BOTH = "the engine is off: Sodium and VulkanMod replace the same part of the game, so only one of them can load.";
    static final String NO_SETUP = "the engine's default setups are Sodium and VulkanMod, and neither is loaded";

    /** sodium, vulkanmod: on by default in that setup. why, whyVulkanMod: the reason where it is off. */
    record Rule(boolean sodium, boolean vulkanmod, String why, String whyVulkanMod) {
        Rule(boolean sodium, boolean vulkanmod, String why) { this(sodium, vulkanmod, why, why); }
        boolean anywhere() { return sodium || vulkanmod; }

        Modules.State decide(String id, Facts facts) {
            boolean on = false;
            String text;
            if (id.equals(SCREEN)) {
                on = true;
                text = "on in every setup, so the engine can always be configured";
            } else switch (facts.profile()) {
                case SODIUM -> { on = sodium; text = on ? ON + "Sodium" : "off, " + why; }
                case VULKANMOD -> { on = vulkanmod; text = on ? ON + "VulkanMod" : "off, " + whyVulkanMod; }
                case BOTH, BRIDGE -> text = BOTH;
                default -> text = "off, " + (anywhere() ? NO_SETUP : why);
            }
            return new Modules.State(on, "auto " + id + ": " + text + facts.text());
        }

        /** For the config file's comments. */
        String summary() {
            if (sodium == vulkanmod) return sodium ? "on" : "off";
            return "on with " + (sodium ? "Sodium, off with VulkanMod" : "VulkanMod, off with Sodium");
        }
    }
    private static final String ON = "on, finished and reviewed for ";
    private static final String OBSERVE = "it only measures and changes nothing in the game";
    private static final String STANDALONE = "it belongs to Vesper's own terrain renderer, which is experimental and does not run with another renderer";
    private static final String VULKAN = "Vesper's own Vulkan renderer is experimental";

    // One row per registered module (AutoRulesCheck). Test-Gate.ps1 reads the two switches of each row from this source.
    static final Map<String, Rule> TABLE = Map.ofEntries(
        Map.entry("videosettings", new Rule(true, true, "")),
        // Same result as the original code. A part that changes network timing is never on by default.
        Map.entry("lightscan", new Rule(true, true, "")),
        Map.entry("entityvis", new Rule(true, true, "")),
        Map.entry("entityglow", new Rule(true, false, "", "the outline check runs only once per entity there, so there is no answer to reuse")),
        Map.entry("regionscan", new Rule(true, false, "", "it hooks Sodium's section cache, which VulkanMod does not use")),
        Map.entry("renderstack", new Rule(true, false, "", "it hooks Sodium's entity model renderer, which VulkanMod does not use")),
        // Waiting for evidence.
        Map.entry("taskbudget", new Rule(false, false, "it delays terrain packets by up to one frame; waits for benchmarks")),
        Map.entry("cullreuse", new Rule(false, false, "it changes which sections Sodium draws and still needs a visual check in the game",
                "it hooks Sodium's culling, which VulkanMod does not use")),
        Map.entry("uploadbudget", new Rule(false, false, "an earlier version made the worst stutters longer and the corrected one has no results yet",
                "it hooks Sodium's mesh uploads, which VulkanMod does not use")),
        Map.entry("framepool", new Rule(false, false, "it needs frameclock, uploadbudget and farbudget, which are off",
                "it needs Sodium's and Voxy's terrain budgets, which do not run with VulkanMod")),
        Map.entry(ThreadPlan.ID, new Rule(false, false, "it lowers the number of terrain worker threads, and its effect on chunk loading has no results yet",
                "it needs two supported terrain worker pools, Sodium's among them")),
        Map.entry("lightbudget", new Rule(false, false, "it delays ScalableLux light updates and still needs a visual check in the game")),
        Map.entry("farbudget", new Rule(false, false, "it replaces the distant terrain thread control and still needs a check in the game",
                "Voxy's distant terrain does not run with VulkanMod")),
        Map.entry("particlewrite", new Rule(false, false, "it works only with the game's own particle renderer, not with Sodium or VulkanMod")),
        // Measuring tools.
        Map.entry("frameclock", new Rule(false, false, OBSERVE)),
        Map.entry("latencyprobe", new Rule(false, false, OBSERVE)),
        Map.entry("vkvisibilityprobe", new Rule(false, false, OBSERVE)),
        Map.entry("terrainbatch", new Rule(false, false, OBSERVE)),
        Map.entry("environment", new Rule(false, false, "it only allows manual test overrides of the detected setup")),
        // Vesper's own renderers.
        Map.entry("vesperterrain", new Rule(false, false, STANDALONE)),
        Map.entry("vesperhiz", new Rule(false, false, STANDALONE)),
        Map.entry("terraincontract", new Rule(false, false, STANDALONE)),
        Map.entry("entityocclusion", new Rule(false, false, "it needs the game's own section list, which Sodium and VulkanMod replace")),
        Map.entry("vkprobe", new Rule(false, false, VULKAN)),
        Map.entry("vkdevice", new Rule(false, false, VULKAN)),
        Map.entry("vkgame", new Rule(false, false, VULKAN)),
        Map.entry("vkgpu", new Rule(false, false, VULKAN)),
        Map.entry("vkterrain", new Rule(false, false, VULKAN)),
        Map.entry("sodiumbridge", new Rule(false, false, "private test code, not part of released files"))
    );

    /** A module's default for the config file's comments. */
    static String summary(Module module) {
        Rule rule = TABLE.get(module.id());
        return rule == null ? module.defaultOn() ? "on" : "off" : rule.summary();
    }

    private static class Startup {
        static final Gpu GPU = Gpu.previous();
    }

    static Modules.State decide(Module module, Predicate<String> loaded) {
        Rule rule = TABLE.get(module.id());
        if (rule == null) return new Modules.State(module.defaultOn(), "default");
        try {
            return rule.decide(module.id(), new Facts(Runtime.getRuntime().availableProcessors(), Startup.GPU, loaded));
        } catch (RuntimeException | LinkageError unavailable) {
            return new Modules.State(false, "auto " + module.id() + ": startup facts unavailable");
        }
    }
}
