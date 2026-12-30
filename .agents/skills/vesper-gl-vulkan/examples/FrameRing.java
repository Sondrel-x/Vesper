import java.util.ArrayDeque;
import java.util.OptionalLong;

/**
 * Space in one persistent upload buffer, shared by the frames in flight. CPU side bookkeeping only, for OpenGL or Vulkan:
 * the caller owns the buffer, and says which frame the GPU has finished (glClientWaitSync / vkGetFenceStatus).
 * A full ring returns empty. The caller then waits, grows the buffer, or skips; it never writes over data in use.
 * Run: java -ea FrameRing.java
 */
public final class FrameRing {
    private record Frame(long id, long bytes) {}
    private final long capacity;
    private final ArrayDeque<Frame> inFlight = new ArrayDeque<>();
    private long head, used, frameBytes, frameId = 1;

    public FrameRing(long capacity) { this.capacity = capacity; }

    /** Byte offset for this data. align: a power of two, e.g. the device's uniform buffer offset alignment. */
    public OptionalLong allocate(long size, long align) {
        if (size <= 0 || align <= 0 || (align & (align - 1)) != 0) throw new IllegalArgumentException(size + " / " + align);
        long offset = (head + align - 1) & -align, skipped = offset - head;
        if (offset + size > capacity) { offset = 0; skipped = capacity - head; } // no allocation is split over the end
        if (size > capacity || used + skipped + size > capacity) return OptionalLong.empty();
        head = offset + size == capacity ? 0 : offset + size;
        used += skipped + size;
        frameBytes += skipped + size;
        return OptionalLong.of(offset);
    }

    /** After submitting: returns the id to attach to this frame's fence. */
    public long endFrame() {
        inFlight.add(new Frame(frameId, frameBytes));
        frameBytes = 0;
        return frameId++;
    }

    /** The GPU has finished this frame and all before it. */
    public void finished(long id) {
        while (!inFlight.isEmpty() && inFlight.peek().id() <= id) used -= inFlight.poll().bytes();
    }
    public long used() { return used; }

    public static void main(String[] args) {
        var ring = new FrameRing(1024);
        assert ring.allocate(100, 256).getAsLong() == 0 && ring.allocate(100, 256).getAsLong() == 256;
        assert ring.allocate(2000, 4).isEmpty();
        long first = ring.endFrame();
        assert ring.allocate(500, 256).getAsLong() == 512 && ring.allocate(100, 4).isEmpty() : "frame 1 is still in use";
        ring.finished(first);
        assert ring.allocate(100, 4).getAsLong() == 0;
        // Random use: ranges of unfinished frames never overlap.
        var random = new java.util.Random(7);
        var big = new FrameRing(4096);
        var live = new ArrayDeque<java.util.List<long[]>>();
        long oldest = 1; int full = 0;
        for (int f = 0; f < 20_000; f++) {
            var mine = new java.util.ArrayList<long[]>();
            live.add(mine);
            for (int n = random.nextInt(6); n > 0; n--) {
                long size = 1 + random.nextInt(500);
                var at = big.allocate(size, 1L << random.nextInt(9));
                if (at.isEmpty()) { full++; continue; }
                long a = at.getAsLong();
                assert a >= 0 && a + size <= 4096;
                for (var frame : live) for (var r : frame) assert a + size <= r[0] || r[1] <= a : "overlap";
                mine.add(new long[]{a, a + size});
            }
            big.endFrame();
            while (live.size() > 2 || !live.isEmpty() && random.nextInt(4) == 0) { live.poll(); big.finished(oldest++); }
        }
        big.finished(Long.MAX_VALUE);
        assert full > 0 && big.used() == 0;
        System.out.println("FrameRing verified.");
    }
}
