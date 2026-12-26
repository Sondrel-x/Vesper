package vesper.engine;

/** Best-effort diagnostics only. Never use for saves or resource cleanup. */
public final class ExitDiagnostics {
    private ExitDiagnostics() {}

    public static void register(String name, Runnable report) {
        // The VM waits for every hook, even daemon hooks. Keep I/O off the hook itself.
        Thread writer = Thread.ofPlatform().daemon().name(name).unstarted(report);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            writer.start();
            try {
                writer.join(2000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }, name + " shutdown"));
    }
}
