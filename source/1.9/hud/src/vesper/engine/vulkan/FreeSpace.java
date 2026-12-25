package vesper.engine.vulkan;

import java.util.Map;
import java.util.TreeMap;

/** Which parts of one block of memory are free: first fit, neighbours merged when given back. Plain numbers, no Vulkan. */
final class FreeSpace{
    final long bytes;
    /** Offset to length; never empty parts, never two that touch. */
    private final TreeMap<Long,Long> free=new TreeMap<>();

    FreeSpace(long bytes){
        if(bytes<=0)throw new IllegalArgumentException("size "+bytes);
        this.bytes=bytes;
        free.put(0L,bytes);
    }

    /** The offset of `want` free bytes at a multiple of `align`, or -1. */
    long take(long want,long align){
        if(want<=0||align<=0)throw new IllegalArgumentException(want+" bytes, alignment "+align);
        for(Map.Entry<Long,Long> e:free.entrySet()){
            long from=e.getKey(), end=from+e.getValue(), at=(from+align-1)/align*align;
            if(at+want>end)continue;
            free.remove(from);
            if(at>from)free.put(from,at-from);
            if(at+want<end)free.put(at+want,end-at-want);
            return at;
        }
        return -1;
    }

    void give(long at,long length){
        Map.Entry<Long,Long> before=free.floorEntry(at), after=free.ceilingEntry(at);
        if(at<0||length<=0||at+length>bytes||before!=null&&before.getKey()+before.getValue()>at||after!=null&&after.getKey()<at+length)
            throw new IllegalStateException("not in use: "+length+" bytes at "+at);
        long from=at, end=at+length;
        if(before!=null&&before.getKey()+before.getValue()==at){from=before.getKey();free.remove(from);}
        if(after!=null&&after.getKey()==end){end+=after.getValue();free.remove(after.getKey());}
        free.put(from,end-from);
    }

    boolean empty(){return free.size()==1&&free.firstEntry().getValue()==bytes;}
    int parts(){return free.size();}
}
