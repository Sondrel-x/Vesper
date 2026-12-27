package vesper.engine.sodiumvk;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import java.nio.ByteBuffer;
import net.caffeinemc.mods.sodium.client.gl.array.GlVertexArray;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapping;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferStorageFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferTarget;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferUsage;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlImmutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.DrawCommandList;
import net.caffeinemc.mods.sodium.client.gl.sync.GlFence;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlPrimitiveType;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlTessellation;
import net.caffeinemc.mods.sodium.client.gl.tessellation.TessellationBinding;
import net.caffeinemc.mods.sodium.client.gl.util.EnumBitField;
import org.lwjgl.system.MemoryUtil;
import vesper.engine.vulkan.GpuProgress;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Sodium's CommandList on VulkanGpu: buffers, copies, mapping and fences, each with the effect the OpenGL call behind Sodium's
 * own has, in the order they are made. Not inside a render pass (VulkanGpu refuses). Drawing is not here and throws.
 *
 * Everything written to a buffer passes through here, so this is where the indices in it are looked at (QuadIndices).
 */
final class SodiumCommands implements CommandList{
    /** Sodium does not say what a buffer is for before it uses it: vertices, indices, or the fade times (a uniform block for Sodium, a list for Vesper's shader). */
    private static final int ANY=GpuBuffer.USAGE_COPY_SRC|GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_VERTEX|GpuBuffer.USAGE_INDEX|GpuBuffer.USAGE_UNIFORM
            |GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER;
    /** Memory of replaced buffers comes back only when the GPU has finished their batch; a batch is sent off after this much. */
    static final long REPLACED_LIMIT=64L<<20;

    private final VulkanGpu gpu;
    private final CommandEncoder encoder;
    private long replaced;

    SodiumCommands(VulkanGpu gpu){
        this.gpu=gpu;
        encoder=gpu.createCommandEncoder();
    }

    static UnsupportedOperationException noDrawing(){
        return new UnsupportedOperationException("the Vulkan device does not draw for Sodium's own chunk renderer: SodiumTerrain is Vesper's");
    }
    private static GpuBuffer memory(GlBuffer b,long offset,long bytes){
        b.handle();   // throws if it was deleted
        GpuBuffer m=SodiumObjects.stored(b).memory();
        long size=m==null?0:m.size();
        if(offset<0||bytes<0||offset>size-bytes)throw new IllegalArgumentException(bytes+" bytes at "+offset+" are outside a buffer of "+size);
        return m;
    }

    // ---------------------------------------------------------------- buffers

    @Override public GlMutableBuffer createMutableBuffer(){return SodiumObjects.Mutable.make();}

    @Override public GlImmutableBuffer createImmutableBuffer(long bytes,EnumBitField<GlBufferStorageFlags> flags){
        int usage=ANY;
        if(flags.contains(GlBufferStorageFlags.MAP_READ))usage|=GpuBuffer.USAGE_MAP_READ;
        if(flags.contains(GlBufferStorageFlags.MAP_WRITE))usage|=GpuBuffer.USAGE_MAP_WRITE;
        return SodiumObjects.Immutable.make(flags,gpu.createBuffer(()->"Sodium",usage,bytes));
    }

    /** New memory for the buffer. What is already recorded keeps the old one, as with glBufferData. */
    private void replace(GlMutableBuffer b,GpuBuffer with,long bytes){
        SodiumObjects.Stored s=SodiumObjects.stored(b);
        GpuBuffer old=s.memory();
        s.memory(with);
        b.setSize(bytes);
        if(old!=null){
            replaced+=old.size();
            old.close();
        }
    }
    private static void replaceable(GlMutableBuffer b){
        b.handle();
        if(b.getActiveMapping()!=null)throw new IllegalStateException("the buffer is mapped");
    }

    /** The contents are undefined, as in OpenGL. */
    @Override public void allocateStorage(GlMutableBuffer b,long bytes,GlBufferUsage usage){
        replaceable(b);
        replace(b,bytes==0?null:gpu.createBuffer(()->"Sodium",ANY,bytes),bytes);
    }

