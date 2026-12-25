import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;

/**
 * Test only: asks the launcher's own pre-launch check (Compatibility.inspectMods) about a throwaway profile folder.
 * Default package, so it can call the package-private launcher code. Starts no game and opens no window.
 * Usage: ConflictProbe [new profile folder] [Java feature version] [mod jars to copy in]...
 */
final class ConflictProbe {
    static final String CODE="sodium-vulkanmod-incompatible";
    public static void main(String[] args) throws Exception {
        Path dir=Path.of(args[0]);
        Path mods=Files.createDirectories(dir.resolve(".minecraft").resolve("mods"));
        for (int i=2; i<args.length; i++) {
            Path jar=Path.of(args[i]);
            if (!Files.exists(mods.resolve(jar.getFileName()))) Files.copy(jar,mods.resolve(jar.getFileName()));
        }
        // The bundled HUD is switched off here: only the two renderers are under test.
        var profile=new Engine.Profile(dir,"Functional gate","Custom",Engine.MC,"Fabric");
        Files.writeString(dir.resolve("content.properties"),"mods/"+profile.hudName()+"=off\n");
        var versions=new HashMap<String,List<String>>();
        versions.put("fabricloader",List.of(Engine.LOADER));
        versions.put("minecraft",List.of(Engine.MC));
        versions.put("java",List.of(args[1]));
        var found=Compatibility.inspectMods(profile,List.of(),versions);
        boolean refused=false;
        for (var issue:found.issues()) {
            System.out.println("Launcher check: "+issue.text());
            refused|=issue.conflict()&&issue.owner().equals("sodium")&&issue.target().equals("vulkanmod");
        }
        System.out.println(refused?"REFUSED "+CODE:"NOT REFUSED");
    }
}
