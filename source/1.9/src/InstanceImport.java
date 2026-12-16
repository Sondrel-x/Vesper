import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Imports an instance folder from Prism/MultiMC, CurseForge or the Modrinth App. */
final class InstanceImport{
    private InstanceImport(){}
    record Found(String source,String name,String mc,String fabric,Path game){}
    static final List<String> COPY=List.of("mods","config","resourcepacks","shaderpacks","saves","screenshots","options.txt","servers.dat");

    static JsonObject json(Path f)throws IOException{return JsonParser.parseString(Files.readString(f)).getAsJsonObject();}

    static Found detect(Path dir)throws IOException{
        String folderName=dir.getFileName()==null?"Imported instance":dir.getFileName().toString();
        if(Files.isRegularFile(dir.resolve("mmc-pack.json"))){
            String mc="",fabric="",name=folderName;
            for(var c:json(dir.resolve("mmc-pack.json")).getAsJsonArray("components")){var o=c.getAsJsonObject();String uid=Net.str(o,"uid");
                if(uid.equals("net.minecraft"))mc=Net.str(o,"version");else if(uid.equals("net.fabricmc.fabric-loader"))fabric=Net.str(o,"version");
                else if(uid.contains("forge")||uid.contains("quilt"))throw new IOException("Vesper runs Fabric and vanilla instances. This one uses "+Net.str(o,"cachedName")+".");}
            var cfg=dir.resolve("instance.cfg");if(Files.isRegularFile(cfg))for(String line:Files.readAllLines(cfg))if(line.startsWith("name="))name=line.substring(5).strip();
            Path game=Files.isDirectory(dir.resolve(".minecraft"))?dir.resolve(".minecraft"):dir.resolve("minecraft");
            return new Found("Prism Launcher",name,mc,fabric,game);
        }
        if(Files.isRegularFile(dir.resolve("minecraftinstance.json"))){
            var o=json(dir.resolve("minecraftinstance.json"));String mc=Net.str(o,"gameVersion"),fabric="";
            if(o.has("baseModLoader")&&o.get("baseModLoader").isJsonObject()){String loader=Net.str(o.getAsJsonObject("baseModLoader"),"name");
                if(loader.startsWith("fabric-")){var parts=loader.split("-");if(parts.length>=2)fabric=parts[1];}
                else if(!loader.isEmpty())throw new IOException("Vesper runs Fabric and vanilla instances. This one uses "+loader+".");}
            return new Found("CurseForge",Net.str(o,"name").isBlank()?folderName:Net.str(o,"name"),mc,fabric,dir);
        }
        if(Files.isRegularFile(dir.resolve("profile.json"))){
            var meta=json(dir.resolve("profile.json"));if(meta.has("metadata"))meta=meta.getAsJsonObject("metadata");
            String loader=Net.str(meta,"loader");if(!loader.isEmpty()&&!loader.equals("fabric")&&!loader.equals("vanilla"))throw new IOException("Vesper runs Fabric and vanilla instances. This one uses "+loader+".");
            String fabric=loader.equals("fabric")?Net.str(meta,"loader_version"):"";if(fabric.isEmpty()&&loader.equals("fabric"))fabric=Engine.LOADER;
            if(meta.has("loader_version")&&meta.get("loader_version").isJsonObject())fabric=Net.str(meta.getAsJsonObject("loader_version"),"id");
            return new Found("Modrinth App",Net.str(meta,"name").isBlank()?folderName:Net.str(meta,"name"),Net.str(meta,"game_version"),fabric,dir);
        }
        if(Files.isDirectory(dir.resolve("mods"))||Files.isDirectory(dir.resolve("saves")))
            // The current Modrinth App keeps instance details in its database, so only the folder is known.
            return new Found("folder",folderName,"","",dir);
        throw new IOException("This folder doesn't look like a Minecraft instance. Choose the instance folder that holds mods or .minecraft.");
    }

    static Engine.Profile install(Engine e,Found f,String mc,Consumer<String> progress)throws Exception{
        if(!List.of(Engine.VERSIONS).contains(mc))throw new IOException("Vesper doesn't support Minecraft "+mc+" yet.");
        String loader=f.fabric().isEmpty()&&!Files.isDirectory(f.game().resolve("mods"))?"Vanilla":"Fabric";
        String fabric=f.fabric().isEmpty()?Engine.LOADER:f.fabric();
        Set<String> used=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);for(var p:e.profiles())used.add(p.name());
        String base=f.name().strip().replaceAll("[\\p{Cntrl}\\\\=]","");if(base.isEmpty())base="Imported instance";if(base.length()>40)base=base.substring(0,40).strip();
        String name=base;for(int n=2;used.contains(name);n++)name=base+" ("+n+")";
        Path stage=Files.createTempDirectory(e.root,"import-");
        try{
            var profile=new Engine.Profile(stage,name,"Custom",mc,loader);Path game=profile.game();Files.createDirectories(game.resolve("mods"));
            if(loader.equals("Fabric")&&!fabric.equals(Engine.LOADER))Modpack.saveLoader(stage,mc,fabric);
            Path from=f.game().toAbsolutePath().normalize();
            for(String item:COPY){Path src=from.resolve(item);if(!Files.exists(src)||Files.isSymbolicLink(src))continue;progress.accept("Copying "+item);
                try(var walk=Files.walk(src)){for(var path:walk.toList()){if(Files.isSymbolicLink(path))continue;Path target=game.resolve(from.relativize(path).toString());
                    if(Files.isDirectory(path))Files.createDirectories(target);else{Files.createDirectories(target.getParent());Files.copy(path,target,StandardCopyOption.REPLACE_EXISTING);}}}}
            var props=new Properties();props.setProperty("name",name);props.setProperty("kind","Custom");props.setProperty("version",mc);props.setProperty("loader",loader);
            Engine.save(stage.resolve("vesper.properties"),props);
            Path dir=e.root.resolve("instances/vesper-"+UUID.randomUUID());Files.move(stage,dir,StandardCopyOption.ATOMIC_MOVE);
            return new Engine.Profile(dir,name,"Custom",mc,loader);
        }finally{Modpack.removeTree(stage);}
    }
}
