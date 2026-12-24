package vesper.engine;

import java.util.Set;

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
        var vulkan = new AutoRules.Facts(12, AutoRules.Gpu.UNKNOWN, id -> true);
        var sample = new AutoRules.Rule(true, "small integrated", f ->
                f.processors() <= 4 && f.previousGpu().type().equals("integrated"));
        check(sample.decide("sample", sodium).on());
        var unknown = new AutoRules.Facts(4, AutoRules.Gpu.UNKNOWN, sodium.loaded());
        var unknownDecision = sample.decide("sample", unknown);
        check(!unknownDecision.on());
        check(unknownDecision.reason().contains("previous GPU=unknown/unknown"));
        check(!sample.decide("sample", vulkan).on());
        check(AutoRules.TABLE.get("farbudget").decide("farbudget", sodium).reason().contains("unverified"));
        check(AutoRules.TABLE.get("farbudget").decide("farbudget", vulkan).reason().contains("unmatched"));
        check(AutoRules.TABLE.get("lightbudget").decide("lightbudget", sodium).reason().contains("unmatched"));
        var registered = Set.copyOf(Modules.ALL.stream().map(Module::id).toList());
        if (!AutoRules.TABLE.keySet().equals(registered))
            throw new AssertionError("Registered modules " + registered + " differ from auto rules " + AutoRules.TABLE.keySet());
        var plan = AutoRules.TABLE.get(ThreadPlan.ID);
        var single = new AutoRules.Facts(6, gpu, "sodium"::equals);
        check(plan.decide(ThreadPlan.ID, single).reason().contains("unmatched"));
        check(plan.decide(ThreadPlan.ID, sodium).reason().contains("unverified"));
        for (Module module : Modules.ALL) {
            var rule = AutoRules.TABLE.get(module.id());
            boolean on = module.id().equals("videosettings");
            check(rule.verified() == on && module.defaultOn() == on);
            String key = "vesper.engine." + module.id();
            String original = System.setProperty(key, "auto");
            try {
                var resolved = Modules.state(module, sodium.loaded());
                check(resolved.on() == on && resolved.reason().startsWith("auto " + module.id()));
            } finally {
                if (original == null) System.clearProperty(key);
                else System.setProperty(key, original);
            }
            for (var facts : Set.of(sodium, unknown, vulkan)) {
                var state = rule.decide(module.id(), facts);
                check(state.on() == on);
                check(state.reason().startsWith("auto " + module.id()));
                if (facts.previousGpu().equals(AutoRules.Gpu.UNKNOWN))
                    check(state.reason().contains("previous GPU=unknown/unknown"));
            }
        }
    }
}
