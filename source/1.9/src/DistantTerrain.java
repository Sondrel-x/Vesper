import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * The "Optimal FPS + Distant Terrain" tuning. When a profile uses Voxy, each
 * launch sizes Voxy's distance, detail and worker threads for this computer and
 * asks the Vesper HUD to adapt the worker threads while you play: fewer when
 * frames drop or you are fighting, more when there is headroom and you are
 * exploring. Distant terrain only shows what your own game has loaded or
 * generated; servers that don't send far chunks don't get more terrain.
 *
 * Values you change yourself in Voxy's settings are kept: Vesper only replaces
 * a value it wrote last time and nobody has changed since.
 */
final class DistantTerrain {
    record Tune(int distance,int threads,int subdivision){}
    static final String CONFIG="voxy-config.json";
    static final List<String> KEYS=List.of("section_render_distance","service_threads","sub_division_size");

    static boolean uses(Engine.Profile p)throws IOException{
        var props=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties"));
        var groups=List.of(props.getProperty("extras","").split(","));
        return p.hud()&&(groups.contains("terrain")||groups.contains("voxy-extra"));
    }
    static boolean enabled(Properties personal){return !"off".equals(personal.getProperty("distantTerrainTuning"));}

    static Tune tune(Hardware.Info hw,boolean battery){
        int cores=Math.max(1,hw.cores());
        int tier=battery?0:hw.tier();
        int cap=Math.max(1,cores-2);
        int threads=switch(tier){case 2->Math.max(2,cores/2);case 1->Math.max(2,cores/3);default->Math.max(1,cores/4);};
        return new Tune(switch(tier){case 2->16;case 1->12;default->8;},Math.min(cap,threads),tier==0?96:64);
    }

    /** Writes the tuned Voxy settings and returns the JVM arguments for adaptive threads, or none. */
    static List<String> prepare(Engine.Profile p)throws IOException{
        var personal=Engine.personalSettings(p);
        if(!uses(p)||!enabled(personal))return List.of();
        Hardware.Info hw;
        try{hw=Hardware.detect().get(15,TimeUnit.SECONDS);}catch(Exception ex){hw=Hardware.read();}
        var t=tune(hw,Battery.laptopMode&&Battery.onBattery());
        Path file=p.game().resolve("config").resolve(CONFIG);
        JsonObject json=new JsonObject();
        if(Files.isRegularFile(file))try{json=JsonParser.parseString(Files.readString(file)).getAsJsonObject();}catch(RuntimeException ignored){}
        var wanted=new LinkedHashMap<String,JsonElement>();
        wanted.put("section_render_distance",new JsonPrimitive(t.distance()));
        wanted.put("service_threads",new JsonPrimitive(t.threads()));
        wanted.put("sub_division_size",new JsonPrimitive(t.subdivision()));
        boolean changed=false;
        for(var entry:wanted.entrySet()){
            String key=entry.getKey(),mine=personal.getProperty("voxy."+key);
            JsonElement now=json.get(key);
            boolean untouched=now==null||now.isJsonNull()||mine!=null&&mine.equals(now.toString());
            if(!untouched)continue; // The player changed it in Voxy's settings.
            if(entry.getValue().isJsonNull()){if(now!=null){json.remove(key);changed=true;}personal.remove("voxy."+key);}
            else{json.add(key,entry.getValue());personal.setProperty("voxy."+key,entry.getValue().toString());changed|=!entry.getValue().equals(now);}
        }
        Engine.checkSettings(p);
        if(changed){
            Files.createDirectories(file.getParent());
            Files.writeString(file,new GsonBuilder().setPrettyPrinting().create().toJson(json));
        }
        Engine.personalSettings(p,personal);
        int max=json.has("service_threads")&&json.get("service_threads").isJsonPrimitive()?json.get("service_threads").getAsInt():t.threads();
        return List.of("-Dvesper.adaptiveTerrain="+Math.max(1,max),"-Dvesper.targetFps="+targetFps(p,hw,personal));
    }

    /** The frame rate the game aims for: the FPS cap, the display with VSync, or at least 60. */
    /** FPS protection modes. The HUD mod lowers terrain threads below the target and raises them above it, with a margin so it does not flip back and forth. */
    static final String[][] PROTECTION={{"max","Max FPS"},{"refresh","Refresh rate"},{"custom","Custom"},{"quality","Terrain quality"}};
    static String protection(Properties personal){
        String mode=personal.getProperty("terrainProtection","refresh");
        for(var m:PROTECTION)if(m[0].equals(mode))return mode;
        return "refresh";
    }
    static int customTarget(Properties personal){
        try{return Math.clamp(Integer.parseInt(personal.getProperty("terrainTargetFps","120").strip()),30,500);}catch(NumberFormatException ex){return 120;}
    }
    static int targetFps(Engine.Profile p,Hardware.Info hw,Properties personal){
        int base=targetFps(p,hw);
        return switch(protection(personal)){
            case "max" -> base<260&&capped(p)?base:Math.max(240,base*2);
            case "custom" -> customTarget(personal);
            case "quality" -> Math.max(30,(int)Math.round(base*.6));
            default -> base;
        };
    }
    static boolean capped(Engine.Profile p){
        try{for(String line:Files.readAllLines(p.game().resolve("options.txt"))){
            if(line.startsWith("enableVsync:")&&line.substring(12).strip().equals("true"))return true;
            if(line.startsWith("maxFps:")){int cap=Integer.parseInt(line.substring(7).strip());if(cap>0&&cap<260)return true;}
        }}catch(IOException|RuntimeException ignored){}
        return false;
    }
    static int targetFps(Engine.Profile p,Hardware.Info hw){
        int cap=260;boolean vsync=false;
        try{
            for(String line:Files.readAllLines(p.game().resolve("options.txt"))){
                if(line.startsWith("maxFps:"))cap=Integer.parseInt(line.substring(7).strip());
                else if(line.startsWith("enableVsync:"))vsync=line.substring(12).strip().equals("true");
            }
        }catch(IOException|RuntimeException ignored){}
        int display=hw.refreshHz()>0?hw.refreshHz():60;
        if(vsync)return display;
        if(cap>0&&cap<260)return cap;
        return Math.max(60,display);
    }

    static String describe(Hardware.Info hw){
        var t=tune(hw,false);
        return "Distant terrain on this computer: distance "+t.distance()+", up to "+t.threads()+" worker threads"
            +(t.subdivision()>64?", lower far detail":"")+". Threads adapt while you play.";
    }
}
