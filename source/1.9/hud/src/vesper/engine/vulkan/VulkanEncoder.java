package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;
import static vesper.engine.vulkan.VulkanGpu.require;
import static vesper.engine.vulkan.VulkanGpu.state;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuQuery;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Supplier;
import net.minecraft.class_1011;
import net.minecraft.class_12137;
import org.lwjgl.system.MemoryUtil;

/**
 * The game's CommandEncoder on Vulkan. Calls take effect in the order they are made, as in OpenGL; coordinates are OpenGL's
 * too, because row 0 is the same row in both (GpuShaders). One render pass at a time, and nothing else while it is open.
 */
final class VulkanEncoder implements CommandEncoder{
    private final VulkanGpu device;
    private final GpuContext gpu;
    private final long fnCopyImage, fnToBuffer, fnToImage, fnClearColor, fnClearDepth, fnClearAttachments, fnFramebuffer, fnDestroyFramebuffer,
            fnBeginPass, fnEndPass;
    private VulkanPass pass;

    VulkanEncoder(VulkanGpu device){
        this.device=device;
        gpu=device.gpu;
        fnCopyImage=gpu.fn("vkCmdCopyImage"); fnToBuffer=gpu.fn("vkCmdCopyImageToBuffer"); fnToImage=gpu.fn("vkCmdCopyBufferToImage");
        fnClearColor=gpu.fn("vkCmdClearColorImage"); fnClearDepth=gpu.fn("vkCmdClearDepthStencilImage"); fnClearAttachments=gpu.fn("vkCmdClearAttachments");
        fnFramebuffer=gpu.fn("vkCreateFramebuffer"); fnDestroyFramebuffer=gpu.fn("vkDestroyFramebuffer");
        fnBeginPass=gpu.fn("vkCmdBeginRenderPass"); fnEndPass=gpu.fn("vkCmdEndRenderPass");
    }

    // ---------------------------------------------------------------- arguments

    private void outside(){if(pass!=null)throw state("Close the open render pass first");}
    /** `gpu`: the device that is to use it. A handle means nothing to any other: there it could be another object, or none. */
    static VulkanObjects.Texture texture(GpuContext gpu,GpuTexture t){
        if(!(t instanceof VulkanObjects.Texture own))throw new IllegalArgumentException("not a Vulkan texture: "+t);
        require(own.gpu==gpu,"texture of another Vulkan device: "+own.getLabel());
        return own;
    }
    static VulkanObjects.View view(GpuContext gpu,GpuTextureView v){
        if(!(v instanceof VulkanObjects.View own))throw new IllegalArgumentException("not a Vulkan texture view: "+v);
        texture(gpu,own.texture);
        if(own.isClosed()||own.texture.isClosed())throw state("texture view is closed: "+own.texture.getLabel());
        return own;
    }
    static VulkanObjects.Sampler sampler(GpuContext gpu,class_12137 s){
        if(!(s instanceof VulkanObjects.Sampler own)||own.isClosed())throw new IllegalArgumentException("not an open Vulkan sampler: "+s);
        require(own.gpu==gpu,"sampler of another Vulkan device");
        return own;
    }
    static VulkanObjects.Buffer buffer(GpuContext gpu,GpuBuffer b,int usage,String what){
        if(!(b instanceof VulkanObjects.Buffer own))throw new IllegalArgumentException("not a Vulkan buffer: "+b);
        require(own.gpu==gpu,"buffer of another Vulkan device");
        if(own.isClosed())throw state("buffer is closed");
        if((own.usage()&usage)!=usage)throw state("buffer was not made for "+what);
        return own;
    }
    private VulkanObjects.View view(GpuTextureView v){return view(gpu,v);}
    private VulkanObjects.Buffer buffer(GpuBuffer b,int usage,String what){return buffer(gpu,b,usage,what);}
    private VulkanObjects.Texture open(GpuTexture t,int usage,String what){
        VulkanObjects.Texture own=texture(gpu,t);
        if(own.isClosed())throw state("texture is closed: "+own.getLabel());
        if((own.usage()&usage)!=usage)throw state("texture was not made for "+what+": "+own.getLabel());
        return own;
    }
    private static void inside(GpuTexture t,int mip,int x,int y,int w,int h){
        require(mip>=0&&mip<t.getMipLevels(),"mip level "+mip+" of "+t.getMipLevels());
        require(fits(x,w,t.getWidth(mip))&&fits(y,h,t.getHeight(mip)),
                w+"x"+h+" at "+x+","+y+" is outside "+t.getWidth(mip)+"x"+t.getHeight(mip)+" ("+t.getLabel()+", mip level "+mip+")");
    }
    /** Whether `length` from `at` lies within 0 to `size`. A sum of the two could overflow and look small. */
    static boolean fits(long at,long length,long size){return at>=0&&length>=0&&at<=size&&length<=size-at;}
    /**
     * Where the bytes from the buffer's position on are. Of a buffer on the Java heap LWJGL would give a number that is no address,
     * and copying from it ends the process.
     */
    static long address(ByteBuffer data){
        require(data.isDirect(),"the data is on the Java heap: a direct buffer is needed");
        return MemoryUtil.memAddress(data);
    }
    private static void inside(GpuBufferSlice s){
        require(fits(s.offset(),s.length(),s.buffer().size()),s.length()+" bytes at "+s.offset()+" are outside a buffer of "+s.buffer().size());
    }

