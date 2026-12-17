package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;

final class ThreadPlanCheck {
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    static void run(EngineMixinPlugin plugin) {
        var module=Modules.ALL.stream().filter(m->m.id().equals("threadplan")).findFirst().orElseThrow();
        String key="vesper.engine.threadplan";
        System.clearProperty("vesper.engine");
        System.clearProperty(key);
        check(!Modules.state(module,id->true).on());
        for(String mode:List.of("auto","off","on")) {
            System.setProperty(key,mode);
            var states=Map.of(module.id(),Modules.state(module,id->true));
            for(String hook:List.of("Builder","Lighting","Renderer","Executor","Service","Report"))
                check(plugin.applies("vesper.engine.mixin.threadplan."+hook+"Mixin",states)==mode.equals("on"));
        }
        System.setProperty("vesper.engine","off");
        check(!Modules.state(module,id->true).on());

        String arc="Intel(R) Arc(TM) Graphics",rtx="NVIDIA GeForce RTX 5060/PCIe/SSE2";
        var laptop=ThreadPlan.choose(22,arc);
        var desktop=ThreadPlan.choose(12,rtx);
        check(laptop.equals(new ThreadPlan(22,Module.Tier.MID,4,3,5,5)));
        check(desktop.equals(new ThreadPlan(12,Module.Tier.HIGH,5,2,3,6)));
        check(ThreadPlan.choose(22,"Intel(R) Arc(TM) A770 Graphics").tier()==Module.Tier.HIGH);
        check(ThreadPlan.choose(12,"AMD Radeon(TM) Graphics").tier()==Module.Tier.MID);
        check(ThreadPlan.choose(6,rtx).tier()==Module.Tier.LOW);
        for(int n=1;n<=128;n++) {
            var p=ThreadPlan.choose(n,arc);
            var q=ThreadPlan.choose(n,rtx);
            check(p.light()>=2&&p.light()==q.light()&&p.c2me()==q.c2me());
            check(p.sodium()>=1&&p.sodium()<=q.sodium()&&q.sodium()<=Math.min(8,n));
            check(p.c2me()>=1&&p.c2me()<=Math.min(6,n));
            check(q.voxy()==q.sodium()+1);
        }
        check(ThreadPlanHook.defaultSettings(List.of("# globalExecutorParallelism","globalExecutorParallelism = \"default\"")));
        check(!ThreadPlanHook.defaultSettings(List.of("globalExecutorParallelism = 2")));
        check(!ThreadPlanHook.defaultSettings(List.of("defaultGlobalExecutorParallelismExpression = \"cpus/3\"")));
        JsonObject entry=new JsonObject();
        ThreadPlanHook.describe(entry,laptop,null,Map.of());
        check(entry.get("state").getAsString().equals("off")&&!entry.has("tier"));
        ThreadPlanHook.describe(entry,laptop,arc,Map.of("sodium",4,"scalablelux",3));
        check(entry.get("state").getAsString().equals("on")&&entry.get("sodium").getAsInt()==4
                &&entry.get("scalablelux").getAsInt()==3&&!entry.has("c2me"));
    }
}
