import com.google.gson.Gson;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Offline launch diagnostics. A clean log yields an empty list (NONE). */
public final class CrashDoctor {
    // 0 automatic on isolated profiles, 1 confirm first, 2 manual advice.
    public record Fix(String action, String target, String detail, int risk) {}
    public record Finding(String cause, String summary, List<String> evidence, List<Fix> fixes) {}

    private static final String ID = "([a-z0-9_-]+)";
    private static final String MOD = "mod '.+?' \\(" + ID + "\\)";
    private static Pattern pattern(String regex){return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);}
    private static final Pattern MIN = pattern("requires (?:version )?(\\d+(?:\\.\\d+)*)(?: or later)? of (?:mod )?'[^']+' \\((fabricloader|java)\\)");
    private static final Pattern LOADER = pattern("replace mod 'Fabric Loader' \\(fabricloader\\) \\S+ with version ([\\d.]+\\d)");
    private static final Pattern JAVA = pattern("(?:requires? |needs? |use |^(?=java \\d+$))(?:at least )?java (?:version )?(\\d{1,3})\\b|java (\\d{1,3})\\+? (?:or later )?(?:is )?required");
    private static final Pattern CLASS = pattern("class file version (\\d{2,3})\\b");
    private static final Pattern MISSING = pattern("requires .*? of (?:mod '[^']+' \\()?"+ID+"\\)?, which is missing");
    private static final Pattern GAME = pattern(MOD+" \\S+ requires .*? of (?:'Minecraft' \\(minecraft\\)|minecraft), but");
    private static final Pattern REMOVE = pattern("remove "+MOD+" (\\S+?)\\.?$");
    private static final Pattern DUP = pattern(MOD+" (\\S+) and "+MOD+" (\\S+) are both present");
    private static final Pattern CONFLICT = pattern(MOD+" \\S+ (?:is incompatible with|breaks) (?:.*? of )?(?:"+MOD+"|"+ID+"\\b)");
    private static final Pattern MIXIN = pattern("Mixin apply for mod "+ID+" failed");
    private static final Pattern MIXIN_FILE = pattern("\\b"+ID+"\\.mixins?(?:\\.[\\w-]+)*\\.json\\b");
    private static final Pattern GL = pattern("GLFW(?: error)?[: ]+6554[23]|does not appear to support OpenGL|Failed to create window");
    private static final Pattern SHADER = pattern("(?:failed to|couldn't|cannot) compile .*?(?:shader|program)|shader compilation failed");
    private static final Pattern RESOURCE = pattern("(?:assets/|\\b)"+ID+"(?::[\\w.-]+/|/shaders/)");
    private static final Pattern CONFIG = pattern("\\b(config/(?:[\\w-][\\w.-]*/)*[\\w-][\\w.-]*\\.(?:json5?|toml|properties|ya?ml|cfg))\\b");

    private static class Problem {
        final String summary;
        final Set<String> evidence = new LinkedHashSet<>();
        final Set<Fix> fixes = new LinkedHashSet<>();
        Problem(String summary){this.summary=summary;}
    }
    private final Map<String,Problem> problems = new LinkedHashMap<>();
    private String report;
    private final Set<String> shaders = new LinkedHashSet<>();
    private String culprit, culpritFrame;
    /** A mixin aimed at a NAMED Minecraft class (net.minecraft.client.X, not net.minecraft.class_123): the jar was built
     *  without remapping, so it cannot work in a normal install. Seen in the log even when the game hangs instead of crashing. */
    private static final Pattern UNMAPPED = pattern("@Mixin target net[./]minecraft[./](?!class_)[a-z]\\w*[./]\\S+ was not found \\S+ from mod ([\\w-]+)");
    private static final Pattern FRAME = pattern("^\\s+at (?:[\\w.-]+//)?([\\w$]+(?:\\.[\\w$]+)+)\\.[\\w$<>]+\\(");
    private static final Pattern MOD_LINE = pattern("^\\t\\t+([a-z0-9_-]+): ");
    private static final Set<String> GENERIC = Set.of("core","common","client","util","utils","api","impl","mixin","mixins","main","base","render","config","lib","mods","world");
    private static final List<String> FRAMEWORK = List.of("java.","javax.","jdk.","sun.","com.sun.","net.minecraft.","com.mojang.",
            "net.fabricmc.","org.spongepowered.","com.llamalad7.","it.unimi.","org.lwjgl.","com.google.","org.joml.","io.netty.","org.slf4j.","org.apache.");

    private Problem add(String cause,String summary,String line,Fix... fixes){
        Problem p=problems.computeIfAbsent(cause,k->new Problem(summary));
        line=line.strip();
        if(p.evidence.size()<5)p.evidence.add(line.length()>240?line.substring(0,237)+"...":line);
        Collections.addAll(p.fixes,fixes);
        return p;
    }
    private static Fix fix(String action,String target,int risk){return new Fix(action,target,"",risk);}

    private void minimum(boolean java,String version,String line){
        if(java)version=version.split("\\.")[0];
        Problem p=java?add("JAVA_TOO_OLD","The game needs a newer Java runtime.",line)
                      :add("LOADER_TOO_OLD","A mod needs a newer Fabric Loader.",line);
        if(!p.fixes.isEmpty()){
            String old=p.fixes.iterator().next().detail();
            if(Arrays.compare(numbers(version),numbers(old))<=0)return;
            p.fixes.clear();
            // Keep the decisive requirement even if earlier lines filled the evidence limit.
            p.evidence.clear();
            add(java?"JAVA_TOO_OLD":"LOADER_TOO_OLD",p.summary,line);
        }
        p.fixes.add(new Fix(java?"USE_JAVA":"UPDATE_LOADER","",version,0));
    }
    private static long[] numbers(String s){
        return Arrays.stream(s.split("\\.")).mapToLong(n->n.length()>18?Long.MAX_VALUE:Long.parseLong(n)).toArray();
    }

    private void scan(List<String> lines){
        // Fabric prints the proposed removals before the explanation.
        Map<String,String> remove=new LinkedHashMap<>();
        for(String line:lines){
            var m=REMOVE.matcher(line.strip());
            if(m.find())remove.put(m.group(1),m.group(2));
        }
        for(String line:lines){
            String lower=line.toLowerCase(Locale.ROOT);
            if(lower.contains("[lwjgl] [threadlocalutil] unsupported jni version"))
                add("LWJGL_JAVA_MISMATCH","The game's graphics library does not recognize this Java version. This can cause a startup crash. Restore the default Java runtime (Java 21 for Minecraft 1.21.11).",line);
            var m=MIN.matcher(line);
            if(m.find())minimum(m.group(2).equalsIgnoreCase("java"),m.group(1),line);
            m=LOADER.matcher(line);
            if(m.find())minimum(false,m.group(1),line);
            m=JAVA.matcher(line.strip());
            if(m.find())minimum(true,m.group(1)!=null?m.group(1):m.group(2),line);
            m=CLASS.matcher(line);
            if(m.find() && Integer.parseInt(m.group(1))>44)
                minimum(true,Integer.toString(Integer.parseInt(m.group(1))-44),line);
            m=MISSING.matcher(line);
            if(m.find())add("MISSING_DEPENDENCY","Required mods are missing.",line,fix("INSTALL_MOD",m.group(1),0));
            m=GAME.matcher(line);
            if(m.find())add("WRONG_GAME_VERSION","A mod requires another Minecraft version.",line,
                    fix("REPLACE_MOD",m.group(1),1),fix("DISABLE_MOD",m.group(1),1));
            m=DUP.matcher(line);
            if(m.find() && m.group(1).equals(m.group(3))){
                String id=m.group(1);
                String version=remove.getOrDefault(id,m.group(4));
                add("DUPLICATE_MOD","Two copies of the same mod are installed.",line,fix("REMOVE_MOD",id+" "+version,1));
            }
            m=CONFLICT.matcher(line);
            if(m.find()){
                String id=remove.containsKey(m.group(1))?m.group(1):Objects.requireNonNullElse(m.group(2),m.group(3));
                add("MOD_CONFLICT","Two installed mods cannot run together.",line,fix("REMOVE_MOD",id,1));
            }
            m=UNMAPPED.matcher(line);
            if(m.find())
                add("UNMAPPED_MOD","A mod was built for a development setup and cannot load in a normal game: "+m.group(1)+".",line,fix("DISABLE_MOD",m.group(1),0));
            m=MIXIN.matcher(line);
            if(m.find() || (lower.contains("fail") || lower.contains("exception") || lower.contains("error"))
                    && (m=MIXIN_FILE.matcher(line)).find())
                add("MIXIN_FAILURE","A mod failed to apply a mixin.",line,fix("DISABLE_MOD",m.group(1),1));
            if(lower.contains("outofmemoryerror") || lower.contains("gc overhead limit exceeded"))
                add("OUT_OF_MEMORY","Minecraft ran out of memory.",line,fix("RAISE_MEMORY","",0),fix("LOWER_RENDER_DISTANCE","",1));
            if(GL.matcher(line).find())
                add("OPENGL_INIT","Minecraft could not open an OpenGL window.",line,fix("UPDATE_DRIVER","",2),fix("USE_DEDICATED_GPU","",2));
            if(SHADER.matcher(line).find()){
                add("SHADER_COMPILE","A shader failed to compile.",line);
                m=RESOURCE.matcher(line);
                while(m.find())if(!m.group(1).equals("minecraft"))shaders.add(m.group(1));
            }
            if(lower.contains("config") && (lower.contains("failed") || lower.contains("invalid") || lower.contains("malformed"))){
                m=CONFIG.matcher(line.replace('\\','/'));
                if(m.find())add("INVALID_CONFIG","Minecraft could not read a configuration file.",line,fix("RESET_CONFIG",m.group(1),1));
            }
            if(line.contains("Minecraft Crash Report") || line.startsWith("Description:"))report=line;
        }
    }

    private void crash(Path path)throws IOException{
        var lines=lines(path);
        String name=path.getFileName().toString();
        report=name;
        if(name.startsWith("hs_err_pid")){
            String evidence=lines.stream().filter(s->s.contains("EXCEPTION_") || s.contains("SIGSEGV")).findFirst().orElse(name);
            // Crash inside the JVM itself (jvm.dll / libjvm, or a JIT compiler thread): a Java problem, not the graphics driver.
            boolean jvm=lines.stream().anyMatch(s->s.matches("#\\s+V\\s+\\[(jvm\\.dll|libjvm\\.so|libjvm\\.dylib).*")
                    || s.startsWith("Current thread") && s.contains("CompilerThread"));
            if(jvm)add("JVM_CRASH","Java itself crashed (inside the JVM, not in a mod or the graphics driver).",evidence,
                    fix("REMOVE_JVM_FLAGS","",0),fix("UPDATE_JAVA","",1));
            else add("NATIVE_CRASH","Java crashed in native code.",evidence,fix("UPDATE_DRIVER","",2));
        }
        scan(lines);
        if(culprit==null)culprit(lines);
    }
    /** A log only counts for the culprit rule from a printed crash report on, so warnings with stack traces are ignored. */
    private void reportIn(List<String> lines){
        for(int i=0;i<lines.size();i++)if(lines.get(i).contains("---- Minecraft Crash Report ----")){
            if(culprit==null)culprit(lines.subList(i,lines.size()));
            return;
        }
    }
    /** First stack frame outside Java, Minecraft and the loader, matched to a mod id from the report's own mod list. */
    private void culprit(List<String> lines){
        var ids=new ArrayList<String>();boolean mods=false;
        for(String line:lines){
            if(line.strip().startsWith("Fabric Mods:")){mods=true;continue;}
            if(mods){var m=MOD_LINE.matcher(line);if(m.find())ids.add(m.group(1));else if(!line.isBlank()&&!line.startsWith("\t\t"))mods=false;}
        }
        int frames=0;
        for(String line:lines){
            var m=FRAME.matcher(line);if(!m.find())continue;
            if(++frames>25)break;
            String cls=m.group(1);
            if(FRAMEWORK.stream().anyMatch(cls::startsWith))continue;
            String id=modFor(cls,ids);
            if(id!=null){culprit=id;culpritFrame=line.strip();}
            return; // only the frame that threw first counts; unattributable -> leave it to the mod finder
        }
    }
    /** Longest mod id equal to a run of leading package segments joined without dots (xaero.lib.common -> xaerolib). */
    static String modFor(String cls,List<String> ids){
        String[] seg=cls.split("\\.");String best=null;
        for(int start=0;start<seg.length-1;start++){
            var joined=new StringBuilder();
            for(int i=start;i<seg.length-1;i++){
                joined.append(seg[i].toLowerCase(Locale.ROOT));
                String key=joined.toString();
                for(String id:ids){String n=id.replace("-","").replace("_","");
                    if(n.length()>=4&&!GENERIC.contains(n)&&n.equals(key)&&(best==null||n.length()>best.replace("-","").replace("_","").length()))best=id;}
            }
        }
        return best;
    }

    private List<Finding> result(){
        Problem shader=problems.get("SHADER_COMPILE");
        if(shader!=null){
            shader.fixes.add(fix("DISABLE_SHADERS",shaders.stream().findFirst().orElse(""),0));
            for(String id:shaders)shader.fixes.add(fix("DISABLE_MOD",id,1));
        }
        if(problems.isEmpty() && culprit!=null)
            add("MOD_CRASH","The mod "+culprit+" crashed the game.",culpritFrame,fix("DISABLE_MOD",culprit,1),fix("BISECT","",1));
        if(problems.isEmpty() && report!=null)
            add("UNKNOWN_CRASH","The crash report has no recognized cause.",report,fix("BISECT","",1));
        return problems.entrySet().stream().map(e->{
            Problem p=e.getValue();
            return new Finding(e.getKey(),p.summary,List.copyOf(p.evidence),
                    p.fixes.stream().sorted(Comparator.comparingInt(Fix::risk)).toList());
        }).toList();
    }

    public static List<Finding> diagnose(List<String> logLines,List<Path> crashFiles){
        var doctor=new CrashDoctor();
        doctor.scan(logLines);
        doctor.reportIn(logLines);
        for(Path file:crashFiles)try{doctor.crash(file);}catch(IOException ignored){}
        return doctor.result();
    }
    public static List<Finding> diagnose(Path gameDir,long sinceMillis){
        Path log=gameDir.resolve("local-run.log");
        if(!Files.isRegularFile(log))log=gameDir.resolve("logs/latest.log");
        List<String> lines=List.of();
        try{lines=lines(log);}catch(IOException ignored){}
        var files=new ArrayList<Path>();
        collect(gameDir,"hs_err_pid*.log",sinceMillis,files);
        collect(gameDir.resolve("crash-reports"),"*.txt",sinceMillis,files);
        Collections.sort(files);
        return diagnose(lines,files);
    }
    private static void collect(Path dir,String glob,long since,List<Path> files){
        try(var entries=Files.newDirectoryStream(dir,glob)){
            for(Path file:entries)try{
                if(Files.isRegularFile(file) && Files.getLastModifiedTime(file).toMillis()>since)files.add(file);
            }catch(IOException ignored){}
        }catch(IOException | DirectoryIteratorException ignored){}
    }
    /** Game logs on Windows often hold bytes that are not UTF-8: decode leniently instead of failing the whole file. */
    static List<String> lines(Path file)throws IOException{
        return new String(Files.readAllBytes(file),java.nio.charset.StandardCharsets.UTF_8).lines().toList();
    }
    public static String json(List<Finding> findings){return new Gson().toJson(findings);}
    public static void main(String[] args){
        try{
            if(args.length==0)throw new IOException("Usage: CrashDoctor <log file> [crash files...]");
            var doctor=new CrashDoctor();
            var first=lines(Path.of(args[0]));
            doctor.scan(first);
            doctor.reportIn(first);
            for(int i=1;i<args.length;i++)doctor.crash(Path.of(args[i]));
            System.out.println(json(doctor.result()));
        }catch(IOException | InvalidPathException ex){
            System.err.println(ex.getMessage());
            System.exit(2);
        }
    }
}
