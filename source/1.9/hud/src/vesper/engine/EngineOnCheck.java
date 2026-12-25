package vesper.engine;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;
import vesper.engine.settings.VideoStats;

/**
 * The engine on by default: what runs in the Sodium and in the VulkanMod setup, the master switch, the refusal of both
 * renderers together, and one injected failure of each kind for every module that is on. Runs in its own JVM (EngineCheck
 * starts it), because a failed module stays off for the session.
 */
public final class EngineOnCheck {
    private EngineOnCheck() {}
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("engine on: " + what); }

    // Spelled out here on purpose: a change of the defaults has to be made twice.
    static final Set<String> SODIUM = Set.of("videosettings", "lightscan", "entityvis", "entityglow", "regionscan", "renderstack");
    static final Set<String> VULKANMOD = Set.of("videosettings", "lightscan", "entityvis");
    /** Every module that is on, plus taskbudget: off by default, but it must fail just as safely when switched on by hand. */
    static final Set<String> GUARDED = Set.of("videosettings", "taskbudget", "lightscan", "entityvis", "entityglow", "regionscan", "renderstack");
    static final Set<String> SCREEN = Set.of("videosettings");
    static final Set<String> NEVER = Set.of("vkprobe", "vkdevice", "vkterrain", "sodiumbridge", "vesperterrain", "vesperhiz", "terraincontract");

    private static final Map<String, String> VERSIONS = Map.of("sodium", "0.8.12+mc1.21.11", "vulkanmod", "0.6.8", "minecraft", "1.21.11");
    private static Predicate<String> mods(String... ids) { return Set.of(ids)::contains; }
    private static EngineConfig config(String... lines) {
        List<String> keys = new ArrayList<>(List.of(EngineConfig.MASTER));
        for (Module m : Modules.ALL) keys.add(m.id());
        return EngineConfig.parse(null, List.of(lines), keys);
    }
    /** Startup decisions as the game makes them, with the given mods. */
    private static Map<String, Modules.State> start(Predicate<String> loaded, Map<String, String> versions, EngineConfig config) {
        return Modules.snapshot(Modules.ALL, m -> Environment.adapt(m.id(), Modules.state(m, loaded, config),
                id -> Optional.ofNullable(loaded.test(id) ? versions.get(id) : null)));
    }
    private static Map<String, Modules.State> start(Predicate<String> loaded, String... lines) {
        return start(loaded, VERSIONS, config(lines));
    }
    private static Set<String> on(Map<String, Modules.State> states) {
        Set<String> out = new TreeSet<>();
        states.forEach((id, s) -> { if (s.on()) out.add(id); });
        return out;
    }

    public static void main(String[] args) throws IOException {
        EngineConfig.offlineCheck = true;
        System.clearProperty("vesper.engine");
        for (Module m : Modules.ALL) System.clearProperty("vesper.engine." + m.id());
        defaults();
        master();
        awaiting();
        // First: any later failure stops the hooks for good, and these need them running.
        runtime();
        targets();
        mixins();
        System.out.println("Vesper engine defaults and self-disable verified.");
    }

    private static void defaults() {
        var sodium = start(mods("sodium"));
        var vulkan = start(mods("vulkanmod"));
        check(on(sodium).equals(SODIUM), "Sodium setup " + on(sodium));
        check(on(vulkan).equals(VULKANMOD), "VulkanMod setup " + on(vulkan));
        check(on(start(mods())).equals(SCREEN), "no renderer mod: settings screen only");
        // Other mods of the presets do not switch anything else on.
        check(on(start(mods("sodium", "scalablelux", "c2me-base", "voxy", "krypton"))).equals(SODIUM), "FPS Boost mods");
        // Another Sodium build switches off only the modules tied to a build.
        var other = start(mods("sodium"), Map.of("sodium", "0.8.13+mc1.21.11"), config());
        check(!other.get("regionscan").on() && other.get("regionscan").reason().equals("unsupported Sodium 0.8.13+mc1.21.11")
                && on(other).containsAll(VULKANMOD), "other Sodium build " + on(other));

        // Both renderers: nothing runs, forced on or not, and every module says why.
        String[] forced = Modules.ALL.stream().map(m -> m.id() + "=on").toArray(String[]::new);
        for (var both : List.of(start(mods("sodium", "vulkanmod")), start(mods("sodium", "vulkanmod"), forced))) {
            check(on(both).equals(SCREEN), "both renderers " + on(both));
            both.forEach((id, s) -> check(s.on() || s.reason().contains("Sodium and VulkanMod replace the same part of the game, so only one of them can load.")
                    || s.reason().startsWith("requires "), "both: " + id + " " + s));
        }
        var engine = Modules.engine(mods("sodium", "vulkanmod"), config());
        check(!engine.on() && engine.reason().equals(AutoRules.BOTH), "engine off with both");
        check(Modules.engine(mods("sodium"), config()).on() && Modules.engine(mods("vulkanmod"), config()).on()
                && !Modules.engine(mods(), config()).on(), "engine per setup");

        for (var states : List.of(sodium, vulkan)) states.forEach((id, s) -> {
            String text = s.reason().toLowerCase(Locale.ROOT);
            check(!text.contains("verified") && !text.contains("fps") && !text.contains("faster"), id + " claims: " + text);
            check(!s.reason().isBlank() && (s.on() || s.reason().contains("off, ") && !s.reason().contains("off,  ")), id + " without a reason: " + s);
            check(!(NEVER.contains(id) && s.on()), id + " must stay off");
        });
        // A person's own choices win over the new defaults; auto follows them.
        var chosen = start(mods("sodium"), "entityvis=off", "frameclock=on", "lightscan=auto");
        check(chosen.get("entityvis").equals(new Modules.State(false, "config off"))
                && chosen.get("frameclock").equals(new Modules.State(true, "config on")) && chosen.get("lightscan").on(), "choices kept");
        // taskbudget changes when packets are applied: off unless a person asks for it.
        for (var states : List.of(sodium, vulkan))
            check(states.get("taskbudget").reason().contains("off, it delays terrain packets by up to one frame; waits for benchmarks"), "taskbudget reason");
        check(start(mods("sodium"), "taskbudget=on").get("taskbudget").on(), "taskbudget by hand");
        check(vulkan.get("entityglow").reason().contains("only once per entity"), "entityglow reason " + vulkan.get("entityglow"));
        String template = EngineConfig.template(Modules.ALL);
        check(template.contains("(auto: on with Sodium, off with VulkanMod)\nregionscan=auto") && template.contains("(auto: on)\nlightscan=auto")
                && template.contains("(auto: on with Sodium, off with VulkanMod)\nentityglow=auto") && template.contains("(auto: off)\ntaskbudget=auto")
                && template.contains("(auto: off)\nvkterrain=auto"), "config file comments");
    }

    private static void master() {
        List<String> all = new ArrayList<>(List.of("engine=off"));
        for (Module m : Modules.ALL) all.add(m.id() + "=on");
        for (var loaded : List.of(mods(), mods("sodium"), mods("vulkanmod"), mods("sodium", "vulkanmod"), mods("sodium", "voxy", "scalablelux"))) {
            var off = start(loaded, all.toArray(String[]::new));
            check(on(off).equals(SCREEN), "engine=off leaves " + on(off));
            off.forEach((id, s) -> check(s.on() || s.reason().equals("engine disabled in config"), id + " " + s));
            check(!Modules.engine(loaded, config("engine=off")).on(), "engine state");
        }
        check(on(start(mods("sodium"), "engine=off", "videosettings=off")).isEmpty(), "the screen has its own switch");
        System.setProperty("vesper.engine", "off");
        try {
            check(on(start(mods("sodium"), "engine=on", "framepool=on")).equals(SCREEN) && Modules.switchedOff(), "-D switch");
        } finally { System.clearProperty("vesper.engine"); }
        check(!Modules.switchedOff(), "switch released");
        // framepool goes with the modules it needs.
        check(start(mods("sodium"), "framepool=on").get("framepool").reason().equals("requires frameclock"), "framepool alone");
        // No hook of an engine module is selected any more.
        var plugin = new EngineMixinPlugin();
        var off = start(mods("sodium"), "engine=off");
        for (String id : SODIUM) check(plugin.applies("vesper.engine.mixin." + id + ".Any", off) == SCREEN.contains(id), "hooks of " + id);
    }

    /** The Sodium setup with every guarded module running. */
    private static Map<String, Modules.State> guarded() {
        var states = start(mods("sodium"), "taskbudget=on");
        check(on(states).equals(new TreeSet<>(GUARDED)), "guarded modules " + on(states));
        return states;
    }

    /** One failure must cost exactly one module. */
    private static void only(String failed, Map<String, Modules.State> before, String text) {
        var after = ModuleGuard.apply(before);
        Set<String> expected = new TreeSet<>(on(before));
        expected.remove(failed);
        check(on(after).equals(expected), failed + " failed, left " + on(after));
        check(after.get(failed).reason().startsWith("failed, off for this session: ") && after.get(failed).reason().contains(text),
                failed + " reason: " + after.get(failed));
        JsonObject entry = EngineReport.json(Map.of(failed, before.get(failed))).getAsJsonObject("modules").getAsJsonObject(failed);
        // The failure itself, not "awaiting hook" or another reason the module's counters give.
        String why = after.get(failed).reason();
        check(entry.get("state").getAsString().equals("off") && entry.get("reason").getAsString().equals(why), failed + " reported " + entry);
        check(Modules.session(Modules.module(failed).orElseThrow(), before).equals("This session: off (" + why + ")"), failed + " on the settings screen");
    }

    /** A hook that has not run yet reports "awaiting"; a failure of the module must not hide behind that. */
    private static void awaiting() {
        ModuleGuard.resetForCheck();
        RegionScan.resetForCheck();
        var on = Map.of("regionscan", new Modules.State(true, "config on"));
        check(reported(on).startsWith("awaiting "), "regionscan before its hook ran: " + reported(on));
        ModuleGuard.fail("regionscan", "injected");
        check(reported(on).equals("failed, off for this session: injected"), "failure before the hook ran: " + reported(on));
        // A module that is off by choice keeps that reason.
        check(reported(Map.of("regionscan", new Modules.State(false, "config off"))).equals("config off"), "off by choice");
        ModuleGuard.resetForCheck();
        RegionScan.resetForCheck();
    }
    private static String reported(Map<String, Modules.State> states) {
        return EngineReport.json(states).getAsJsonObject("modules").getAsJsonObject("regionscan").get("reason").getAsString();
    }

    /** Changed or missing target classes, before any mixin is selected. */
    private static void targets() throws IOException {
        var states = guarded();
        check(HookTargets.NEEDS.keySet().equals(GUARDED) && GUARDED.containsAll(SODIUM) && SODIUM.containsAll(VULKANMOD),
                "every module that is on has its targets listed");
        // This class file has none of the wanted methods: the target changed.
        byte[] wrong = VkVisibilityTarget.read(EngineOnCheck.class.getName());
        check(wrong != null, "own class file");
        for (String id : GUARDED) for (HookTargets.Reader reader : List.<HookTargets.Reader>of(owner -> null, owner -> wrong,
                owner -> new byte[]{1, 2, 3}, owner -> { throw new IOException("locked"); })) {
            ModuleGuard.resetForCheck();
            check(HookTargets.problem(id, reader) != null, id + " problem");
            HookTargets.ready(Map.of(id, states.get(id)), reader);
            only(id, states, "hook target changed");
        }
        ModuleGuard.resetForCheck();
        // An off module is not looked at.
        var off = Map.of("entityvis", new Modules.State(false, "config off"));
        check(HookTargets.ready(off, owner -> null).equals(off) && !ModuleGuard.failed("entityvis"), "off modules are skipped");

        // The real class files, when the caller has put them on the class path (no game class is loaded).
        int read = 0;
        for (String id : GUARDED) {
            if (VkVisibilityTarget.read(HookTargets.NEEDS.get(id).get(0).owner()) == null) continue;
            String problem = HookTargets.problem(id, VkVisibilityTarget::read);
            check(problem == null, id + " against the real class files: " + problem);
            read++;
        }
        System.out.println("Vesper engine: hook targets checked against real class files for " + read + " of " + GUARDED.size() + " modules");
    }

    /** Mixin refuses a hook, or a hook cannot be installed. */
    private static void mixins() {
        var states = guarded();
        var plugin = new EngineMixinPlugin(states);
        var handler = new EngineMixinErrors();
        for (String id : GUARDED) {
            ModuleGuard.resetForCheck();
            String mixin = "vesper.engine.mixin." + id + ".Any";
            check(plugin.shouldApplyMixin("Target", mixin), id + " selected");
            check(EngineMixinErrors.handle(mixin, "mixin not applied to Target", new IllegalStateException("injected")), id + " handled");
            only(id, states, "injected");
            check(!plugin.shouldApplyMixin("Target", mixin), id + " other hooks left out");
        }
        ModuleGuard.resetForCheck();
        check(!EngineMixinErrors.handle("other.mod.Mixin", "x", new Error()) && !EngineMixinErrors.handle(null, "x", new Error()), "other mods' errors");
        var error = org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler.ErrorAction.ERROR;
        check(handler.onApplyError("T", new Error(), null, error) == error && handler.onPrepareError(null, new Error(), null, error) == error, "action kept");

        // Installing: the first module fails, the second still installs.
        var install = new LinkedHashMap<>(states);
        check(EngineReport.install(install, "taskbudget", "packet hook", () -> { throw new NoSuchFieldException("injected"); }) == null, "no hook");
        check("ok".equals(EngineReport.install(install, "entityvis", "test hook", () -> "ok")), "next one installs");
        check(!install.get("taskbudget").on() && install.get("taskbudget").reason().contains("packet hook unavailable"), "install reason");
        only("taskbudget", states, "injected");
        // Modules that need a failed one go with it; nothing else does.
        ModuleGuard.resetForCheck();
        var all = new LinkedHashMap<String, Modules.State>();
        for (Module m : Modules.ALL) all.put(m.id(), new Modules.State(true, "x"));
        ModuleGuard.fail("vesperterrain", "injected");
        ModuleGuard.fail("farbudget", "injected");
        var left = ModuleGuard.apply(all);
        check(left.get("vesperhiz").reason().equals("requires vesperterrain, which failed")
                && left.get("framepool").reason().equals("requires farbudget, which failed") && on(left).size() == all.size() - 4, "dependants " + left);
        ModuleGuard.resetForCheck();
    }

    /** An exception inside the running hook: the caller gets the normal path, now and on every later call. */
    private static void runtime() {
        var states = guarded();
        for (String id : GUARDED) {
            ModuleGuard.resetForCheck();
            RuntimeException boom = new IllegalStateException("injected");
            String expected = "injected";
            switch (id) {
                case "regionscan" -> {
                    RegionScan.resetForCheck();
                    var entries = List.of(1L);
                    check(!RegionScan.skipCleanup(entries, t -> { throw boom; }), "Sodium scans itself");
                    // An empty cache was skipped before the failure; the predicate is not even asked any more.
                    check(!RegionScan.skipCleanup(List.of(), t -> false), "and keeps doing so");
                    check(!RegionScan.skipCleanup(entries, t -> { throw new AssertionError("probed after the failure"); }), "no probe");
                }
                case "taskbudget" -> {
                    var budget = new TaskBudget("1");
                    check(!budget.guarded(true, false, true, () -> { throw boom; }, () -> 0), "the game's loop goes on");
                    check(budget.guarded(false, true, true, () -> 0L, () -> 0) && !budget.guarded(true, false, true, () -> 0L, () -> 5), "loop test is the game's");
                }
                case "lightscan" -> {
                    BitSet data = new BitSet();
                    data.set(3);
                    check(LightScan.advance(0, 6, null, data, true) == 0, "section 0 visited");
                    check(LightScan.advance(1, 6, data, new BitSet(), true) == 1, "every section visited");
                    expected = "NullPointerException";
                }
                case "entityvis" -> {
                    var table = Map.of("cow", "A");
                    var entity = new EntityVis.Slot() {
                        boolean broken = true;
                        int used;
                        public EntityVis.Entry vesper$renderer() { used++; if (broken) throw new IllegalStateException("injected"); return new EntityVis.Entry(table, "cached"); }
                        public void vesper$renderer(EntityVis.Entry entry) { used++; }
                    };
                    check(EntityVis.lookup(entity, table) == null, "the game looks the renderer up");
                    // The slot works again and holds an answer: it must not be read or written any more.
                    entity.broken = false;
                    check(EntityVis.lookup(entity, table) == null, "and keeps doing so");
                    EntityVis.store(entity, table, "A");
                    check(entity.used == 1, "the cache is not touched after the failure");
                }
                case "entityglow" -> {
                    var entity = new EntityGlow.Slot() {
                        int used;
                        public long vesper$glowStamp() { used++; throw new IllegalStateException("injected"); }
                        public void vesper$glowStamp(long stamp) { used++; }
                    };
                    EntityGlow.open();
                    check(EntityGlow.lookup(entity) == EntityGlow.MISS, "the game's own outline check");
                    long passes = EntityGlow.frames;
                    // The rest of this pass and a whole later one, through every hook.
                    for (int pass = 0; pass < 2; pass++) {
                        EntityGlow.store(entity, true);
                        check(EntityGlow.lookup(entity) == EntityGlow.MISS, "and keeps doing so");
                        EntityGlow.close();
                        EntityGlow.open();
                    }
                    check(entity.used == 1 && EntityGlow.frames == passes, "no window opens and no answer is kept after the failure");
                }
                case "renderstack" -> {
                    RenderStack.corruptForCheck();
                    var stack = org.lwjgl.system.MemoryStack.stackGet();
                    int pointer = stack.getPointer();
                    long used = 0;
                    for (int i = 0; i < 3; i++) {
                        check(RenderStack.push() == stack, "LWJGL's own stack");
                        stack.pop();
                        check(stack.getPointer() == pointer, "pushed exactly once");
                        if (i == 0) used = RenderStack.fast + RenderStack.slow;
                    }
                    check(RenderStack.fast + RenderStack.slow == used, "the remembered stack is not used after the failure");
                    expected = "NullPointerException";
                }
                case "videosettings" -> {
                    VideoStats.broke(boom);
                    check(VideoStats.broken, "hooks stand down");
                }
                default -> throw new AssertionError("no failure injected for " + id);
            }
            only(id, states, expected);
        }
    }
}
