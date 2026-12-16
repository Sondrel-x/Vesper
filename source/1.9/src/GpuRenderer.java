import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Vesper's GPU terrain renderer choice. On NVIDIA cards with mesh shaders
 * (Turing and newer: GTX 16xx, every RTX, MX 450/550/570, Quadro T series)
 * the Optimal FPS preset adds Nvidium, which moves Sodium's terrain drawing
 * onto mesh shaders. Every other computer keeps Sodium's own renderer.
 *
 * Fallbacks, from cheapest to last resort:
 *  1. Unsupported GPU: the preset never selects Nvidium.
 *  2. Iris shaders on, or the driver lacks mesh shaders: Nvidium switches
 *     itself off at startup and Sodium renders as usual.
 *  3. A crash that points at Nvidium: the launcher offers to turn it off
 *     for this profile ({@link #blamed} and {@link #disable}).
 *
 * Distant Terrain (Voxy) and Competitive leave it off until the Voxy
 * combination has been tested on real NVIDIA hardware.
 */
final class GpuRenderer {
    static final String SLUG="nvidium";
    static final String NOTE="Nvidium GPU terrain renderer on: this NVIDIA card supports mesh shaders. It turns itself off while shaders are on.";

    private static final Pattern RTX=Pattern.compile("\\brtx\\b");
    private static final Pattern GTX16=Pattern.compile("\\bgtx\\s*16\\d\\d");
    private static final Pattern MX=Pattern.compile("\\bmx\\s*(45|55|57)0\\b");
    private static final Pattern QUADRO_T=Pattern.compile("^(nvidia\\s+)?(quadro\\s+)?t(400|550|600|1000|1200|2000)\\b");

    /** True for NVIDIA graphics chips that have mesh shaders, which Nvidium needs. */
    static boolean meshShaders(String gpuName){
        if(gpuName==null)return false;
        String n=gpuName.toLowerCase(Locale.ROOT).replace("(r)","").replace("(tm)","").replaceAll("\\s+"," ").strip();
        boolean nvidia=n.contains("nvidia")||n.contains("geforce")||n.contains("quadro");
        if(!nvidia&&!RTX.matcher(n).find())return false;
        if(n.contains("amd")||n.contains("radeon")||n.contains("intel"))return false;
        return RTX.matcher(n).find()||GTX16.matcher(n).find()||MX.matcher(n).find()||QUADRO_T.matcher(n).find();
    }
    static boolean supported(Hardware.Info hw){
        if(hw==null||hw.os().startsWith("macOS"))return false;
        var g=hw.bestGpu();
        return g!=null&&!g.integrated()&&meshShaders(g.name());
    }
    /** Whether a preset should switch this mod on, beyond its usual list. */
    static boolean autoEnable(String slug,PerformanceChoices.Preset preset,Hardware.Info hw){
        return SLUG.equals(slug)&&preset==PerformanceChoices.Preset.OPTIMAL&&supported(hw);
    }

    // ---- Crash fallback ------------------------------------------------------
    static Optional<Path> activeJar(Engine.Profile p){
        Path mods=p.game().resolve("mods");
        if(!Files.isDirectory(mods))return Optional.empty();
        try(var list=Files.list(mods)){
            var state=Engine.read(Content.stateFile(p));
            return list.filter(f->{String n=f.getFileName().toString().toLowerCase(Locale.ROOT);return n.startsWith("nvidium")&&n.endsWith(".jar");})
                .filter(f->Content.active(state,f.getFileName().toString())).findFirst();
        }catch(IOException ex){return Optional.empty();}
    }
    /** True when Nvidium is on for this profile and the crash points at it or the NVIDIA OpenGL driver. */
    static boolean blamed(Engine.Profile p,CrashReport crash){
        if(crash==null||activeJar(p).isEmpty())return false;
        return blames(crash.suspect(),crash.file());
    }
    static boolean blames(String suspect,Path report){
        if(suspect!=null&&suspect.toLowerCase(Locale.ROOT).contains("nvidium"))return true;
        try{
            String text=Files.readString(report,StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
            if(text.length()>400_000)text=text.substring(0,400_000);
            boolean jvm=report.getFileName().toString().startsWith("hs_err");
            return text.contains("me.cortex.nvidium")||jvm&&(text.contains("nvoglv")||text.contains("libnvidia-glcore"));
        }catch(IOException ex){return false;}
    }
    /** Turns Nvidium off for this profile; the jar stays, so Content can switch it back on. */
    static String disable(Engine.Profile p)throws IOException{
        var jar=activeJar(p).orElseThrow(()->new IOException("Nvidium is not on for this profile."));
        String name=jar.getFileName().toString();
        Content.change(p,new Content.Item("mods",name,true,true,true),false,false);
        return name;
    }

    // ---- Vesper Render (own GPU renderer, opt-in) ---------------------------
    // Milestone 1: toggle, in-game GPU check and a crash guard. It does not change
    // how terrain is drawn yet. See the "Vesper Render: GPU renderer plan" doc.
    static final String RENDER_KEY="vesperRender";
    static final String RENDER_LABEL="Vesper Render (experimental): lighter F3 screen, paused-menu world reuse, GPU check";
    // Per-optimization settings, read by the companion mod as -D switches. Defaults add no flag.
    static final String F3_KEY="vesperRender.f3",PARTICLES_KEY="vesperRender.particles";
    static final String[] F3_CHOICES={"250","100","500","1000","off"};
    static String f3Interval(Engine.Profile p){
        try{String v=Engine.personalSettings(p).getProperty(F3_KEY,"250");return Arrays.asList(F3_CHOICES).contains(v)?v:"250";}catch(IOException ex){return "250";}
    }
    static boolean particleCulling(Engine.Profile p){
        // Opt-in experiment (measured no gain, see ParticleCull); older profiles that saved "off" stay off.
        try{return "on".equals(Engine.personalSettings(p).getProperty(PARTICLES_KEY));}catch(IOException ex){return false;}
    }
    static void setOptions(Engine.Profile p,String f3,boolean particles)throws IOException{
        var s=Engine.personalSettings(p);
        if(f3==null||"250".equals(f3)||!Arrays.asList(F3_CHOICES).contains(f3))s.remove(F3_KEY);else s.setProperty(F3_KEY,f3);
        if(particles)s.setProperty(PARTICLES_KEY,"on");else s.remove(PARTICLES_KEY);
        Engine.save(p.dir().resolve("personal.properties"),s);
    }
    /** The extra switches for the chosen per-optimization settings (empty when all are default). */
    static List<String> optionArgs(Engine.Profile p){
        var out=new ArrayList<String>();
        String f3=f3Interval(p);if(!"250".equals(f3))out.add("-Dvesper.render.f3="+f3);
        if(particleCulling(p))out.add("-Dvesper.render.particles=on");
        return out;
    }
    static boolean renderOn(Engine.Profile p){
        try{return "on".equals(Engine.personalSettings(p).getProperty(RENDER_KEY));}catch(IOException ex){return false;}
    }
    static void setRender(Engine.Profile p,boolean on)throws IOException{
        var s=Engine.personalSettings(p);
        if(on)s.setProperty(RENDER_KEY,"on");else s.remove(RENDER_KEY);
        Engine.save(p.dir().resolve("personal.properties"),s);
        if(!on)Files.deleteIfExists(marker(p));
    }
    /** Written before a launch with Vesper Render on; the game removes it once the GPU check and first frames are done. */
    static Path marker(Engine.Profile p){return p.game().resolve("vesper-render.starting");}
    static Path report(Engine.Profile p){return p.game().resolve("vesper-render.json");}
    /**
     * JVM arguments for this launch. A marker left by the previous launch means
     * that launch never got through the GPU check: switch Vesper Render off and
     * let Sodium's renderer take over.
     */
    static List<String> launchArgs(Engine.Profile p,java.util.function.Consumer<String> status)throws IOException{
        Path mark=marker(p);
        if(!renderOn(p)){Files.deleteIfExists(mark);return List.of();}
        if(Files.exists(mark)){
            setRender(p,false);
            status.accept("Vesper Render turned off: the last launch with it on did not finish starting. Sodium's renderer is used.");
            return List.of();
        }
        Files.createDirectories(mark.getParent());
        String token=java.time.Instant.now()+" "+UUID.randomUUID();
        Files.writeString(mark,token);
        written.put(mark.toAbsolutePath().normalize(),token);
        var args=new ArrayList<String>(List.of("-Dvesper.render=on"));args.addAll(optionArgs(p));
        return List.copyOf(args);
    }
    /** Marker contents this launcher wrote, per marker path, for {@link #launchAborted}. */
    private static final Map<Path,String> written=new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Call when a launch failed before Minecraft started (mod staging, argument
     * file, process spawn). Removes the marker only if it is still the one this
     * launcher wrote for that attempt, so the next launch keeps Vesper Render on.
     * Once a process has been returned, never call this: an early game crash must
     * leave the marker so the fallback can switch Vesper Render off.
     * Known limits (review by Codex): two simultaneous launches of one profile
     * share one token slot, and the read-then-delete is not atomic. Both need
     * concurrent launches of the same game directory, which already conflict.
     */
    static void launchAborted(Engine.Profile p){
        Path mark=marker(p);
        String token=written.remove(mark.toAbsolutePath().normalize());
        if(token==null)return;
        try{if(token.equals(Files.readString(mark)))Files.delete(mark);}catch(IOException ignored){}
    }
    /** One line about the last in-game GPU check, or null when there is none. */
    static String lastCheck(Engine.Profile p){
        try{
            var o=com.google.gson.JsonParser.parseString(Files.readString(report(p))).getAsJsonObject();
            String status=o.has("status")?o.get("status").getAsString():"unknown";
            String gpu=o.has("renderer")?o.get("renderer").getAsString():"";
            String why=o.has("reason")?o.get("reason").getAsString():"";
            return "Last GPU check: "+status+(gpu.isEmpty()?"":" on "+gpu)+(why.isEmpty()?"":" ("+why+")");
        }catch(Exception ex){return null;}
    }
}
