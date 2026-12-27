package startprobe;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Developer tool: vkgame's start without starting the game. The real mixin library puts the real mixins into the game's own
 * window, RenderSystem, shader loader and client classes; then the game's window is opened (hidden), its device made, frames
 * flipped and everything closed, in the order the game does it. No world, no resources, no account, no menu.
 *
 * One start per process, because all of it is static. The first argument says which:
 *   off       the switch is off: OpenGL, and no hook in any class
 *   works     Vulkan
 *   mod       a mod that calls OpenGL: OpenGL, with the reason in vesper-engine.json
 *   pack      a resource pack with a shader in options.txt: the same
 *   marker    the last start did not end properly: the same
 *   hook      another mod has taken the call that makes the window: OpenGL, and that is the reason in vesper-engine.json
 *   hang      the driver does not come back from the first vkCreateInstance (pretended): OpenGL after three seconds, with that call as the reason
 *   pipeline  Vulkan opens but cannot make one of the pipelines: a new window for OpenGL
 *   lost      the device is lost while frames are shown: the game's own crash path, and what is left for the next start
 * With Sodium, whose own mixins (sodium-common.mixins.json) are applied too:
 *   sodium-pipeline Vulkan opens next to Sodium, then cannot make a pipeline: a new window for OpenGL, and Sodium as it always was. It
 *                   draws terrain through the game's call (GameTerrain) and leaves the pictures in the file of -Dvesper.startprobe.terrain
 *   sodium          Vulkan, every place where Sodium wants OpenGL is quiet, and the same terrain is drawn by Vesper. Started after sodium-pipeline
 *                   with the same file, it compares the pictures; without the file it only draws them
 *   sodium-empty    the same with the terrain left out by the test property
 *   sodium-refused  the game's solid layer was changed so that Vesper cannot draw it: OpenGL, with the reason, and Sodium as it always was
 *   sodium-other    another version of Sodium: vkgame is off, no hook in any class
 * These need, in addition: the classes of hud/sodium-vulkan, TerrainScenario of tools/sodium-probe and the pinned Sodium jar, but not the
 * mods inside that jar. Sodium writes config/sodium-mixins.properties where the probe is started.
 * Class path: this folder; its classes and the engine's; source/1.9/hud/resources; asm (all five); then as for GpuDeviceProbe,
 * plus these libraries of the game: commons-io, icu4j, oshi-core, netty-transport, lwjgl-tinyfd, lwjgl-stb.
 * Exit code 0 = as expected, 2 = no usable Vulkan here, 1 = not as expected.
 */
public final class StartProbe{
    private StartProbe(){}

