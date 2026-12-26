import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.zip.ZipFile;

public class GameJavaTest {
    public static void main(String[] args)throws Exception{
        if(args.length==2){
            try(var jar=new ZipFile(args[0]);var stream=jar.getInputStream(jar.getEntry("game.json"))){
                var packaged=JsonParser.parseString(new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                String id=packaged.get("id").getAsString();
                int major=packaged.getAsJsonObject("javaVersion").get("majorVersion").getAsInt();
                String release=Files.readAllLines(Path.of(args[1])).stream()
                    .filter(line->line.startsWith("JAVA_VERSION=")).findFirst().orElseThrow();
                System.out.println("Packaged Minecraft "+id+" requires Java "+major+", bundled "+release);
                if(!id.equals("1.21.11")||major!=21||!release.startsWith("JAVA_VERSION=\"21."))
                    throw new AssertionError("Unexpected Minecraft runtime");
            }
        }
        var game=JsonParser.parseString("{\"libraries\":[{\"name\":\"org.lwjgl:lwjgl:3.3.3\"}]}").getAsJsonObject();
        GameJava.checkLwjgl(game,21);
        try{GameJava.checkLwjgl(game,25);throw new AssertionError();}
        catch(IOException e){assert e.getMessage().contains("Java 25");}
        game.getAsJsonArray("libraries").get(0).getAsJsonObject().addProperty("name","org.lwjgl:lwjgl:3.4.1");
        GameJava.checkLwjgl(game,25);
        var profile=new JsonObject();
        GameJava.checkOfficial("1.21.11",profile);
        profile.addProperty("javaDir","custom");
        GameJava.checkOfficial("other",profile);
        try{GameJava.checkOfficial("1.21.11",profile);throw new AssertionError();}
        catch(IOException e){assert e.getMessage().equals("This installation uses a custom Java. In Minecraft Launcher, edit it and reset Java Executable to the default, then try again.");}
    }
}
