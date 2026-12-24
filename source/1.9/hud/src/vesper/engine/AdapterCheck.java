package vesper.engine;

import java.util.*;
import java.util.function.Function;

/**
 * Version adapters (Fabric VersionPredicate plus an optional exact build pin), checked in Modules.state before any
 * mixin is selected. Same pins as the checks they replace; fail closed on anything unparseable. No game required,
 * only the Fabric loader API on the classpath.
 */
final class AdapterCheck {
    private AdapterCheck() {}
    private static void check(boolean ok,String what) { if(!ok)throw new AssertionError(what); }
    private static Environment.Adapter adapter(String module) { return Environment.adapter(module).orElseThrow(); }
    private static Function<String,Optional<String>> installed(Map<String,String> versions) {
        return id->Optional.ofNullable(versions.get(id));
    }

    static void run() {
        // Every adapter belongs to a registered module; one per module and mod.
        Set<String> seen=new HashSet<>();
        for(Environment.Adapter a:Environment.ADAPTERS) {
            check(Modules.module(a.module()).isPresent(),"registered "+a.module());
            check(seen.add(a.module()+"/"+a.mod()),"duplicate adapter "+a.module());
        }
        check(seen.equals(Set.of("regionscan/sodium","cullreuse/sodium","renderstack/sodium","sodiumbridge/sodium","farbudget/voxy",
                "lightbudget/scalablelux")),"adapter set");

        // lightbudget: the hook reads private fields of exactly this ScalableLux build (LightBudgetHook).
        var light=adapter("lightbudget");
        check(light.matches("0.1.6+fabric.c25518a"),"ScalableLux pinned build");
        for(String v:List.of("0.1.6+fabric.other","0.1.7+fabric.c25518a","0.1.5+fabric.c25518a","0.1.6","","not a version"))
            check(!light.matches(v),"ScalableLux "+v);
        check(!light.matches(null),"null version");
        check(light.check("0.1.7+fabric.x").equals(new Modules.State(false,"unsupported ScalableLux 0.1.7+fabric.x")),"reason");
        check(light.check(null).equals(new Modules.State(false,"unsupported ScalableLux ")),"missing version");
        check(light.check("0.1.6+fabric.c25518a").on(),"verdict on");

        // Sodium pins agree with CullReuse.version (still checked in Modules.state for the Sodium-gated modules).
        for(String module:List.of("regionscan","cullreuse","sodiumbridge")) {
            var a=adapter(module);
            for(String v:List.of("0.8.12+mc1.21.11","0.8.13+mc1.21.11","0.8.11+mc1.21.11","0.8.12+mc1.21.10","0.8.12",""))
                check(a.matches(v)==CullReuse.version(v).on(),module+" agrees with CullReuse on "+v);
            check(a.matches("0.8.12+mc1.21.11"),module+" pinned build");
        }
        // renderstack: any Sodium 0.8.x (was startsWith("0.8.")).
        var stack=adapter("renderstack");
        for(String v:List.of("0.8.0+mc1.21.11","0.8.12+mc1.21.11","0.8.99"))check(stack.matches(v),"Sodium "+v);
        for(String v:List.of("0.9.0+mc1.21.11","0.7.9+mc1.21.4","1.0.0",""))check(!stack.matches(v),"Sodium "+v);
        // farbudget: exactly Voxy 0.2.16-beta (was equals in Modules.state).
        var far=adapter("farbudget");
        check(far.matches("0.2.16-beta"),"Voxy pinned");
        for(String v:List.of("0.2.17-beta","0.2.16","0.2.15-beta",""))check(!far.matches(v),"Voxy "+v);

        // A broken predicate fails closed, never open.
        check(!new Environment.Adapter("x","m","M","not a predicate >>",null).matches("1.0.0"),"bad predicate");

        // Environment.adapt: off decisions pass through untouched; on decisions keep their reason when every adapter
        // matches; any mismatch, missing mod or failed lookup turns them off with the adapter's reason.
        var on=new Modules.State(true,"config on");
        var off=new Modules.State(false,"explicit off");
        Function<String,Optional<String>> good=installed(Map.of("scalablelux","0.1.6+fabric.c25518a","sodium","0.8.12+mc1.21.11",
                "voxy","0.2.16-beta"));
        Function<String,Optional<String>> newer=installed(Map.of("scalablelux","0.1.7+fabric.c25518a","sodium","0.9.0+mc1.21.11",
                "voxy","0.2.17-beta"));
        Function<String,Optional<String>> throwing=id->{throw new IllegalStateException("loader gone");};
        for(String module:List.of("regionscan","cullreuse","renderstack","sodiumbridge","farbudget","lightbudget")) {
            check(Environment.adapt(module,on,good).equals(on),module+" supported");
            check(!Environment.adapt(module,on,newer).on(),module+" unsupported");
            check(!Environment.adapt(module,on,installed(Map.of())).on(),module+" missing mod");
            check(!Environment.adapt(module,on,throwing).on(),module+" failed lookup");
            check(Environment.adapt(module,off,throwing).equals(off),module+" off untouched");
        }
        check(Environment.adapt("lightbudget",on,newer).equals(new Modules.State(false,"unsupported ScalableLux 0.1.7+fabric.c25518a")),
                "lightbudget refused before LightQueueMixin is selected");
        for(Module m:Modules.ALL)if(Environment.adapter(m.id()).isEmpty())
            check(Environment.adapt(m.id(),on,throwing).equals(on),m.id()+" has no adapter");

        // The plugin never selects LightQueueMixin for a refused decision.
        var plugin=new EngineMixinPlugin();
        String mixin="vesper.engine.mixin.lightbudget.LightQueueMixin";
        check(!plugin.applies(mixin,Map.of("lightbudget",Environment.adapt("lightbudget",on,newer))),"mixin skipped");
        check(plugin.applies(mixin,Map.of("lightbudget",Environment.adapt("lightbudget",on,good))),"mixin applied");
        System.out.println("Vesper engine version adapters verified.");
    }
}
