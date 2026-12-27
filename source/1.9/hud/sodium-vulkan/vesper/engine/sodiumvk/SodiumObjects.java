package vesper.engine.sodiumvk;

import com.mojang.blaze3d.buffers.GpuBuffer;
import java.nio.ByteBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapping;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferStorageFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlImmutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.functions.BufferStorageFunctions;
import net.caffeinemc.mods.sodium.client.gl.functions.DeviceFunctions;
import net.caffeinemc.mods.sodium.client.gl.sync.GlFence;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlPrimitiveType;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlTessellation;
import net.caffeinemc.mods.sodium.client.gl.tessellation.TessellationBinding;
import net.caffeinemc.mods.sodium.client.gl.util.EnumBitField;
import vesper.engine.vulkan.GpuProgress;
import vesper.engine.vulkan.QuadIndices;
import vesper.engine.vulkan.VulkanGpu;

/**
 * What Sodium holds in its hands, without OpenGL behind it. Its buffer classes make an OpenGL buffer in their constructor, and
 * DeviceFunctions asks for OpenGL's capabilities there. So subclasses of them are made without running a constructor; every
 * field they would have set is either set here or not read any more. That saves a mixin for each.
 */
final class SodiumObjects{
    private SodiumObjects(){}

    private static final sun.misc.Unsafe UNSAFE;
    static{
        try{
            var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            UNSAFE=(sun.misc.Unsafe)f.get(null);
        }catch(ReflectiveOperationException e){
            throw new ExceptionInInitializerError(e);
        }
    }
    private static <T> T unbuilt(Class<T> c){
        try{return c.cast(UNSAFE.allocateInstance(c));}catch(InstantiationException e){throw new IllegalStateException(e);}
    }
    private static AssertionError never(){return new AssertionError("made without its constructor");}

    /** Sodium compares and prints handles; these are only numbers. Render thread only. */
    private static int handles;

    /** A buffer of Sodium with its Vulkan memory; null while it has none (size 0). */
    interface Stored{
        GpuBuffer memory();
        /** What SodiumCommands knows of the indices in that memory; null without memory. */
        QuadIndices quads();
        void memory(GpuBuffer b);
    }
    static Stored stored(GlBuffer b){
        if(b instanceof Stored s)return s;
        throw new IllegalArgumentException("not a buffer of the Vulkan device: "+b);
    }

    static final class Mutable extends GlMutableBuffer implements Stored{
        boolean receivedUpload;
        private GpuBuffer memory;
        private QuadIndices quads;
        private Mutable(){throw never();}
        static Mutable make(){
            Mutable b=unbuilt(Mutable.class);
            b.setHandle(++handles);
            return b;
        }
        @Override public GpuBuffer memory(){return memory;}
        @Override public QuadIndices quads(){return quads;}
        @Override public void memory(GpuBuffer b){
            receivedUpload=false;
            memory=b;
            quads=b==null?null:new QuadIndices(b);
        }
    }

    static final class Immutable extends GlImmutableBuffer implements Stored{
        private GpuBuffer memory;
        private QuadIndices quads;
        private EnumBitField<GlBufferStorageFlags> allowed;
        private Immutable(){super(null);throw never();}
        static Immutable make(EnumBitField<GlBufferStorageFlags> flags,GpuBuffer memory){
            Immutable b=unbuilt(Immutable.class);
            b.setHandle(++handles);
            b.allowed=flags;
            b.memory(memory);
            return b;
        }
        @Override public EnumBitField<GlBufferStorageFlags> getFlags(){return allowed;}
        @Override public GpuBuffer memory(){return memory;}
        @Override public QuadIndices quads(){return quads;}
        @Override public void memory(GpuBuffer b){
            memory=b;
            quads=b==null?null:new QuadIndices(b);
        }
    }

    /**
     * persistent: the bytes are the GPU's own memory. Otherwise they are a copy in ordinary memory, which goes to the buffer
     * when it is flushed or unmapped, in its turn among the other commands.
     */
    static final class Mapping extends GlBufferMapping{
        final long offset;
        final boolean persistent, writes, flushedByHand;
        Mapping(GlBuffer of,ByteBuffer bytes,long offset,boolean persistent,boolean writes,boolean flushedByHand){
            super(of,bytes);
            this.offset=offset;
            this.persistent=persistent;
            this.writes=writes;
            this.flushedByHand=flushedByHand;
        }
    }

    static final class Fence extends GlFence{
        private final VulkanGpu gpu;
        private final long mark;
        private boolean gone;
        Fence(VulkanGpu gpu){
            super(0);
            this.gpu=gpu;
            mark=GpuProgress.mark(gpu);
        }
        private void usable(){if(gone)throw new IllegalStateException("the fence is deleted");}
        @Override public boolean isCompleted(){
            usable();
            return GpuProgress.reached(gpu,mark);
        }
        @Override public void sync(){sync(Long.MAX_VALUE);}
        /**
         * Returns nothing, so whoever calls it goes on to use or free what the GPU was using. A wait that has run out is therefore no reason
         * to return: it goes on until the GPU is done. If that never comes, GpuContext ends the wait with VkLost.
         */
        @Override public void sync(long ns){
            usable();
            if(!GpuProgress.await(gpu,mark,ns)&&!GpuProgress.await(gpu,mark,Long.MAX_VALUE))throw new IllegalStateException("the GPU has not reached the fence");
        }
        @Override public void delete(){gone=true;}
    }

    static final class Functions extends DeviceFunctions{
        private BufferStorageFunctions storage;
        private Functions(){super(null);throw never();}
        static Functions make(BufferStorageFunctions storage){
            Functions f=unbuilt(Functions.class);
            f.storage=storage;
            return f;
        }
        @Override public BufferStorageFunctions getBufferStorageFunctions(){return storage;}
    }

    /** Which buffers a region is drawn from. Sodium keeps and deletes it. SodiumTerrain asks the region for its buffers instead. */
    static final class Tessellation implements GlTessellation{
        final GlPrimitiveType primitive;
        final TessellationBinding[] bindings;
        Tessellation(GlPrimitiveType primitive,TessellationBinding[] bindings){
            this.primitive=primitive;
            this.bindings=bindings.clone();
        }
        @Override public GlPrimitiveType getPrimitiveType(){return primitive;}
        @Override public void delete(CommandList commands){}
        @Override public void bind(CommandList commands){throw SodiumCommands.noDrawing();}
        @Override public void unbind(CommandList commands){throw SodiumCommands.noDrawing();}
    }
}
