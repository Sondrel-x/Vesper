package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.function.Predicate;

/** Skip unexpired cloned-section scans. Sodium handles all region deletion. */
public final class RegionScan {
    private RegionScan() {}
    private static volatile long cleanupsSkipped, cleanupsRun;
    private static volatile String failure;

    static void stop() { if(failure==null)failure="stopped"; }

    static void resetForCheck() {
        cleanupsSkipped=cleanupsRun=0;
        failure=null;
    }

    // Sodium 0.8.12 ClonedChunkSectionCache.acquire calls getAndMoveToLast
    // or putAndMoveToLast, then setLastUsedTimestamp(time). cleanup advances
    // time via System.nanoTime before removeIf. removeFirst and invalidate's
    // remove preserve oldest-first order, so a live head implies a live tail.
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
                ModuleGuard.fail("regionscan",failure);
            }
        }
        cleanupsRun++;
        return false;
    }

    static Modules.State report(JsonObject entry,Modules.State state) {
        entry.addProperty("description","Skip cloned-section cache scans when no entry has expired");
        entry.addProperty("cleanupsSkipped",cleanupsSkipped);
        entry.addProperty("cleanupsRun",cleanupsRun);
        if(failure!=null)return new Modules.State(false,failure);
        if(cleanupsSkipped+cleanupsRun==0)
            return new Modules.State(false,"awaiting Sodium section cache cleanup hook");
        return state;
    }
}
