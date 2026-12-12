import java.io.IOException;
import java.nio.file.Path;

final class Mac {
    static final boolean active = System.getProperty("os.name").startsWith("Mac");
    static final boolean arm = System.getProperty("os.arch").matches("aarch64|arm64");
    static final Path support = Path.of(System.getProperty("user.home"), "Library", "Application Support");
    static final Path minecraft = support.resolve("minecraft");

    static Path app() {
        return Path.of(System.getProperty("jpackage.app-path")).getParent().getParent();
    }

    static byte[] crypt(String mode, byte[] data) throws Exception {
        var process = new ProcessBuilder(app().resolve("MacOS/VesperVault").toString(), mode).start();
        try (var input = process.getOutputStream()) { input.write(data); }
        byte[] result = process.getInputStream().readAllBytes();
        if (process.waitFor()!=0 || result.length==0)
            throw new IOException("Could not access the Vesper login in Keychain. Unlock your login keychain and reconnect your account.");
        return result;
    }
}
