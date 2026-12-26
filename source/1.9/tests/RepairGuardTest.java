import java.nio.file.Path;

public class RepairGuardTest {
    public static void main(String[] args) {
        var guard = new RepairGuard();
        Path a = Path.of("fixture-a"), b = Path.of("fixture-b");
        if (!guard.begin(a,"mod","one") || guard.begin(a.resolve("."),"mod","one")) throw new AssertionError("repeat");
        if (!guard.begin(b,"mod","one")) throw new AssertionError("profile isolation");
        if (!guard.begin(a,"mod","two") || !guard.begin(a,"config","one")) throw new AssertionError("different fix");
        guard.release(a,"mod","two");
        if (!guard.begin(a,"mod","two") || guard.begin(a,"mod","one")) throw new AssertionError("retry");
        guard.clear(a);
        if (!guard.begin(a,"mod","one") || guard.begin(b,"mod","one")) throw new AssertionError("reset isolation");
    }
}
