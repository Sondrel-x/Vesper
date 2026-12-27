package vesper.hud;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Kept outside .minecraft so modpack exports and config imports never carry onboarding state. */
record SetupStore(Path profile) {
    static final String FILE="vesper-setup.properties";
    static final List<String> KEYS=List.of("light","style","sensitivity","raw","jump","sprint",
        "fov","scale","fps","vsync","distance","master","music","background");
    static int width(int screen){return Math.min(screen-16,Math.clamp(Math.round(screen*.62f),232,470));}
    boolean managed(){
        return profile.getParent()!=null && profile.getParent().endsWith("instances")
            && profile.getFileName().toString().matches("vesper-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            && Files.isRegularFile(profile.resolve("vesper.properties"));
    }
    boolean fresh() throws IOException {
        if(!managed()||!Files.notExists(profile.resolve(FILE)))return false;
        Path game=profile.resolve(".minecraft");
        for(String path:List.of("config/vesper-hud.properties","config/sonder-hud.properties","servers.dat"))
            if(!Files.notExists(game.resolve(path)))return false;
        Path options=game.resolve("options.txt");
        if(Files.isRegularFile(options)&&Files.getLastModifiedTime(options).toMillis()
            <java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime())try(var lines=Files.lines(options)){
            if(lines.anyMatch(line->line.startsWith("version:")))return false;
        }
        // Log4j rotates latest.log on startup. Launcher presets can already contain options.txt.
        try(var logs=Files.list(game.resolve("logs"))){
            return logs.noneMatch(p->p.toString().endsWith(".log.gz"));
        }
    }
    static boolean interactive(String[] args,Properties props){
        if(!props.containsKey("vesper.preset"))return false;
        for(String arg:args){
            String s=arg.toLowerCase(Locale.ROOT);
            if(s.startsWith("--quickplay")||s.startsWith("--server")||s.contains("gametest"))return false;
        }
        return props.stringPropertyNames().stream().noneMatch(k->k.matches("(?i)(vesper|fabric|minecraft)\\..*(bench|probe|test|smoke|automation|trial|functional|verify|capture).*"));
    }
    Properties read(){
        Properties result=new Properties();
        if(!Files.isRegularFile(profile.resolve(FILE),LinkOption.NOFOLLOW_LINKS))return result;
        try(var in=Files.newInputStream(profile.resolve(FILE))){
            Properties p=new Properties();p.load(in);
            if(profile.getFileName().toString().equals(p.getProperty("profile")) && "completed".equals(p.getProperty("state")))
                for(String key:KEYS)if(p.containsKey(key))result.setProperty(key,p.getProperty(key));
        }catch(IOException|IllegalArgumentException ignored){}
        return result;
    }
    Properties last(){
        if(managed())try(var dirs=Files.list(profile.getParent())){
            var candidates=dirs.filter(p->!p.equals(profile)&&!Files.isSymbolicLink(p)&&new SetupStore(p).managed())
                .filter(p->Files.isRegularFile(p.resolve(FILE),LinkOption.NOFOLLOW_LINKS))
                .sorted(Comparator.comparingLong((Path p)->p.resolve(FILE).toFile().lastModified()).reversed()).toList();
            for(Path p:candidates){Properties saved=new SetupStore(p).read();if(!saved.isEmpty())return saved;}
        }catch(IOException|UncheckedIOException ignored){}
        return new Properties();
    }
    void save(Properties values) throws IOException {
        Properties p=new Properties();
        p.setProperty("profile",profile.getFileName().toString());
        p.setProperty("state",values==null?"skipped":"completed");
        if(values!=null)for(String key:KEYS)if(values.containsKey(key))p.setProperty(key,values.getProperty(key));
        Path tmp=Files.createTempFile(profile,"setup-",".tmp");
        try{
            try(var out=Files.newOutputStream(tmp)){p.store(out,"Vesper");}
            Files.move(tmp,profile.resolve(FILE),StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
}