    public static void main(String[] args) throws Throwable{
        String how=args[0];
        System.setProperty("vesper.engine.validateVulkan","true");
        Path dir=Files.createTempDirectory("vesper-start-"+how);
        System.out.println("start \""+how+"\", game folder "+dir);
        Files.createDirectory(dir.resolve("config"));
        if(!how.equals("off"))Files.writeString(dir.resolve("config/vesper-engine.properties"),"vkgame=on\n");
        if(how.equals("marker"))Files.writeString(dir.resolve("vesper-vulkan-running"),"left over\n");
        if(how.equals("pack")){
            Files.createDirectories(dir.resolve("resourcepacks/bright/assets/minecraft/shaders/core"));
            Files.writeString(dir.resolve("resourcepacks/bright/assets/minecraft/shaders/core/terrain.fsh"),"void main(){}\n");
            Files.writeString(dir.resolve("options.txt"),"resourcePacks:[\"vanilla\",\"file/bright\"]\n");
        }
        boolean sodium=how.startsWith("sodium");
        fabric(dir,how.equals("mod"),!sodium?null:how.equals("sodium-other")?"0.8.13+mc1.21.11":"0.8.12+mc1.21.11");
        if(how.equals("sodium-empty"))System.setProperty("vesper.vkgame.sodiumWithoutTerrain","true");

        GameLoader loader=new GameLoader();
        Service.game=loader;
        Thread.currentThread().setContextClassLoader(loader);
        MixinBootstrap.init();
        var transformer=Service.transformer();
        if(sodium){
            // Fabric does this for every mod.
            Class.forName("com.llamalad7.mixinextras.MixinExtrasBootstrap").getMethod("init").invoke(null);
            Mixins.addConfiguration("sodium-common.mixins.json");
        }
        Mixins.addConfiguration("vesper-engine.mixins.json");
        if(how.equals("hook"))Mixins.addConfiguration("taken.mixins.json");
        var phase=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null,MixinEnvironment.Phase.INIT);
        phase.invoke(null,MixinEnvironment.Phase.DEFAULT);
        loader.mixins=transformer;
        try{
            Class.forName("vesper.engine.StartRun",true,loader).getMethod("run",String.class,Path.class).invoke(null,how,dir);
        }catch(InvocationTargetException e){
            System.out.println("FAIL "+e.getCause());
            e.getCause().printStackTrace(System.out);
            Runtime.getRuntime().halt(1);
        }
    }

    // ---------------------------------------------------------------- a Fabric that has loaded a few mods

    static void fabric(Path dir,boolean openGl,String sodium) throws Exception{
        FabricLoaderImpl fabric=FabricLoaderImpl.INSTANCE;
        set(fabric,"gameDir",dir);
        set(fabric,"configDir",dir.resolve("config"));
        Path clean=Files.createDirectories(dir.resolve("mods/clean"));
        Files.write(clean.resolve("Properties.class"),Service.bytes("startprobe.Properties"));
        add(fabric,"minecraft","1.21.11","builtin",List.of());
        add(fabric,"fabricloader",FabricLoaderImpl.VERSION,"fabric",List.of());
        // Vesper has OpenGL parts of its own (vkterrain, vesperterrain). They must not count as a mod that calls OpenGL.
        Path own=Files.createDirectories(dir.resolve("mods/own"));
        Files.write(own.resolve("CallsOpenGl.class"),Service.bytes("startprobe.CallsOpenGl"));
        for(String id:List.of("vesperhud","vesper_engine"))add(fabric,id,"0.0.0","fabric",List.of(own));
        add(fabric,"clean","1.0.0","fabric",List.of(clean));
        if(sodium!=null){
            // Like the real one it calls OpenGL and brings shaders. Neither may count when Vesper has its part for it.
            Path its=Files.createDirectories(dir.resolve("mods/sodium/assets/sodium/shaders"));
            Files.writeString(its.resolve("terrain.fsh"),"void main(){}\n");
            Files.write(dir.resolve("mods/sodium/CallsOpenGl.class"),Service.bytes("startprobe.CallsOpenGl"));
            add(fabric,"sodium",sodium,"fabric",List.of(dir.resolve("mods/sodium")));
        }
        if(!openGl)return;
        Path draws=Files.createDirectories(dir.resolve("mods/draws"));
        Files.write(draws.resolve("CallsOpenGl.class"),Service.bytes("startprobe.CallsOpenGl"));
        add(fabric,"draws","1.0.0","fabric",List.of(draws));
    }
    private static Object get(Object o,String field) throws ReflectiveOperationException{
        Field f=FabricLoaderImpl.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(o);
    }
    private static void set(Object o,String field,Object value) throws ReflectiveOperationException{
        Field f=FabricLoaderImpl.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(o,value);
    }
    @SuppressWarnings("unchecked")
    private static void add(FabricLoaderImpl fabric,String id,String version,String type,List<Path> roots) throws Exception{
        Version v=Version.parse(version);
        ModMetadata meta=stub(ModMetadata.class,Map.of("getId",id,"getName","The mod "+id,"getType",type,"getVersion",v,"getProvides",List.of(),"containsCustomValue",false));
        ModContainer mod=stub(ModContainer.class,Map.of("getMetadata",meta,"getRootPaths",roots,"getContainingMod",java.util.Optional.empty()));
        ((List<Object>)get(fabric,"mods")).add(mod);
        ((Map<String,Object>)get(fabric,"modMap")).put(id,mod);
    }
    private static <T> T stub(Class<T> type,Map<String,Object> answers){
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(self,m,a)->{
            Object answer=answers.get(m.getName());
            if(answer==null)throw new UnsupportedOperationException(m.toString());
            return answer;
        }));
    }
}
