package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import net.minecraft.class_12137;
import org.lwjgl.system.MemoryUtil;

/** The game's buffer, texture, view, sampler and fence classes on Vulkan. Closing one lets the GPU finish with it first. */
final class VulkanObjects{
    private VulkanObjects(){}

    static final class Buffer extends GpuBuffer{
        final GpuContext gpu;
        final GpuContext.Buffer vk;
        /** The last batch that writes it on the GPU: a readback waits for that one. */
        long written;
        private boolean closed;
        Buffer(GpuContext gpu,int usage,long size){
            super(usage,size);
            this.gpu=gpu;
            int flags=0;
            if((usage&USAGE_VERTEX)!=0)flags|=BUFFER_USAGE_VERTEX;
            if((usage&USAGE_INDEX)!=0)flags|=BUFFER_USAGE_INDEX;
            if((usage&USAGE_UNIFORM)!=0)flags|=BUFFER_USAGE_UNIFORM;
            if((usage&USAGE_UNIFORM_TEXEL_BUFFER)!=0)flags|=BUFFER_USAGE_UNIFORM_TEXEL;
            vk=gpu.buffer(size,flags,(usage&USAGE_MAP_READ)!=0?2:(usage&(USAGE_MAP_WRITE|USAGE_HINT_CLIENT_STORAGE))!=0?1:0);
            gpu.live.add(this);
        }
        @Override public boolean isClosed(){return closed;}
        @Override public void close(){
            if(closed)return;
            closed=true;
            gpu.live.remove(this);
            gpu.later(()->gpu.destroy(vk));
        }
    }

    /** A part of a buffer as the CPU sees it: the same memory the GPU uses, so nothing happens on close. */
    static final class Mapped implements GpuBuffer.MappedView{
        private final ByteBuffer data;
        Mapped(Buffer b,long offset,long length){data=MemoryUtil.memByteBuffer(b.vk.span().mapped()+offset,Math.toIntExact(length));}
        @Override public ByteBuffer data(){return data;}
        @Override public void close(){}
    }

    static final class Texture extends GpuTexture{
        final GpuContext gpu;
        final GpuContext.Image vk;
        final int format, aspect;
        final boolean cube;
        private boolean closed;
        Texture(GpuContext gpu,int usage,String label,TextureFormat textureFormat,int w,int h,int layers,int mips){
            super(usage,label,textureFormat,w,h,layers,mips);
            this.gpu=gpu;
            format=vkFormat(textureFormat);
            aspect=textureFormat.hasDepthAspect()?ASPECT_DEPTH:ASPECT_COLOR;
            cube=(usage&USAGE_CUBEMAP_COMPATIBLE)!=0;
            int flags=IMAGE_USAGE_TRANSFER_SRC|IMAGE_USAGE_TRANSFER_DST|IMAGE_USAGE_SAMPLED;
            if((usage&USAGE_RENDER_ATTACHMENT)!=0)flags|=textureFormat.hasDepthAspect()?IMAGE_USAGE_DEPTH_ATTACHMENT:IMAGE_USAGE_COLOR_ATTACHMENT;
            vk=gpu.image(format,aspect,w,h,layers,mips,flags,cube);
            gpu.live.add(this);
        }
        @Override public boolean isClosed(){return closed;}
        @Override public void close(){
            if(closed)return;
            closed=true;
            gpu.live.remove(this);
            gpu.later(()->gpu.destroy(vk));
        }
    }

    /** DEPTH32 is a 32-bit integer depth in OpenGL. Vulkan has none; 32-bit float holds the same range. */
    static int vkFormat(TextureFormat f){
        return switch(f){
            case RGBA8->FORMAT_R8G8B8A8_UNORM;
            case RED8->FORMAT_R8_UNORM;
            case RED8I->FORMAT_R8_SINT;
            case DEPTH32->FORMAT_D32_SFLOAT;
        };
    }

