package vesper.engine;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Deterministic clock and simulated asynchronous readbacks. No game, GL context or Voxy required. */
final class FarBudgetCheck {
    private static final long MS=1_000_000L;
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    static void run(EngineMixinPlugin plugin) {
        var module=Modules.ALL.stream().filter(m->m.id().equals("farbudget")).findFirst().orElseThrow();
        String key="vesper.engine.farbudget",tuning="vesper.adaptiveTerrain";
        var mods=Set.of("voxy","sodium");
        System.setProperty(key,"on");
        System.clearProperty(tuning);
        check(!Modules.state(module,mods::contains).on());
        System.setProperty(tuning,"4");
        var dual=Modules.state(module,Set.of("voxy","sodium","distanthorizons")::contains);
        check(!dual.on()&&dual.reason().contains("multiple LOD"));
        check(!Modules.state(module,"voxy"::equals).on());
        check(!Modules.state(module,"sodium"::equals).on());
        check(!Modules.state(module,id->true).on()); // VulkanMod
        System.setProperty("vesper.engine","off");
        check(!Modules.state(module,mods::contains).on());
        System.clearProperty("vesper.engine");
        for(String mode:List.of("off","auto","on")) {
            System.setProperty(key,mode);
            var state=Modules.state(module,mods::contains);
            for(String mixin:List.of("TraversalMixin","NodeSyncMixin"))
                check(plugin.applies("vesper.engine.mixin.farbudget."+mixin,Map.of(module.id(),state))==mode.equals("on"));
        }

        var states=Map.of(module.id(),Modules.state(module,mods::contains));
        var b=new FarBudget(100);
        check(!b.observed());
        check(EngineReport.json(states,null,null,b).getAsJsonObject("modules").getAsJsonObject(module.id())
                .get("state").getAsString().equals("off"));
        check(b.admit(50,0,true,false)==50);
        b.readback(0);
        check(b.observed());
        check(b.admit(50,5*MS,true,false)==50);
        b.nodeSync(2*MS);
        check(b.admit(50,10*MS,true,true)==24);
        check(b.admit(50,30*MS,true,true)==8);
        check(b.admit(50,35*MS,true,false)==24);
        // Delayed callbacks from before, during and after a scenario.
        for(int count:new int[]{1,24,80,4})b.readback(count);
        var report=EngineReport.json(states,null,null,b).getAsJsonObject("modules").getAsJsonObject(module.id());
        check(report.get("benchLimitedAtCap").getAsInt()==2&&report.get("overshoots").getAsInt()==1);
        check(report.get("benchLimitedFull").getAsInt()==1&&report.get("state").getAsString().equals("on"));
        check(report.get("benchRequests").getAsInt()==74&&report.get("requests").getAsInt()==79);
        check(report.get("maxNodeSyncMs").getAsDouble()==2&&report.get("costlySyncs").getAsInt()==1);
        check(b.admit(50,40*MS,true,true)==50); // streak recovery
        check(b.admit(50,60*MS,false,false)==50); // menu or flawless capture
        check(b.admit(50,80*MS,true,false)==50);
        check(b.admit(50,100*MS,true,false)==8);
        check(b.admit(50,140*MS,true,false)==50); // wall-time recovery
        check(b.admit(50,500*MS,true,false)==50); // stale clock
        check(b.admit(50,504*MS,true,false)==50);
        check(b.admit(50,511*MS,true,false)==24); // 7 ms spike despite beating 100 FPS
        check(b.admit(50,515*MS,true,false)==24);
        check(b.admit(50,519*MS,true,false)==50);

        b.reset();
        int streak=0;
        for(int i=0;i<1000;i++) {
            int result=b.admit(50,i*12*MS,true,false);
            streak=result<50?streak+1:0;
            check(result>0&&result<=50&&streak<=3);
            b.readback(result);
        }
        check(b.failure==null);
        for(int stock=0;stock<=50;stock++) {
            int result=b.admit(stock,(1000+stock)*20*MS,true,false);
            check(result<=stock&&(stock==0||result>0));
            b.readback(result);
        }
        check(b.failure==null);
        b.readback(0);
        check(b.failure!=null);
        check(EngineReport.json(states,null,null,b).getAsJsonObject("modules").getAsJsonObject(module.id())
                .get("state").getAsString().equals("off"));

        b=new FarBudget(100);
        for(int i=0;i<64;i++)check(b.admit(50,i*20*MS,true,true)==50);
        check(b.admit(50,1280*MS,true,true)==50&&b.failure!=null); // missing observation hook
        b=new FarBudget(100);
        check(b.admit(51,0,true,false)==51&&b.failure!=null);
        System.out.println("Vesper far budget verified.");
    }
}
