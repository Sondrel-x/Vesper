package vesper.engine.settings;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Keeps video choices across a backend switch. Most options live in options.txt, which every backend shares; the ones
 * in {@link Shared} are kept in a different file by each backend, so a switch would silently drop them. The last known
 * choice is stored as video.* lines in the profile's config/vesper-engine.properties (the same file as the module
 * switches), and is written to the new backend's file once, at the first start after a switch.
 *
 * Runs from the mixin plugin, before Minecraft, Sodium or VulkanMod read their settings. Only with videosettings on.
 * Other mods' files are edited only when they already contain the setting; nothing else in them changes.
 */
public final class VideoStore {
    private VideoStore(){}
    static final String FILE="vesper-engine.properties", BACKEND="video.backend", PENDING="video.pending";
    static final String VULKANMOD_FILE="vulkanmod_settings.json", SODIUM_FILE="sodium-options.json";

    /** Every one of these is on by default in the backends that have it. */
    enum Shared {
        AO("ao"), ENTITY_CULLING("entityculling"), FACE_CULLING("faceculling");
        final String id;
        Shared(String id){this.id=id;}
        String key(){return "video."+id;}
    }

    /** Where a backend keeps a setting. group null: top level. file null: options.txt. */
    private record Slot(String file,String group,String name){}
    private static Slot slot(Shared s,VideoBackend b){
        if(b==VideoBackend.VULKANMOD)return new Slot(VULKANMOD_FILE,null,switch(s){
            case AO -> "ambientOcclusion";
            case ENTITY_CULLING -> "entityCulling";
            case FACE_CULLING -> "backFaceCulling";
        });
        if(s==Shared.AO)return new Slot(null,null,"ao");
        if(b==VideoBackend.SODIUM)return new Slot(SODIUM_FILE,"performance",
                s==Shared.ENTITY_CULLING?"use_entity_culling":"use_block_face_culling");
        return null; // no such setting: the stored choice waits for a backend that has it
    }

    static volatile VideoBackend active;
    static volatile int carried;
    static volatile String error;

    /** Never throws: on any problem the backends simply keep their own values. */
    public static void startup(){
        try{
            FabricLoader loader=FabricLoader.getInstance();
            startup(loader.getGameDir(),loader.getConfigDir(),loader::isModLoaded);
        }catch(IOException|RuntimeException|LinkageError e){
            error=String.valueOf(e);
            System.err.println("Vesper engine: video choices not carried over: "+e);
        }
    }

    /** The same start for a given profile folder and mod list. */
    public static void startup(Path game,Path config,java.util.function.Predicate<String> loaded)throws IOException{
        // Both renderers: the engine is off, so no file is read or written. The recorded backend stays, and the next
        // start with one renderer carries the choices as usual.
        if(VideoBackend.conflict(loaded)){
            active=null;
            carried=0;
            return;
        }
        active=VideoBackend.detect(loaded,false);
        carried=sync(game,config,active);
    }

    /** Returns how many settings were written to the backend's own file. The backend is recorded last, so a failure retries. */
    static int sync(Path game,Path config,VideoBackend now)throws IOException{
        Preferences prefs=new Preferences(config.resolve(FILE));
        VideoBackend before=VideoBackend.of(prefs.raw(BACKEND));
        String waitingBefore=prefs.raw(PENDING);
        Set<String> pending=waitingBefore==null?Set.of():Set.of(waitingBefore.split(",")), waiting=new TreeSet<>();
        Map<String,String> next=new LinkedHashMap<>();
        int written=0;
        for(Shared s:Shared.values()){
            String stored=prefs.raw(s.key());
            Boolean choice="on".equals(stored)?Boolean.TRUE:"off".equals(stored)?Boolean.FALSE:null;
            boolean unsent=pending.contains(s.id);
            // The backend used last may have been changed in its own menu since. While an "off" is still unsent, the
            // plain default is only what the backend wrote itself; any other value was chosen there and is newer.
            JsonPrimitive latest=raw(game,config,slot(s,before==null?now:before));
            if(latest!=null&&(!unsent||!isDefault(latest))){choice=on(latest);unsent=false;}
            if(choice==null)continue;
            next.put(s.key(),choice?"on":"off");
            Slot target=slot(s,now);
            if(target==null||before==null||before==now&&!unsent)continue;
            Boolean current=read(game,config,target);
            if(choice.equals(current))continue;
            if(current!=null){write(game,config,target,choice);written++;}
            // The backend has not created its file yet. It starts with "on", so only an "off" still has to be sent.
            else if(!choice)waiting.add(s.id);
        }
        next.put(BACKEND,now.id);
        next.put(PENDING,waiting.isEmpty()?"none":String.join(",",waiting));
        prefs.put(next);
        return written;
    }

    private static Path path(Path game,Path config,Slot s){
        return s.file()==null?game.resolve("options.txt"):config.resolve(s.file());
    }

    private static Boolean read(Path game,Path config,Slot s)throws IOException{
        JsonPrimitive value=raw(game,config,s);
        return value==null?null:(Boolean)on(value);
    }

    /** The stored boolean or number, or null when the file or the setting is missing. */
    private static JsonPrimitive raw(Path game,Path config,Slot s)throws IOException{
        if(s==null)return null;
        Path file=path(game,config,s);
        if(!Files.exists(file))return null;
        if(s.file()==null){
            JsonPrimitive value=null;
            for(String line:Files.readAllLines(file)){
                if(line.equals(s.name()+":true"))value=new JsonPrimitive(true);
                else if(line.equals(s.name()+":false"))value=new JsonPrimitive(false);
            }
            return value;
        }
        JsonObject holder=holder(json(file),s);
        return holder!=null&&holder.get(s.name()) instanceof JsonPrimitive p&&(p.isBoolean()||p.isNumber())?p:null;
    }
    // VulkanMod's ambientOcclusion is a level: 0 is off, 1 is its default "on", 2 is finer.
    private static boolean on(JsonPrimitive p){return p.isBoolean()?p.getAsBoolean():p.getAsInt()!=0;}
    private static boolean isDefault(JsonPrimitive p){return p.isBoolean()?p.getAsBoolean():p.getAsInt()==1;}

    /** Only called for a setting that read() found. */
    private static void write(Path game,Path config,Slot s,boolean value)throws IOException{
        Path file=path(game,config,s);
        if(s.file()==null){
            List<String> lines=new ArrayList<>(Files.readAllLines(file));
            lines.replaceAll(line->line.startsWith(s.name()+":")?s.name()+":"+value:line);
            replace(file,(String.join("\n",lines)+"\n").getBytes(StandardCharsets.UTF_8));
            return;
        }
        JsonObject root=json(file),holder=holder(root,s);
        if(holder.getAsJsonPrimitive(s.name()).isNumber())holder.addProperty(s.name(),value?1:0);
        else holder.addProperty(s.name(),value);
        replace(file,new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create()
                .toJson(root).getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject json(Path file)throws IOException{
        return JsonParser.parseString(Files.readString(file)) instanceof JsonObject o?o:new JsonObject();
    }
    private static JsonObject holder(JsonObject root,Slot s){
        if(s.group()==null)return root;
        return root.get(s.group()) instanceof JsonObject o?o:null;
    }

    static void replace(Path file,byte[] content)throws IOException{
        Path tmp=Files.createTempFile(file.toAbsolutePath().getParent(),"video-",".tmp");
        try{
            Files.write(tmp,content);
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(tmp);}
    }
}