    static final class View extends GpuTextureView{
        final Texture texture;
        /** All its mip levels, for shaders. */
        final long sampled;
        /** Its first mip level, for drawing into; made when first needed. */
        private long attachment;
        private boolean closed;
        View(Texture texture,int baseMip,int mips){
            super(texture,baseMip,mips);
            this.texture=texture;
            sampled=texture.gpu.view(texture.vk,texture.cube?IMAGE_VIEW_CUBE:IMAGE_VIEW_2D,texture.format,texture.aspect,baseMip,mips,texture.cube?6:1);
            texture.gpu.live.add(this);
        }
        long attachment(){
            if(attachment==0)attachment=texture.gpu.view(texture.vk,IMAGE_VIEW_2D,texture.format,texture.aspect,baseMipLevel(),1,1);
            return attachment;
        }
        @Override public boolean isClosed(){return closed;}
        @Override public void close(){
            if(closed)return;
            closed=true;
            texture.gpu.live.remove(this);
            long a=attachment;
            texture.gpu.later(()->{texture.gpu.destroyView(sampled);texture.gpu.destroyView(a);});
        }
    }

    static final class Sampler extends class_12137{
        final long handle;
        private final GpuContext gpu;
        private final AddressMode u, v;
        private final FilterMode min, mag;
        private final int anisotropy;
        private final OptionalDouble maxLod;
        private final long fnDestroy;
        private boolean closed;
        Sampler(GpuContext gpu,AddressMode u,AddressMode v,FilterMode min,FilterMode mag,int anisotropy,OptionalDouble maxLod){
            this.gpu=gpu;
            this.u=u;
            this.v=v;
            this.min=min;
            this.mag=mag;
            this.anisotropy=anisotropy;
            this.maxLod=maxLod;
            fnDestroy=gpu.fn("vkDestroySampler");
            long info=gpu.struct(SCI2_SIZE,ST_SAMPLER_CREATE_INFO);
            try{
                MemoryUtil.memPutInt(info+SCI2_MAG,filter(mag));
                MemoryUtil.memPutInt(info+SCI2_MIN,filter(min));
                // The game's OpenGL samplers always blend between two mip levels, also with the NEAREST filter.
                MemoryUtil.memPutInt(info+SCI2_MIPMAP,MIPMAP_LINEAR);
                MemoryUtil.memPutInt(info+SCI2_U,address(u));
                MemoryUtil.memPutInt(info+SCI2_V,address(v));
                MemoryUtil.memPutInt(info+SCI2_W,ADDRESS_CLAMP_TO_EDGE);
                int used=Math.min(anisotropy,gpu.maxAnisotropy);
                if(used>1){
                    MemoryUtil.memPutInt(info+SCI2_ANISOTROPY,VK_TRUE);
                    MemoryUtil.memPutFloat(info+SCI2_MAX_ANISOTROPY,used);
                }
                MemoryUtil.memPutFloat(info+SCI2_MAX_LOD,(float)maxLod.orElse(TerrainScene.LOD_CLAMP_NONE));
                handle=gpu.create(info,gpu.fn("vkCreateSampler"),"vkCreateSampler");
            }finally{
                gpu.c.release(info);
            }
            gpu.live.add(this);
        }
        private static int filter(FilterMode f){return f==FilterMode.LINEAR?FILTER_LINEAR:FILTER_NEAREST;}
        private static int address(AddressMode a){return a==AddressMode.REPEAT?ADDRESS_REPEAT:ADDRESS_CLAMP_TO_EDGE;}
        boolean isClosed(){return closed;}
        @Override public AddressMode method_75286(){return u;}
        @Override public AddressMode method_75287(){return v;}
        @Override public FilterMode method_75288(){return min;}
        @Override public FilterMode method_75289(){return mag;}
        @Override public int method_76230(){return anisotropy;}
        @Override public OptionalDouble method_76519(){return maxLod;}
        @Override public void close(){
            if(closed)return;
            closed=true;
            gpu.live.remove(this);
            gpu.later(()->gpu.c.pjpv(gpu.device,handle,0,fnDestroy));
        }
    }

    /** Done when everything recorded before it is. The wait is in nanoseconds, as in the game's OpenGL fence. */
    static final class Fence implements GpuFence{
        private final GpuContext gpu;
        private final long number;
        Fence(GpuContext gpu){
            this.gpu=gpu;
            number=gpu.submit();
        }
        @Override public boolean awaitCompletion(long ns){return gpu.await(number,ns);}
        @Override public void close(){}
    }
}
