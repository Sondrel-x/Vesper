package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;
import static vesper.engine.vulkan.VulkanGpu.require;
import static vesper.engine.vulkan.VulkanGpu.state;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.class_12137;
import org.lwjgl.system.MemoryUtil;

/**
 * The game's RenderPass on Vulkan. Uniforms and textures are remembered by name and put into a descriptor set when a draw
 * needs them; those a shader has no use for are ignored (the game always sets fog and lights), and one it lacks is an error.
 */
final class VulkanPass implements RenderPass{
    private record Bound(VulkanObjects.View view,VulkanObjects.Sampler sampler){}

    private final VulkanGpu device;
    private final GpuContext gpu;
    private final VulkanEncoder encoder;
    private final long cb;
    private final int w, h, colorFormat;
    private final boolean depth;
    private final long fnBindPipeline, fnBindSets, fnBindVertex, fnBindIndex, fnViewport, fnScissor, fnDraw, fnDrawIndexed, fnUpdate;
    private final Map<String,GpuBufferSlice> uniforms=new HashMap<>();
    private final Map<String,Bound> textures=new HashMap<>();
    private RenderPipeline pipeline;
    private GpuPipelines.Layout layout;
    private long bound;
    private boolean stale=true, closed;
    private VulkanObjects.Buffer vertices, indices;
    private VertexFormat.class_5595 indexType=VertexFormat.class_5595.field_27372;
    private int groups;

    VulkanPass(VulkanGpu device,VulkanEncoder encoder,long cb,int w,int h,int colorFormat,boolean depth){
        this.device=device;
        this.encoder=encoder;
        this.cb=cb;
        this.w=w;
        this.h=h;
        this.colorFormat=colorFormat;
        this.depth=depth;
        gpu=device.gpu;
        fnBindPipeline=gpu.fn("vkCmdBindPipeline"); fnBindSets=gpu.fn("vkCmdBindDescriptorSets"); fnBindVertex=gpu.fn("vkCmdBindVertexBuffers");
        fnBindIndex=gpu.fn("vkCmdBindIndexBuffer"); fnViewport=gpu.fn("vkCmdSetViewport"); fnScissor=gpu.fn("vkCmdSetScissor");
        fnDraw=gpu.fn("vkCmdDraw"); fnDrawIndexed=gpu.fn("vkCmdDrawIndexed"); fnUpdate=gpu.fn("vkUpdateDescriptorSets");
        long v=gpu.c.alloc(VIEWPORT_SIZE);
        try{
            MemoryUtil.memPutFloat(v+8,w);
            MemoryUtil.memPutFloat(v+12,h);
            MemoryUtil.memPutFloat(v+20,1f);
            gpu.t.piipv(cb,0,1,v,fnViewport);
        }finally{
            gpu.c.release(v);
        }
        disableScissor();
    }

    private void notClosed(){if(closed)throw state("The render pass is closed");}
    /** Also throws once the device is lost: the command buffer belongs to a batch that has been given up. */
    private void open(){
        notClosed();
        gpu.usable();
    }

    @Override public void pushDebugGroup(Supplier<String> label){notClosed();groups++;}
    @Override public void popDebugGroup(){
        notClosed();
        if(groups==0)throw state("No debug group is open");
        groups--;
    }

    @Override public void setPipeline(RenderPipeline p){
        open();
        if(p==pipeline)return;
        String problem=device.problem(p);
        if(problem!=null)throw new GpuContext.Refused(p.getLocation()+": "+problem);
        long handle=device.pipelines.pipeline(p,colorFormat,depth);
        GpuPipelines.Layout l=device.pipelines.layout(GpuPipelines.program(p));
        if(l!=layout)stale=true;
        layout=l;
        pipeline=p;
        if(handle!=bound)gpu.t.pijv(cb,BIND_POINT_GRAPHICS,handle,fnBindPipeline);
        bound=handle;
    }

    @Override public void bindTexture(String name,GpuTextureView view,class_12137 sampler){
        open();
        if(sampler==null||view==null)textures.remove(name);
        else{
            VulkanObjects.View v=VulkanEncoder.view(view);
            if((v.texture.usage()&GpuTexture.USAGE_TEXTURE_BINDING)==0)throw state("texture was not made for shaders: "+v.texture.getLabel());
            if(!(sampler instanceof VulkanObjects.Sampler s)||s.isClosed())throw new IllegalArgumentException("not an open Vulkan sampler: "+sampler);
            textures.put(name,new Bound(v,s));
        }
        stale=true;
    }
    @Override public void setUniform(String name,GpuBuffer buffer){setUniform(name,buffer.slice());}
    @Override public void setUniform(String name,GpuBufferSlice slice){
        open();
        require(slice.offset()%gpu.uniformAlignment==0,"uniform offset "+slice.offset()+" is not a multiple of "+gpu.uniformAlignment);
        uniforms.put(name,slice);
        stale=true;
    }

