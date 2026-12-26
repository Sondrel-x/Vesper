package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.lwjgl.system.MemoryUtil;

/**
 * What is known about the indices in one buffer, so that a draw can be bounded without reading the buffer back. Whoever writes to the
 * buffer says so here with the bytes it writes, while they are still in ordinary memory; copies between buffers carry the knowledge along.
 *
 * Known are only runs of 32-bit indices in which every six belong to one quad of four vertices. Whatever writes indices for terrain makes
 * such runs. Nobody has to say what a buffer is for: other data fails at its first six numbers and costs no more than that. Data that
 * looks like indices by chance does no harm, because it is known as what it is.
 *
 * Everything not known is refused when it is drawn (reach() is -1).
 */
public final class QuadIndices{
    private static final int GROUP=6, BYTES=4*GROUP;
    /** `count` quads from index number `first` on. quads: which one each group of six draws; null = the k-th draws quad k. */
    private record Piece(long first,int count,int[] quads){
        long end(){return first+(long)GROUP*count;}
    }

    /** The buffer this is about. */
    final GpuBuffer of;
    /** By first index; they never overlap. Null until there is one: most buffers hold no indices. */
    private TreeMap<Long,Piece> pieces;
    /** The piece asked for last. */
    private Piece recent;
    /** Answers for parts of pieces, until anything is written. */
    private Long2LongOpenHashMap answers;
    private boolean untracked;

    public QuadIndices(GpuBuffer of){this.of=of;}

    /** From now on it can be written without anybody saying so (memory that stays mapped): nothing is known, for good. */
    public void untracked(){
        untracked=true;
        forget(0,Long.MAX_VALUE);
    }

    /** These bytes, in ordinary memory at `from`, are now in the buffer. */
    public void written(long offset,long from,long bytes){
        forget(offset,bytes);
        if(untracked||offset%4!=0||bytes%BYTES!=0||bytes==0||bytes/BYTES>Integer.MAX_VALUE)return;
        Piece p=read(offset/4,from,(int)(bytes/BYTES));
        if(p!=null)put(p);
    }
    private static Piece read(long first,long from,int count){
        int[] quads=null;
        for(int k=0;k<count;k++){
            long at=from+(long)BYTES*k;
            int quad=MemoryUtil.memGetInt(at)>>>2;
            for(int i=1;i<GROUP;i++)if(MemoryUtil.memGetInt(at+4L*i)>>>2!=quad)return null;
            if(quads==null){
                if(quad==k)continue;
                quads=new int[count];
                for(int i=0;i<k;i++)quads[i]=i;
            }
            quads[k]=quad;
        }
        return new Piece(first,count,quads);
    }

    /** `bytes` were copied by the GPU, in the order of the calls. Source and target may be the same buffer. */
    public void copied(QuadIndices from,long fromAt,long toAt,long bytes){
        List<Piece> moved=new ArrayList<>();
        if(!untracked&&from.pieces!=null&&(toAt-fromAt)%4==0)
            for(Piece p:from.pieces.tailMap((fromAt+3)/4,true).values()){
                if(4*p.end()>fromAt+bytes)break;
                moved.add(new Piece(p.first()+(toAt-fromAt)/4,p.count(),p.quads()));
            }
        forget(toAt,bytes);
        moved.forEach(this::put);
    }

    private void put(Piece p){
        if(pieces==null)pieces=new TreeMap<>();
        pieces.put(p.first(),p);
    }
    /** A piece that is hit goes as a whole: what is left of it can only be drawn if it is written again. */
    private void forget(long offset,long bytes){
        if(pieces==null||pieces.isEmpty()||bytes<=0)return;
        recent=null;
        answers=null;
        long end=bytes>Long.MAX_VALUE-offset?Long.MAX_VALUE:offset+bytes;
        for(Map.Entry<Long,Piece> e;(e=pieces.lowerEntry((end-1)/4+1))!=null&&4*e.getValue().end()>offset;)pieces.remove(e.getKey());
    }

    /**
     * How many vertices from the first one these indices can reach: the highest of them, rounded up to its whole quad. -1 if they are not
     * known. The first question about a part of sorted indices looks at each of its quads, the same question again does not.
     */
    public long reach(int first,int count){
        if(first<0||count<0||count%GROUP!=0)return -1;
        if(count==0)return 0;
        Piece p=recent;
        if(p==null||first<p.first()||first>=p.end()){
            Map.Entry<Long,Piece> e=pieces==null?null:pieces.floorEntry((long)first);
            if(e==null)return -1;
            recent=p=e.getValue();
        }
        long skipped=first-p.first();
        if(skipped%GROUP!=0||(long)first+count>p.end())return -1;
        int from=(int)(skipped/GROUP), n=count/GROUP;
        if(p.quads()==null)return 4L*(from+(long)n);
        long key=(long)first<<32|count;
        if(answers==null){
            answers=new Long2LongOpenHashMap();
            answers.defaultReturnValue(-1);
        }
        long known=answers.get(key);
        if(known>=0)return known;
        int highest=0;
        for(int k=from;k<from+n;k++)highest=Math.max(highest,p.quads()[k]);
        long out=4L*(highest+1L);
        answers.put(key,out);
        return out;
    }
}
