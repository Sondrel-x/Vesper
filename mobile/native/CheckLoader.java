import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

public class CheckLoader {
    public static void main(String[] args) throws Exception {
        Version loader = Version.parse(args[0]);
        for (int i = 1; i < args.length;) {
            String mod = args[i++];
            int count = Integer.parseInt(args[i++]);
            boolean compatible = false;
            for (int end = i + count; i < end; i++) {
                compatible |= VersionPredicate.parse(args[i]).test(loader);
            }
            if (!compatible) throw new IllegalStateException(mod + " rejects Fabric Loader " + args[0]);
        }
    }
}
