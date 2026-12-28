package vesper.play;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * Which Minecraft menus use Vesper's look, per profile (config/vesper-menus.properties in the profile's game folder).
 * No file, an unreadable file or an unknown value means the vanilla menu. No Minecraft or Fabric classes here, so the
 * offline tests and other tools can use it. See PLAY-MENU.md for the first-run integration.
 */
public final class MenuChoices {
    public static final String FILE="vesper-menus.properties";
    public enum Look { VANILLA, VESPER }
    public enum Surface {
        MAIN("main","Main menu"), SETTINGS("settings","Settings"), WORLDS("worlds","World screens"), CONNECTING("connecting","Connecting"),
        SERVERS("servers","Multiplayer"), REALMS("realms","Realms"), PAUSE("pause","Pause menu"), LOADING("loading","Loading");
        /** Key in the file. Never rename one: profiles keep it. */
        public final String key;
        public final String label;
        Surface(String key,String label){this.key=key;this.label=label;}
    }

    private final Path file;            // null: this session only
    private final Properties values=new Properties();
    private final EnumMap<Surface,Look> looks=new EnumMap<>(Surface.class);
    private boolean exists,any;

    private MenuChoices(Path file){this.file=file;read();}

    /** The choices of the profile that owns this config folder. */
    public static MenuChoices at(Path configDir){
        var c=new MenuChoices(configDir.resolve(FILE));
        if(Files.isRegularFile(c.file))try(var in=Files.newInputStream(c.file)){
            c.values.load(in);
            c.exists=true;
        }catch(IOException|IllegalArgumentException e){
            c.values.clear();
            c.exists=true;              // the player did choose once, so keep the way back visible
            System.err.println("Vesper menus: settings not read, using the vanilla menus: "+e.getMessage());
        }
        c.read();if(c.values.containsKey("globalInterfaceStyle"))c.sync();
        return c;
    }
    /** The same look everywhere for this session. Nothing is read or written. */
    public static MenuChoices session(Look look){
        var c=new MenuChoices(null);
        for(var s:Surface.values())c.put(s,look);
        c.read();if(c.values.containsKey("globalInterfaceStyle"))c.sync();
        return c;
    }
    /**
     * For the first-run wizard, after its last step: saves the choices unless this profile already has some. Surfaces that are
     * not in the map stay vanilla. Returns false when the profile had choices, which are left as they are.
     */
    public static boolean firstRun(Path configDir,Map<Surface,Look> chosen) throws IOException{
        if(Files.exists(configDir.resolve(FILE),LinkOption.NOFOLLOW_LINKS))return false;
        var c=new MenuChoices(configDir.resolve(FILE));
        for(var s:Surface.values())c.put(s,chosen.getOrDefault(s,Look.VANILLA));
        c.read();
        c.save();
        return true;
    }
    /** Benchmarks, backend trials and the art review drive the game themselves: they always get the vanilla menus. */
    public static boolean directJoin(String[] args){
        for(String arg:args){
            String key=arg.toLowerCase(Locale.ROOT).split("=",2)[0];
            if(key.equals("--server")||key.equals("--quickplaysingleplayer")||key.equals("--quickplaymultiplayer")||key.equals("--quickplayrealms"))return true;
        }
        return false;
    }
    public static boolean automated(Collection<String> systemProperties){
        for(String name:systemProperties)
            if(name.startsWith("vesper.bench.")||name.equals("vesper.showcase")||name.startsWith("fabric.client.gametest"))return true;
        return false;
    }

    private void put(Surface s,Look look){values.setProperty(s.key,look.name().toLowerCase(Locale.ROOT));}
    private void read(){
        any=false;
        for(var s:Surface.values()){
            var look="vesper".equalsIgnoreCase(values.getProperty(s.key,"").strip())?Look.VESPER:Look.VANILLA;
            looks.put(s,look);
            any|=look==Look.VESPER;
        }
    }

