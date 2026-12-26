package vesper.engine;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;
import vesper.engine.vulkan.VulkanGpu;

/**
 * vkgame next to Sodium: whether it may be tried, and what the changed places in Sodium (VkSodiumHooks) ask for.
 *
 * What stands on Sodium's own interfaces is in hud/sodium-vulkan, packed in the HUD. Without it `PACKED` is false, Sodium
 * stays one of the mods next to which vkgame is off, and nothing here does anything. This class knows it by name only.
 */
public final class VkSodium{
    private VkSodium(){}
    static final String MOD="sodium", VERSION="0.8.12+mc1.21.11", PART="vesper.engine.sodiumvk.SodiumDevice";
    static final boolean PACKED=VkSodium.class.getResource("/"+PART.replace('.','/')+".class")!=null;
    /** Sodium's classes with a hook. They have to be loaded before the decision, or nobody would know whether it is there. */
    static final List<String> CLASSES=java.util.Arrays.stream(VkSodiumHooks.Place.values()).map(p->p.type.replace('/','.')).filter(c->c.contains(".sodium.")).toList();

    /** Sodium has taken its device before the window was decided, so it has the one for OpenGL. */
    private static volatile boolean early;

    /** Sodium is there and so is Vesper's part for it. Whether it is the right Sodium was asked when vkgame was switched on. */
    static boolean here(){return PACKED&&!EngineConfig.offlineCheck&&VERSION.equals(Environment.installedVersion(MOD).orElse(""));}
    /** Null: Sodium is no reason against vkgame. Otherwise why it is one. */
    static String conflict(Predicate<String> loaded,String version,boolean packed){
        if(!loaded.test(MOD))return null;
        if(!packed)return "conflicts with "+MOD;
        return VERSION.equals(version)?null:"requires Sodium "+VERSION+", found "+version;
    }

    // ---------------------------------------------------------------- before the window

    /** Null, or who draws the terrain and why Vulkan cannot (WindowPlan.Facts.renderer). */
    static String unready(){
        if(!here())return null;
        if(early)return "Sodium (it has made its OpenGL device before the window)";
        Object why=part("unready",new Class<?>[0]);
        return why==null?null:"Sodium ("+why+")";
    }
    /** The last thing before Vulkan is certain. Null, or why not. */
    static String open(VulkanGpu gpu){
        if(!here())return null;
        try{
            part("open",new Class<?>[]{VulkanGpu.class,String.class},gpu,Environment.installedVersion(MOD).orElse(""));
        }catch(RuntimeException|LinkageError e){
            return "Sodium cannot be put on Vulkan: "+e;
        }
        return early?"Sodium has made its OpenGL device while the window was opened":null;
    }

    // ---------------------------------------------------------------- called by the changed places

    /** For the constant in Sodium's RenderDevice. Null = its own, for OpenGL. */
    public static Object device(){
        if(!VkGame.decided())early=true;
        return VkGame.drawing()?part("instance",new Class<?>[0]):null;
    }
    /** For each world (and each reload of the terrain). Null = Sodium's own, for OpenGL. */
    public static Object chunkRenderer(){return VkGame.drawing()?part("chunkRenderer",new Class<?>[0]):null;}

    private static Object part(String method,Class<?>[] types,Object... args){
        try{
            return Class.forName(PART,true,VkSodium.class.getClassLoader()).getMethod(method,types).invoke(null,args);
        }catch(InvocationTargetException e){
            if(e.getCause() instanceof RuntimeException x)throw x;
            if(e.getCause() instanceof Error x)throw x;
            throw new IllegalStateException(e.getCause());
        }catch(ReflectiveOperationException e){
            throw new IllegalStateException(e);
        }
    }
}
