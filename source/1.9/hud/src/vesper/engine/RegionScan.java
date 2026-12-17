package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.function.Predicate;

/** Sodium 0.8.12 render-thread state. No references to regions or worlds survive here. */
public final class RegionScan {
    private RegionScan() {}
    private static long epoch, regionsSkipped, regionsUpdated, cleanupsSkipped, cleanupsRun;
    private static String failure;

    // updateUsed is the only writer of arena usage. Only a decrease can turn a
    // retained resource into a deletion candidate. Zero means no hook observed.
    public static void usageChanged(long delta) {
        if(epoch==0 || delta<0)epoch++;
    }

    public static long epoch() { return epoch; }

    public static boolean reuse(long retainedAt) {
        if(failure==null && epoch!=0 && retainedAt==epoch) {
            regionsSkipped++;
            return true;
        }
        regionsUpdated++;
        return false;
    }

    // acquire moves hits and inserts to the tail with the current monotonic
    // cache time. Invalidation and capacity eviction preserve that ordering.
    // Use Sodium's own strict expiry predicate after cleanup advances its clock.
    public static boolean skipCleanup(Collection<?> entries, Predicate<Object> expired) {
        if(failure==null) {
            try {
                if(entries.isEmpty() || !expired.test(entries.iterator().next())) {
                    cleanupsSkipped++;
                    return true;
                }
            } catch(RuntimeException | LinkageError e) {
                failure="cache probe failed: "+e;
            }
        }
        cleanupsRun++;
        return false;
    }

    static Modules.State report(JsonObject entry,Modules.State state) {
        entry.addProperty("regionsSkipped",regionsSkipped);
        entry.addProperty("regionsUpdated",regionsUpdated);
        entry.addProperty("cleanupsSkipped",cleanupsSkipped);
        entry.addProperty("cleanupsRun",cleanupsRun);
        if(failure!=null)return new Modules.State(false,failure);
        if(epoch==0 || regionsUpdated==0 || cleanupsSkipped+cleanupsRun==0)
            return new Modules.State(false,"awaiting Sodium arena, region and cleanup hooks");
        return state;
    }
}