    @Override public void enableScissor(int x,int y,int width,int height){
        open();
        // Vulkan allows no negative corner: cut to the picture, which changes nothing that could be seen.
        int left=Math.clamp(x,0,w), bottom=Math.clamp(y,0,h), right=(int)Math.clamp((long)x+width,left,w), top=(int)Math.clamp((long)y+height,bottom,h);
        long r=gpu.c.alloc(RECT_SIZE);
        try{
            MemoryUtil.memPutInt(r,left);
            MemoryUtil.memPutInt(r+4,bottom);
            MemoryUtil.memPutInt(r+8,right-left);
            MemoryUtil.memPutInt(r+12,top-bottom);
            gpu.t.piipv(cb,0,1,r,fnScissor);
        }finally{
            gpu.c.release(r);
        }
    }
    @Override public void disableScissor(){enableScissor(0,0,w,h);}

    @Override public void setVertexBuffer(int slot,GpuBuffer buffer){
        open();
        require(slot==0,"vertex buffer slot "+slot);
        vertices=VulkanEncoder.buffer(buffer,GpuBuffer.USAGE_VERTEX,"vertices");
        vertices.used=gpu.number();
        long handle=gpu.c.alloc(8), offset=gpu.c.alloc(8);
        try{
            MemoryUtil.memPutLong(handle,vertices.vk.handle());
            gpu.t.piippv(cb,0,1,handle,offset,fnBindVertex);
        }finally{
            gpu.c.release(offset);
            gpu.c.release(handle);
        }
    }
    @Override public void setIndexBuffer(GpuBuffer buffer,VertexFormat.class_5595 type){
        open();
        indices=VulkanEncoder.buffer(buffer,GpuBuffer.USAGE_INDEX,"indices");
        indices.used=gpu.number();
        indexType=type;
        gpu.t.pjjiv(cb,indices.vk.handle(),0,type==VertexFormat.class_5595.field_27373?INDEX_UINT32:INDEX_UINT16,fnBindIndex);
    }

    @Override public void draw(int first,int count){
        ready(false);
        if(count>0)gpu.g.draw(cb,count,1,first,0,fnDraw);
    }
    @Override public void drawIndexed(int baseVertex,int firstIndex,int count,int instances){
        ready(true);
        if(count<=0||instances<=0)return;
        require(firstIndex>=0&&((long)firstIndex+count)*indexType.field_27375<=indices.size(),count+" indices from "+firstIndex+" are outside the index buffer");
        gpu.g.drawIndexed(cb,count,instances,firstIndex,baseVertex,0,fnDrawIndexed);
    }
    /** `needed` are uniforms the draws set themselves; ready() asks for all the shader has at every draw. */
    @Override public <T> void drawMultipleIndexed(Collection<RenderPass.class_10884<T>> draws,GpuBuffer sharedIndices,VertexFormat.class_5595 sharedType,
                                                  Collection<String> needed,T argument){
        open();
        for(RenderPass.class_10884<T> d:draws){
            GpuBuffer own=d.comp_3806();
            VertexFormat.class_5595 type=d.comp_3807()!=null?d.comp_3807():sharedType!=null?sharedType:VertexFormat.class_5595.field_27372;
            setIndexBuffer(own!=null?own:sharedIndices,type);
            setVertexBuffer(d.comp_3804(),d.comp_3805());
            BiConsumer<T,RenderPass.class_10885> uploads=d.comp_3810();
            if(uploads!=null)uploads.accept(argument,this::setUniform);
            drawIndexed(0,d.comp_3808(),d.comp_3809(),1);
        }
    }

    private void ready(boolean indexed){
        open();
        if(pipeline==null)throw state("No pipeline is set");
        if(!layout.program().attributes().isEmpty()&&(vertices==null||vertices.isClosed()))throw state("No open vertex buffer is set");
        if(indexed&&(indices==null||indices.isClosed()))throw state("No open index buffer is set");
        if(!stale)return;
        writeSet();
        stale=false;
    }

