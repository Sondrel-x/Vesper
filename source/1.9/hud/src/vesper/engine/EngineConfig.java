package vesper.engine;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;

/**
 * config/vesper-engine.properties: one {@code key=value} per line, keys are module ids plus
 * {@code engine} (master switch; off leaves only the settings screen), values on|off|auto. Read once, before {@link Modules#STARTUP}
 * is frozen. A -Dvesper.engine[.id] system property always wins over the file so benchmark
 * launches stay reproducible. Everything is fail-open: any problem means built-in defaults.
 */
public final class EngineConfig{
    static final String FILE="vesper-engine.properties",MASTER="engine";
    private static final int MAX_REPORTED=32;
    private static final Set<String> VALUES=Set.of("on","off","auto");
    /**
     * Settings that are not module switches: key -> allowed values. The environment ones are honoured only while the
     * environment module is on (see Environment; "auto" means detected); renderer.backend always (BackendPlan). Always known to the parser, so a file using them never reports them as
     * unknown, whichever module list it was parsed against.
     */
    static final Map<String,Set<String>> SETTINGS=Map.of(
            Environment.PROFILE_KEY,Environment.PROFILE_VALUES,
            Environment.FPSBOOST_KEY,Environment.FPSBOOST_VALUES,
            BackendPlan.KEY,BackendPlan.VALUES, "renderer",BackendPlan.VALUES);
    private static volatile EngineConfig current=new EngineConfig(null,"defaults",Map.of(),List.of(),null,List.of());

    final Path path;
    /** "file" (read), "created" (written with defaults), or "defaults" (no usable file). */
    final String source;
    final Map<String,String> values;
    final List<String> ignored;
    final String error;
    private final List<String> keys;

    private EngineConfig(Path path,String source,Map<String,String> values,List<String> ignored,String error,List<String> keys){
        this.path=path;
        this.source=source;
        this.values=Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.ignored=List.copyOf(ignored);
        this.error=error;
        this.keys=List.copyOf(keys);
    }

    record Choice(String value,boolean fromFile){}

    static EngineConfig current(){return current;}

    /** -D property first, then the file, then auto. */
    Choice choice(String key){
        String property=key.equals(MASTER)?"vesper.engine":"vesper.engine."+key;
        String flag=System.getProperty(property);
        if(flag!=null)return new Choice(flag.trim().toLowerCase(Locale.ROOT),false);
        String file=values.get(key);
        return file!=null?new Choice(file,true):new Choice("auto",false);
    }

    static boolean offlineCheck;

    /** Called once from Modules' static initialiser; never throws. */
    static void loadStartup(List<Module> modules){
        List<String> keys=keys(modules);
        if(offlineCheck){
            current=new EngineConfig(null,"defaults",Map.of(),List.of(),null,keys);
            return;
        }
        try{
            FabricLoader loader=FabricLoader.getInstance();
            // Outside a game launch (unit checks) there is no game folder: never touch the disk.
            if(!loader.isModLoaded("minecraft")){
                current=new EngineConfig(null,"defaults",Map.of(),List.of(),"no game folder",keys);
                return;
            }
            current=load(loader.getConfigDir().resolve(FILE),modules);
        }catch(RuntimeException|LinkageError e){
            current=new EngineConfig(null,"defaults",Map.of(),List.of(),"config folder unavailable: "+e,keys);
        }
    }

    static EngineConfig load(Path file,List<Module> modules){
        List<String> keys=keys(modules);
        try{
            if(!Files.exists(file)){
                try{
                    Path parent=file.getParent();
                    if(parent!=null)Files.createDirectories(parent);
                    Files.writeString(file,template(modules),StandardCharsets.US_ASCII,StandardOpenOption.CREATE_NEW);
                    return new EngineConfig(file,"created",Map.of(),List.of(),null,keys);
                }catch(IOException|RuntimeException e){
                    return new EngineConfig(file,"defaults",Map.of(),List.of(),"cannot create: "+e,keys);
                }
            }
            // ISO-8859-1 never fails to decode; anything non-ASCII just becomes an unknown key or bad value.
            String text=Files.readString(file,StandardCharsets.ISO_8859_1);
            if(text.startsWith("\u00ef\u00bb\u00bf"))text=text.substring(3);
            return parse(file,text.lines().toList(),keys);
        }catch(IOException|RuntimeException e){
            return new EngineConfig(file,"defaults",Map.of(),List.of(),"unreadable: "+e,keys);
        }
    }

