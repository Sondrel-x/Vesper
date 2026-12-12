import java.nio.file.*;
import java.util.*;

public class MacSmoke {
    public static void main(String[] args) throws Exception {
        var base = Files.createTempDirectory("Vesper Test ");
        var engine = new Engine(base);
        if(new Accounts(base).client().isBlank() || DiscordPresence.applicationId().isBlank())
            throw new AssertionError("Missing application IDs");
        for(String version:Engine.VERSIONS){
            var profile = new Engine.Profile(base,"Test","Custom",version,"Fabric");
            var game = new Game(base,profile);
            var options = new ArrayList<String>();
            Game.args(options,game.vanilla.getAsJsonObject("arguments").getAsJsonArray("jvm"),Map.of(),game,false);
            if (!options.contains("-XstartOnFirstThread")) throw new AssertionError(version+" startup");
            var libs = game.vanilla.getAsJsonArray("libraries").asList().stream()
                .map(e->e.getAsJsonObject()).filter(game::includeLibrary)
                .map(l->Net.str(l,"name")).toList();
            if(libs.stream().noneMatch(s->s.startsWith("org.lwjgl:lwjgl:")&&s.endsWith(Mac.arm?"natives-macos-arm64":"natives-macos"))
                || libs.stream().anyMatch(s->s.contains(":natives-windows")||s.contains(":natives-linux")))
                throw new AssertionError(version+" natives "+libs);
            System.out.println(version+" OK "+System.getProperty("os.arch"));
        }
    }
}
