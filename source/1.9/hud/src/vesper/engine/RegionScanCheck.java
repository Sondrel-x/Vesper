package vesper.engine;

import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;
import java.util.function.Predicate;

final class RegionScanCheck {
    private static void check(boolean condition) {
        if(!condition)throw new AssertionError();
    }

    public static void main(String[] args) {
        var on=new Modules.State(true,"explicit on");
        check(!RegionScan.reuse(0)); // missing usage injection
        RegionScan.usageChanged(10);
        check(!RegionScan.reuse(0)); // new resources
        long retained=RegionScan.epoch();
        RegionScan.usageChanged(5);
        check(RegionScan.reuse(retained));
        RegionScan.usageChanged(-5);
        check(!RegionScan.reuse(retained));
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
        check(!RegionScan.reuse(RegionScan.epoch()));
        check(!RegionScan.report(new JsonObject(),on).on());
    }
}
