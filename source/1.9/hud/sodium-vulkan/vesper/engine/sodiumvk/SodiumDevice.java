package vesper.engine.sodiumvk;

import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.functions.BufferStorageFunctions;
import net.caffeinemc.mods.sodium.client.gl.functions.DeviceFunctions;
import org.lwjgl.opengl.GLCapabilities;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Sodium's RenderDevice on Vesper's Vulkan device: the layer under Sodium's region buffers (VULKAN-BACKEND.md, "The layer
 * under Sodium"). Groundwork: nothing in the game uses it, no build packs it, and it cannot draw.
 *
 * Sodium keeps its device in a constant that it fills when RenderDevice loads. So open() has to come first, and the one hook
 * this needs makes RenderDevice take instance() instead of its OpenGL device.
 */
public final class SodiumDevice implements RenderDevice{
    /** The one build whose interfaces this was written and checked against. */
    public static final String VERSION="0.8.12+mc1.21.11";
    private static SodiumDevice instance;

    private final SodiumCommands commands;
    private final DeviceFunctions functions;
    private boolean active;

    private SodiumDevice(VulkanGpu gpu){
        commands=new SodiumCommands(gpu);
        // "No persistent buffers" makes Sodium take its simple staging buffer. Its other one works here as well, but the same
        // answer would send GlBufferStreamer to OpenGL's capabilities, which needs a hook of its own first.
        functions=SodiumObjects.Functions.make(BufferStorageFunctions.NONE);
    }

    /** Null, or why Vesper does not stand under this Sodium. */
    public static String refusal(String sodiumVersion){
        return VERSION.equals(sodiumVersion)?null:"needs Sodium "+VERSION+", found "+(sodiumVersion==null?"none":sodiumVersion);
    }
    /** Before Sodium's RenderDevice loads. */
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
