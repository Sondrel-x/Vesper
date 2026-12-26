package vesper.engine.sodiumvk;

import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.functions.BufferStorageFunctions;
import net.caffeinemc.mods.sodium.client.gl.functions.DeviceFunctions;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import org.lwjgl.opengl.GLCapabilities;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Sodium's RenderDevice on Vesper's Vulkan device: the layer under Sodium's region buffers (VULKAN-BACKEND.md, "The layer
 * under Sodium"). No build packs it, so in a shipped game vkgame stays off next to Sodium. Its chunk renderer (SodiumTerrain) has only run in
 * SodiumTerrainProbe and in the start probe, never in a real game.
 *
 * Sodium keeps its device in a constant that it fills when RenderDevice is initialized. So open() has to come first. The public
 * static methods are what vkgame calls, by name (VkSodium).
 */
public final class SodiumDevice implements RenderDevice{
    /** The one build whose interfaces this was written and checked against. */
    public static final String VERSION="0.8.12+mc1.21.11";
    private static SodiumDevice instance;

    private final VulkanGpu gpu;
    private final SodiumCommands commands;
    private final DeviceFunctions functions;
    private boolean active;

    private SodiumDevice(VulkanGpu gpu){
        this.gpu=gpu;
        commands=new SodiumCommands(gpu);
        // "No persistent buffers" makes Sodium take its simple staging buffer. Its other one works here as well, but the same
        // answer would send GlBufferStreamer to OpenGL's capabilities, which needs a hook of its own first.
        functions=SodiumObjects.Functions.make(BufferStorageFunctions.NONE);
    }

    /** Null, or why Vesper does not stand under this Sodium. */
    public static String refusal(String sodiumVersion){
        return VERSION.equals(sodiumVersion)?null:"needs Sodium "+VERSION+", found "+(sodiumVersion==null?"none":sodiumVersion);
    }
    /** For tests of everything else: menus are drawn and Sodium builds and uploads its meshes, but the world has no terrain. */
    private static boolean withoutTerrain(){return Boolean.getBoolean("vesper.vkgame.sodiumWithoutTerrain");}
    /** Null, or why the game's terrain cannot be drawn here. Asked before the window is made: then it is OpenGL. */
    public static String unready(){return withoutTerrain()?null:SodiumGame.problem();}
    /**
     * For RenderSectionManager, in place of Sodium's own. If something has changed since unready() so that the terrain cannot be drawn
     * rightly any more, it is left out: there is no way back to OpenGL, and a wrong draw would end the game.
     */
    public static ChunkRenderer chunkRenderer(){
        if(withoutTerrain())return new SodiumNoTerrain();
        String no=SodiumGame.problem();
        if(no!=null){
            System.err.println("Vesper engine: vkgame leaves out Sodium's terrain: "+no);
            return new SodiumNoTerrain();
        }
        SodiumDevice d=(SodiumDevice)instance();
        return new SodiumTerrain(d.gpu,new SodiumGame(),d.commands);
    }
    /** Before Sodium's RenderDevice is initialized. */
    public static void open(VulkanGpu gpu,String sodiumVersion){
        String no=refusal(sodiumVersion);
        if(no!=null)throw new IllegalStateException(no);
        if(instance!=null)throw new IllegalStateException("Sodium has a Vulkan device already");
        instance=new SodiumDevice(gpu);
    }
    /** For RenderDevice's constant. */
    public static RenderDevice instance(){
        if(instance==null)throw new IllegalStateException("Sodium's RenderDevice was loaded before its Vulkan device was opened");
        return instance;
    }

    @Override public CommandList createCommandList(){
        if(!active)throw new IllegalStateException("Sodium's device is not active");
        return commands;
    }
    @Override public void makeActive(){active=true;}
    @Override public void makeInactive(){active=false;}
    @Override public DeviceFunctions getDeviceFunctions(){return functions;}
    /** Only DeviceFunctions asks, and that is replaced. */
    @Override public GLCapabilities getCapabilities(){throw new UnsupportedOperationException("there is no OpenGL");}
    /** Only Sodium's terrain shader asks. */
    @Override public int getSubTexelPrecisionBits(){throw SodiumCommands.noDrawing();}
}
