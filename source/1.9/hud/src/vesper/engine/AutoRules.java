package vesper.engine;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;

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

    record Facts(int processors, Gpu previousGpu, Predicate<String> loaded) {
        String renderer() {
            return loaded.test("vulkanmod") ? "VulkanMod" : loaded.test("sodium") ? "Sodium" : "other";
        }

        /** Environment profile (standalone/sodium/vulkanmod/both/bridge); diagnostic in the reason, never an override. */
        String profile() {
            return Environment.classify(loaded).id;
        }
    }

    record Rule(boolean verified, String requirement, Predicate<Facts> matches) {
        Modules.State decide(String id, Facts facts) {
            boolean match = matches.test(facts);
            String reason = "auto " + id + " (" + requirement + "): "
                    + (!match ? "unmatched" : verified ? "verified" : "unverified")
                    + ", renderer=" + facts.renderer() + ", profile=" + facts.profile() + ", logical CPUs=" + facts.processors()
                    + ", previous GPU=" + facts.previousGpu().vendor() + "/" + facts.previousGpu().type();
            return new Modules.State(match && verified, reason);
        }
    }

    // Previous GPU is diagnostic only (optional, possibly stale render report).
    // GPU-specific rules must require positive current evidence and fail closed on UNKNOWN.
    // Candidate populations only. Verification requires evidence before enabling any row.
    // Every registered module needs a row (AutoRulesCheck). Rendering and timing rows stay unverified, so "auto" is off.
    static final Map<String, Rule> TABLE = Map.ofEntries(
        // On by default: a settings screen and the choices it keeps, not a rendering change that needs a benchmark.
        Map.entry("videosettings", new Rule(true, "all renderers", f -> true)),
        Map.entry(ThreadPlan.ID, new Rule(false, "at least two terrain pools", f ->
                List.of("sodium", "c2me-base", "voxy").stream().filter(f.loaded()).count() >= 2)),
        Map.entry("regionscan", new Rule(false, "Sodium", f -> f.renderer().equals("Sodium"))),
        Map.entry("cullreuse", new Rule(false, "Sodium", f -> f.renderer().equals("Sodium"))),
        Map.entry("taskbudget", new Rule(false, "all CPUs", f -> true)),
        Map.entry("lightscan", new Rule(false, "all CPUs", f -> true)),
        Map.entry("lightbudget", new Rule(false, "ScalableLux", f -> f.loaded().test("scalablelux"))),
        Map.entry("farbudget", new Rule(false, "Sodium + Voxy", f -> f.renderer().equals("Sodium") && f.loaded().test("voxy"))),
        Map.entry("entityvis", new Rule(false, "all GPUs", f -> true)),
        Map.entry("renderstack", new Rule(false, "Sodium", f -> f.renderer().equals("Sodium"))),
        Map.entry("frameclock", new Rule(false, "all (observe only)", f -> true)),
        Map.entry("uploadbudget", new Rule(false, "Sodium", f -> f.renderer().equals("Sodium"))),
        Map.entry("latencyprobe", new Rule(false, "all (observe only)", f -> true)),
        Map.entry("entityglow", new Rule(false, "all GPUs", f -> true)),
        Map.entry("framepool", new Rule(false, "requires frameclock and both terrain budgets", f -> true)),
        Map.entry("particlewrite", new Rule(false, "vanilla billboard writer", f -> true)),
        Map.entry("vkvisibilityprobe", new Rule(false, "VulkanMod without Sodium (observe only)",
                f -> f.renderer().equals("VulkanMod") && !f.loaded().test("sodium"))),
        Map.entry("terrainbatch", new Rule(false, "standalone (observe only)", f -> f.profile().equals("standalone"))),
        Map.entry("vesperterrain", new Rule(false, "standalone (vanilla renderer)", f -> f.profile().equals("standalone"))),
        Map.entry("vesperhiz", new Rule(false, "standalone + vesperterrain", f -> f.profile().equals("standalone"))),
        Map.entry("terraincontract", new Rule(false, "standalone (vanilla renderer)", f -> f.profile().equals("standalone"))),
        Map.entry("vkprobe", new Rule(false, "all GPUs (startup probe, observe only)", f -> true)),
        Map.entry("vkdevice", new Rule(false, "Vulkan test window (test only)", f -> true)),
        Map.entry("vkterrain", new Rule(false, "Vulkan terrain test window (test only)", f -> true)),
        Map.entry("sodiumbridge", new Rule(false, "Sodium + vkterrain (test only)", f -> f.renderer().equals("Sodium"))),
        Map.entry("vkgpu", new Rule(false, "Vulkan GpuDevice self-test (test only)", f -> true)),
        Map.entry("vkgame", new Rule(false, "the whole game on Vulkan (experimental)", f -> f.profile().equals("standalone"))),
        Map.entry("environment", new Rule(false, "all (startup record)", f -> true)),
        Map.entry("entityocclusion", new Rule(false, "standalone (vanilla section graph)", f -> f.profile().equals("standalone")))
    );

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
