import java.nio.file.*;
import com.google.gson.*;
class RenderTest{
    public static void main(String[] args)throws Exception{
        var p=new Engine.Profile(Path.of(args[0]),"Test","Custom",Engine.MC,"Fabric");
        Files.writeString(p.dir().resolve("vesper.properties"),"name=Test\nkind=Custom\n");
        Path folder=p.game().resolve("mods"),file=folder.resolve("osmium-1.0.0.jar");
        if(!Engine.hash(file).equals(RenderCompatibility.BROKEN))throw new AssertionError();
        var launch=RenderCompatibility.launchMods(p);
        if(!Engine.hash(file).equals(RenderCompatibility.BROKEN))throw new AssertionError();
        if(!Engine.hash(launch.dir().resolve("optis-fixed.jar")).equals(RenderCompatibility.FIXED))throw new AssertionError();
        var paths=Files.readAllLines(launch.dir().resolve("active.txt"));
        if(paths.contains(file.toAbsolutePath().toString())||paths.isEmpty())throw new AssertionError();
        Files.write(p.game().resolve("launch.args"),launch.args());
        Path config=p.game().resolve("config");Files.createDirectories(config);
        Path flow=config.resolve("fpsflow.json");
        Files.writeString(flow,"{\"selectedProfile\":\"BALANCED\",\"customProfiles\":{\"existing\":{}}}");
        var original=Files.readString(flow);
        RenderCompatibility.tune(p);
        var active=RenderCompatibility.read(flow).getAsJsonObject("customProfiles");
        if(!active.has("existing"))throw new AssertionError();
        for(String key:new String[]{"guiOptimization","entityLOD","entityCulling","blockEntityCulling"})
            if(active.getAsJsonObject("Vesper 2.1").getAsJsonObject(key).get("enabled").getAsBoolean())throw new AssertionError(key);
        if(RenderCompatibility.read(config.resolve("exordium.json")).getAsJsonObject("globalSettings").get("enabled").getAsBoolean())throw new AssertionError();
        RenderCompatibility.restore(p);
        if(!Files.readString(flow).equals(original)||Files.exists(config.resolve("exordium.json")))throw new AssertionError();
        RenderCompatibility.tune(p);
        System.out.println("Verified Optis repair, rendering settings and restore.");
    }
}
