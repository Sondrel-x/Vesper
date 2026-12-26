import com.google.gson.JsonObject;
import java.io.IOException;

final class GameJava {
    static void checkLwjgl(JsonObject game,int feature)throws IOException{
        if(feature<=21)return;
        for(var lib:game.getAsJsonArray("libraries")){
            var name=lib.getAsJsonObject().get("name");
            if(name!=null && name.getAsString().matches("org[.]lwjgl:lwjgl:3[.]3[.]3(:.*)?"))
                throw new IOException("LWJGL 3.3.3 may crash with Java "+feature+". Use Java 21 for Minecraft 1.21.11.");
        }
    }

    // Never execute a path read from a launcher profile to discover its version.
    static void checkOfficial(String version,JsonObject profile)throws IOException{
        var path=profile.get("javaDir");
        if(!"1.21.11".equals(version)||path==null||path.isJsonNull()||path.getAsString().isBlank())return;
        throw new IOException("Vesper cannot verify this installation's custom Java. Reset Java Executable to the default in Minecraft Launcher. LWJGL 3.3.3 may crash on Java 25. Use Java 21.");
    }
}
