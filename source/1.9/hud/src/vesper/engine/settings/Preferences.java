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

    private static String value(String raw,String key){
        int i=raw.indexOf('=');
        if(i<0)i=raw.indexOf(':');
        if(i<0||!raw.substring(0,i).strip().equalsIgnoreCase(key))return null;
        String v=raw.substring(i+1).strip().toLowerCase(Locale.ROOT);
        return switch(v){case "on","off","auto" -> v; default -> null;};
    }

    String get(String key){
        for(int i=lines.size()-1;i>=0;i--){
            String v=value(lines.get(i),key);
            if(v!=null)return v;
        }
        return "auto";
    }

    void cycle(String key) throws IOException {
        List<String> fresh=read();
        if(!fresh.equals(lines))throw new IOException("Config changed, reopen settings");
        String next=switch(get(key)){case "auto" -> "on"; case "on" -> "off"; default -> "auto";};
        fresh.removeIf(line->value(line,key)!=null);
        fresh.add(key+"="+next);
        Path tmp=Files.createTempFile(path.getParent(),"video-", ".tmp");
        try{
            Files.write(tmp,fresh,ISO_8859_1);
            Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            lines=fresh;
        }finally{Files.deleteIfExists(tmp);}
    }
}
