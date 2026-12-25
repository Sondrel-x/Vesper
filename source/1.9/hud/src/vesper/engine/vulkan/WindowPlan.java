package vesper.engine.vulkan;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Whether the game's window is made for Vulkan or for OpenGL, and the way back while it opens. A window cannot change from one
 * to the other, so this is decided before the game loads anything (VULKAN-BACKEND.md, "Falling back"). Plain Java: WindowCheck
 * runs every branch without a window. The game calls it through vkgame (vesper.engine.VkGame), which is off by default.
 */
public final class WindowPlan{
    private WindowPlan(){}

    /**
     * What is known before there is a window.
     * wanted: the player asked for Vesper's own Vulkan renderer. unclean: Marker.left(). hooks: a place in the game that vkgame
     * has to reach and does not, null if none is missing. renderer: another mod that draws the game or its terrain and has
     * no Vulkan part here (VulkanMod, Iris, Nvidium, and Sodium until step 7), null if none. vesper: Vesper's own modules that are
     * on and need OpenGL. openGl: GlScan's findings. shaders: ShaderScan's findings. gpu: gpu(), null if there is a usable one.
     */
    public record Facts(boolean wanted,String unclean,String hooks,String renderer,List<String> vesper,List<String> openGl,List<String> shaders,String gpu){}

    /** Why the window is made for OpenGL; null = try Vulkan. The first reason that holds, the player's own choice first. */
    public static String refusal(Facts f){
        List<String> all=refusals(f);
        return all.isEmpty()?null:all.getFirst();
    }
    /** Every reason, for the report: a player who removes one should not find the next only at the next start. */
    public static List<String> refusals(Facts f){
        List<String> out=new java.util.ArrayList<>();
        if(!f.wanted())out.add("Vesper's Vulkan renderer is not asked for");
        if(f.unclean()!=null)out.add(f.unclean());
        if(f.hooks()!=null)out.add("vkgame cannot reach the game: "+f.hooks());
        if(f.renderer()!=null)out.add(f.renderer()+" draws the game and has no Vulkan version here");
        if(!f.vesper().isEmpty())out.add("Vesper modules that need OpenGL are on: "+String.join(", ",f.vesper()));
        if(!f.openGl().isEmpty())out.add("calls OpenGL itself: "+some(f.openGl()));
        if(!f.shaders().isEmpty())out.add("brings shaders of its own, which need OpenGL: "+some(f.shaders()));
        if(f.gpu()!=null)out.add(f.gpu());
        return out;
    }

    /**
     * Why no GPU here can be used, from what the driver lists without a device being made; null = there is one. Whether it can
     * draw in this window is only known once the window is there (open). r: null if the driver did not answer in time.
     */
    public static String gpu(ProbeResult r){
        if(r==null)return "the Vulkan driver did not answer in time";
        if(r.status().equals(ProbeResult.NO_LOADER))return "no Vulkan loader library";
        if(r.status().equals(ProbeResult.NO_DRIVER))return "no Vulkan driver: "+r.detail();
        if(!r.worked())return "Vulkan cannot be asked for its GPUs: "+r.detail();
        if(r.devices().isEmpty())return "Vulkan lists no GPU";
        // A program that pretends to be a GPU would draw the game far slower than OpenGL does.
        if(r.devices().stream().allMatch(g->g.type()==GpuInfo.TYPE_CPU))return "Vulkan lists no real GPU, only "+r.devices().getFirst().name();
        return null;
    }
    private static String some(List<String> all){
        return String.join(", ",all.subList(0,Math.min(3,all.size())))+(all.size()>3?" and "+(all.size()-3)+" more":"");
    }

    /** A device on the window, or why there is none (then nothing of it is left on the window). */
    public record Attempt<D>(D device,String refusal){}
    /** Makes and destroys windows. vulkan: with GLFW_NO_API, else as the game always does. 0 = no window. */
    public interface Host<D>{
        long window(boolean vulkan);
        void destroy(long window);
        Attempt<D> device(long window);
    }
    /** device: null = a window for OpenGL, and `reason` says why. window: 0 = none at all, which the game reports as it always did. */
    public record Opened<D>(long window,D device,String reason){}

    /** Opens the one window the game gets. Whatever goes wrong with Vulkan ends in a new window for OpenGL. */
    public static <D> Opened<D> open(String refusal,Host<D> host){
        String why=refusal;
        if(why==null){
            long window=0;
            try{
                window=host.window(true);
                if(window==0)why="no window without OpenGL could be made";
                else{
                    Attempt<D> a=host.device(window);
                    if(a.device()!=null)return new Opened<>(window,a.device(),null);
                    why=a.refusal()!=null?a.refusal():"no Vulkan device, for an unknown reason";
                }
            }catch(RuntimeException|LinkageError e){
                why=e.getMessage()!=null?e.getMessage():e.toString();
            }
            if(window!=0)host.destroy(window);
        }
        return new Opened<>(host.window(false),null,why);
    }

    /**
     * A file that exists while the game runs on Vulkan: written before the window opens, removed when the game has closed
     * properly. If it is still there at the next start, the driver may have crashed or hung, so that start uses OpenGL, and
     * so do all others until the player asks for Vulkan again (which removes it).
     */
    public record Marker(Path file){
        /** Why this start uses OpenGL, null if the last one ended well. */
        public String left(){
            return Files.exists(file)?"the last start with Vulkan did not end properly ("+file.getFileName()+" is still there)":null;
        }
        /** Null, or why it cannot be written: then a crash would go unnoticed, and OpenGL is used. */
        public String begin(){
            try{
                Files.writeString(file,"Vesper: the game was started with Vulkan. Delete this file to try Vulkan again.\n");
                return null;
            }catch(IOException e){
                return "cannot write "+file.getFileName()+": "+e;
            }
        }
        public void end(){
            try{Files.deleteIfExists(file);}catch(IOException e){System.err.println("Vesper engine: cannot delete "+file+": "+e);}
        }
    }
}
