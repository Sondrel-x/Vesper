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
        }
        System.out.println("Profile defaults verified: maps and Iris off for new presets.");
    }
}
