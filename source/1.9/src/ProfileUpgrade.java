import java.io.*;
import java.util.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

// Copy only Vesper-managed data. Leave all old installs usable for rollback.
final class ProfileUpgrade {
    static void run(Path home) throws IOException {
        Path old=home.resolveSibling(".sonder-client"), marker=home.resolve("profile-import-v1.done");
        if(Files.exists(marker)||!Files.isDirectory(old,NOFOLLOW_LINKS))return;
        Path lockFile=old.resolve("launcher.lock");
        try(var channel=Files.isRegularFile(lockFile,NOFOLLOW_LINKS)?FileChannel.open(lockFile,StandardOpenOption.WRITE):null;
            var lock=channel==null?null:channel.tryLock()){
            if(channel!=null&&lock==null)throw new IOException("Close the previous Vesper launcher and Minecraft before importing profiles.");
            for(String name:List.of("accounts","shared-resourcepacks","game")){
                Path from=old.resolve(name);
                if(Files.isDirectory(from,NOFOLLOW_LINKS))copy(from,home.resolve(name),false);
            }
            try(var files=Files.list(old)){
                for(Path f:files.toList()){
                    String name=f.getFileName().toString();
                    if(Files.isRegularFile(f,NOFOLLOW_LINKS)&&name.matches(".*\\.(properties|bin|png|jpg)"))put(f,home.resolve(name));
                }
            }
            Path profiles=Files.createDirectories(home.resolve("instances"));
            for(String prefix:List.of("instances","Prism/instances")){
                Path parent=old.resolve(prefix);
                if(!Files.isDirectory(parent,NOFOLLOW_LINKS)||Files.isSymbolicLink(parent.getParent()))continue;
                try(var dirs=Files.list(parent)){
                    for(Path from:dirs.toList()){
                        if(!Files.isDirectory(from,NOFOLLOW_LINKS)||!Files.isRegularFile(from.resolve("sonder.properties"),NOFOLLOW_LINKS))continue;
                        Path dest=profiles.resolve(from.getFileName().toString().replaceFirst("^sonder-","vesper-"));
                        if(Files.exists(dest,NOFOLLOW_LINKS))continue;
                        Path stage=Files.createTempDirectory(home,"vesper-import-");
                        try{
                            copy(from,stage,true);
                            Path file=stage.resolve("content.properties");
                            var props=Engine.read(file);
                            Object state=props.remove("mods/Sonder-HUD.jar");
                            if(state!=null){props.putIfAbsent("mods/Vesper-HUD.jar",state);Engine.save(file,props);}
                            Files.move(stage,dest);
                        }finally{
                            if(Files.exists(stage))try(var tree=Files.walk(stage)){
                                for(Path file:tree.sorted(Comparator.reverseOrder()).toList())Files.delete(file);
                            }
                        }
                    }
                }
            }
            Path prefs=home.resolve("launcher.properties");
            var settings=Engine.read(prefs);
            String last=settings.getProperty("lastProfile","");
            if(last.startsWith("sonder-")){settings.setProperty("lastProfile","vesper-"+last.substring(7));Engine.save(prefs,settings);}
            Files.createFile(marker);
        }
    }
    static void put(Path source,Path target)throws IOException{
        if(Files.exists(target,NOFOLLOW_LINKS))return;
        Path tmp=Files.createTempFile(target.getParent(),"vesper-",".part");
        try{Files.copy(source,tmp,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.COPY_ATTRIBUTES);Files.move(tmp,target);}
        finally{Files.deleteIfExists(tmp);}
    }
    static void copy(Path from,Path to,boolean profile)throws IOException{
        Files.walkFileTree(from,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes a)throws IOException{
                Path dest=to.resolve(from.relativize(dir));
                if(a.isOther()||Files.isSymbolicLink(dest))throw new IOException("Linked directory cannot be imported: "+dir);
                Files.createDirectories(dest);return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFile(Path file,BasicFileAttributes a)throws IOException{
                if(!a.isRegularFile())throw new IOException("Linked file cannot be imported: "+file);
                String key=from.relativize(file).toString().replace(File.separatorChar,'/');
                if(profile)key=switch(key){
                    case "sonder.properties" -> "vesper.properties";
                    case ".minecraft/mods/Sonder-HUD.jar","disabled-mods/Sonder-HUD.jar" -> key.replace("Sonder-HUD","Vesper-HUD");
                    case ".minecraft/config/sonder-hud.properties" -> ".minecraft/config/vesper-hud.properties";
                    case ".minecraft/logs/sonder-launch.log" -> ".minecraft/logs/vesper-launch-legacy.log";
                    default -> key;
                };
                if(!key.endsWith(".part")||!key.startsWith(".minecraft/mods/"))put(file,to.resolve(key));
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