    private void writeSet(){
        GpuShaders.Program p=layout.program();
        int n=p.blocks().size()+p.textures().size(), i=0;
        long writes=gpu.c.alloc((long)WDS_SIZE*n), infos=gpu.c.alloc((long)DBI_SIZE*n), slot=gpu.c.alloc(8);
        try{
            long set=gpu.descriptorSet(layout.set(),(int)p.textures().stream().filter(t->t.shape()!=GpuShaders.Shape.LIST).count());
            for(GpuShaders.Block b:p.blocks()){
                GpuBufferSlice s=uniforms.get(b.name());
                if(s==null)throw state("The shader needs the uniform "+b.name());
                VulkanObjects.Buffer own=VulkanEncoder.buffer(s.buffer(),GpuBuffer.USAGE_UNIFORM,"uniforms");
                require(s.length()>=b.bytes()&&VulkanEncoder.fits(s.offset(),s.length(),own.size()),s.length()+" bytes at "+s.offset()+" are too few for "+b.name());
                own.used=gpu.number();
                long info=infos+(long)DBI_SIZE*i;
                MemoryUtil.memPutLong(info+DBI_BUFFER,own.vk.handle());
                MemoryUtil.memPutLong(info+DBI_OFFSET,s.offset());
                MemoryUtil.memPutLong(info+DBI_RANGE,Math.min(s.length(),Integer.toUnsignedLong(gpu.uniformRange)));
                MemoryUtil.memPutAddress(write(writes+(long)WDS_SIZE*i++,set,b.binding(),DESCRIPTOR_UNIFORM_BUFFER)+WDS_BUFFER,info);
            }
            for(GpuShaders.Texture t:p.textures()){
                if(t.shape()==GpuShaders.Shape.LIST){
                    long texels=infos+(long)DBI_SIZE*i;
                    MemoryUtil.memPutLong(texels,list(t.name()));
                    MemoryUtil.memPutAddress(write(writes+(long)WDS_SIZE*i++,set,t.binding(),DESCRIPTOR_UNIFORM_TEXEL_BUFFER)+WDS_TEXELS,texels);
                    continue;
                }
                Bound b=textures.get(t.name());
                if(b==null)throw state("The shader needs the texture "+t.name());
                VulkanEncoder.view(b.view());
                if(b.view().texture.cube!=(t.shape()==GpuShaders.Shape.CUBE))throw state("The shader needs "+(t.shape()==GpuShaders.Shape.CUBE?"a cube map":"an ordinary texture")+" as "+t.name());
                if(b.sampler().isClosed())throw state("The sampler of "+t.name()+" is closed");
                long info=infos+(long)DII_SIZE*i;
                MemoryUtil.memPutLong(info+DII_SAMPLER,b.sampler().of(b.view()));
                MemoryUtil.memPutLong(info+DII_VIEW,b.view().sampled);
                MemoryUtil.memPutInt(info+DII_LAYOUT,LAYOUT_GENERAL);
                MemoryUtil.memPutAddress(write(writes+(long)WDS_SIZE*i++,set,t.binding(),DESCRIPTOR_COMBINED_IMAGE_SAMPLER)+WDS_IMAGE,info);
            }
            gpu.t.pipipv(gpu.device,n,writes,0,0,fnUpdate);
            MemoryUtil.memPutLong(slot,set);
            gpu.t.pijiipipv(cb,BIND_POINT_GRAPHICS,layout.pipeline(),0,1,slot,0,0,fnBindSets);
        }finally{
            gpu.c.release(slot);
            gpu.c.release(infos);
            gpu.c.release(writes);
        }
    }
    /** A texel buffer, set like a uniform; its elements are always signed bytes (the game has no others). */
    private long list(String name){
        GpuBufferSlice s=uniforms.get(name);
        if(s==null)throw state("The shader needs the texel buffer "+name);
        VulkanObjects.Buffer own=VulkanEncoder.buffer(s.buffer(),GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER,"texels");
        require(s.length()>0&&VulkanEncoder.fits(s.offset(),s.length(),own.size()),s.length()+" bytes at "+s.offset()+" are outside "+name);
        require(s.offset()%gpu.texelAlignment==0,"texel buffer offset "+s.offset()+" is not a multiple of "+gpu.texelAlignment);
        if(s.length()>gpu.maxTexels)throw new GpuContext.Refused(name+" has "+s.length()+" elements, this GPU reads up to "+gpu.maxTexels);
        own.used=gpu.number();
        return gpu.byteList(own.vk,s.offset(),s.length());
    }
    private static long write(long at,long set,int binding,int type){
        MemoryUtil.memPutInt(at,ST_WRITE_DESCRIPTOR_SET);
        MemoryUtil.memPutLong(at+WDS_SET,set);
        MemoryUtil.memPutInt(at+WDS_BINDING,binding);
        MemoryUtil.memPutInt(at+WDS_COUNT,1);
        MemoryUtil.memPutInt(at+WDS_TYPE,type);
        return at;
    }

    @Override public void close(){
        if(closed)return;
        if(groups>0)throw state("Debug groups are still open");
        closed=true;
        encoder.end();
    }
}
