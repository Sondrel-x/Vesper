import java.nio.file.*;

public class BrandingTest {
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("branding");
        Path settings=dir.resolve("vesper.properties");
        try{
            var p=new Engine.Profile(dir,"private","FPS + QoL",Engine.MC,"Fabric");
            var flags=Game.branding(p);
            assert flags.contains("-Dvesper.clientVersion="+ReleaseUpdates.LABEL);
            assert flags.contains("-Dvesper.gameVersion="+Engine.MC);
            assert flags.contains("-Dvesper.loading=true");
            var entry=new com.google.gson.JsonObject();
            entry.addProperty("javaArgs","-Xmx4G");
            OfficialLauncher.profileArgs(entry,p);
            var first=entry.deepCopy();
            String argsLine=entry.get("javaArgs").getAsString();
            for(String flag:flags)assert java.util.List.of(argsLine.split(" ")).contains(flag.replace(" ","%20"));
            OfficialLauncher.profileArgs(entry,p);
            assert first.equals(entry);
            Files.writeString(settings,"visualDefaults=2\nextras=maps\n");
            OfficialLauncher.profileArgs(entry,p);
            assert !entry.get("javaArgs").getAsString().contains("vesper.loading");
            assert Game.branding(p).size()==2;
            Files.writeString(settings,"visualDefaults=2\nextras=reload\n");
            assert Game.branding(p).equals(flags);
            assert Game.branding(new Engine.Profile(dir,"private","Custom",Engine.MC,"Fabric")).size()==2;
            assert Game.branding(new Engine.Profile(dir,"private","Custom",Engine.MC,"Vanilla")).isEmpty();
            var engine=new Engine(dir);
            var groups=Engine.extras(p);
            assert engine.chosenForOpenGL(p,groups).stream().noneMatch(m->m.slug().equals("rrls"));
            Files.writeString(Content.stateFile(p),"mods/"+p.hudName()+"=disabled\n");
            assert Game.branding(p).isEmpty();
            OfficialLauncher.profileArgs(entry,p);
            assert entry.get("javaArgs").getAsString().startsWith("-Xmx4G");
            assert !entry.get("javaArgs").getAsString().contains("vesper.clientVersion");
            assert engine.chosenForOpenGL(p,groups).stream().anyMatch(m->m.slug().equals("rrls"));
        }finally{
            Files.deleteIfExists(dir.resolve("content.properties"));
            Files.deleteIfExists(dir.resolve("instances"));
            Files.deleteIfExists(dir.resolve("downloads"));
            Files.deleteIfExists(settings);
            Files.deleteIfExists(dir);
        }
        System.out.println("BrandingTest passed");
    }
}
