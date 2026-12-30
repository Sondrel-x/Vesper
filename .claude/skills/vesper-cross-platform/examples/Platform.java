import java.nio.file.Path;
import java.util.*;

/**
 * Which Minecraft libraries belong on this computer, and where app data goes. Every input is a parameter, so all
 * platforms can be tested on one. Run: java -ea Platform.java
 */
public final class Platform {
    public enum Os { WINDOWS("windows"), MAC("osx"), LINUX("linux"); final String mojang; Os(String s) { mojang = s; } }
    /** One entry of a library's "rules" in Mojang's version JSON. null = not stated. */
    public record Rule(boolean allow, String osName, String osArch) {}

    public static Os os(String osName) {
        String n = osName.toLowerCase(Locale.ROOT);
        if (n.startsWith("windows")) return Os.WINDOWS;
        if (n.startsWith("mac")) return Os.MAC;       // not contains("win"): "Darwin" contains it
        if (n.startsWith("linux")) return Os.LINUX;
        throw new IllegalArgumentException("Unsupported system: " + osName);
    }
    public static String arch(String a) {
        return switch (a.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64" -> "x86_64"; case "aarch64", "arm64" -> "arm64"; case "x86", "i386", "i686" -> "x86"; default -> a; };
    }
    /** No rules: allowed. Otherwise the last rule that matches decides, and no match means no. */
    public static boolean allowed(List<Rule> rules, Os os, String arch) {
        if (rules.isEmpty()) return true;
        boolean ok = false;
        for (Rule r : rules)
            if ((r.osName() == null || r.osName().equals(os.mojang)) && (r.osArch() == null || r.osArch().equals(arch))) ok = r.allow();
        return ok;
    }
    /** Modern natives are ordinary libraries named "...:natives-<system>[-<arch>]". Take exactly one per library. */
    public static boolean nativeFits(String classifier, Os os, String arch) {
        String system = switch (os) { case WINDOWS -> "windows"; case MAC -> "macos"; case LINUX -> "linux"; };
        return classifier.equals("natives-" + system + (arch.equals("x86_64") ? "" : "-" + arch));
    }
    public static Path data(Os os, Map<String, String> env, Path home, String app) {
        return switch (os) {
            case WINDOWS -> env.get("APPDATA") != null ? Path.of(env.get("APPDATA")).resolve(app) : home.resolve("AppData/Roaming/" + app);
            case MAC -> home.resolve("Library/Application Support/" + app);
            case LINUX -> { String x = env.get("XDG_DATA_HOME"); // the spec says to ignore a relative path
                yield (x != null && x.startsWith("/") ? Path.of(x) : home.resolve(".local/share")).resolve(app.toLowerCase(Locale.ROOT)); }
        };
    }

    public static void main(String[] args) {
        assert os("Windows 11") == Os.WINDOWS && os("Mac OS X") == Os.MAC && os("Linux") == Os.LINUX;
        assert arch("amd64").equals("x86_64") && arch("aarch64").equals("arm64");
        var notMac = List.of(new Rule(true, null, null), new Rule(false, "osx", null));
        assert allowed(notMac, Os.LINUX, "x86_64") && !allowed(notMac, Os.MAC, "arm64") && allowed(List.of(), Os.MAC, "arm64");
        assert !allowed(List.of(new Rule(true, "osx", null)), Os.WINDOWS, "x86_64");
        for (Os o : Os.values()) for (String a : List.of("x86_64", "arm64")) {
            long n = List.of("natives-windows", "natives-windows-arm64", "natives-windows-x86", "natives-macos", "natives-macos-arm64",
                    "natives-linux", "natives-linux-arm64").stream().filter(c -> nativeFits(c, o, a)).count();
            assert n == 1 : o + " " + a + ": " + n;
        }
        Path home = Path.of("/home/a");
        assert data(Os.LINUX, Map.of("XDG_DATA_HOME", "rel"), home, "Demo").equals(Path.of("/home/a/.local/share/demo"));
        assert data(Os.MAC, Map.of(), home, "Demo").endsWith("Application Support/Demo");
        System.out.println("Platform verified.");
    }
}
