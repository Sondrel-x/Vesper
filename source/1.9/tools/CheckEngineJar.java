import java.nio.charset.StandardCharsets;
import java.util.jar.JarFile;

/** Licence hold for the combined HUD and standalone engine. */
class CheckEngineJar {
    public static void main(String[] args) throws Exception {
        if ("1".equals(System.getenv("VESPER_PRIVATE_SODIUM_BRIDGE"))) return;
        try (var jar = new JarFile(args[0])) {
            if (jar.getJarEntry("vesper/engine/sodiumvk/SodiumDevice.class") == null)
                throw new IllegalStateException("Missing Vulkan renderer support for Sodium");
            jar.stream().map(entry -> entry.getName()).forEach(name -> {
                if (name.contains("mixin/sodiumbridge/") || name.contains("bridge/Sodium")
                        || name.contains("interop-scan/"))
                    throw new IllegalStateException("Private bridge file in " + args[0] + ": " + name);
            });
            var config = jar.getJarEntry("vesper-engine.mixins.json");
            if (config == null) throw new IllegalStateException("Missing engine mixin config");
            try (var in = jar.getInputStream(config)) {
                if (new String(in.readAllBytes(), StandardCharsets.UTF_8).contains("sodiumbridge"))
                    throw new IllegalStateException("Private bridge mixin in " + args[0]);
            }
        }
    }
}
