import java.nio.file.Path;

public class RepairGuardTest {
    public static void main(String[] args) {
        var guard = new RepairGuard();
        Path a = Path.of("fixture-a"), b = Path.of("fixture-b");
        if (!guard.begin(a) || guard.begin(a.resolve("."))) throw new AssertionError("repeat");
        if (!guard.begin(b)) throw new AssertionError("profile isolation");
        guard.cleanExit(a);
        if (!guard.begin(a) || guard.begin(b)) throw new AssertionError("reset isolation");
    }
}
