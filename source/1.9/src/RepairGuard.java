import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

final class RepairGuard {
    private record Attempt(Path profile, String cause, String target) {}
    private final Set<Attempt> attempts = new HashSet<>();

    synchronized boolean begin(Path profile, String cause, String target) {
        return attempts.add(new Attempt(profile.toAbsolutePath().normalize(), cause, target));
    }

    synchronized void release(Path profile, String cause, String target) {
        attempts.remove(new Attempt(profile.toAbsolutePath().normalize(), cause, target));
    }

    synchronized void clear(Path profile) {
        Path key = profile.toAbsolutePath().normalize();
        attempts.removeIf(a -> a.profile.equals(key));
    }
}
