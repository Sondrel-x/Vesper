import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import vesper.engine.ExitDiagnostics;

public class ExitDiagnosticsTest {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            ExitDiagnostics.register("normal", () -> System.out.println("reported"));
            ExitDiagnostics.register("stalled", () -> {
                System.out.println("daemon=" + Thread.currentThread().isDaemon());
                try { new CountDownLatch(1).await(); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            });
            return;
        }
        var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), "ExitDiagnosticsTest", "child")
                .redirectErrorStream(true).start();
        if (!child.waitFor(10, TimeUnit.SECONDS)) {
            child.destroyForcibly(); // Only this isolated test JVM.
            throw new AssertionError("Stalled diagnostic prevented exit");
        }
        String output = new String(child.getInputStream().readAllBytes());
        if (child.exitValue() != 0 || !output.contains("daemon=true") || !output.contains("reported"))
            throw new AssertionError(output);
    }
}