    // ---------------------------------------------------------------- render passes

    @Override public RenderPass createRenderPass(Supplier<String> label,GpuTextureView color,OptionalInt clearColor){
        return createRenderPass(label,color,clearColor,null,OptionalDouble.empty());
    }
    @Override public RenderPass createRenderPass(Supplier<String> label,GpuTextureView color,OptionalInt clearColor,GpuTextureView depth,OptionalDouble clearDepth){
        outside();
        gpu.relieve();
        VulkanObjects.View c=view(color), d=depth==null?null:view(depth);
        open(c.texture,GpuTexture.USAGE_RENDER_ATTACHMENT,"drawing into");
        require(c.texture.getFormat()==TextureFormat.RGBA8||c.texture.getFormat()==TextureFormat.RED8,"cannot draw colours into "+c.texture.getFormat());
        int w=c.getWidth(0), h=c.getHeight(0);
        if(d!=null){
            open(d.texture,GpuTexture.USAGE_RENDER_ATTACHMENT,"drawing into");
            require(d.texture.getFormat().hasDepthAspect(),d.texture.getFormat()+" holds no depth");
            require(d.getWidth(0)>=w&&d.getHeight(0)>=h,"the depth texture is smaller than the colour texture");
        }
        long renderPass=device.pipelines.pass(c.texture.format,clearColor.isPresent(),d!=null,d!=null&&clearDepth.isPresent());
        long framebuffer=begin(c,d,renderPass,w,h,clearColor.orElse(0),(float)Math.clamp(clearDepth.orElse(1),0,1));
        gpu.later(()->gpu.c.pjpv(gpu.device,framebuffer,0,fnDestroyFramebuffer));
        return pass=new VulkanPass(device,this,command,w,h,c.texture.format,d!=null);
    }

    /** The command buffer of the open pass. */
    private long command;

    private long begin(VulkanObjects.View color,VulkanObjects.View depth,long renderPass,int w,int h,int argb,float clearDepth){
        long info=gpu.struct(FBCI_SIZE,ST_FRAMEBUFFER_CREATE_INFO), views=gpu.c.alloc(16), begin=gpu.struct(RPBI_SIZE,ST_RENDER_PASS_BEGIN_INFO),
                clears=gpu.c.alloc(2L*CLEAR_SIZE);
        try{
            MemoryUtil.memPutLong(views,color.attachment());
            if(depth!=null)MemoryUtil.memPutLong(views+8,depth.attachment());
            MemoryUtil.memPutLong(info+FBCI_RENDER_PASS,renderPass);
            MemoryUtil.memPutInt(info+FBCI_ATTACHMENT_COUNT,depth!=null?2:1);
            MemoryUtil.memPutAddress(info+FBCI_ATTACHMENTS,views);
            MemoryUtil.memPutInt(info+FBCI_W,w);
            MemoryUtil.memPutInt(info+FBCI_H,h);
            MemoryUtil.memPutInt(info+FBCI_LAYERS,1);
            long framebuffer=gpu.create(info,fnFramebuffer,"vkCreateFramebuffer");
            rgba(clears,argb);
            MemoryUtil.memPutFloat(clears+CLEAR_SIZE,clearDepth);
            MemoryUtil.memPutLong(begin+RPBI_RENDER_PASS,renderPass);
            MemoryUtil.memPutLong(begin+RPBI_FRAMEBUFFER,framebuffer);
            MemoryUtil.memPutInt(begin+RPBI_W,w);
            MemoryUtil.memPutInt(begin+RPBI_H,h);
            MemoryUtil.memPutInt(begin+RPBI_CLEAR_COUNT,2);
            MemoryUtil.memPutAddress(begin+RPBI_CLEARS,clears);
            command=gpu.next();
            gpu.c.ppiv(command,begin,SUBPASS_CONTENTS_INLINE,fnBeginPass);
            return framebuffer;
        }finally{
            for(long m:new long[]{clears,begin,views,info})gpu.c.release(m);
        }
    }
    /** Ends the open pass, if there is one. What was recorded before the device was lost is given up: nothing is added to it. */
    void end(){
        if(pass==null)return;
        pass=null;
        if(gpu.alive())gpu.c.pv(command,fnEndPass);
    }