    static EngineConfig parse(Path file,List<String> lines,Collection<String> known){
        Map<String,String> values=new LinkedHashMap<>();
        List<String> ignored=new ArrayList<>();
        Set<String> keys=new HashSet<>(known);
        keys.addAll(SETTINGS.keySet());
        int n=0;
        for(String raw:lines){
            n++;
            String line=raw.strip();
            if(line.isEmpty()||line.startsWith("#")||line.startsWith("!"))continue;
            int eq=line.indexOf('=');
            if(eq<0)eq=line.indexOf(':');
            if(eq<0){ignored.add("line "+n+": no '=' ("+shorten(line)+")");continue;}
            String key=line.substring(0,eq).strip().toLowerCase(Locale.ROOT);
            String value=line.substring(eq+1).strip().toLowerCase(Locale.ROOT);
            if(key.startsWith("video."))continue; // choices kept by settings.VideoStore, not engine switches
            if(!keys.contains(key)){ignored.add("line "+n+": unknown key "+shorten(key));continue;}
            Set<String> allowed=SETTINGS.getOrDefault(key,VALUES);
            if(!allowed.contains(value)){
                String expected=SETTINGS.containsKey(key)?String.join("|",allowed):"on|off|auto";
                ignored.add("line "+n+": bad value for "+key+" ("+shorten(value)+"), expected "+expected);
                continue;
            }
            if(values.put(key,value)!=null)ignored.add("line "+n+": duplicate "+key+", last value wins");
        }
        return new EngineConfig(file,"file",values,ignored,null,List.copyOf(known));
    }

    static String template(List<Module> modules){
        StringBuilder out=new StringBuilder();
        out.append("# Vesper Engine settings, read once at game start.\n");
        out.append("# Values: auto (built-in default for Sodium or VulkanMod), on, off. Unknown keys and bad values are ignored and listed in vesper-engine.json.\n");
        out.append("# A -Dvesper.engine.<module>=on|off|auto JVM flag overrides the value here. Delete this file to regenerate it.\n");
        out.append("# Master switch: engine=off turns the whole engine off (same as -Dvesper.engine=off). Only the settings screen stays.\n");
        out.append(MASTER).append("=auto\n");
        for(Module m:modules){
            out.append("# ").append(m.name().replaceAll("[\\r\\n]"," "))
               .append(" (auto: ").append(AutoRules.summary(m)).append(")\n");
            out.append(m.id()).append("=auto\n");
        }
        // Commented out: a fresh file changes nothing. They only apply while environment=on, and only add exclusions.
        out.append("# Environment overrides, used only while environment=on. A profile override can switch hooks off, never on.\n");
        out.append("# ").append(Environment.PROFILE_KEY).append("=").append(String.join("|",Environment.PROFILE_VALUES)).append("\n");
        out.append("# ").append(Environment.FPSBOOST_KEY).append("=").append(String.join("|",Environment.FPSBOOST_VALUES.stream().sorted().toList())).append("\n");
        out.append("# Test only: opengl disables the Vulkan test window and bridge, vulkan opens the terrain test window where supported.\n");
        out.append("# renderer=opengl|vulkan (Vulkan requires internal validation mode)\n");
        out.append("# ").append(BackendPlan.KEY).append("=").append(String.join("|",BackendPlan.VALUES)).append("\n");
        return out.toString();
    }

    void report(JsonObject root){
        JsonObject config=new JsonObject();
        if(path!=null)config.addProperty("path",path.toString());
        config.addProperty("source",source);
        if(error!=null)config.addProperty("error",error);
        JsonObject set=new JsonObject();
        values.forEach(set::addProperty);
        config.add("values",set);
        JsonObject overrides=new JsonObject();
        List<String> reported=new ArrayList<>(keys);
        SETTINGS.keySet().stream().sorted().forEach(reported::add);
        for(String key:reported){
            String property=key.equals(MASTER)?"vesper.engine":"vesper.engine."+key;
            String flag=System.getProperty(property);
            if(flag!=null)overrides.addProperty(key,flag);
        }
        config.add("overrides",overrides);
        JsonArray list=new JsonArray();
        for(int i=0;i<ignored.size()&&i<MAX_REPORTED;i++)list.add(ignored.get(i));
        if(ignored.size()>MAX_REPORTED)list.add((ignored.size()-MAX_REPORTED)+" more");
        config.add("ignored",list);
        root.add("config",config);
    }

    private static List<String> keys(List<Module> modules){
        List<String> keys=new ArrayList<>();
        keys.add(MASTER);
        for(Module m:modules)keys.add(m.id());
        return keys;
    }
    private static String shorten(String s){return s.length()<=40?s:s.substring(0,40)+"...";}
}
