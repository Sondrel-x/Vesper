package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;
import static vesper.engine.CullReuse.Action.*;

/** Model the ordered queue and clip tests without loading Minecraft or Sodium. */
final class CullReuseCheck {
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    private final CullReuse cache=new CullReuse();
    private final CullReuse.Stats stats=new CullReuse.Stats();
    private final float[] planes=new float[24];
    private int frame;
    private long links,builds;
    private double x=-0.25;
    private float radius=192;
    private boolean cull=true;

    private CullReuse.Action begin(String... inside) {
        return cache.begin(stats,++frame,links,builds,x,70,0,radius,cull,planes,Set.of(inside),
                (view,node)->((Set<?>)view).contains(node),(view,node)->((Set<?>)view).contains(node+"Loose"));
    }

    private void capture() {
        cache.layer=1;
        check(cache.record("near",true,true,false));
        cache.layer=3;
        check(cache.record("nearEdge",false,true,true));
        cache.layer=4;
        check(cache.record("wasVisible",true,true,false));
        check(cache.record("margin",false,true,true));
        check(!cache.record("far",false,false,true));
        check(!cache.record("edge",false,true,false));
        check(cache.complete(links,builds));
        check(cache.stamped.equals(List.of("near","nearEdge","wasVisible","margin","far","edge")));
        check(cache.visible.equals(List.of("near","wasVisible")));
    }

    private void test() {
        for(int i=0;i<4;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture();
        check(begin()==REUSE);
        planes[23]=1;
        check(begin("near","margin","far")==FILTER);
        check(cache.visible.equals(List.of("near","margin")));
        check(begin()==REUSE);
        check(cache.visible.equals(List.of("near","margin")));
        planes[0]=1;
        check(begin("near","edge")==FULL); // first newly reachable path
        for(int i=0;i<3;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture();
        planes[0]=2;
        check(begin("near","nearEdgeLoose","marginLoose")==FILTER);
        check(cache.visible.equals(List.of("near","nearEdge")));
        planes[0]=3;
        check(begin("margin")==FILTER);
        check(cache.visible.equals(List.of("margin")));
        check(stats.frustum==1);
        links++;
        check(begin()==FULL&&stats.topology==1&&cache.stamped.isEmpty());
        builds++;
        check(begin()==FULL&&stats.info==1);
        x=-0.251;
        check(begin()==FULL&&stats.position==1);
        x=0;
        check(begin()==FULL&&stats.section==1);
        radius=191.99f;
        check(begin()==FULL&&stats.distance==1);
        cull=false;
        check(begin()==FULL&&stats.occlusion==1);
        frame++;
        check(begin()==FULL&&stats.gap==1);
        for(int i=0;i<3;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        cache.record("a",true,true,false);
        check(!cache.complete(links,++builds)); // changed during capture
        check(begin()==FULL);
        cache.reset();
        check(begin()==FULL);

        var on=CullReuse.version("0.8.12+mc1.21.11");
        var json=new JsonObject();
        check(!stats.report(json,on).on());
        stats.fullTraversals=1;
        stats.framesFiltered=3;
        check(stats.report(json,on).on());
        check(json.get("framesFiltered").getAsLong()==3);
        check(json.getAsJsonObject("invalidations").get("frustum").getAsLong()==1);
        stats.failure="missing hooks";
        check(!stats.report(json,on).on());
    }

    static void run(EngineMixinPlugin plugin) {
        var module=Modules.ALL.stream().filter(m->m.id().equals("cullreuse")).findFirst().orElseThrow();
        String key="vesper.engine.cullreuse";
        check(!Modules.state(module,id->true).on());
        System.setProperty(key,"off");
        check(!Modules.state(module,id->true).on());
        System.setProperty(key,"on");
        check(!Modules.state(module,id->false).on());
        for(String conflict:module.providedBy())
            check(!Modules.state(module,Set.of("sodium",conflict)::contains).on());
        for(String version:List.of("0.8.12+mc1.21.11","0.8.12","0.8.12+mc1.21.10","0.8.13+mc1.21.11")) {
            var state=CullReuse.version(version);
            for(String name:List.of("OcclusionCullerMixin","RenderSectionMixin"))
                check(plugin.applies("vesper.engine.mixin.cullreuse."+name,Map.of(module.id(),state))
                        ==version.equals("0.8.12+mc1.21.11"));
        }
        System.setProperty("vesper.engine","off");
        check(!Modules.state(module,id->true).on());
        System.clearProperty("vesper.engine");
        System.clearProperty(key);
        new CullReuseCheck().test();
        System.out.println("Vesper cull reuse verified.");
    }
}
