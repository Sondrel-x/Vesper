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
}