    // ---------------------------------------------------------------- clearing

    /** 0xAARRGGBB as four floats. */
    private static void rgba(long at,int argb){
        MemoryUtil.memPutFloat(at,(argb>>16&255)/255f);
        MemoryUtil.memPutFloat(at+4,(argb>>8&255)/255f);
        MemoryUtil.memPutFloat(at+8,(argb&255)/255f);
        MemoryUtil.memPutFloat(at+12,(argb>>>24)/255f);
    }
    private VulkanObjects.Texture colour(GpuTexture t){
        VulkanObjects.Texture own=open(t,GpuTexture.USAGE_RENDER_ATTACHMENT,"clearing");
        require(own.getFormat()==TextureFormat.RGBA8||own.getFormat()==TextureFormat.RED8,"cannot clear "+own.getFormat()+" to a colour");
        return own;
    }
    private VulkanObjects.Texture depth(GpuTexture t){
        VulkanObjects.Texture own=open(t,GpuTexture.USAGE_RENDER_ATTACHMENT,"clearing");
        require(own.getFormat().hasDepthAspect(),own.getFormat()+" holds no depth");
        return own;
    }
    /** The first mip level only, as in OpenGL. */
    private void clear(VulkanObjects.Texture t,long value,long fn){
        long range=gpu.c.alloc(ISR_SIZE);
        try{
            MemoryUtil.memPutInt(range+ISR_ASPECT,t.aspect);
            MemoryUtil.memPutInt(range+ISR_LEVELS,1);
            MemoryUtil.memPutInt(range+ISR_LAYERS,1);
            gpu.g.clearImage(gpu.next(),t.vk.handle(),LAYOUT_GENERAL,value,1,range,fn);
        }finally{
            gpu.c.release(range);
        }
    }

    @Override public void clearColorTexture(GpuTexture texture,int argb){
        outside();
        VulkanObjects.Texture t=colour(texture);
        long value=gpu.c.alloc(16);
        try{
            rgba(value,argb);
            clear(t,value,fnClearColor);
        }finally{
            gpu.c.release(value);
        }
    }
    @Override public void clearDepthTexture(GpuTexture texture,double depth){
        outside();
        VulkanObjects.Texture t=depth(texture);
        long value=gpu.c.alloc(8);   // depth, stencil
        try{
            MemoryUtil.memPutFloat(value,(float)Math.clamp(depth,0,1));
            clear(t,value,fnClearDepth);
        }finally{
            gpu.c.release(value);
        }
    }
    @Override public void clearColorAndDepthTextures(GpuTexture color,int argb,GpuTexture depth,double value){
        outside();
        colour(color);
        depth(depth);
        clearColorTexture(color,argb);
        clearDepthTexture(depth,value);
    }
    @Override public void clearColorAndDepthTextures(GpuTexture color,int argb,GpuTexture depth,double value,int x,int y,int w,int h){
        outside();
        VulkanObjects.Texture c=colour(color), d=depth(depth);
        require(w>0&&h>0,"an empty region: "+w+"x"+h);
        inside(c,0,x,y,w,h);
        inside(d,0,x,y,w,h);
        long attachments=gpu.c.alloc(2L*CA_SIZE), rect=gpu.c.alloc(CR_SIZE);
        try(VulkanObjects.View cv=new VulkanObjects.View(c,0,1);VulkanObjects.View dv=new VulkanObjects.View(d,0,1)){
            MemoryUtil.memPutInt(attachments+CA_ASPECT,ASPECT_COLOR);
            rgba(attachments+CA_VALUE,argb);
            MemoryUtil.memPutInt(attachments+CA_SIZE+CA_ASPECT,ASPECT_DEPTH);
            MemoryUtil.memPutFloat(attachments+CA_SIZE+CA_VALUE,(float)Math.clamp(value,0,1));
            MemoryUtil.memPutInt(rect+CR_X,x);
            MemoryUtil.memPutInt(rect+CR_Y,y);
            MemoryUtil.memPutInt(rect+CR_W,w);
            MemoryUtil.memPutInt(rect+CR_H,h);
            MemoryUtil.memPutInt(rect+CR_LAYERS,1);
            try(RenderPass p=createRenderPass(()->"clear a region",cv,OptionalInt.empty(),dv,OptionalDouble.empty())){
                gpu.t.pipipv(command,2,attachments,1,rect,fnClearAttachments);
            }
        }finally{
            gpu.c.release(rect);
            gpu.c.release(attachments);
        }
    }

