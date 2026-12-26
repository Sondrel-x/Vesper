import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Laptop mode: lighter video settings while unplugged, restored once plugged in again. */
final class Battery{
    private Battery(){}
    static volatile boolean laptopMode;
    static final Map<String,Integer> CAPS=Map.of("maxFps",60,"renderDistance",8,"simulationDistance",6);

    /** True only when the machine reports it is running on battery. Unknown means plugged in. */
    static boolean onBattery(){
        try{
            String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
            if(os.contains("win"))return run("powershell","-NoProfile","-NonInteractive","-Command","(Get-CimInstance Win32_Battery | Select-Object -First 1).BatteryStatus").trim().equals("1");
            if(os.contains("mac"))return run("pmset","-g","batt").contains("'Battery Power'");
            try(var s=Files.list(Path.of("/sys/class/power_supply"))){for(var d:s.toList()){var st=d.resolve("status");if(Files.isReadable(st)&&Files.readString(st).trim().equals("Discharging"))return true;}}
        }catch(Exception unknown){/* Treat as plugged in. */}
        return false;
    }
    /** True when the computer has a battery (a laptop). Unknown means no. */
    static boolean present(){
        try{
            String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
            if(os.contains("win"))return !run("powershell","-NoProfile","-NonInteractive","-Command","(Get-CimInstance Win32_Battery | Measure-Object).Count").trim().equals("0");
            if(os.contains("mac"))return run("pmset","-g","batt").contains("InternalBattery");
            try(var s=Files.list(Path.of("/sys/class/power_supply"))){for(var d:s.toList())if(Files.isReadable(d.resolve("type"))&&Files.readString(d.resolve("type")).trim().equals("Battery"))return true;}
        }catch(Exception unknown){/* Treat as a desktop. */}
        return false;
    }
    private static String run(String... cmd)throws Exception{
        var p=new ProcessBuilder(cmd).redirectErrorStream(true).start();
        if(!p.waitFor(4,TimeUnit.SECONDS)){p.destroyForcibly();return "";}
        return new String(p.getInputStream().readAllBytes());
    }
    static Path backup(Engine.Profile p){return p.dir().resolve("laptop-mode-backup.properties");}

    /** Called before each launch. Returns a status line or null. */
    static String prepare(Engine.Profile p){
        try{
            boolean apply=laptopMode&&onBattery();Path backup=backup(p);
            if(apply){
                var saved=Files.exists(backup)?Engine.read(backup):new Properties();var values=new LinkedHashMap<String,String>();
                for(var cap:CAPS.entrySet()){
                    String now=FrameSettings.option(p,cap.getKey(),null);
                    if(!saved.containsKey(cap.getKey()))saved.setProperty(cap.getKey(),now==null?"":now);
                    int current;try{current=now==null?Integer.MAX_VALUE:Integer.parseInt(now.trim());}catch(NumberFormatException e){current=Integer.MAX_VALUE;}
                    // maxFps 260 means unlimited in Minecraft.
                    if(current>cap.getValue())values.put(cap.getKey(),cap.getValue().toString());
                }
                Engine.checkSettings(p);Engine.save(backup,saved);for(var v:values.entrySet())FrameSettings.setOption(p,v.getKey(),v.getValue());
                return "On battery: laptop mode caps FPS at 60 and view distance at 8.";
            }
            if(Files.exists(backup)){restore(p);return "Plugged in: your normal video settings are back.";}
        }catch(Exception e){/* Never block a launch over this. */}
        return null;
    }
    static void restore(Engine.Profile p)throws Exception{
        Path backup=backup(p);if(!Files.exists(backup))return;Engine.checkSettings(p);var saved=Engine.read(backup);
        for(String key:saved.stringPropertyNames()){String v=saved.getProperty(key);if(!v.isEmpty())FrameSettings.setOption(p,key,v);}
        Files.delete(backup);
    }

    /** Discord's overlay hooks the game's renderer. Only hints when Discord is running. */
    static boolean discordRunning(){
        try{return ProcessHandle.allProcesses().anyMatch(h->h.info().command().map(c->{String n=Path.of(c).getFileName().toString().toLowerCase(Locale.ROOT);return n.startsWith("discord");}).orElse(false));}
        catch(Exception e){return false;}
    }
}
