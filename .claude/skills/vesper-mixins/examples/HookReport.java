package demo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Counts hook runs, so a report can say "attached and ran", not just "switched on". It is outside demo.mixin on purpose: the game crashes if normal code
 * loads any class from the package named in the mixins.json. */
public final class HookReport {
    public record Seen(long runs, long worstNanos) {}
    private static final Map<String, Seen> SEEN = new ConcurrentHashMap<>();
    private HookReport() {}
    public static void ran(String hook, long nanos) {
        SEEN.merge(hook, new Seen(1, nanos), (a, b) -> new Seen(a.runs() + 1, Math.max(a.worstNanos(), nanos)));
    }
    /** null: the hook never ran this session. */
    public static Seen of(String hook) { return SEEN.get(hook); }
}
