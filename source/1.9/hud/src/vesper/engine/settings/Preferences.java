package vesper.engine.settings;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

// Edit only the selected key, retaining other modules, unknown keys and comments.
final class Preferences {
    private final Path path;
    private List<String> lines;

    Preferences(Path path) throws IOException {
        this.path=path;
        lines=read();
    }

    private List<String> read() throws IOException {
        String text=Files.readString(path,ISO_8859_1);
        if(text.startsWith("\u00ef\u00bb\u00bf"))text=text.substring(3);
        return new ArrayList<>(text.lines().toList());
    }

    /** Any value of this key, lower case; null when the line is about something else. */
    private static String any(String raw,String key){
        int i=raw.indexOf('=');
        if(i<0)i=raw.indexOf(':');
        if(i<0||!raw.substring(0,i).strip().equalsIgnoreCase(key))return null;
        return raw.substring(i+1).strip().toLowerCase(Locale.ROOT);
    }

    private static String value(String raw,String key){
        String v=any(raw,key);
        if(v==null)return null;
        return switch(v){case "on","off","auto" -> v; default -> null;};
    }

    String get(String key){
        for(int i=lines.size()-1;i>=0;i--){
            String v=value(lines.get(i),key);
            if(v!=null)return v;
        }
        return "auto";
    }

    /** Last value of a key that is not a module switch, or null. */
    String raw(String key){
        for(int i=lines.size()-1;i>=0;i--){
            String v=any(lines.get(i),key);
            if(v!=null)return v;
        }
        return null;
    }

    void cycle(String key) throws IOException {
        List<String> fresh=fresh();
        String next=switch(get(key)){case "auto" -> "on"; case "on" -> "off"; default -> "auto";};
        fresh.removeIf(line->value(line,key)!=null);
        fresh.add(key+"="+next);
        save(fresh);
    }

    /** Sets several keys in one write; no write when every value is already there. */
    void put(Map<String,String> values) throws IOException {
        if(values.entrySet().stream().allMatch(e->e.getValue().equals(raw(e.getKey()))))return;
        List<String> fresh=fresh();
        fresh.removeIf(line->values.keySet().stream().anyMatch(key->any(line,key)!=null));
        values.forEach((key,value)->fresh.add(key+"="+value));
        save(fresh);
    }

    private List<String> fresh() throws IOException {
        List<String> fresh=read();
        if(!fresh.equals(lines))throw new IOException("Config changed, reopen settings");
        return fresh;
    }

    private void save(List<String> fresh) throws IOException {
        VideoStore.replace(path,(String.join("\n",fresh)+"\n").getBytes(ISO_8859_1));
        lines=fresh;
    }
}