    /** True once the player or the wizard has chosen something for this profile. */
    public int value(String key,int fallback,int max){
        try{return Math.clamp(Integer.parseInt(values.getProperty("play."+key)),0,max);}
        catch(NumberFormatException ignored){return fallback;}
    }
    public void update(String key,int value){values.setProperty("play."+key,Integer.toString(value));}
    public boolean exists(){return exists;}
    /** False for a session-only state: changes last until the game closes. */
    public boolean saved(){return file!=null;}
    /** At least one surface uses Vesper's look. */
    public InterfaceStyle globalInterfaceStyle(){
        return "VESPER_SLEEK".equals(values.getProperty("globalInterfaceStyle",vesper(Surface.MAIN)?"VESPER_SLEEK":"VANILLA_MC"))?InterfaceStyle.VESPER_SLEEK:InterfaceStyle.VANILLA_MC;
    }
    public InterfaceStyle override(VesperScreenId id){
        String key="screenOverrides."+id;
        if(!values.containsKey("globalInterfaceStyle")&&id.legacy!=null&&!values.containsKey(key))
            return vesper(id.legacy)?InterfaceStyle.VESPER_SLEEK:InterfaceStyle.VANILLA_MC;
        try{return InterfaceStyle.valueOf(values.getProperty(key,"INHERIT"));}
        catch(IllegalArgumentException e){return InterfaceStyle.INHERIT;}
    }
    public InterfaceStyle resolve(VesperScreenId id){
        var style=override(id);
        return style==InterfaceStyle.INHERIT?globalInterfaceStyle():style;
    }
    private void sync(){
        for(var id:VesperScreenId.values())if(id.legacy!=null)
            put(id.legacy,resolve(id)==InterfaceStyle.VESPER_SLEEK?Look.VESPER:Look.VANILLA);
        read();
    }
    public void global(InterfaceStyle style){
        if(style==InterfaceStyle.INHERIT)throw new IllegalArgumentException();
        if(style==InterfaceStyle.VESPER_SLEEK&&globalInterfaceStyle()==InterfaceStyle.VANILLA_MC&&!any()){
            setAll(Look.VESPER);
            return;
        }
        if(!values.containsKey("globalInterfaceStyle"))
            for(var id:VesperScreenId.values())if(id.legacy!=null&&override(id)!=globalInterfaceStyle())
                values.putIfAbsent("screenOverrides."+id,override(id).name());
        values.setProperty("globalInterfaceStyle",style.name());sync();
    }
    void returnToSleek(VesperScreenId id){
        if(id!=VesperScreenId.MAIN_MENU&&id!=VesperScreenId.PAUSE_MENU)throw new IllegalArgumentException();
        // All Vanilla includes surfaces without a router ID, plus old profiles
        // that wrote VANILLA_MC into each individual override.
        if(!any()||globalInterfaceStyle()==InterfaceStyle.VANILLA_MC){
            setAll(Look.VESPER);
            return;
        }
        global(InterfaceStyle.VESPER_SLEEK);
        if(override(id)==InterfaceStyle.VANILLA_MC)setOverride(id,InterfaceStyle.INHERIT);
    }
    public void setOverride(VesperScreenId id,InterfaceStyle style){
        global(globalInterfaceStyle());
        values.setProperty("screenOverrides."+id,style.name());sync();
    }
    public boolean any(){return any;}
    public Look look(Surface s){return looks.get(s);}
    public boolean vesper(Surface s){return looks.get(s)==Look.VESPER;}
    public void set(Surface s,Look look){
        var id=VesperScreenId.of(s);
        if(id!=null&&values.containsKey("globalInterfaceStyle"))setOverride(id,look==Look.VESPER?InterfaceStyle.VESPER_SLEEK:InterfaceStyle.VANILLA_MC);
        else {put(s,look);read();}
    }
    public void setAll(Look look){
        values.setProperty("globalInterfaceStyle",look==Look.VESPER?"VESPER_SLEEK":"VANILLA_MC");
        for(var id:VesperScreenId.values())values.remove("screenOverrides."+id);
        for(var s:Surface.values())put(s,look);read();}
    /** A copy for "undo"; give it back to restore. */
    Properties routingSnapshot(){
        Properties snap=new Properties();
        for(String k:values.stringPropertyNames())if(k.startsWith("screenOverrides.")||k.equals("globalInterfaceStyle"))snap.setProperty(k,values.getProperty(k));
        for(var s:Surface.values())snap.setProperty(s.key,look(s).name().toLowerCase(Locale.ROOT));
        return snap;
    }
    void undoRouting(Properties snapshot){
        values.keySet().removeIf(k->k.toString().startsWith("screenOverrides.")||k.equals("globalInterfaceStyle"));
        values.putAll(snapshot);read();
    }
    public Map<Surface,Look> snapshot(){return new EnumMap<>(looks);}
    public void restore(Map<Surface,Look> earlier){earlier.forEach(this::set);read();}
    public boolean tourSeen(){return Boolean.parseBoolean(values.getProperty("tour.seen","false"));}
    public void tourSeen(boolean seen){values.setProperty("tour.seen",Boolean.toString(seen));}

    /** Writes a temporary file first, so a crash never leaves half a file. Unknown keys are kept. */
    public void save() throws IOException{
        if(file==null)return;
        Files.createDirectories(file.getParent());
        Path tmp=Files.createTempFile(file.getParent(),"vesper-menus",".tmp");
        try{
            try(var out=Files.newOutputStream(tmp)){values.store(out,"Vesper menus: vanilla or vesper");}
            try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
            exists=true;
        }finally{Files.deleteIfExists(tmp);}
    }
}
