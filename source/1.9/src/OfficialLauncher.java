import com.google.gson.*;
import java.awt.Desktop;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class OfficialLauncher {
    record App(String storeId,Path executable){
        boolean store(){return storeId!=null;}
        void open()throws IOException{
            if(Mac.active)new ProcessBuilder("/usr/bin/open",executable.toString()).start();
            else if(store())new ProcessBuilder("explorer.exe","shell:AppsFolder\\"+storeId).start();
            else new ProcessBuilder(executable.toString()).start();
        }
    }
    static App locate()throws Exception{
        if(Mac.active){
            for(Path dir:List.of(Path.of("/Applications"),Path.of(System.getProperty("user.home"),"Applications")))
                for(String name:List.of("Minecraft.app","Minecraft Launcher.app"))
                    if(Files.isDirectory(dir.resolve(name)))return new App(null,dir.resolve(name));
            return null;
        }
        String script="$ErrorActionPreference='Stop'; (Get-StartApps | Where-Object { $_.AppID -like 'Microsoft.4297127D64EC6_8wekyb3d8bbwe!*' } | Select-Object -First 1).AppID";
        Path windows=Path.of(System.getenv("SystemRoot"));
        var process=new ProcessBuilder(windows.resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),"-NoProfile","-NonInteractive","-Command",script).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if(process.waitFor(15,TimeUnit.SECONDS)){String id=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim();
            if(id.matches("(?i)Microsoft\\.4297127D64EC6_8wekyb3d8bbwe![A-Za-z0-9._-]+"))return new App(id,null);
        }else process.destroyForcibly();
        for(String env:List.of("ProgramFiles(x86)","ProgramFiles","LOCALAPPDATA")){String dir=System.getenv(env);if(dir==null)continue;
            for(String sub:List.of("Minecraft Launcher","Programs/Minecraft Launcher")){Path path=Path.of(dir,sub,"MinecraftLauncher.exe");if(Files.isRegularFile(path))return new App(null,path);}}
        return null;
    }
    static void writeJson(Path path,JsonObject data)throws IOException{
        Files.createDirectories(path.getParent());Path tmp=Files.createTempFile(path.getParent(),"vesper-",".tmp");
        try{Files.writeString(tmp,data.toString(),StandardCharsets.UTF_8);Engine.commit(tmp,path);}finally{Files.deleteIfExists(tmp);}
    }
    static boolean running(){return ProcessHandle.allProcesses().anyMatch(p->p.info().command().map(c->Mac.active?(c.contains("/Minecraft.app/Contents/MacOS/")||c.contains("/Minecraft Launcher.app/Contents/MacOS/")):Path.of(c).getFileName().toString().equalsIgnoreCase("MinecraftLauncher.exe")).orElse(false));}
    static void profileArgs(JsonObject entry,Engine.Profile p)throws IOException{
        RenderBackend.officialArgs(entry,p);
        String old=entry.has("javaArgs")&&!entry.get("javaArgs").isJsonNull()?entry.get("javaArgs").getAsString():"";
        String clean=old.replaceAll("(?<!\\S)-Dvesper\\.(?:clientVersion|gameVersion|loading|engine\\.(?:vkdevice|vkterrain))=\\S+\\s*","").strip();
        // The launcher splits javaArgs on whitespace. Encode spaces only for this handoff.
        String flags=String.join(" ",java.util.stream.Stream.concat(Game.branding(p).stream(),Game.normalWindowFlags(p).stream()).map(s->s.replace(" ","%20")).toList());
        if(!flags.isEmpty()||!clean.equals(old.strip()))entry.addProperty("javaArgs",(clean+" "+flags).strip());
    }
    static void configure(Path minecraft,Engine.Profile p,boolean store,boolean launcherRunning)throws Exception{
        boolean modded=p.loader().equals("Fabric");
        JsonObject fabric=modded?Modpack.loader(p,true):null;
        String version=modded?Net.str(fabric,"id"):p.version();
        Path manifest=minecraft.resolve("versions").resolve(version).resolve(version+".json");
        Path file=minecraft.resolve(store?"launcher_profiles_microsoft_store.json":"launcher_profiles.json");
        String original=Files.exists(file)?Files.readString(file):null;
        JsonObject root=original==null?new JsonObject():JsonParser.parseString(original).getAsJsonObject();
        if(!root.has("profiles"))root.add("profiles",new JsonObject());
        var profiles=root.getAsJsonObject("profiles");
        String key="vesper-"+UUID.nameUUIDFromBytes(p.dir().toAbsolutePath().normalize().toString().getBytes(StandardCharsets.UTF_8));
        JsonObject previous=profiles.has(key)?profiles.getAsJsonObject(key):new JsonObject();
        GameJava.checkOfficial(p.version(),previous);
        var entry=previous.deepCopy();entry.addProperty("type","custom");entry.addProperty("name",p.name());entry.addProperty("gameDir",p.game().toAbsolutePath().toString());entry.addProperty("lastVersionId",version);
        profileArgs(entry,p);
        boolean changed=!entry.equals(previous);
        boolean installManifest=modded&&!Files.exists(manifest);
        if(modded&&!installManifest){
            // Upgrade only the version descriptor written by Vesper 0.5.
            JsonElement installed=JsonParser.parseString(Files.readString(manifest));
            installManifest=installed.equals(Game.resource("/fabric.json"));
        }
        if((changed||installManifest)&&launcherRunning)throw new IOException("Close the official Minecraft Launcher, then click Play via Minecraft Launcher again so it can load the new installation.");
        if(installManifest)writeJson(manifest,fabric);
        if(changed){
            if(original==null?Files.exists(file):!original.equals(Files.readString(file)))throw new IOException("Minecraft updated its installations. Click Play via Minecraft Launcher again.");
            profiles.add(key,entry);writeJson(file,root);
        }
    }
    static String handoff(Engine e,Engine.Profile p,Consumer<String> updates)throws Exception{
        App app=locate();if(app==null){Desktop.getDesktop().browse(URI.create("https://www.minecraft.net/download"));throw new IOException("Install the official Minecraft Launcher from the download page, then click Play via Minecraft Launcher again.");}
        updates.accept("Preparing "+p.name()+"…");e.prepare(p,updates);
        Content.parkForOfficialLauncher(p);
        // The official launcher does not receive Vesper's per-process Fabric arguments.
        if(p.hud()&&Content.active(Engine.read(Content.stateFile(p)),p.hudName()))e.installHud(p);
        Compatibility.check(e,p,updates);
        Content.parkForOfficialLauncher(p); // The check may have switched a preset copy off; Fabric would still load it from mods.
        updates.accept("Setting up the official installation…");
        configure(Mac.active?Mac.minecraft:Path.of(System.getenv("APPDATA"),".minecraft"),p,app.store(),running());
        return open(p,app::open);
    }
    interface Opening{void open()throws IOException;}
    /**
     * The last step under Vesper's control: check the mods folder once more, then open the launcher. The player presses
     * Play over there, now or days later, and nothing of Vesper runs in between, so the message says so.
     */
    static String open(Engine.Profile p,Opening launcher)throws IOException{
        Content.parkForOfficialLauncher(p);
        RenderBackend.neverBoth(p,true);
        launcher.open();
        return "In Minecraft Launcher, choose Java Edition → "+p.name()+" → Play."
            +(p.loader().equals("Fabric")?" Vesper checked your mods just now but cannot check changes you make after this. If you change mods, start from Vesper again.":"");
    }
}
