package vesper.hud;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import net.minecraft.class_310;
import net.minecraft.class_1267;
import net.minecraft.class_1928;
import net.minecraft.class_1934;
import net.minecraft.class_1940;
import net.minecraft.class_5285;
import net.minecraft.class_5317;
import net.minecraft.class_7712;
import net.minecraft.class_7924;

final class BenchWorld {
    private BenchWorld() {}
    /** Must match BackendTrial.PREFIX in the launcher: one fresh world per trial. */
    static final String TRIAL_WORLD = "vesper-backend-trial-[a-z0-9]{4,16}";

    /** Return false only when BenchJoin should continue with QuickPlay. */
    static boolean createIfMissing(class_310 mc, String name) {
        try {
            String requested = System.getProperty("vesper.bench.create");
            if (requested == null) return false;

            // Match tools/local-game/run_local.py, including its cache override.
            String cache = System.getenv("VESPER_DEV_CACHE");
            Path game = mc.field_1697.toPath().toRealPath();
            // The launcher's "Find the fastest setup" trial may create exactly one world, inside the profile it launched.
            boolean trial = Boolean.getBoolean("vesper.bench.trial") && name.matches(TRIAL_WORLD);
            if (!trial) {
                Path root = (cache == null ? Path.of(System.getProperty("user.home"), ".cache", "vesper-dev")
                                           : Path.of(cache)).resolve("local-game").toRealPath();
                if (!root.equals(game.getParent()))
                    throw new IllegalArgumentException("outside local-game/<setup>");
            }
            if (!name.matches("[^/\\\\:]+") || name.endsWith(".") || !name.equals(name.strip()))
                throw new IllegalArgumentException("expected a single world folder name");

            Path saves = game.resolve("saves");
            Path world = saves.resolve(name);
            for (Path path : new Path[]{saves, world}) {
                if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) break;
                if (!path.toRealPath().equals(path) || !Files.isDirectory(path))
                    throw new IllegalArgumentException("unsafe save path " + path);
                if (path.equals(world)) return false;
            }

            long seed = Long.parseLong(requested);
            var data = class_7712.field_40260;
            var info = new class_1940(name, class_1934.field_9215, false, class_1267.field_5802,
                    false, new class_1928(data.comp_1011()), data);
            var options = new class_5285(seed, true, false);
            mc.method_41735().method_41895(name, info, options,
                    lookup -> lookup.method_46762(class_7924.field_41250)
                            .method_46747(class_5317.field_25050).comp_349().method_45546(),
                    mc.field_1755);
            System.out.println("Vesper benchmark: created world " + name + " seed " + seed);
        } catch (Exception | LinkageError e) {
            System.out.println("Vesper benchmark: could not create world " + name + ": " + e);
        }
        return true;
    }
}
