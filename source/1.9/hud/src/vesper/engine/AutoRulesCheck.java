package vesper.engine;

import java.util.Set;

/** The rule table itself. What the two setups end up with is in EngineOnCheck. */
public final class AutoRulesCheck {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) { run(); }

    static void run() {
        var gpu = AutoRules.Gpu.classify("Intel", "Intel UHD Graphics 630");
        check(AutoRules.Gpu.classify("ATI Technologies Inc.", "AMD Radeon(TM) Graphics")
                .equals(new AutoRules.Gpu("AMD", "integrated")));
        check(AutoRules.Gpu.classify("ATI Technologies Inc.", "AMD Radeon RX 6600")
                .equals(new AutoRules.Gpu("AMD", "unknown")));
        var sodium = new AutoRules.Facts(4, gpu, Set.of("sodium", "voxy")::contains);
        var vulkan = new AutoRules.Facts(12, AutoRules.Gpu.UNKNOWN, "vulkanmod"::equals);
        var both = new AutoRules.Facts(12, AutoRules.Gpu.UNKNOWN, id -> true);
        var neither = new AutoRules.Facts(12, AutoRules.Gpu.UNKNOWN, id -> false);

        // Each setup reads its own switch and its own reason.
        var sample = new AutoRules.Rule(true, false, "", "not here");
        check(sample.decide("sample", sodium).on() && !sample.decide("sample", vulkan).on());
        check(sample.decide("sample", vulkan).reason().startsWith("auto sample: off, not here ["));
        check(!sample.decide("sample", both).on() && sample.decide("sample", both).reason().contains(AutoRules.BOTH));
        check(!sample.decide("sample", neither).on() && sample.decide("sample", neither).reason().contains(AutoRules.NO_SETUP));
        check(sample.decide("sample", sodium).reason().endsWith("[profile=sodium, logical CPUs=4, previous GPU=Intel/integrated]"));
        check(sample.summary().equals("on with Sodium, off with VulkanMod"));
        check(new AutoRules.Rule(false, true, "x").summary().equals("on with VulkanMod, off with Sodium"));

        var registered = Set.copyOf(Modules.ALL.stream().map(Module::id).toList());
        if (!AutoRules.TABLE.keySet().equals(registered))
            throw new AssertionError("Registered modules " + registered + " differ from auto rules " + AutoRules.TABLE.keySet());
        for (Module module : Modules.ALL) {
            var rule = AutoRules.TABLE.get(module.id());
            check(rule.anywhere() == module.defaultOn());
            // Off in a setup needs a reason, on needs none.
            check(rule.why().isEmpty() == rule.sodium() && rule.whyVulkanMod().isEmpty() == rule.vulkanmod());
            boolean screen = module.id().equals(AutoRules.SCREEN);
            for (var facts : new AutoRules.Facts[]{sodium, vulkan, both, neither}) {
                var state = rule.decide(module.id(), facts);
                check(state.on() == (screen || facts == sodium && rule.sodium() || facts == vulkan && rule.vulkanmod()));
                check(state.reason().startsWith("auto " + module.id() + ": "));
                // Nothing here has been benchmarked, so nothing may sound like it.
                check(!state.reason().contains("verified"));
            }
            String key = "vesper.engine." + module.id();
            String original = System.setProperty(key, "auto");
            try {
                var resolved = Modules.state(module, sodium.loaded());
                check(resolved.on() == rule.sodium() && resolved.reason().startsWith("auto " + module.id()));
            } finally {
                if (original == null) System.clearProperty(key);
                else System.setProperty(key, original);
            }
        }
    }
}
