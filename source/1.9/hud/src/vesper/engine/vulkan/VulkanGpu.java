package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.class_12137;
import net.minecraft.class_12289;
import org.lwjgl.system.MemoryUtil;

/**
 * The game's GpuDevice on Vulkan: first step of running the whole game without OpenGL (VULKAN-BACKEND.md). Buffers, textures,
 * views, samplers, fences and render passes work for every use the contract has; of the shaders those in GpuShaders
 * do (every pipeline of the game's own list and its post effects). Everything else throws with the reason, so nothing can be drawn wrongly without
 * notice. With a window it also shows pictures (flip). The game gets this device only with vkgame, which is off by default; vkgpu's
 * self-test, GpuDeviceProbe and GpuWindowProbe open it outside the game's own drawing. Still missing: missing().
 *
 * What the calls mean was read from the interfaces and from what the game's OpenGL backend does with them; GpuDeviceProbe
 * runs both and compares the bytes.
 */
public final class VulkanGpu implements GpuDevice,AutoCloseable{
    /** Either a device or the reason why there is none. */
    public record Opened(VulkanGpu device,String refusal){}

    final GpuContext gpu;
    final GpuPipelines pipelines;
    private final VulkanEncoder encoder;
    /** Null without a window. */
    final GpuSwapchain swapchain;
    private final Map<RenderPipeline,String> refused=new IdentityHashMap<>();
    private boolean closed;

    private VulkanGpu(GpuContext gpu,Window window){
        this.gpu=gpu;
        pipelines=new GpuPipelines(gpu);
        encoder=new VulkanEncoder(this);
        swapchain=window==null?null:new GpuSwapchain(gpu,window.width(),window.height(),window.vsync());
    }

    /** A GLFW window made with GLFW_CLIENT_API = GLFW_NO_API, the size of its framebuffer, and the game's vsync option. */
    public record Window(long handle,int width,int height,boolean vsync){}

    /** Never throws: without Vulkan, a GPU or something it needs, the caller stays with the OpenGL device it has. */
    public static Opened open(boolean validation){return open(validation,VkPresenter::loader,null);}
    /** With a window to show pictures in. Everything the window needs is made here; destroy it only after close(). */
    public static Opened open(boolean validation,Window window){return open(validation,window,null);}
    /**
     * hanging: hears which driver call does not come back (on a thread of its own, while the render thread is in it), and null should it
     * come back after all. From the first call on: making the device can hang too.
     */
    public static Opened open(boolean validation,Window window,Consumer<String> hanging){return open(validation,VkPresenter::loader,window,hanging);}
    static Opened open(boolean validation,java.util.function.LongSupplier loader,Window window){return open(validation,loader,window,null);}
    static Opened open(boolean validation,java.util.function.LongSupplier loader,Window window,Consumer<String> hanging){
        GpuContext gpu=null;
        try{
            GpuContext.Window on=null;
            if(window!=null){
                GlfwHost glfw=new GlfwHost();
                on=new GpuContext.Window(window.handle(),glfw.function("glfwGetRequiredInstanceExtensions"),glfw.function("glfwCreateWindowSurface"));
            }
            gpu=new GpuContext(validation,loader,on,hanging);
            return new Opened(new VulkanGpu(gpu,window),null);
        }catch(RuntimeException|LinkageError e){
            if(gpu!=null)try{gpu.close();}catch(RuntimeException ignored){}
            return new Opened(null,e.getMessage()!=null?e.getMessage():e.toString());
        }
    }

    /** What keeps this from being every player's device, in the order of VULKAN-BACKEND.md. */
    public static List<String> missing(){
        return List.of("shaders of resource packs and mods","Sodium's terrain on Vulkan buffers");
    }

    // ---------------------------------------------------------------- the window

    boolean hasWindow(){return swapchain!=null;}

    /**
     * Shows what presentTexture was given last: the place of glfwSwapBuffers. To be called before the game polls events,
     * because a change of size closes the texture. width, height = the window's framebuffer now, 0 when minimised.
     * False = nothing new on screen this time, which is no error. Throws VkLost if the device is lost, or the window's
     * surface again and again: the game cannot go on then.
     */
    public boolean flip(int width,int height){
        if(swapchain==null)throw state("this Vulkan device was opened without a window");
        VulkanObjects.View v=encoder.takePicture();
        if(v==null){
            gpu.submit();
            return false;
        }
        return swapchain.show(v.texture.vk.handle(),v.baseMipLevel(),v.getWidth(0),v.getHeight(0),width,height);
    }
    /** Another listener than the one of open(), for the probes. */
    void whenCallsHang(Consumer<String> listener){gpu.watch.listener(listener);}
    /** The place of glfwSwapInterval. */
    public void vsync(boolean on){if(swapchain!=null)swapchain.vsync(on);}

    /** Makes each of these pipelines, so that a driver that refuses one is found before the game loads anything. Null, or why not. */
    public String refusal(java.util.Collection<RenderPipeline> all){
        for(RenderPipeline p:all)try{
            String why=problem(p);
            if(why!=null)return p.getLocation()+": "+why;
            pipelines.pipeline(p,TerrainStructs.FORMAT_R8G8B8A8_UNORM,p.getDepthTestFunction()!=com.mojang.blaze3d.platform.DepthTestFunction.NO_DEPTH_TEST);
        }catch(RuntimeException e){
            return p.getLocation()+": "+(e.getMessage()!=null?e.getMessage():e);
        }
        return null;
    }

    static IllegalStateException state(String why){return new IllegalStateException(why);}
    static void require(boolean ok,String what){if(!ok)throw new IllegalArgumentException(what);}