    @Override public void uploadData(GlMutableBuffer b,ByteBuffer data,GlBufferUsage usage){
        replaceable(b);
        // Written once and copied away from: such memory may stay where the CPU can write it directly.
        boolean passing=switch(usage){case STREAM_DRAW,STREAM_READ,STREAM_COPY->true;default->false;};
        int bytes=data.remaining();
        replace(b,bytes==0?null:gpu.createBuffer(()->"Sodium",passing?ANY|GpuBuffer.USAGE_HINT_CLIENT_STORAGE:ANY,data),bytes);
        if(bytes>0)SodiumObjects.stored(b).quads().written(0,MemoryUtil.memAddress(data),bytes);
    }

    @Override public void uploadDataToOffset(GlMutableBuffer b,int offset,long from,int bytes){
        GpuBuffer to=memory(b,offset,bytes);
        if(bytes==0)return;
        encoder.writeToBuffer(to.slice(offset,bytes),MemoryUtil.memByteBuffer(from,bytes));
        if(b instanceof SodiumObjects.Mutable mutable)mutable.receivedUpload=true;
        SodiumObjects.stored(b).quads().written(offset,from,bytes);
    }

    @Override public void copyBufferSubData(GlBuffer from,GlBuffer to,long fromAt,long toAt,long bytes){
        GpuBuffer a=memory(from,fromAt,bytes), b=memory(to,toAt,bytes);
        if(bytes==0)return;
        encoder.copyToBuffer(a.slice(fromAt,bytes),b.slice(toAt,bytes));
        SodiumObjects.stored(to).quads().copied(SodiumObjects.stored(from).quads(),fromAt,toAt,bytes);
        // Here, because a copy has just shown that no render pass is open.
        if(replaced>=REPLACED_LIMIT){
            replaced=0;
            GpuProgress.send(gpu);
        }
    }

    @Override public void deleteBuffer(GlBuffer b){
        if(b.getActiveMapping()!=null)unmap(b.getActiveMapping());
        SodiumObjects.Stored s=SodiumObjects.stored(b);
        b.handle();
        b.invalidateHandle();
        if(s.memory()!=null)s.memory().close();
        s.memory(null);
    }

    // ---------------------------------------------------------------- mapping

    @Override public GlBufferMapping mapBuffer(GlBuffer b,long offset,long bytes,EnumBitField<GlBufferMapFlags> flags){
        GpuBuffer m=memory(b,offset,bytes);
        if(b.getActiveMapping()!=null)throw new IllegalStateException("the buffer is mapped already");
        boolean reads=flags.contains(GlBufferMapFlags.READ), writes=flags.contains(GlBufferMapFlags.WRITE),
                persistent=flags.contains(GlBufferMapFlags.PERSISTENT), byHand=flags.contains(GlBufferMapFlags.EXPLICIT_FLUSH),
                discards=flags.contains(GlBufferMapFlags.INVALIDATE_BUFFER)||flags.contains(GlBufferMapFlags.INVALIDATE_RANGE);
        if(!reads&&!writes)throw new IllegalStateException("mapped for neither reading nor writing");
        if(byHand&&!writes)throw new IllegalStateException("nothing to flush in a mapping for reading");
        if(reads&&discards)throw new IllegalStateException("a mapping for reading cannot discard the contents");
        if(bytes==0)throw new IllegalArgumentException("an empty mapping");
        if(b instanceof GlImmutableBuffer i){
            if(persistent&&!i.getFlags().contains(GlBufferStorageFlags.PERSISTENT))throw new IllegalStateException("the buffer was not made for a persistent mapping");
            if(reads&&!i.getFlags().contains(GlBufferStorageFlags.MAP_READ)||writes&&!i.getFlags().contains(GlBufferStorageFlags.MAP_WRITE))
                throw new IllegalStateException("the buffer was not made for being mapped like this");
        }else if(persistent)throw new IllegalStateException("only an immutable buffer can stay mapped");
        ByteBuffer view;
        if(persistent){
            view=encoder.mapBuffer(m.slice(offset,bytes),reads,writes).data();   // first, because it refuses inside a render pass
            if(writes)SodiumObjects.stored(b).quads().untracked();
            // As OpenGL does unless told not to: commands made before the mapping must not see what is written through it. Also
            // when the contents are given up, because this is the same memory and not a fresh piece.
            if(writes&&!flags.contains(GlBufferMapFlags.UNSYNCHRONIZED))GpuProgress.awaitUnused(gpu,m);
        }else{
            view=MemoryUtil.memAlloc(Math.toIntExact(bytes));
            // OpenGL keeps the bytes nobody writes, unless they were given up.
            if(!discards)try{
                read(m,offset,view);
            }catch(RuntimeException e){
                MemoryUtil.memFree(view);
                throw e;
            }
        }
        SodiumObjects.Mapping out=new SodiumObjects.Mapping(b,view,offset,persistent,writes,byHand);
        b.setActiveMapping(out);
        return out;
    }
    private static SodiumObjects.Mapping open(GlBufferMapping m){
        if(!(m instanceof SodiumObjects.Mapping own))throw new IllegalArgumentException("not a mapping of the Vulkan device");
        if(m.isDisposed())throw new IllegalStateException("the mapping is closed");
        return own;
    }
    private void store(SodiumObjects.Mapping m,int from,int bytes){
        GpuBuffer to=memory(m.getBufferObject(),m.offset+from,bytes);
        if(bytes==0)return;
        ByteBuffer data=m.getMemoryBuffer().duplicate().limit(from+bytes).position(from);
        encoder.writeToBuffer(to.slice(m.offset+from,bytes),data);
        SodiumObjects.stored(m.getBufferObject()).quads().written(m.offset+from,MemoryUtil.memAddress(data),bytes);
    }

