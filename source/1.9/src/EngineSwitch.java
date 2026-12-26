import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * The profile's "Vesper engine" switch. It is the engine's own master switch, the "engine" line in the game's
 * config/vesper-engine.properties (hud/src/vesper/engine/EngineConfig), and nothing is stored anywhere else: a choice
 * made in the game or with an older Vesper is the same choice. No file or no line means on. Off turns
 * off everything but the engine's settings screen in the game.
 */
final class EngineSwitch {
    private EngineSwitch(){}
    static final String TITLE="Vesper engine",
        HINT="On by default. Off turns every part of the engine off, only its settings screen in the game stays available; your mods and other settings stay as they are.";
    /** A UTF-8 byte order mark, read as ISO-8859-1. The engine skips one at the start of the file. */
    private static final String BOM="\u00ef\u00bb\u00bf";
    static Path file(Engine.Profile p){return p.game().resolve("config/vesper-engine.properties");}

    static boolean on(Engine.Profile p)throws IOException{return on(lines(text(p)));}
    /** Changes only the master line. A profile that is already on or off that way is not written to. */
    static void set(Engine.Profile p,boolean on)throws IOException{
        Engine.checkSettings(p);
        String text=text(p);var lines=lines(text);
        if(on==on(lines))return;
        int at=line(lines);String next="engine="+(on?"auto":"off");
        if(at>=0)lines.set(at,next+ending(lines.get(at)));
        else{
            // Added at the end, with the line ending the file already uses.
            String end=lines.isEmpty()||ending(lines.getFirst()).isEmpty()?"\n":ending(lines.getFirst());
            if(!lines.isEmpty()&&ending(lines.getLast()).isEmpty())lines.set(lines.size()-1,lines.getLast()+end);
            lines.add(next+end);
        }
        Path file=file(p);Files.createDirectories(file.getParent());
        RenderCompatibility.write(file,((text.startsWith(BOM)?BOM:"")+String.join("",lines)).getBytes(StandardCharsets.ISO_8859_1));
    }
    // The same reading rules as EngineConfig.load and parse: ISO-8859-1, lines end in LF, CRLF or CR, '=' or ':',
    // any case, bad values ignored, last one wins.
    private static String text(Engine.Profile p)throws IOException{
        Path file=file(p);
        return Files.exists(file)?Files.readString(file,StandardCharsets.ISO_8859_1):"";
    }
    /** The lines of String.lines(), each with its own line ending still on it. */
    private static List<String> lines(String text){
        if(text.startsWith(BOM))text=text.substring(BOM.length());
        return text.isEmpty()?new ArrayList<>():new ArrayList<>(List.of(text.split("(?<=\n)|(?<=\r)(?!\n)")));
    }
    private static String ending(String line){return line.endsWith("\r\n")?"\r\n":line.endsWith("\n")?"\n":line.endsWith("\r")?"\r":"";}
    private static boolean on(List<String> lines){int at=line(lines);return at<0||!value(lines.get(at)).equals("off");}
    private static int line(List<String> lines){
        int found=-1;
        for(int i=0;i<lines.size();i++)if(Set.of("on","off","auto").contains(value(lines.get(i))))found=i;
        return found;
    }
    /** The master switch's value on this line, or "" when the line is something else. */
    private static String value(String raw){
        String line=raw.strip();
        if(line.startsWith("#")||line.startsWith("!"))return "";
        int eq=line.indexOf('=');if(eq<0)eq=line.indexOf(':');
        if(eq<0||!line.substring(0,eq).strip().equalsIgnoreCase("engine"))return "";
        return line.substring(eq+1).strip().toLowerCase(Locale.ROOT);
    }
}
