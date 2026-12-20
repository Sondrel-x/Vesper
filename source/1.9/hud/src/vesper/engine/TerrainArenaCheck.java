package vesper.engine;

import java.util.*;
import vesper.engine.TerrainArena.Handle;
import vesper.engine.TerrainArena.Range;

final class TerrainArenaCheck {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        run();
        System.out.println("TerrainArenaCheck OK");
    }

    static void run() {
        checkOwner();
        long max = Long.MAX_VALUE;
        TerrainArena huge = new TerrainArena(max, 8, max, 3);
        check(huge.allocate(-1, 1).isEmpty() && huge.allocate(1, 0).isEmpty());
        Handle first = huge.allocate(max - 2, max - 1).orElseThrow();
        check(huge.allocate(1, 1).isEmpty());
        check(!huge.reset(-1) && !huge.retire(first, -1) && huge.isLive(first));
        check(huge.retire(first, max));
        huge.complete(max - 1);
        check(huge.allocate(max, max).isEmpty());
        huge.complete(max);
        huge.allocate(max, max).orElseThrow();

        TerrainArena a = new TerrainArena(12, 4, 12, 4);
        Handle left = a.allocate(4, 4).orElseThrow();
        Handle middle = a.allocate(4, 4).orElseThrow();
        Handle right = a.allocate(4, 4).orElseThrow();
        check(a.retire(left, 5) && a.retire(right, 2));
        a.complete(2);
        Handle last = a.allocate(4, 4).orElseThrow();
        check(last.vertices().offset() == 8 && !a.retire(right, 0));
        check(a.retire(last, 0));
        a.complete(5);
        check(a.allocate(8, 8).isEmpty());
        check(a.retire(middle, 0));
        a.allocate(12, 12).orElseThrow();

        for (int seed = 0; seed < 16; seed++) simulate(seed);
    }

    private static void checkOwner() {
        TerrainArena arena = new TerrainArena(1, 1, 1, 1);
        Handle h = arena.allocate(1, 1).orElseThrow();
        var probe = new java.util.concurrent.FutureTask<Boolean>(() -> {
            try {
                arena.retire(h, 0);
                return false;
            } catch (IllegalStateException expected) {
                return true;
            }
        });
        new Thread(probe).start();
        try {
            check(probe.get() && arena.isLive(h));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new AssertionError(e);
        }
    }

    // Each payload byte stores its final submission, or MAX while mapped.
    private static int find(long[] model, int alignment, int size, long completed) {
        outer: for (int p = 0; p <= model.length - size; p += alignment) {
            for (int j = p; j < p + size; j++)
                if (model[j] > completed) continue outer;
            return p;
        }
        return -1;
    }

    private static void mark(long[] model, Range range, long serial) {
        Arrays.fill(model, (int) range.offset(), (int) (range.offset() + range.bytes()), serial);
    }

    private static void simulate(int seed) {
        Random random = new Random(seed);
        long[] v = new long[97], i = new long[53];
        TerrainArena arena = new TerrainArena(v.length, 7, i.length, 4);
        Handle[] regions = new Handle[8];
        long completed = 0, generation = 0;
        for (int frame = 1; frame <= 5000; frame++) {
            completed = Math.max(completed, frame - 1 - random.nextInt(12));
            arena.complete(completed);
            arena.complete(completed - 1);
            if (frame % 103 == 0) {
                check(arena.reset(frame));
                for (Handle h : regions) {
                    if (h == null) continue;
                    check(!arena.isLive(h) && !arena.retire(h, 0));
                    mark(v, h.vertices(), frame);
                    mark(i, h.indices(), frame);
                }
                Arrays.fill(regions, null);
            }
            int slot = random.nextInt(regions.length);
            Handle old = regions[slot];
            if (old != null) check(arena.isLive(old));
            if (random.nextInt(5) != 0) {
                int vb = 1 + random.nextInt(23), ib = 1 + random.nextInt(13);
                int x = find(v, 7, vb, completed), y = find(i, 4, ib, completed);
                var result = arena.allocate(vb, ib);
                check(result.isPresent() == (x >= 0 && y >= 0));
                if (result.isEmpty()) continue;
                Handle h = result.get();
                check(h.generation() > generation && arena.isLive(h));
                generation = h.generation();
                check(h.vertices().equals(new Range(x, vb)) && h.indices().equals(new Range(y, ib)));
                mark(v, h.vertices(), Long.MAX_VALUE);
                mark(i, h.indices(), Long.MAX_VALUE);
                regions[slot] = h;
            } else {
                regions[slot] = null;
            }
            if (old != null) {
                check(arena.retire(old, frame) && !arena.retire(old, 0));
                mark(v, old.vertices(), frame);
                mark(i, old.indices(), frame);
            }
        }
        check(arena.reset(5001));
        arena.complete(5001);
        arena.allocate(v.length, i.length).orElseThrow();
    }
}
