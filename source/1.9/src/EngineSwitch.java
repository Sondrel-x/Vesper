import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * The profile's "Vesper engine" switch. It is the engine's own master switch, the "engine" line in the game's
 * config/vesper-engine.properties (hud/src/vesper/engine/EngineConfig), and nothing is stored anywhere else: a choice
 * made in the game or with an older Vesper is the same choice. No file or no line means on.
 */
final class EngineSwitch {
    private EngineSwitch(){}
    static final String TITLE="Vesper engine",
        HINT="On by default. Off turns every part of the engine off; your mods and other settings stay as they are.";
    static Path file(Engine.Profile p){return p.game().resolve("config/vesper-engine.properties");}

    static boolean on(Engine.Profile p)throws IOException{
        var lines=lines(p);int at=line(lines);
        return at<0||!value(lines.get(at)).equals("off");
    }
    /** Changes only the master line. A profile that is already on or off that way is not written to. */
    static void set(Engine.Profile p,boolean on)throws IOException{
        Engine.checkSettings(p);
        var lines=lines(p);int at=line(lines);
        if(on==(at<0||!value(lines.get(at)).equals("off")))return;
        String next="engine="+(on?"auto":"off");
        if(at>=0)lines.set(at,next+(lines.get(at).endsWith("\r")?"\r":""));
        else{
            // The text ends in a line break when its last piece is empty.
            int end=lines.size()-1;
            if(lines.get(end).isEmpty())lines.add(end,next);else lines.addAll(List.of(next,""));
        }
        Path file=file(p);Files.createDirectories(file.getParent());
        RenderCompatibility.write(file,String.join("\n",lines).getBytes(StandardCharsets.ISO_8859_1));
    }
    // The same reading rules as EngineConfig.parse: ISO-8859-1, '=' or ':', any case, bad values ignored, last one wins.
    private static List<String> lines(Engine.Profile p)throws IOException{
        Path file=file(p);
        if(!Files.exists(file))return new ArrayList<>(List.of(""));
        return new ArrayList<>(List.of(Files.readString(file,StandardCharsets.ISO_8859_1).split("\n",-1)));
    }
    private static int line(List<String> lines){
        int found=-1;
        for(int i=0;i<lines.size();i++)if(Set.of("on","off","auto").contains(value(lines.get(i))))found=i;
        return found;
    }
    /** The master switch's value on this line, or "" when the line is something else. */
    private static String value(String raw){
        String line=(raw.startsWith("\u00ef\u00bb\u00bf")?raw.substring(3):raw).strip();
        if(line.startsWith("#")||line.startsWith("!"))return "";
        int eq=line.indexOf('=');if(eq<0)eq=line.indexOf(':');
        if(eq<0||!line.substring(0,eq).strip().equalsIgnoreCase("engine"))return "";
        return line.substring(eq+1).strip().toLowerCase(Locale.ROOT);
    }
}
