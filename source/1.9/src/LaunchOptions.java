import java.io.File;
import java.util.*;

/** Extra launch settings: environment variables (all profiles and per profile) and Linux helpers. */
final class LaunchOptions{
    private LaunchOptions(){}
    static volatile String globalEnv="";
    static volatile boolean gamemode,mangohud;
    static final boolean LINUX=!System.getProperty("os.name","").startsWith("Windows")&&!System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("mac");

    /** Parses KEY=VALUE lines. Blank lines and lines starting with # are skipped. */
    static Map<String,String> parse(String text){
        var out=new LinkedHashMap<String,String>();
        for(String line:text.split("\\R")){line=line.strip();if(line.isEmpty()||line.startsWith("#"))continue;int i=line.indexOf('=');
            if(i<=0)continue;String key=line.substring(0,i).strip();if(!key.matches("[A-Za-z_][A-Za-z0-9_]*"))continue;out.put(key,line.substring(i+1).strip());}
        return out;
    }
    static boolean onPath(String tool){
        String path=System.getenv("PATH");if(path==null)return false;
        for(String dir:path.split(File.pathSeparator))if(new File(dir,tool).canExecute())return true;
        return false;
    }
    /** Applies wrappers and variables to a game launch. Profile variables override global ones. */
    static void apply(ProcessBuilder pb,Properties personal){
        var env=pb.environment();env.putAll(parse(globalEnv));env.putAll(parse(personal.getProperty("env","").replace("\\n","\n")));
        if(LINUX){var cmd=pb.command();var wrapped=new ArrayList<String>();
            if(mangohud&&onPath("mangohud"))wrapped.add("mangohud");
            if(gamemode&&onPath("gamemoderun"))wrapped.add("gamemoderun");
            if(!wrapped.isEmpty()){wrapped.addAll(cmd);pb.command(wrapped);}}
    }
}
