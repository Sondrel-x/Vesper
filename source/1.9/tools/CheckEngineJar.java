import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.jar.JarFile;

/** Licence hold for the combined HUD and standalone engine. */
class CheckEngineJar {
    public static void main(String[] args) throws Exception {
        if ("1".equals(System.getenv("VESPER_PRIVATE_SODIUM_BRIDGE"))) return;
        try (var jar = new JarFile(args[0])) {
            Path source = Path.of(args[1]);
            try (var files = Files.walk(source)) {
                var required = files.filter(p -> p.toString().endsWith(".java"))
                        .map(p -> source.relativize(p).toString().replace('\\', '/').replace(".java", ".class")).toList();
                if (required.isEmpty()) throw new IllegalStateException("No Sodium adapter sources");
                for (String name : required)
                    if (jar.getJarEntry(name) == null) throw new IllegalStateException("Missing " + name);
            }
            jar.stream().map(entry -> entry.getName()).forEach(name -> {
                if (name.endsWith(".class") && name.contains("net/caffeinemc/mods/sodium/"))
                    throw new IllegalStateException("Bundled Sodium class: " + name);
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
