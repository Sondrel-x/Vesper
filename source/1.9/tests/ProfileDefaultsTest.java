import java.nio.file.*;
import java.util.*;

/** New preset profiles start lean: Xaero's maps and Iris are optional extras, off until the player turns them on (Sondrel, Q3). */
class ProfileDefaultsTest {
    public static void main(String[] a)throws Exception{
        var e=new Engine(Files.createTempDirectory("profile-defaults"));
        for(String kind:List.of("FPS Boost","FPS + QoL","Competitive PvP")){
            var p=e.create(kind.replace(' ','-')+"-test",kind);
            var extras=e.extras(p);
            if(extras.contains("maps")||extras.contains("iris"))throw new AssertionError(kind+" starts with "+extras);
            if(kind.equals("FPS Boost")&&!extras.contains("fps-defaults"))throw new AssertionError("FPS Boost lost its defaults: "+extras);
            if(kind.equals("FPS Boost")){
                var mods=e.chosen(p,new HashSet<>(extras)).stream().map(Engine.Mod::slug).toList();
                // Measured: Gnetum cost 7.4% avg FPS in FPS Boost; Windows Priority Boost helped (avg +3%, 1% low +7%).
                if(mods.contains("gnetum"))throw new AssertionError("Gnetum is back in FPS Boost: "+mods);
                if(System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("win")&&!mods.contains("windows-priority-boost"))
                    throw new AssertionError("Windows Priority Boost missing from FPS Boost: "+mods);
            }
        }
        System.out.println("Profile defaults verified: maps, Iris and Gnetum off for new presets.");
    }
}