    @Override public CommandEncoder createCommandEncoder(){return encoder;}

    @Override public class_12137 createSampler(AddressMode u,AddressMode v,FilterMode min,FilterMode mag,int anisotropy,OptionalDouble maxLod){
        require(anisotropy>=1&&anisotropy<=getMaxSupportedAnisotropy(),"anisotropy "+anisotropy+" is not in 1.."+getMaxSupportedAnisotropy());
        return new VulkanObjects.Sampler(gpu,u,v,min,mag,anisotropy,maxLod);
    }

    @Override public GpuTexture createTexture(Supplier<String> label,int usage,TextureFormat format,int w,int h,int layers,int mips){
        return createTexture(label==null?null:label.get(),usage,format,w,h,layers,mips);
    }
    @Override public GpuTexture createTexture(String label,int usage,TextureFormat format,int w,int h,int layers,int mips){
        require(w>=1&&h>=1&&w<=gpu.maxImage&&h<=gpu.maxImage,"texture size "+w+"x"+h+", this GPU has up to "+gpu.maxImage);
        mips=textureLevels(w,h,mips);
        boolean cube=(usage&GpuTexture.USAGE_CUBEMAP_COMPATIBLE)!=0;
        require(!cube||w==h&&layers==6,"a cube map needs 6 square layers, not "+layers+" of "+w+"x"+h);
        if(!cube&&layers!=1)throw new UnsupportedOperationException("textures with "+layers+" layers");
        return new VulkanObjects.Texture(gpu,usage,label==null?"texture":label,format,w,h,layers,mips);
    }

    static int textureLevels(int w,int h,int requested){
        int full=32-Integer.numberOfLeadingZeros(Math.max(w,h));
        // 1.21.11 animated sprites (method_76305) request one more level than they upload.
        // Vulkan stops at 1x1. Keep the image, texture metadata and default view in sync.
        require(requested>=1&&requested<=full+1,requested+" mip levels for "+w+"x"+h);
        return Math.min(requested,full);
    }

    @Override public GpuTextureView createTextureView(GpuTexture texture){return createTextureView(texture,0,texture.getMipLevels());}
    @Override public GpuTextureView createTextureView(GpuTexture texture,int baseMip,int mips){
        require(!texture.isClosed(),"the texture is closed");
        require(baseMip>=0&&mips>=1&&VulkanEncoder.fits(baseMip,mips,texture.getMipLevels()),mips+" mip levels from "+baseMip+" of "+texture.getMipLevels());
        return new VulkanObjects.View(VulkanEncoder.texture(gpu,texture),baseMip,mips);
    }

    @Override public GpuBuffer createBuffer(Supplier<String> label,int usage,long size){
        require(size>0,"buffer size "+size);
        return new VulkanObjects.Buffer(gpu,usage,size);
    }
    @Override public GpuBuffer createBuffer(Supplier<String> label,int usage,ByteBuffer data){
        require(data.hasRemaining(),"a buffer without contents");
        long from=VulkanEncoder.address(data);
        VulkanObjects.Buffer b=new VulkanObjects.Buffer(gpu,usage,data.remaining());
        // New, so nothing recorded can be reading it.
        if(b.vk.span().mapped()!=0)MemoryUtil.memCopy(from,b.vk.span().mapped(),data.remaining());
        else gpu.fill(b.vk,from,data.remaining());
        return b;
    }

    @Override public String getImplementationInformation(){return getRenderer()+", "+getVersion();}
    @Override public List<String> getLastDebugMessages(){return List.of();}
    @Override public boolean isDebuggingEnabled(){return gpu.validationState.equals("on");}
    @Override public String getVendor(){
        return switch(gpu.vendor){case 0x10DE->"NVIDIA";case 0x1002->"AMD";case 0x8086->"Intel";default->"0x"+Integer.toHexString(gpu.vendor);};
    }
    @Override public String getBackendName(){return "Vulkan (Vesper)";}
    @Override public String getVersion(){return "Vulkan "+GpuInfo.version(gpu.api);}
    @Override public String getRenderer(){return gpu.gpu;}
    @Override public int getMaxTextureSize(){return gpu.maxImage;}
    @Override public int getUniformOffsetAlignment(){return gpu.uniformAlignment;}
    @Override public List<String> getEnabledExtensions(){return List.of();}
    @Override public int getMaxSupportedAnisotropy(){return Math.max(1,gpu.maxAnisotropy);}
    /** Validation layer state and counters, for reports. */
    public String describe(){return "validation "+gpu.validationState+", "+gpu.describe()+(swapchain==null?"":", window "+swapchain.describe());}

    /** Why this device cannot draw with a pipeline; null = it can. */
    public String problem(RenderPipeline p){
        return refused.computeIfAbsent(p,q->{String s=GpuPipelines.problem(q,gpu);return s==null?"":s;}) instanceof String s&&!s.isEmpty()?s:null;
    }
    /** The game's shader source is not read: Vulkan runs GpuShaders' version, or refuses. */
    @Override public CompiledRenderPipeline precompilePipeline(RenderPipeline p,class_12289 source){
        boolean valid=problem(p)==null;
        return ()->valid;
    }
    @Override public void clearPipelineCache(){
        refused.clear();
        pipelines.clear();
    }

    /** Destroys everything, waiting for the GPU. */
    @Override public void close(){
        if(closed)return;
        closed=true;
        encoder.end();
        try{
            if(swapchain!=null)swapchain.close();
            pipelines.close();
        }finally{
            gpu.close();
        }
    }
    /** Objects made on this device and not closed. */
    public int open(){return gpu.live.size();}
}
