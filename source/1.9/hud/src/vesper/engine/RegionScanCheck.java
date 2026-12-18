package vesper.engine;

import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;
import java.util.Map;
import java.util.function.Predicate;

final class RegionScanCheck {
    private static void check(boolean condition) {
        if(!condition)throw new AssertionError();
    }

    public static void main(String[] args) {
        String master="vesper.engine",key=master+".regionscan";
        String previous=System.getProperty(key),engine=System.getProperty(master);
        try {
            RegionScan.resetForCheck();
            System.clearProperty(master);
            System.clearProperty(key);
            var module=Modules.ALL.stream().filter(m->m.id().equals("regionscan")).findFirst().orElseThrow();
            var plugin=new EngineMixinPlugin();
            String mixin="vesper.engine.mixin.regionscan.SectionCacheMixin";
            check(!Modules.state(module,id->true).on());
            System.setProperty(key,"off");
            check(!Modules.state(module,id->true).on());
            System.setProperty(key,"on");
            check(!Modules.state(module,id->false).on());
            var on=CullReuse.version("0.8.12+mc1.21.11");
            check(plugin.applies(mixin,Map.of(module.id(),on)));
            check(!plugin.applies(mixin,Map.of(module.id(),CullReuse.version("0.8.13+mc1.21.11"))));
            System.setProperty(master,"off");
            check(!Modules.state(module,id->true).on());
            testCache(on);
        } finally {
            RegionScan.resetForCheck();
            if(previous==null)System.clearProperty(key); else System.setProperty(key,previous);
            if(engine==null)System.clearProperty(master); else System.setProperty(master,engine);
        }
    }

    private static void testCache(Modules.State on) {
        check(!RegionScan.report(new JsonObject(),on).on()); // missing cleanup injection

        var cache=new Long2ReferenceLinkedOpenHashMap<Long>();
        var entries=cache.values();
        Predicate<Object> expired=t->10L>(Long)t+5L;
        check(RegionScan.skipCleanup(entries,expired));
        cache.putAndMoveToLast(1,Long.valueOf(1));
        cache.putAndMoveToLast(2,Long.valueOf(4));
        cache.putAndMoveToLast(3,Long.valueOf(5));
        cache.getAndMoveToLast(1);
        cache.putAndMoveToLast(1,Long.valueOf(9));
        check(!RegionScan.skipCleanup(entries,expired));
        entries.removeIf(expired);
        check(cache.size()==2 && !cache.containsKey(2L));
        check(RegionScan.skipCleanup(entries,expired)); // exact deadline
        cache.remove(3L);
        check(RegionScan.skipCleanup(entries,expired));
        check(!RegionScan.skipCleanup(entries,t->15L>(Long)t+5L));
        check(RegionScan.report(new JsonObject(),on).on());

        check(!RegionScan.skipCleanup(entries,t->{throw new IllegalStateException();}));
        check(!RegionScan.skipCleanup(entries,t->false));
        check(!RegionScan.report(new JsonObject(),on).on());
    }
}
