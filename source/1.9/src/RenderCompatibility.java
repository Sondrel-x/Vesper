import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class RenderCompatibility {
    // Optis 1.0.0 (Osmium, CC0) was published with Yarn names. Never replace other builds.
    static final String BROKEN="2ee12e3afda354ebfce67edfdda7d26a67bd1c367b51dd75cadcb5cb77df72b4fbefda4902edb13a1479384e75f78086a46155005ce7b589ae75ccd2fce7be9c";
    static final String FIXED="968e9e4ba8954ec30704b65c2e4c6d152b5efe75e1d119e435829a207d9bc27838eaffaed35b380d0242c7ee99b74460b30af8bb1b4ca187a3cb0db0218a3555";
    // Point Fabric at an isolated repair and an explicit list of original mod paths.
    // No move or write access to the installed Optis jar is required.
    record LaunchMods(Path dir) implements AutoCloseable {
        List<String> args(){
            if(dir==null)return List.of();
            String root=dir.getFileName().toString();
            return List.of("-Dfabric.modsFolder="+root,"-Dfabric.addMods=@"+root+"/active.txt");
        }
        public void close(){
            if(dir==null)return;
            for(Path f:List.of(dir.resolve("Vesper-HUD.jar"),dir.resolve("optis-fixed.jar"),dir.resolve("active.txt"),dir)){
                try{Files.deleteIfExists(f);}catch(IOException ignored){}
            }
        }
    }
    static LaunchMods launchMods(Engine.Profile p)throws Exception{
        Path mods=p.game().resolve("mods");
        if(!p.hud()||!Files.isDirectory(mods))return new LaunchMods(null);
        boolean repair=false, existingHud=false, excluded=false;
        var state=Engine.read(Content.stateFile(p));
        boolean hud=Content.active(state,p.hudName());
        var active=new ArrayList<String>();
        try(var entries=Files.list(mods)){
            for(Path file:entries.sorted().toList()){
                String name=file.getFileName().toString();
                if(!Content.active(state,name)){excluded=true;continue;}
                if(ProfileUpgrade.isHud(name)){existingHud=true;continue;}
                if(!name.toLowerCase(Locale.ROOT).endsWith(".jar")||name.startsWith(".")||!Files.isRegularFile(file)||Files.isHidden(file))continue;
                if(Files.size(file)==51173&&BROKEN.equals(Engine.hash(file))){repair=true;continue;}
                active.add(file.toAbsolutePath().normalize().toString());
            }
        }
        if(!repair&&!hud&&!existingHud&&!excluded)return new LaunchMods(null);
        if(active.stream().anyMatch(x->x.contains("\n")||x.contains("\r")))throw new IOException("A mod path contains a line break.");
        var stage=new LaunchMods(Files.createTempDirectory(p.game(),"vesper-runtime-"));
        try{
            if(hud)try(var bundled=RenderCompatibility.class.getResourceAsStream("/vesper-hud.jar")){
                if(bundled==null)throw new IOException("Vesper HUD is missing from the launcher.");
                Files.copy(bundled,stage.dir().resolve("Vesper-HUD.jar"));
            }
            if(repair)try(var in=RenderCompatibility.class.getResourceAsStream("/optis-intermediary.jar")){
            if(in==null)throw new IOException("Vesper Optis repair is missing.");
            Path fixed=stage.dir().resolve("optis-fixed.jar");
            Files.copy(in,fixed);
            if(!FIXED.equals(Engine.hash(fixed)))throw new IOException("Optis repair failed integrity check.");
            }
            Files.write(stage.dir().resolve("active.txt"),active);
            return stage;
        }catch(Exception ex){stage.close();throw ex;}
    }
    static JsonObject section(JsonObject o,String name){
        if(!o.has(name))o.add(name,new JsonObject());
        return o.getAsJsonObject(name);
    }
    static JsonObject read(Path path)throws IOException{
        return Files.exists(path)?JsonParser.parseString(Files.readString(path)).getAsJsonObject():new JsonObject();
    }
    static void tune(Engine.Profile p)throws Exception{
        if(!p.hud())throw new IOException("Requires Fabric 1.21.11");
        Engine.checkSettings(p);
        var mods=new HashSet<String>();
        var state=Engine.read(Content.stateFile(p));
        try(var paths=Files.list(p.game().resolve("mods"))){
            for(Path file:paths.filter(f->Content.active(state,f.getFileName().toString())).filter(f->f.toString().endsWith(".jar")).toList())
                for(var m:Compatibility.read(file))mods.add(m.id());
        }
        Path config=p.game().resolve("config");
        Map<Path,JsonObject> changes=new LinkedHashMap<>();
        if(mods.contains("exordium")&&mods.contains("gnetum")){
            Path file=config.resolve("exordium.json");var o=read(file);
            section(o,"globalSettings").addProperty("enabled",false);
            changes.put(file,o);
        }
        if(mods.contains("fpsflow")){
            Path file=config.resolve("fpsflow.json");var o=read(file);
            var options=section(section(o,"customProfiles"),"Vesper 2.1");
            var delegates=Map.of("entityculling",List.of("entityCulling","blockEntityCulling"),
                "perceptiframe",List.of("entityLOD"),"asyncparticles",List.of("particleOptimization"),
                "gnetum",List.of("guiOptimization"),"exordium",List.of("guiOptimization"));
            for(var pair:delegates.entrySet())for(String part:pair.getValue())
                if(mods.contains(pair.getKey()))section(options,part).addProperty("enabled",false);
            if(mods.contains("dynamic_fps"))section(o,"backgroundFps").addProperty("enabled",false);
            o.addProperty("selectedProfile","Vesper 2.1");
            changes.put(file,o);
        }
        if(changes.isEmpty())throw new IOException("No overlapping FPSFlow or Gnetum/Exordium settings found.");
        Path backup=backup(p);
        if(Files.exists(backup))throw new IOException("Restore the previous settings before tuning again.");
        Files.createDirectories(config);
        Files.createDirectories(backup);
        try{
            for(var file:changes.keySet()){
                Path copy=backup.resolve(file.getFileName());
                if(Files.exists(file))Files.copy(file,copy);
                else Files.createFile(backup.resolve(file.getFileName()+".absent"));
            }
        }catch(Exception ex){clear(backup);throw ex;}
        try{
            for(var entry:changes.entrySet())write(entry.getKey(),Net.JSON.toJson(entry.getValue()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }catch(Exception ex){restore(p);throw ex;}
    }
    static Path backup(Engine.Profile p){return p.dir().resolve("vesper-backups/render-2.1");}
    static void write(Path file,byte[] data)throws IOException{
        Path tmp=Files.createTempFile(file.getParent(),"vesper-",".part");
        try{Files.write(tmp,data);Engine.commit(tmp,file);}finally{Files.deleteIfExists(tmp);}
    }
    static void restore(Engine.Profile p)throws IOException{
        Engine.checkSettings(p);
        Path backup=backup(p);
        for(String name:List.of("exordium.json","fpsflow.json")){
            Path dest=p.game().resolve("config").resolve(name);
            if(Files.exists(backup.resolve(name)))write(dest,Files.readAllBytes(backup.resolve(name)));
            else if(Files.exists(backup.resolve(name+".absent")))Files.deleteIfExists(dest);
        }
        clear(backup);
    }
    static void clear(Path dir)throws IOException{
        for(String name:List.of("exordium.json","fpsflow.json")){
            Files.deleteIfExists(dir.resolve(name));Files.deleteIfExists(dir.resolve(name+".absent"));
        }
        Files.deleteIfExists(dir);
    }
}
