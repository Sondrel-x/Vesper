package vesper.engine.bridge;

/** Admission check for internal terrain consumers that need exact per-section fade.
 * Call before installing a sink. A repeated visibility list does not freeze fade.
 */
public final class SodiumFade {
    private SodiumFade() {}

    public enum Status { MISSING_SECTION_FADE, UNVERIFIED_ABI }

    public static Status status(String version) {
        // The mesh reader transports keys and geometry only. Region age alone cannot
        // distinguish sections that were uploaded at different times in one region.
        if ("0.8.12+mc1.21.11".equals(version)) return Status.MISSING_SECTION_FADE;
        return Status.UNVERIFIED_ABI;
    }

    /** Implement alongside MeshSink when a geometry-only replay would be incorrect. */
    public interface Required {}

    static boolean reject(String version, Object sink) {
        return sink instanceof Required && switch (status(version)) {
            case MISSING_SECTION_FADE, UNVERIFIED_ABI -> true;
        };
    }
}
