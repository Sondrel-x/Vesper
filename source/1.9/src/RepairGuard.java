import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Shared by launch repair entry points on the Swing event thread. */
final class RepairGuard {
    static final RepairGuard session = new RepairGuard();
    private final Set<Path> attempted = new HashSet<>();

    boolean begin(Path profile) {
        return attempted.add(profile.toAbsolutePath().normalize());
    }

    void cleanExit(Path profile) {
        attempted.remove(profile.toAbsolutePath().normalize());
    }
}
