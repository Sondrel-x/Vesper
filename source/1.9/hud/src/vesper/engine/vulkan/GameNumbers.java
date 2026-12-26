package vesper.engine.vulkan;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The numbers the game's look is made of (colours of the end portal, how strong lamps shine, how the light texture is tinted),
 * read from the shaders of the installed game when one of Vesper's versions of them is made. Vesper contains none of them.
 * A number is found by the name the shader gives it. If the file, the name or the expected count is not there, that shader
 * is refused (GpuContext.Refused), and nothing is drawn with a guess.
 *
 * Only the numbers are read, not what is done with them: GpuShaders knows that, for this version of the game.
 */
final class GameNumbers{
    /** From the game's own files. Packs and mods with shaders of their own are refused earlier (ShaderScan). */
    static final GameNumbers INSTALLED=new GameNumbers(GameNumbers::resource);

    private static final Pattern COMMENT=Pattern.compile("//[^\\n]*|/\\*.*?\\*/",Pattern.DOTALL);
    /** Not a digit that belongs to a name (vec3). */
    private static final Pattern NUMBER=Pattern.compile("(?<![\\w.])(\\d+(?:\\.\\d*)?|\\.\\d+)f?(?![\\w.])");
    private static final Pattern CUTOFF=Pattern.compile("\\.a\\s*<\\s*"+NUMBER.pattern());

    /** A file below assets/minecraft/shaders to its text; null = not there. */
    private final Function<String,String> files;
    private final Map<String,String> texts=new ConcurrentHashMap<>();
    /** What GpuShaders has made with these numbers. */
    final Map<String,GpuShaders.Program> programs=new HashMap<>();

    GameNumbers(Function<String,String> files){this.files=files;}

    private static String resource(String file){
        try(InputStream in=GameNumbers.class.getClassLoader().getResourceAsStream("assets/minecraft/shaders/"+file)){
            return in==null?null:new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }catch(IOException e){
            return null;
        }
    }

    private static GpuContext.Refused refused(String file,String why){return new GpuContext.Refused("the game's shader "+file+" "+why);}
    private String text(String file){
        String t=texts.get(file);
        if(t!=null)return t;
        t=files.apply(file);
        if(t==null)throw refused(file,"cannot be read");
        t=COMMENT.matcher(t).replaceAll(" ");
        texts.put(file,t);
        return t;
    }

    /** The numbers in the first statement that has this name in it. */
    double[] named(String file,String name,int count){return read(file,name,"\\b"+name+"\\b([^;]*);",1,count);}
    /** Those in the nth assignment to a variable. */
    double[] assigned(String file,String name,int nth,int count){return read(file,name,"\\b"+name+"\\s*=(?!=)([^;]*);",nth,count);}
    /** That of a #define. */
    double defined(String file,String name){return read(file,name,"#define[ \\t]+"+name+"\\b([^\\n]*)",1,1)[0];}
    private double[] read(String file,String name,String pattern,int nth,int count){
        Matcher m=Pattern.compile(pattern).matcher(text(file));
        for(int i=0;i<nth;i++)if(!m.find())throw refused(file,"has no "+name+(nth>1?" number "+nth:""));
        double[] out=NUMBER.matcher(m.group(1)).results().mapToDouble(r->Double.parseDouble(r.group(1))).toArray();
        if(out.length!=count)throw refused(file,"has "+out.length+" numbers for "+name+", not "+count);
        return out;
    }
    /** Below which alpha a shader draws nothing. */
    double cutoff(String file){
        double[] all=CUTOFF.matcher(text(file)).results().mapToDouble(r->Double.parseDouble(r.group(1))).toArray();
        if(all.length!=1)throw refused(file,"has "+all.length+" limits for alpha, not 1");
        return all[0];
    }
}
