package vesper.engine.vulkan;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds resource packs and mods with shaders or post effects of their own. Vulkan has Vesper's version of the game's shaders
 * only, so one of these means OpenGL until there is a compiler for them (owner decision open, VULKAN-BACKEND.md). Looks at
 * file names only, before the window opens. What cannot be read counts as found: a wrong picture is worse than OpenGL.
 *
 * Not seen: packs that come later, from a server, a world or the player's menu.
 */
public final class ShaderScan{
    private ShaderScan(){}

    /** Anywhere in the file: packs may have overlay folders, and mods bring packs inside. */
    private static final Pattern SHADER=Pattern.compile("(?:.*/)?assets/[^/]+/(?:shaders/.+|post_effect/.+\\.json)");

    static boolean shader(String path){return SHADER.matcher(path).matches();}

    /** sources: a name for the player, and its folders or zip files. One entry for each source with a shader: "name (file)". */
    public static List<String> find(Map<String,List<Path>> sources){
        List<String> out=new ArrayList<>();
        sources.forEach((name,roots)->{
            for(Path root:roots)try{
                String found=first(root);
                if(found==null)continue;
                out.add(name+" ("+found+")");
                return;
            }catch(IOException|RuntimeException e){
                out.add(name+" (cannot be read: "+e+")");
                return;
            }
        });
        return out;
    }
    private static String first(Path root) throws IOException{
        if(Files.isDirectory(root))return in(root);
        // Only entry names are needed. Mounting a local zip can require real-path
        // access on close even when the archive itself is readable.
        if(root.getFileSystem()==FileSystems.getDefault()){
            try(var zip=new java.util.zip.ZipFile(root.toFile())){
                return zip.stream().filter(e->!e.isDirectory()).map(e->e.getName().replace('\\','/'))
                        .filter(ShaderScan::shader).min(String::compareTo).orElse(null);
            }
        }
        try(FileSystem zip=FileSystems.newFileSystem(root)){
            for(Path r:zip.getRootDirectories()){
                String found=in(r);
                if(found!=null)return found;
            }
            return null;
        }
    }
    private static String in(Path root) throws IOException{
        try(Stream<Path> all=Files.walk(root)){
            return all.filter(Files::isRegularFile).map(p->root.relativize(p).toString().replace('\\','/')).filter(ShaderScan::shader).sorted().findFirst().orElse(null);
        }catch(UncheckedIOException e){
            throw e.getCause();
        }
    }

    /**
     * The resource packs switched on in options.txt that are files in the resourcepacks folder. The game's own and those of
     * mods have other names ("vanilla", "fabric"); a pack that is gone is ignored, as the game does.
     */
    public static Map<String,List<Path>> packs(Path gameDir) throws IOException{
        Map<String,List<Path>> out=new LinkedHashMap<>();
        Path options=gameDir.resolve("options.txt");
        if(!Files.exists(options))return out;
        for(String line:Files.readAllLines(options)){
            if(!line.startsWith("resourcePacks:"))continue;
            try{
                for(JsonElement e:JsonParser.parseString(line.substring("resourcePacks:".length())).getAsJsonArray()){
                    String id=e.getAsString();
                    if(!id.startsWith("file/"))continue;
                    Path file=gameDir.resolve("resourcepacks").resolve(id.substring("file/".length()));
                    if(Files.exists(file))out.put("resource pack "+file.getFileName(),List.of(file));
                }
            }catch(JsonParseException|IllegalStateException|UnsupportedOperationException e){
                throw new IOException("the list of resource packs in options.txt: "+e.getMessage(),e);
            }
        }
        return out;
    }
}