    // ---------------------------------------------------------------- buffers

    @Override public void writeToBuffer(GpuBufferSlice to,ByteBuffer data){
        outside();
        VulkanObjects.Buffer b=buffer(to.buffer(),GpuBuffer.USAGE_COPY_DST,"copying to");
        inside(to);
        int bytes=data.remaining();
        require(bytes<=to.length(),bytes+" bytes do not fit into "+to.length());
        if(bytes==0)return;
        long from=address(data);
        gpu.relieve();
        // Staged, not written directly: draws recorded before this must still see the old contents.
        GpuContext.Stage s=gpu.stage(bytes);
        MemoryUtil.memCopy(from,s.address(),bytes);
        gpu.copy(gpu.next(),s.buffer(),s.offset(),b.vk.handle(),to.offset(),bytes);
        b.written=b.used=gpu.number();
    }

    @Override public GpuBuffer.MappedView mapBuffer(GpuBuffer b,boolean read,boolean write){return mapBuffer(b.slice(),read,write);}
    /**
     * Writing does not wait for the GPU, as in OpenGL (the game maps for writing unsynchronized and uses its own fences). Reading
     * waits for what was copied into the buffer. Without fences of one's own, call GpuProgress.awaitUnused before writing.
     */
    @Override public GpuBuffer.MappedView mapBuffer(GpuBufferSlice s,boolean read,boolean write){
        outside();
        require(read||write,"mapped for neither reading nor writing");
        VulkanObjects.Buffer b=buffer(s.buffer(),(read?GpuBuffer.USAGE_MAP_READ:0)|(write?GpuBuffer.USAGE_MAP_WRITE:0),"being mapped like this");
        inside(s);
        if(read)gpu.finishUpTo(b.written);
        return new VulkanObjects.Mapped(b,s.offset(),s.length());
    }

    @Override public void copyToBuffer(GpuBufferSlice from,GpuBufferSlice to){
        outside();
        VulkanObjects.Buffer a=buffer(from.buffer(),GpuBuffer.USAGE_COPY_SRC,"copying from"), b=buffer(to.buffer(),GpuBuffer.USAGE_COPY_DST,"copying to");
        inside(from);
        inside(to);
        require(from.length()<=to.length(),from.length()+" bytes do not fit into "+to.length());
        require(a!=b||from.offset()+from.length()<=to.offset()||to.offset()+from.length()<=from.offset(),"a copy onto itself");
        if(from.length()==0)return;
        gpu.copy(gpu.next(),a.vk.handle(),from.offset(),b.vk.handle(),to.offset(),from.length());
        a.used=b.used=b.written=gpu.number();
    }

    // ---------------------------------------------------------------- textures

    @Override public void writeToTexture(GpuTexture t,class_1011 image){
        require(image.method_4307()==t.getWidth(0)&&image.method_4323()==t.getHeight(0),
                "an image of "+image.method_4307()+"x"+image.method_4323()+" for a texture of "+t.getWidth(0)+"x"+t.getHeight(0));
        writeToTexture(t,image,0,0,0,0,t.getWidth(0),t.getHeight(0),0,0);
    }
    @Override public void writeToTexture(GpuTexture t,class_1011 image,int mip,int layer,int x,int y,int w,int h,int skipX,int skipY){
        int channels=image.method_4318().method_4335(), row=image.method_4307();
        require(fits(skipX,w,row)&&fits(skipY,h,image.method_4323()),w+"x"+h+" at "+skipX+","+skipY+" is outside the image");
        long pixels=image.method_67769();
        require(pixels!=0,"the image is closed");
        write(t,pixels+((long)skipY*row+skipX)*channels,row,channels,mip,layer,x,y,w,h);
    }
    @Override public void writeToTexture(GpuTexture t,ByteBuffer data,class_1011.class_1012 format,int mip,int layer,int x,int y,int w,int h){
        int channels=format.method_4335();
        // Divided, not multiplied: three factors could overflow a long.
        require(w>=0&&h>=0&&(long)w*h<=data.remaining()/channels,data.remaining()+" bytes are too few for "+w+"x"+h+" "+format);
        write(t,address(data),w,channels,mip,layer,x,y,w,h);
    }

