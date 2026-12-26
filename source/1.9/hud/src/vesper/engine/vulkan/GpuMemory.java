package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.MEMORY_HOST_CACHED;
import static vesper.engine.vulkan.TerrainStructs.*;

import java.util.ArrayList;
import java.util.List;

/**
 * GpuContext's memory: which type of it an object gets, and small objects put together into blocks. Knows Vulkan's flags but
 * makes no call itself (Driver), so that GpuCheck can try layouts of memory this machine does not have.
 *
 * Buffers in memory the CPU can see are mapped whoever asked for the block first: on GPUs that share the CPU's memory the best
 * type for the GPU is often the one the CPU writes to as well, and both kinds of buffer end up in one block.
 */
final class GpuMemory{
    interface Driver{
        /** 0 = no more of this type. Throws only if the device is lost. */
        long allocate(long bytes,int type);
        /** The address of all of it, 0 if that is not possible. Throws only if the device is lost. */
        long map(long memory);
        void free(long memory);
    }
    /** GPU = only the GPU needs to see it. */
    enum Use{GPU,WRITE,READ}

    /** A piece of device memory; mapped = its address, 0 if the CPU cannot see it. */
    record Span(Block block,long offset,long bytes,long mapped){}
    static final class Block{
        long memory, mapped;
        int type;
        boolean image, shared;
        FreeSpace space;
    }

    static final long BLOCK=32L<<20, OWN=BLOCK/4;
    /** Types with other flags (lazily allocated, protected, AMD's uncached ones) may only be used for special things or after asking for a feature. */
    private static final int SEEN=MEMORY_HOST_VISIBLE|MEMORY_HOST_COHERENT, KNOWN=MEMORY_DEVICE_LOCAL|SEEN|MEMORY_HOST_CACHED;

    private final int[] types;
    private final Driver driver;
    private final List<Block> blocks=new ArrayList<>();
    long allocations;

    /** types: the flags of each of the device's memory types. */
    GpuMemory(int[] types,Driver driver){
        this.types=types.clone();
        this.driver=driver;
    }

    /** Every type that will do, the best first and otherwise in the driver's order. bits = the ones the object allows. */
    static List<Integer> order(int[] types,int bits,Use use){
        int needed=use==Use.GPU?0:SEEN, better=use==Use.GPU?MEMORY_DEVICE_LOCAL:use==Use.READ?MEMORY_HOST_CACHED:0;
        List<Integer> out=new ArrayList<>(), rest=new ArrayList<>();
        for(int i=0;i<Math.min(32,types.length);i++)
            if((bits>>>i&1)!=0&&(types[i]&needed)==needed&&(types[i]&~KNOWN)==0)((types[i]&better)==better?out:rest).add(i);
        out.addAll(rest);
        return out;
    }

    /** From the first type that has room. WRITE and READ are always mapped, GPU sometimes. */
    Span take(long bytes,long align,int bits,boolean image,Use use){
        boolean cpu=use!=Use.GPU, own=bytes>OWN;
        for(int type:order(types,bits,use)){
            if(!own)for(Block b:blocks){
                if(!b.shared||b.type!=type||b.image!=image||cpu&&b.mapped==0)continue;
                long at=b.space.take(bytes,align);
                if(at>=0)return span(b,at,bytes);
            }
            Block b=block(own?bytes:BLOCK,type,image,cpu);
            if(b==null)continue;
            b.shared=!own;
            blocks.add(b);
            return span(b,b.space.take(bytes,align),bytes);
        }
        throw new IllegalStateException("no Vulkan memory for "+bytes+" bytes");
    }
    private static Span span(Block b,long at,long bytes){return new Span(b,at,bytes,b.mapped==0?0:b.mapped+at);}

    private Block block(long bytes,int type,boolean image,boolean cpu){
        long memory=driver.allocate(bytes,type);
        if(memory==0)return null;
        Block b=new Block();
        b.memory=memory;
        b.type=type;
        b.image=image;
        b.space=new FreeSpace(bytes);
        // Not where the CPU would have to flush what it writes.
        if(!image&&(types[type]&SEEN)==SEEN)try{
            b.mapped=driver.map(memory);
        }catch(RuntimeException e){
            driver.free(memory);
            throw e;
        }
        if(cpu&&b.mapped==0){
            driver.free(memory);
            return null;
        }
        allocations++;
        return b;
    }

    /** A shared block stays for the next objects. */
    void give(Span s){
        s.block().space.give(s.offset(),s.bytes());
        if(s.block().shared||!s.block().space.empty())return;
        driver.free(s.block().memory);
        blocks.remove(s.block());
    }
    /** Everything, whether given back or not. */
    void close(){
        for(Block b:blocks)driver.free(b.memory);
        blocks.clear();
    }
}
