import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.function.Predicate;

/**
 * A settings file that survives a crash in the middle of saving, and is never replaced by defaults because it could not
 * be read. Missing, damaged and locked are three different cases. Same idea as Engine.save / Engine.DamagedFile.
 * Run: java -ea SafeStore.java
 */
public final class SafeStore {
    public static final class Damaged extends IOException { Damaged(Path f) { super(f + " is damaged. It was not changed."); } }

    /** null: no file yet, use defaults. Damaged: tell the player. Any other IOException: locked or no access, try again. */
    public static String read(Path file, Predicate<String> valid) throws IOException {
        String text;
        try { text = Files.readString(file); }
        catch (NoSuchFileException e) { return null; }
        catch (java.nio.charset.CharacterCodingException e) { throw new Damaged(file); }
        if (!valid.test(text)) throw new Damaged(file);
        return text;
    }

    public static void write(Path file, String text) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, file.getFileName().toString(), ".part"); // same folder: a move across disks is not atomic
        try {
            try (var out = java.nio.channels.FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                var bytes = java.nio.ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) out.write(bytes);
                out.force(true);
            }
            try { Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("store"), file = dir.resolve("sub/settings.txt");
        Predicate<String> valid = s -> s.startsWith("ok");
        assert read(file, valid) == null;
        write(file, "ok 1 é"); write(file, "ok 2 é");
        assert read(file, valid).equals("ok 2 é");
        for (byte[] bad : new byte[][]{"half".getBytes(), {(byte) 0xff, (byte) 0xfe}, {}}) {
            Files.write(file, bad);
            try { read(file, valid); throw new AssertionError("accepted damage"); } catch (Damaged expected) { }
            assert java.util.Arrays.equals(Files.readAllBytes(file), bad) : "reading must not change the file";
        }
        Files.delete(file); Files.createDirectories(file.resolve("x")); // a folder in the way: the save fails and leaves nothing behind
        try { write(file, "ok"); throw new AssertionError(); } catch (IOException expected) { }
        try (var left = Files.list(file.getParent())) { assert left.count() == 1; }
        System.out.println("SafeStore verified.");
    }
}