    private void write(GpuTexture texture,long from,int row,int channels,int mip,int layer,int x,int y,int w,int h){
        outside();
        VulkanObjects.Texture t=open(texture,GpuTexture.USAGE_COPY_DST,"copying to");
        inside(t,mip,x,y,w,h);
        require(layer>=0&&layer<t.getDepthOrLayers(),"layer "+layer+" of "+t.getDepthOrLayers());
        int own=switch(t.getFormat()){
            case RGBA8->4;
            case RED8->1;
            default->throw new UnsupportedOperationException("pixels cannot be written to "+t.getFormat());
        };
        if(w==0||h==0)return;
        gpu.relieve();
        GpuContext.Stage s=gpu.stage((long)w*h*own);
        for(int i=0;i<h;i++)convert(from+(long)i*row*channels,channels,s.address()+(long)i*w*own,own,w);
        long region=region(t.aspect,s.offset(),mip,layer,x,y,w,h);
        try{
            gpu.t.pjjiipv(gpu.next(),s.buffer(),t.vk.handle(),LAYOUT_GENERAL,1,region,fnToImage);
        }finally{
            gpu.c.release(region);
        }
    }
    /** One row from 1 to 4 channels to 1 or 4: missing colours are 0 and missing alpha is opaque, as OpenGL has it. */
    static void convert(long from,int channels,long to,int own,int pixels){
        if(channels==own){MemoryUtil.memCopy(from,to,(long)pixels*own);return;}
        for(int i=0;i<pixels;i++,from+=channels,to+=own)
            for(int k=0;k<own;k++)MemoryUtil.memPutByte(to+k,k<channels?MemoryUtil.memGetByte(from+k):(byte)(k==3?255:0));
    }
    private long region(int aspect,long offset,int mip,int layer,int x,int y,int w,int h){
        long r=gpu.c.alloc(BIC_SIZE);
        MemoryUtil.memPutLong(r+BIC_OFFSET,offset);
        MemoryUtil.memPutInt(r+BIC_ASPECT,aspect);
        MemoryUtil.memPutInt(r+BIC_MIP,mip);
        MemoryUtil.memPutInt(r+BIC_LAYER,layer);
        MemoryUtil.memPutInt(r+BIC_LAYERS,1);
        MemoryUtil.memPutInt(r+BIC_X,x);
        MemoryUtil.memPutInt(r+BIC_Y,y);
        MemoryUtil.memPutInt(r+BIC_W,w);
        MemoryUtil.memPutInt(r+BIC_H,h);
        MemoryUtil.memPutInt(r+BIC_D,1);
        return r;
    }

    @Override public void copyTextureToBuffer(GpuTexture t,GpuBuffer to,long offset,Runnable done,int mip){
        copyTextureToBuffer(t,to,offset,done,mip,0,0,t.getWidth(mip),t.getHeight(mip));
    }
    /** Rows from 0 up without gaps between them; `done` runs once the bytes can be read. */
    @Override public void copyTextureToBuffer(GpuTexture texture,GpuBuffer to,long offset,Runnable done,int mip,int x,int y,int w,int h){
        outside();
        VulkanObjects.Texture t=open(texture,GpuTexture.USAGE_COPY_SRC,"copying from");
        VulkanObjects.Buffer b=buffer(to,GpuBuffer.USAGE_COPY_DST,"copying to");
        inside(t,mip,x,y,w,h);
        int pixel=t.getFormat().pixelSize();
        inside(to.slice(offset,(long)w*h*pixel));
        if(t.getDepthOrLayers()>1)throw new UnsupportedOperationException("copying from a texture with layers");
        if(offset%pixel!=0)throw new UnsupportedOperationException("offset "+offset+" is not a multiple of "+pixel);
        if(w>0&&h>0){
            long region=region(t.aspect,offset,mip,0,x,y,w,h);
            try{
                gpu.g.copyToBuffer(gpu.next(),t.vk.handle(),LAYOUT_GENERAL,b.vk.handle(),1,region,fnToBuffer);
            }finally{
                gpu.c.release(region);
            }
            b.written=b.used=gpu.number();
        }
        // As the game's own device the game's queue runs it at its usual place in the frame; next to another device it is ours.
        if(RenderSystem.tryGetDevice()==device)RenderSystem.queueFencedTask(done);
        else gpu.later(done);
    }

