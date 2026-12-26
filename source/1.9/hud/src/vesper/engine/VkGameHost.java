package vesper.engine;

import com.mojang.blaze3d.systems.GpuDevice;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_10799;
import net.minecraft.class_128;
import net.minecraft.class_2561;
import net.minecraft.class_279;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_3300;
import net.minecraft.class_370;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import vesper.engine.vulkan.GlScan;
import vesper.engine.vulkan.PostEffects;
import vesper.engine.vulkan.ShaderScan;
import vesper.engine.vulkan.VkNative;
import vesper.engine.vulkan.VulkanGpu;
import vesper.engine.vulkan.WindowPlan;

/**
 * vkgame's hands: what its mixins call. Everything here runs on the render thread unless it says otherwise. While the game uses
 * OpenGL each of these does what the game did at that place, or nothing.
 */
public final class VkGameHost{
    private VkGameHost(){}
    private static VulkanGpu gpu;
    private static final PostEffects effects=new PostEffects();
    private static boolean opened, hadWorld;

    // ---------------------------------------------------------------- the window

    /** In place of glfwCreateWindow in the game's window. */
    public static long window(int width,int height,CharSequence title,long monitor,long share){
        // The game makes one window. Should a mod make a second one, it is for OpenGL as it always was.
        if(opened)return GLFW.glfwCreateWindow(width,height,title,monitor,share);
        opened=true;
        Path dir=FabricLoader.getInstance().getGameDir();
        var o=VkGame.LIVE.start(()->facts(dir),VkGameHost::gpus,VkGame.marker(dir),new WindowPlan.Host<VulkanGpu>(){
            private boolean changed;
            @Override public long window(boolean vulkan){
                if(vulkan)changed=true;
                if(changed)GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API,vulkan?GLFW.GLFW_NO_API:GLFW.GLFW_OPENGL_API);
                return GLFW.glfwCreateWindow(width,height,title,monitor,share);
            }
            @Override public void destroy(long window){GLFW.glfwDestroyWindow(window);}
            @Override public WindowPlan.Attempt<VulkanGpu> device(long window){return open(window);}
        });
        gpu=o.device();
        if(gpu!=null)describe();
        EngineReport.refresh();
        return o.window();
    }
    /** From the first Vulkan call on: asking for the GPUs, and all of the device. On any thread; null = it has come back. */
    private static void hanging(String what){
        VkGame.LIVE.waiting(what);
        System.err.println("Vesper engine: vkgame: "+(what==null?"the graphics driver has come back":what));
        EngineReport.refresh();
    }

    /** Everything known before the window but the GPU. Throws when something cannot be found out, which means OpenGL. */
    private static WindowPlan.Facts facts(Path dir){
        // Mixins are applied when a class loads; these would only load after the window. They are not initialized here.
        try{
            Class.forName("net.minecraft.class_10151",false,VkGameHost.class.getClassLoader());
            if(VkSodium.here())for(String c:VkSodium.CLASSES)Class.forName(c,false,VkGameHost.class.getClassLoader());
        }catch(ClassNotFoundException e){
            throw new IllegalStateException(e);
        }
        Map<String,List<Path>> mods=new LinkedHashMap<>();
        for(var mod:FabricLoader.getInstance().getAllMods()){
            var meta=mod.getMetadata();
            // The game and Java are "builtin". Vesper has OpenGL parts of its own, which are asked for by name below.
            if(meta.getType().equals("builtin")||VkGame.NOT_SCANNED.contains(meta.getId()))continue;
            // Where this one Sodium calls OpenGL is known place by place, and its shaders are not used.
            if(meta.getId().equals(VkSodium.MOD)&&VkSodium.here())continue;
            mods.put(meta.getName()+" ["+meta.getId()+"]",mod.getRootPaths());
        }
        Map<String,List<Path>> packs=new LinkedHashMap<>(mods);
        try{
            packs.putAll(ShaderScan.packs(dir));
        }catch(IOException e){
            throw new UncheckedIOException(e);
        }
        List<String> own=new java.util.ArrayList<>(VkGame.NEED_OPENGL.stream().filter(id->Modules.STARTUP.get(id).on()).toList());
        if(vesper.render.VesperRender.ON)own.add("vesper.render");
        return new WindowPlan.Facts(true,VkGame.marker(dir).left(),VkGame.LIVE.missingHooks(),VkSodium.unready(),own,GlScan.find(mods),ShaderScan.find(packs),null);
    }
    private static String gpus(){
        // The first Vulkan calls of the process, so who hears of a hang is there before them.
        VkProbe probe=new VkProbe(3000,VkGameHost::hanging);
        return VkGame.gpus(probe,()->VkNative.probe(VkNative.defaultLibraries(),probe::step));
    }
    /** A device that can draw with every pipeline of the game, or the reason. */
    private static WindowPlan.Attempt<VulkanGpu> open(long window){
        int[] size=framebuffer(window);
        // The game says what its vsync option is a moment after it has made the device.
        var o=VulkanGpu.open(Boolean.getBoolean("vesper.vkgame.validation"),new VulkanGpu.Window(window,size[0],size[1],true),VkGameHost::hanging);
        if(o.device()==null)return new WindowPlan.Attempt<>(null,o.refusal());
        String why;
        try{
            why=o.device().refusal(class_10799.method_67886());
        }catch(RuntimeException|LinkageError e){
            why="the game's pipelines cannot be made: "+e;
        }
        if(why==null)why=VkSodium.open(o.device());
        if(why==null)return new WindowPlan.Attempt<>(o.device(),null);
        o.device().close();
        return new WindowPlan.Attempt<>(null,why);
    }
    private static int[] framebuffer(long window){
        try(MemoryStack stack=MemoryStack.stackPush()){
            var w=stack.mallocInt(1);
            var h=stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(window,w,h);
            return new int[]{w.get(0),h.get(0)};
        }
    }
    private static void describe(){VkGame.LIVE.device(gpu.getImplementationInformation()+", "+gpu.describe());}

    // ---------------------------------------------------------------- the frame

    /** In RenderSystem.initRenderer: the game's device, null = the game makes its own for OpenGL. */
    public static GpuDevice device(long window){
        if(gpu==null){
            // The window is there already.
            if(VkGame.LIVE.past("when the game had made its window"))EngineReport.refresh();
            return null;
        }
        // As the OpenGL device does: no window larger than a texture can be.
        int max=gpu.getMaxTextureSize();
        GLFW.glfwSetWindowSizeLimits(window,GLFW.GLFW_DONT_CARE,GLFW.GLFW_DONT_CARE,max,max);
        return gpu;
    }
    /** Start of RenderSystem.flipFrame, before the game polls events: a new window size closes the picture's texture. */
    public static void flip(long window){
        if(gpu==null)return;
        int[] size=framebuffer(window);
        if(VkGame.LIVE.frame(gpu.flip(size[0],size[1]))){
            describe();
            System.out.println("Vesper engine: vkgame shows the game with Vulkan");
            EngineReport.refresh();
        }
    }
    /** In place of glfwSwapBuffers. */
    public static void swap(long window){if(gpu==null)GLFW.glfwSwapBuffers(window);}
    /** In place of glfwSwapInterval. */
    public static void vsync(int interval){
        if(gpu==null)GLFW.glfwSwapInterval(interval);
        else gpu.vsync(interval!=0);
    }

    // ---------------------------------------------------------------- shaders that came later

    /** On a worker thread, each time the game loads its resources: a pack with shaders that was not there before the window. */
    public static void packs(class_3300 resources){
        if(gpu==null)return;
        try{
            Set<String> found=new TreeSet<>();
            for(String folder:List.of("shaders","post_effect"))
                resources.method_14488(folder,id->true).values().forEach(r->found.add(r.method_14480()));
            found.remove("vanilla");
            if(!VkGame.LIVE.late(found))return;
            String names=String.join(", ",found);
            System.err.println("Vesper engine: vkgame does not use the shaders of "+names);
            class_310 game=class_310.method_1551();
            game.execute(()->class_370.method_27024(game.method_1566(),new class_370.class_9037(),class_2561.method_43470("Shaders of this pack are not used"),
                    class_2561.method_43470(names+": restart to use them with OpenGL")));
        }catch(RuntimeException|LinkageError e){
            System.err.println("Vesper engine: vkgame cannot look for packs with shaders: "+e);
        }
    }
    /**
     * Each time the game asks for a post effect; null = it could not load it. True = leave it out, as the game does with one it cannot
     * load, because Vulkan cannot draw all of it.
     */
    public static boolean leaveOut(class_2960 id,class_279 effect){
        if(gpu==null||effect==null)return false;
        String why=effects.problem(gpu,effect);
        if(why==null)return false;
        if(VkGame.LIVE.skipped(id.toString(),why))System.err.println("Vesper engine: vkgame leaves out the post effect "+id+": "+why);
        return true;
    }

    // ---------------------------------------------------------------- the end

    /** End of the game's close(), when the device and the window are gone. */
    public static void closed(){VkGame.LIVE.ended(VkGame.marker(FabricLoader.getInstance().getGameDir()));}

    /** The game has crashed and is about to stop its own server, which tries to save the world. */
    public static void crash(class_310 game){hadWorld=gpu!=null&&game.method_1576()!=null;}
    /**
     * That was tried; the crash report is written next, and then the process ends. The marker stays. Whether the world was saved
     * cannot be asked: the game marks its server as stopped before it saves, and only logs what goes wrong then (runServer,
     * shutdown, savePlayerData, cleanUpAfterCrash).
     */
    public static void crashed(class_310 game,class_128 report){
        if(gpu==null)return;
        try{
            String text=VkGame.LIVE.crashed(report.method_564(),hadWorld||game!=null&&game.method_1576()!=null);
            EngineReport.refresh();
            if(text!=null)VkGame.tell.accept(text);
        }catch(RuntimeException|LinkageError e){
            System.err.println("Vesper engine: vkgame: "+e);
        }
    }
}