    /** offset counts from the start of the mapping, as in OpenGL. */
    @Override public void flushMappedRange(GlBufferMapping mapping,int offset,int bytes){
        SodiumObjects.Mapping m=open(mapping);
        if(!m.flushedByHand)throw new IllegalStateException("the mapping is not flushed by hand");
        if(offset<0||bytes<0||offset>m.getMemoryBuffer().capacity()-bytes)throw new IllegalArgumentException(bytes+" bytes at "+offset+" are outside the mapping");
        // Persistent memory is coherent: the GPU sees it in every batch sent off later.
        if(!m.persistent)store(m,offset,bytes);
    }

    @Override public void unmap(GlBufferMapping mapping){
        SodiumObjects.Mapping m=open(mapping);
        if(!m.persistent){
            if(m.writes&&!m.flushedByHand)store(m,0,m.getMemoryBuffer().capacity());
            MemoryUtil.memFree(m.getMemoryBuffer());
        }
        m.getBufferObject().setActiveMapping(null);
        m.dispose();
    }

    /** What the buffer holds after everything recorded up to now. Waits for the GPU: for mappings that keep the contents, and checks. */
    void read(GlBuffer b,long offset,ByteBuffer to){read(memory(b,offset,to.remaining()),offset,to);}
    private void read(GpuBuffer from,long offset,ByteBuffer to){
        int bytes=to.remaining();
        try(GpuBuffer seen=gpu.createBuffer(()->"Sodium readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,bytes)){
            encoder.copyToBuffer(from.slice(offset,bytes),seen.slice());
            try(GpuBuffer.MappedView v=encoder.mapBuffer(seen,true,false)){MemoryUtil.memCopy(v.data(),to);}
        }
    }

    // ---------------------------------------------------------------- the rest

    @Override public GlFence createFence(){return new SodiumObjects.Fence(gpu);}
    /** Sodium's own does nothing either: the work goes off with the frame. */
    @Override public void flush(){}

    @Override public GlTessellation createTessellation(GlPrimitiveType primitive,TessellationBinding[] bindings){return new SodiumObjects.Tessellation(primitive,bindings);}
    @Override public void deleteTessellation(GlTessellation t){t.delete(this);}
    @Override public DrawCommandList beginTessellating(GlTessellation t){throw noDrawing();}
    // OpenGL's binding points. Only Sodium's OpenGL classes use them.
    @Override public void bindBuffer(GlBufferTarget target,GlBuffer b){throw noDrawing();}
    @Override public void bindVertexArray(GlVertexArray a){throw noDrawing();}
    @Override public void unbindVertexArray(){throw noDrawing();}
    @Override public void deleteVertexArray(GlVertexArray a){throw noDrawing();}
}
