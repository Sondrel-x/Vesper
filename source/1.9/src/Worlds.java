import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.*;

/** Zip backups of a profile's singleplayer worlds, and restoring them. */
final class Worlds {
    static Path folder(Engine.Profile p){return p.dir().resolve("vesper-backups/worlds");}
    static List<Path> worlds(Engine.Profile p)throws IOException{
        Path saves=p.game().resolve("saves");
        if(!Files.isDirectory(saves))return List.of();
        try(var list=Files.list(saves)){return list.filter(d->Files.isRegularFile(d.resolve("level.dat"))).sorted().toList();}
    }
    static Path backup(Engine.Profile p,java.util.function.Consumer<String> status)throws IOException{
        Engine.checkSettings(p);
        var worlds=worlds(p);
        if(worlds.isEmpty())throw new IOException("This profile has no singleplayer worlds yet.");
        Path dir=Files.createDirectories(folder(p));
        Path zip=dir.resolve("worlds-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))+".zip");
        Path tmp=Files.createTempFile(dir,"backup",".part");
        try(var out=new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))){
            Path saves=p.game().resolve("saves");
            for(Path world:worlds){
                status.accept("Backing up "+world.getFileName()+"…");
                try(var walk=Files.walk(world)){
                    for(Path f:walk.filter(Files::isRegularFile).toList()){
                        if(f.getFileName().toString().equals("session.lock"))continue;
                        out.putNextEntry(new ZipEntry(saves.relativize(f).toString().replace('\\','/')));
                        Files.copy(f,out);out.closeEntry();
                    }
                }
            }
        }catch(IOException ex){Files.deleteIfExists(tmp);throw ex;}
        Engine.commit(tmp,zip);
        return zip;
    }
    /** Restores into saves; a world that already exists is restored beside it as "name (restored)". */
    static int restore(Engine.Profile p,Path zip)throws IOException{
        Engine.checkSettings(p);
        Path saves=Files.createDirectories(p.game().resolve("saves")).toAbsolutePath().normalize();
        Map<String,String> renamed=new HashMap<>();Set<String> worlds=new HashSet<>();
        try(var in=new ZipInputStream(new BufferedInputStream(Files.newInputStream(zip)))){
            for(ZipEntry e;(e=in.getNextEntry())!=null;){
                if(e.isDirectory())continue;
                String name=e.getName().replace('\\','/');int cut=name.indexOf('/');
                if(cut<=0)continue;
                String world=name.substring(0,cut);
                String target=renamed.computeIfAbsent(world,w->{
                    String t=w;int n=1;
                    while(Files.exists(saves.resolve(t)))t=w+" (restored"+(n++>1?" "+n:"")+")";
                    return t;
                });
                Path out=saves.resolve(target).resolve(name.substring(cut+1)).normalize();
                if(!out.startsWith(saves))throw new IOException("The backup contains an unsafe path.");
                Files.createDirectories(out.getParent());
                Files.copy(in,out,StandardCopyOption.REPLACE_EXISTING);worlds.add(target);
            }
        }
        return worlds.size();
    }
}
