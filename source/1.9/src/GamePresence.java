import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Tracks only games launched by Vesper, including after its window closes. */
final class GamePresence {
    private static Path sessions(Path base) { return base.resolve("discord-games"); }

    static void register(Path base, Process game) throws Exception {
        var start = game.info().startInstant().orElse(null);
        if (start == null) return;
        Path dir = Files.createDirectories(sessions(base));
        Path marker = dir.resolve(game.pid() + "_" + start.toEpochMilli() + ".game");
        Files.writeString(marker, start.toString());
        game.onExit().thenRun(() -> {
            try { Files.deleteIfExists(marker); } catch (IOException ignored) {}
        });
        if (enabled(base)) start(base, marker);
    }

    static void resume(Path base) throws Exception {
        Path dir = sessions(base);
        if (!Files.isDirectory(dir)) return;
        try (var files = Files.newDirectoryStream(dir, "*.game")) {
            for (var marker : files) {
                if (game(marker) == null) Files.deleteIfExists(marker);
                else start(base, marker);
            }
        }
    }

    private static ProcessHandle game(Path marker) throws IOException {
        if (!Files.exists(marker)) return null;
        String name = marker.getFileName().toString();
        if (!name.matches("[0-9]+_[0-9]+[.]game")) return null;
        long pid = Long.parseLong(name.substring(0, name.indexOf('_')));
        var handle = ProcessHandle.of(pid).orElse(null);
        return handle != null && handle.info().startInstant().map(Instant::toString)
                .filter(Files.readString(marker).strip()::equals).isPresent() ? handle : null;
    }

    static boolean enabled(Path base) throws IOException {
        return Boolean.parseBoolean(Engine.read(base.resolve("launcher.properties")).getProperty("discordPresence", "false"));
    }

    private static void start(Path base, Path marker) throws Exception {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java");
        new ProcessBuilder(java.toString(), "-Xms8m", "-Xmx32m", "-XX:+UseSerialGC", "-cp",
                Mac.active ? System.getProperty("java.class.path") : Path.of(GamePresence.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString(),
                "GamePresence", base.toString(), marker.getFileName().toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }

    public static void main(String[] args) throws Exception {
        Path base = Path.of(args[0]);
        Path dir = sessions(base);
        Path marker = dir.resolve(args[1]);
        var process = game(marker);
        if (process == null) return;
        var presence = new DiscordPresence(DiscordPresence.applicationId());
        var exited = process.onExit();
        // A per-game lock prevents duplicate observers when settings are toggled.
        // One presenter lock keeps multiple running profiles from competing in Discord.
        try (var own = FileChannel.open(dir.resolve(args[1]+".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var observer = own.tryLock()) {
            if (observer == null) return;
            try (var channel = FileChannel.open(dir.resolve("presenter.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                java.nio.channels.FileLock presenter = null;
                while (!exited.isDone()) {
                    boolean share;
                    try { share = enabled(base); } catch (IOException ex) { share = false; }
                    if (share && presenter == null) presenter = channel.tryLock();
                    presence.active(share && presenter != null);
                    if (!share && presenter != null) { presenter.release(); presenter = null; }
                    try { exited.get(2, TimeUnit.SECONDS); } catch (TimeoutException waiting) {}
                }
            } finally { presence.active(false); }
        }
        Files.deleteIfExists(marker);
        Files.deleteIfExists(dir.resolve(args[1]+".lock"));
    }
}