    @Override public void copyTextureToTexture(GpuTexture source,GpuTexture target,int mip,int x,int y,int fromX,int fromY,int w,int h){
        outside();
        VulkanObjects.Texture a=open(source,GpuTexture.USAGE_COPY_SRC,"copying from"), b=open(target,GpuTexture.USAGE_COPY_DST,"copying to");
        inside(a,mip,fromX,fromY,w,h);
        inside(b,mip,x,y,w,h);
        if(a.getDepthOrLayers()>1||b.getDepthOrLayers()>1)throw new UnsupportedOperationException("copying textures with layers");
        if(a.getFormat()!=b.getFormat())throw new UnsupportedOperationException("copying "+a.getFormat()+" to "+b.getFormat());
        if(w==0||h==0)return;
        require(a!=b||Math.abs(x-fromX)>=w||Math.abs(y-fromY)>=h,"a copy onto itself");
        long r=gpu.c.alloc(IC_SIZE);
        try{
            MemoryUtil.memPutInt(r+IC_SRC_ASPECT,a.aspect);
            MemoryUtil.memPutInt(r+IC_SRC_MIP,mip);
            MemoryUtil.memPutInt(r+IC_SRC_LAYERS,1);
            MemoryUtil.memPutInt(r+IC_SRC_X,fromX);
            MemoryUtil.memPutInt(r+IC_SRC_Y,fromY);
            MemoryUtil.memPutInt(r+IC_DST_ASPECT,b.aspect);
            MemoryUtil.memPutInt(r+IC_DST_MIP,mip);
            MemoryUtil.memPutInt(r+IC_DST_LAYERS,1);
            MemoryUtil.memPutInt(r+IC_DST_X,x);
            MemoryUtil.memPutInt(r+IC_DST_Y,y);
            MemoryUtil.memPutInt(r+IC_W,w);
            MemoryUtil.memPutInt(r+IC_H,h);
            MemoryUtil.memPutInt(r+IC_D,1);
            gpu.g.copyImage(gpu.next(),a.vk.handle(),LAYOUT_GENERAL,b.vk.handle(),LAYOUT_GENERAL,1,r,fnCopyImage);
        }finally{
            gpu.c.release(r);
        }
    }

    // ---------------------------------------------------------------- the rest

    @Override public GpuFence createFence(){
        outside();
        return new VulkanObjects.Fence(gpu);
    }
    /** The picture for VulkanGpu.flip, as in OpenGL, where this fills the back buffer and the swap shows it. The last one counts. */
    @Override public void presentTexture(GpuTextureView texture){
        outside();
        VulkanObjects.View v=view(texture);
        open(v.texture,GpuTexture.USAGE_RENDER_ATTACHMENT,"showing");
        require(v.texture.getFormat().hasColorAspect(),v.texture.getFormat()+" is no picture");
        if(v.texture.getDepthOrLayers()>1)throw new UnsupportedOperationException("showing a texture with layers");
        if(!device.hasWindow())throw state("this Vulkan device was opened without a window");
        picture=v;
    }
    private VulkanObjects.View picture;
    /** What presentTexture was given since the last call; null if nothing, or if it has been closed since. */
    VulkanObjects.View takePicture(){
        outside();
        VulkanObjects.View v=picture;
        picture=null;
        return v==null||v.isClosed()||v.texture.isClosed()?null:v;
    }

    private VulkanObjects.Timer timer;
    /** One at a time, as in OpenGL. */
    @Override public GpuQuery timerQueryBegin(){
        outside();
        if(timer!=null)throw state("a GPU timer is already running");
        return timer=new VulkanObjects.Timer(gpu,()->pass==null);
    }
    @Override public void timerQueryEnd(GpuQuery query){
        outside();
        if(timer==null||query!=timer)throw state("this GPU timer is not running");
        VulkanObjects.Timer t=timer;
        timer=null;
        t.end();
    }
}
