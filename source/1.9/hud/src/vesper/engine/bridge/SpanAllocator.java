package vesper.engine.bridge;

import java.util.Map;
import java.util.TreeMap;

/** First-fit sub-allocator over [0, capacity) in caller-chosen units; freed spans coalesce. Single-threaded. */
final class SpanAllocator {
    private final long capacity;
    private final TreeMap<Long,Long> free=new TreeMap<>(); // offset -> length
    private long used, peak;

    SpanAllocator(long capacity) {
        if (capacity<=0) throw new IllegalArgumentException("capacity "+capacity);
        this.capacity=capacity;
        free.put(0L,capacity);
    }

    /** Offset of a new span of `length` units, or -1 when no free span is large enough. */
    long allocate(long length) {
        if (length<=0) throw new IllegalArgumentException("length "+length);
        long at=-1, size=0;
        for (Map.Entry<Long,Long> e:free.entrySet()) {
            if (e.getValue()>=length) { at=e.getKey(); size=e.getValue(); break; }
        }
        if (at<0) return -1;
        free.remove(at);
        if (size>length) free.put(at+length,size-length);
        used+=length;
        peak=Math.max(peak,used);
        return at;
    }

    /** Returns a span; overlapping a free span (double free) or leaving [0, capacity) throws. */
    void release(long at, long length) {
        if (at<0||length<=0||at+length>capacity) throw new IllegalArgumentException("span "+at+"+"+length);
        Map.Entry<Long,Long> lower=free.floorEntry(at), higher=free.ceilingEntry(at);
        if (lower!=null&&lower.getKey()+lower.getValue()>at) throw new IllegalStateException("double free at "+at);
        if (higher!=null&&higher.getKey()<at+length) throw new IllegalStateException("overlapping free at "+at);
        long start=at, len=length;
        if (lower!=null&&lower.getKey()+lower.getValue()==at) { start=lower.getKey(); len+=lower.getValue(); free.remove(lower.getKey()); }
        if (higher!=null&&higher.getKey()==at+length) { len+=higher.getValue(); free.remove(higher.getKey()); }
        free.put(start,len);
        used-=length;
    }

    long capacity() { return capacity; }
    long used() { return used; }
    long peak() { return peak; }
    int fragments() { return free.size(); }
}
