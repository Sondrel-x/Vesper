package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;
import static vesper.engine.CullReuse.Action.*;

/** Model the ordered queue and clip tests without loading Minecraft or Sodium. */
final class CullReuseCheck {
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }
    private static boolean near(double a,double b) { return Math.abs(a-b)<1e-6; }

    private final CullReuse cache=new CullReuse();
    private final CullReuse.Stats stats=new CullReuse.Stats();
    private final float[] planes=new float[24];
    private int frame;
    private long links,builds;
    private double x=-0.25;
    private float radius=192;
    private boolean cull=true;

    // View = names inside the frustum; "nLoose" passes the nearby test, "nOut" is out of range.
    private CullReuse.Action begin(String... inside) {
        return cache.begin(stats,++frame,links,builds,x,70,0,radius,cull,planes,Set.of(inside),
                (view,node)->((Set<?>)view).contains(node),(view,node)->((Set<?>)view).contains(node+"Loose"),
                (view,node)->!((Set<?>)view).contains(node+"Out"));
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
        check(stats.frustum==1&&stats.rebuildsSpread==0);
        links++;
        check(begin()==FULL&&stats.topology==1&&cache.stamped.isEmpty());
        builds++;
        check(begin()==FULL&&stats.info==1);
        x=-0.251; // same section: no reset, and nothing to filter during warmup
        check(begin()==FULL&&stats.position==0);
        x=0;
        check(begin()==FULL&&stats.section==1);
        radius=191.99f;
        check(begin()==FULL&&stats.distance==1);
        cull=false; // also what an adaptive frustum-only window does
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
        stats.framesReused=2;
        check(stats.report(json,on).on());
        check(json.get("framesFiltered").getAsLong()==3);
        check(json.get("reuseHits").getAsLong()==2);
        for(String key:List.of("rebuildsSpread","windowsCullOff","traversalMsP50","traversalMsP99","traversalSamples"))
            check(json.has(key));
        for(String key:List.of("windows","renderedFrames","framesAwaitingTraversal"))
            check(json.getAsJsonObject("adaptive").has(key));
        check(json.getAsJsonObject("invalidations").get("frustum").getAsLong()==1);
        stats.failure="missing hooks";
        check(!stats.report(json,on).on());
    }

    // Camera moves inside one section are filtered; leaving the section or a new path is not.
    private void testMove() {
        for(int i=0;i<4;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture();
        x=-0.5;
        check(begin("near","nearEdgeLoose","wasVisible","wasVisibleOut","farOut")==FILTER);
        check(cache.visible.equals(List.of("near","nearEdge"))); // wasVisible left the range
        check(stats.rebuildsSpread==1&&stats.position==0);
        check(begin()==REUSE); // still again: replay the moved result
        check(cache.visible.equals(List.of("near","nearEdge")));
        x=-1;
        check(begin("far")==FULL); // a far section came into range and view: new paths
        check(stats.position==1&&cache.stamped.isEmpty());
        for(int i=0;i<3;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture();
        x=-2;
        check(begin("farLoose")==FULL); // the nearby test also opens a path
        check(stats.position==2);
        for(int i=0;i<3;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture();
        x=-15.9;
        check(begin("farOut","edgeOut","margin")==FILTER);
        check(cache.visible.equals(List.of("margin")));
        x=-15.8;
        check(begin("edge")==FULL); // rejected in-range section entered the view
        check(stats.position==3&&stats.rebuildsSpread==2);
        for(int i=0;i<3;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture();
        x=-16.1; // crossed into section -2: traversal origin moved
        check(begin("near")==FULL&&stats.section==1&&cache.stamped.isEmpty());
    }

    // Move inside the section, then only turn: the range test must keep running against the
    // moved camera until the next capture, both for the far ring and for the candidates.
    private void testMoveThenRotate() {
        for(int i=0;i<4;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture(); // "far" was out of range at the capture position
        x=-0.5; // "far" is now in range (no "farOut") but outside the view; wasVisible left the range
        check(begin("near","wasVisibleOut")==FILTER);
        check(cache.visible.equals(List.of("near"))&&stats.rebuildsSpread==1);
        planes[5]=1; // turn in place: wasVisible is in view but still out of range
        check(begin("near","wasVisible","wasVisibleOut")==FILTER);
        check(cache.visible.equals(List.of("near"))&&stats.frustum==0);
        check(begin("near","wasVisible","wasVisibleOut")==REUSE);
        planes[5]=2; // turn in place until the newly in-range "far" enters the view: new paths
        check(begin("near","far","wasVisibleOut")==FULL);
        check(stats.frustum==1&&stats.rebuildsSpread==1&&cache.stamped.isEmpty());
        for(int i=0;i<3;i++)check(begin()==FULL);
        check(begin()==CAPTURE);
        capture(); // recapture at x=-0.5: ranges classified here again, turns skip the range test
        planes[5]=3;
        check(begin("near","wasVisible")==FILTER);
        check(cache.visible.equals(List.of("near","wasVisible")));
        x=-0.75; // moving again re-enables it
        check(begin("near","wasVisible","wasVisibleOut")==FILTER);
        check(cache.visible.equals(List.of("near"))&&stats.rebuildsSpread==2);
    }

    private static void feed(CullReuse.Adaptive a,int frames,long ns) { for(int i=0;i<frames;i++)a.frame(ns); }

    private static long clock=1_000_000_000L;

    // One rendered frame of ns with the given number of traversals (0 = Sodium skipped it).
    private static void frames(CullReuse.Adaptive a,int frames,long ns,int traversals) {
        for(int i=0;i<frames;i++) {
            for(int t=0;t<traversals;t++)a.traversal(true);
            clock+=ns;
            a.renderedFrame(clock);
        }
    }

    // Windows count rendered frames, whatever the traversal cadence, and only frames whose
    // render list came from a traversal in the current phase's mode.
    private static void testRenderedFrames() {
        int w=CullReuse.Adaptive.SETTLE+CullReuse.Adaptive.WINDOW;
        var a=new CullReuse.Adaptive();
        a.renderedFrame(clock); // first frame: no interval yet
        frames(a,50,10_000_000,0);
        check(a.windows==0&&a.awaitingTraversal==50); // no traversal yet: nothing measured
        check(a.traversal(true)); // base window: occlusion on
        frames(a,w,10_000_000,0); // later traversals skipped: rendered frames still count
        check(a.windows==1&&a.probes==1&&a.frustumOnly());
        frames(a,40,10_000_000,0); // probe chosen but no traversal yet: still the occlusion list
        check(a.windows==1&&a.awaitingTraversal==90);
        frames(a,w/3,9_000_000,3); // three traversals per frame: still one sample per frame
        check(a.windows==1);
        frames(a,w-w/3,9_000_000,3);
        check(a.windows==2&&a.off&&a.offDecisions==1&&a.windowsCullOff==1&&a.frustumOnly());
        check(!a.traversal(true)); // hold frustum-only
        frames(a,20,9_000_000,1);
        check(!a.traversal(false)&&a.interrupted==1); // Sodium's own frustum-only request
        long waiting=a.awaitingTraversal;
        frames(a,30,9_000_000,0);
        check(a.awaitingTraversal==waiting+30&&a.windows==2);
        frames(a,1,9_000_000,1); // requested again: frames count again
        check(a.awaitingTraversal==waiting+30);
        check(a.renderedFrames==1+50+w+40+w+20+30+1);
    }

    private static void testAdaptive() {
        int w=CullReuse.Adaptive.SETTLE+CullReuse.Adaptive.WINDOW;
        var a=new CullReuse.Adaptive();
        check(!a.frustumOnly());
        feed(a,w-1,10_000_000);
        check(a.windows==0&&!a.frustumOnly());
        a.frame(10_000_000);
        check(a.windows==1&&a.probes==1&&a.frustumOnly()); // probe frustum-only
        feed(a,w,9_000_000); // 10% faster without occlusion
        check(a.off&&a.offDecisions==1&&a.frustumOnly()&&a.windowsCullOff==1);
        feed(a,w*CullReuse.Adaptive.HOLD,9_000_000);
        check(a.windowsCullOff==1+CullReuse.Adaptive.HOLD&&!a.frustumOnly()); // periodic re-check, occlusion on
        feed(a,w,9_000_000);
        check(a.frustumOnly()&&a.probes==2);
        feed(a,w,8_900_000); // ~1% only: below the margin, occlusion stays
        check(!a.off&&!a.frustumOnly()&&a.offDecisions==1);
        feed(a,w*CullReuse.Adaptive.HOLD,9_000_000);
        feed(a,w,9_000_000);
        check(a.frustumOnly());
        feed(a,5,9_000_000);
        a.frame(200_000_000); // stall: drop the window, redo the probe from a fresh base
        check(!a.frustumOnly()&&a.interrupted==1&&a.phase==CullReuse.Adaptive.Phase.BASE);
        a.interrupt();
        check(a.interrupted==1); // nothing open: not counted twice
        feed(a,w,9_000_000);
        feed(a,w,9_500_000); // slower without occlusion
        check(!a.off&&!a.frustumOnly());
    }

    private static void testHistogramAndTouched() {
        var h=new CullReuse.Histogram();
        check(h.ms(0.5)==0);
        for(int i=0;i<99;i++)h.add(1_000_000);
        h.add(5_000_000);
        check(near(h.ms(0.5),1.01)&&near(h.ms(0.99),1.01));
        h.add(5_000_000);
        check(near(h.ms(0.99),5.01));
        h.add(30_000_000);
        check(h.counts[CullReuse.Histogram.BUCKETS]==1&&near(h.ms(1),20));
        // Exact invalidation: a graph change matters iff the last traversal stamped the section.
        check(CullReuse.touched(7,7)&&CullReuse.touched(8,7)&&!CullReuse.touched(6,7));
        check(CullReuse.touched(-1,Integer.MIN_VALUE)); // before any traversal: everything counts
    }

    static void run(EngineMixinPlugin plugin) {
        var module=Modules.ALL.stream().filter(m->m.id().equals("cullreuse")).findFirst().orElseThrow();
        String key="vesper.engine.cullreuse";
        check(!Modules.state(module,id->true).on()); // default off
        System.setProperty(key,"off");
        check(!Modules.state(module,id->true).on());
        System.setProperty(key,"on");
        check(!Modules.state(module,id->false).on());
        for(String conflict:module.providedBy())
            check(!Modules.state(module,Set.of("sodium",conflict)::contains).on());
        for(String version:List.of("0.8.12+mc1.21.11","0.8.12","0.8.12+mc1.21.10","0.8.13+mc1.21.11")) {
            var state=CullReuse.version(version);
            for(String name:List.of("OcclusionCullerMixin","RenderSectionMixin","FrameMixin"))
                check(plugin.applies("vesper.engine.mixin.cullreuse."+name,Map.of(module.id(),state))
                        ==version.equals("0.8.12+mc1.21.11"));
        }
        System.setProperty("vesper.engine","off");
        check(!Modules.state(module,id->true).on());
        System.clearProperty("vesper.engine");
        System.clearProperty(key);
        new CullReuseCheck().test();
        new CullReuseCheck().testMove();
        new CullReuseCheck().testMoveThenRotate();
        testAdaptive();
        testRenderedFrames();
        testHistogramAndTouched();
        System.out.println("Vesper cull reuse verified.");
    }
}
