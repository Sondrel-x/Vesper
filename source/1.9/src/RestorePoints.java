import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

/**
 * Restore points for a profile: before a preset changes anything, Vesper saves
 * which mods are on, the preset choices, the profile's settings, Minecraft's
 * options.txt and the mod config folder. Restoring puts all of that back (and
 * first saves the current state, so a restore can be undone too). Mod files are
 * never deleted: a restore only turns mods on or off again.
 */
final class RestorePoints {
    record Point(Path dir,String label,Instant time){
        public String toString(){
            return label+"  ·  "+DateTimeFormatter.ofPattern("d MMM, HH:mm").format(time.atZone(ZoneId.systemDefault()));
        }
    }
    static final int KEEP=12;
    static final long FILE_LIMIT=4L<<20, TOTAL_LIMIT=64L<<20;
    static final List<String> PROFILE_FILES=List.of("content.properties","vesper.properties","personal.properties","mod-choices.properties");

    static Path root(Engine.Profile p){return p.dir().resolve("restore-points");}

    static Point create(Engine.Profile p,String label)throws IOException{
        Engine.checkSettings(p); // restore() starts here too
        Instant now=Instant.now();
        Path dir=root(p).resolve(now.toEpochMilli()+"");
        while(Files.exists(dir))dir=root(p).resolve((now=now.plusMillis(1)).toEpochMilli()+"");
        Files.createDirectories(dir);
        try{
            for(String name:PROFILE_FILES){
                Path f=p.dir().resolve(name);
                if(Files.isRegularFile(f))Files.copy(f,dir.resolve(name));
            }
            Path options=p.game().resolve("options.txt");
            if(Files.isRegularFile(options))Files.copy(options,dir.resolve("options.txt"));
            copyConfig(p.game().resolve("config"),dir.resolve("config"));
            var meta=new Properties();
            meta.setProperty("label",label);meta.setProperty("time",now.toString());
            meta.setProperty("on",String.join("\n",modFiles(p.game().resolve("mods"))));
            meta.setProperty("parked",String.join("\n",modFiles(p.dir().resolve("disabled-mods"))));
            Engine.save(dir.resolve("restore-point.properties"),meta);
        }catch(IOException|RuntimeException ex){delete(dir);throw ex;}
        prune(p);
        return new Point(dir,label,now);
    }

    static List<Point> list(Engine.Profile p){
        var out=new ArrayList<Point>();
        if(!Files.isDirectory(root(p)))return out;
        try(Stream<Path> dirs=Files.list(root(p))){
            for(Path d:dirs.toList()){
                try{
                    var meta=Engine.read(d.resolve("restore-point.properties"));
                    if(!meta.containsKey("time"))continue;
                    out.add(new Point(d,meta.getProperty("label","Restore point"),Instant.parse(meta.getProperty("time"))));
                }catch(IOException|RuntimeException ignored){}
            }
        }catch(IOException ignored){}
        out.sort(Comparator.comparing(Point::time).reversed());
        return out;
    }

    /** Puts the profile back as it was at the point. Returns a short summary. */
    static String restore(Engine.Profile p,Point point)throws IOException{
        create(p,"Before restoring "+point.label());
        int files=0;
        for(String name:PROFILE_FILES){
            Path saved=point.dir().resolve(name),live=p.dir().resolve(name);
            if(Files.isRegularFile(saved)){Files.copy(saved,live,StandardCopyOption.REPLACE_EXISTING);files++;}
            else if(name.equals("content.properties"))Files.deleteIfExists(live);
        }
        Path options=point.dir().resolve("options.txt");
        if(Files.isRegularFile(options)){Files.copy(options,p.game().resolve("options.txt"),StandardCopyOption.REPLACE_EXISTING);files++;}
        Path config=point.dir().resolve("config");
        if(Files.isDirectory(config))files+=copyBack(config,p.game().resolve("config"));
        int moved=p.hud()?0:placeMods(p,point);
        return "Restored "+point.label()+" ("+files+" settings files"+(moved>0?", "+moved+(moved==1?" mod":" mods")+" turned back on or off":"")+").";
    }

    /**
     * Profiles that use Fabric's normal mods folder keep turned-off mods in
     * disabled-mods. Move files so the folders match the restore point again.
     * Files added since the point stay where they are.
     */
    static int placeMods(Engine.Profile p,Point point)throws IOException{
        var meta=Engine.read(point.dir().resolve("restore-point.properties"));
        Set<String> on=lines(meta.getProperty("on","")),parked=lines(meta.getProperty("parked",""));
        Path mods=p.game().resolve("mods"),hold=p.dir().resolve("disabled-mods");
        int moved=0;
        for(String name:on){
            Path from=hold.resolve(name),to=mods.resolve(name);
            if(safe(name)&&Files.isRegularFile(from)&&!Files.exists(to)){Files.createDirectories(mods);Files.move(from,to);moved++;}
        }
        for(String name:parked){
            Path from=mods.resolve(name),to=hold.resolve(name);
            if(safe(name)&&Files.isRegularFile(from)&&!Files.exists(to)){Files.createDirectories(hold);Files.move(from,to);moved++;}
        }
        return moved;
    }
    static boolean safe(String name){return !name.isBlank()&&!name.contains("/")&&!name.contains("\\")&&!name.equals("..")&&!name.equals(".");}
    static Set<String> lines(String text){
        var out=new LinkedHashSet<String>();
        for(String s:text.split("\n"))if(!s.isBlank())out.add(s);
        return out;
    }
    static List<String> modFiles(Path dir)throws IOException{
        if(!Files.isDirectory(dir))return List.of();
        try(Stream<Path> files=Files.list(dir)){
            return files.filter(Files::isRegularFile).map(f->f.getFileName().toString()).filter(n->n.endsWith(".jar")).sorted().toList();
        }
    }
    static void copyConfig(Path from,Path to)throws IOException{
        if(!Files.isDirectory(from))return;
        long[] total={0};
        try(Stream<Path> walk=Files.walk(from)){
            for(Path f:walk.filter(Files::isRegularFile).toList()){
                long size=Files.size(f);
                if(size>FILE_LIMIT||total[0]+size>TOTAL_LIMIT)continue;
                Path dst=to.resolve(from.relativize(f).toString());
                Files.createDirectories(dst.getParent());
                Files.copy(f,dst);total[0]+=size;
            }
        }
    }
    static int copyBack(Path from,Path to)throws IOException{
        int n=0;
        try(Stream<Path> walk=Files.walk(from)){
            for(Path f:walk.filter(Files::isRegularFile).toList()){
                Path dst=to.resolve(from.relativize(f).toString()).normalize();
                if(!dst.startsWith(to.normalize()))continue;
                Files.createDirectories(dst.getParent());
                Files.copy(f,dst,StandardCopyOption.REPLACE_EXISTING);n++;
            }
        }
        return n;
    }
    static void prune(Engine.Profile p){
        var all=list(p);
        for(int i=KEEP;i<all.size();i++)delete(all.get(i).dir());
    }
    static void delete(Path dir){
        if(!Files.exists(dir))return;
        try(Stream<Path> walk=Files.walk(dir)){
            for(Path f:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);
        }catch(IOException ignored){}
    }
}
