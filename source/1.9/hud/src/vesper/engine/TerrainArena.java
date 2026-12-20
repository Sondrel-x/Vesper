package vesper.engine;

import java.util.*;

/**
 * Render-thread metadata for one pair of adapter-owned buffers. All sizes and offsets
 * are bytes. Reserve a new pair before replacing a region, upload only its payload,
 * then swap the mapping and retire the old handle after its last recorded use.
 * Empty means keep the old mapping or use vanilla. Retire abandoned uploads too.
 *
 * Use one nonnegative submission timeline across worlds (zero means unused).
 * Poll the backend and pass only a contiguous completed prefix to complete().
 * On world change discard mappings and reset with an upper bound on all old uses.
 * Without reliable completion tracking, bypass this arena entirely.
 */
final class TerrainArena {
    record Range(long offset, long bytes) {}
    record Handle(long generation, Range vertices, Range indices) {}
    private record Pending(long serial, Handle handle) {}

    private final Thread owner = Thread.currentThread();
    private final Pool vertices, indices;
    // Identity also rejects foreign arenas and reconstructed handles.
    private final Set<Handle> live = Collections.newSetFromMap(new IdentityHashMap<>());
    private final PriorityQueue<Pending> pending =
            new PriorityQueue<>(Comparator.comparingLong(Pending::serial));
    private long generation, completed;

    TerrainArena(long vertexCapacity, long vertexAlignment, long indexCapacity, long indexAlignment) {
        vertices = new Pool(vertexCapacity, vertexAlignment);
        indices = new Pool(indexCapacity, indexAlignment);
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException("TerrainArena accessed outside its creating thread");
    }

    Optional<Handle> allocate(long vertexBytes, long indexBytes) {
        checkOwner();
        if (generation == Long.MAX_VALUE) return Optional.empty();
        Range v = vertices.find(vertexBytes);
        if (v == null) return Optional.empty();
        Range i = indices.find(indexBytes);
        if (i == null) return Optional.empty();
        vertices.take(v);
        indices.take(i);
        Handle h = new Handle(++generation, v, i);
        live.add(h);
        return Optional.of(h);
    }

    boolean isLive(Handle h) {
        checkOwner();
        return live.contains(h);
    }

    boolean retire(Handle h, long lastUse) {
        checkOwner();
        if (lastUse < 0 || !live.remove(h)) return false;
        defer(h, lastUse);
        return true;
    }

    boolean reset(long lastUse) {
        checkOwner();
        if (lastUse < 0) return false;
        for (Handle h : live) defer(h, lastUse);
        live.clear();
        return true;
    }

    /** All submissions through serial must be finished, even if fences signal out of order. */
    void complete(long serial) {
        checkOwner();
        if (serial <= completed) return;
        completed = serial;
        while (!pending.isEmpty() && pending.peek().serial <= completed)
            release(pending.remove().handle);
    }

    private void defer(Handle h, long serial) {
        if (serial <= completed) release(h);
        else pending.add(new Pending(serial, h));
    }

    private void release(Handle h) {
        vertices.release(h.vertices);
        indices.release(h.indices);
    }

    private static final class Pool {
        // Disjoint, maximally merged [start,end) intervals. Only starts need alignment.
        private final TreeMap<Long, Long> free = new TreeMap<>();
        private final long capacity, alignment;

        Pool(long capacity, long alignment) {
            if (capacity < 0 || alignment <= 0) throw new IllegalArgumentException();
            this.capacity = capacity;
            this.alignment = alignment;
            if (capacity > 0) free.put(0L, capacity);
        }

        Range find(long bytes) {
            if (bytes <= 0) return null;
            for (var interval : free.entrySet()) {
                long start = interval.getKey();
                long remaining = interval.getValue() - start;
                if (bytes <= remaining) return new Range(start, bytes);
            }
            return null;
        }

        void take(Range r) {
            long end = free.remove(r.offset);
            long next = reservedEnd(r);
            if (next < end) free.put(next, end);
        }

        // Absorb unusable padding so it never becomes a separate free interval.
        private long reservedEnd(Range r) {
            long end = r.offset + r.bytes;
            long padding = (alignment - end % alignment) % alignment;
            return end + Math.min(padding, capacity - end);
        }

        void release(Range r) {
            long start = r.offset, end = reservedEnd(r);
            var left = free.lowerEntry(start);
            if (left != null && left.getValue() == start) {
                start = left.getKey();
                free.remove(start);
            }
            Long right = free.remove(end);
            free.put(start, right == null ? end : right);
        }
    }
}
