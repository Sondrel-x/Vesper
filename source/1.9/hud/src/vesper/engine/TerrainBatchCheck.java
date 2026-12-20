package vesper.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class TerrainBatchCheck {
    private record Draw(boolean solid, Object pipe, int slot, Object vb, Object ib, Object type,
                        int base, int first, int count, Object uniform) {
        void submit(TerrainBatch plan, TerrainBatch.Sink sink) {
            plan.add(sink, solid, pipe, slot, vb, ib, type, base, first, count, uniform);
        }
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("terrain run mismatch");
    }

    private static void verify(List<Draw> source) {
        TerrainBatch p = new TerrainBatch();
        List<Draw> flat = new ArrayList<>();
        List<Integer> lengths = new ArrayList<>();
        TerrainBatch.Sink sink = (first, length) -> {
            check(first == flat.size() && length > 0 && length <= TerrainBatch.LIMIT);
            flat.addAll(source.subList(first, first + length));
            lengths.add(length);
        };
        for (Draw d : source) d.submit(p, sink);
        p.finish(sink);
        check(flat.equals(source));
        int groups = 0, runs = 0;
        for (int i = 0; i < source.size();) {
            Draw a = source.get(i);
            int n = 1;
            while (i + n < source.size() && n < 256 && usable(a)) {
                Draw b = source.get(i + n);
                if (!usable(b) || a.pipe != b.pipe || a.slot != b.slot || a.vb != b.vb
                        || a.ib != b.ib || a.type != b.type || a.uniform != b.uniform) break;
                n++;
            }
            check(lengths.get(runs++) == n);
            if (n > 1) groups++;
            i += n;
        }
        check(p.groups == groups && p.potential == source.size() - runs
                && p.rejected == Math.max(0, runs - 1));
    }

    private static boolean usable(Draw d) {
        return d.solid && d.uniform != null && d.ib != null && d.count > 0
                && (long)d.first + d.count <= Integer.MAX_VALUE;
    }

    static void run() {
        Random random = new Random(2047);
        Object x = new String("same"), y = new String("same");
        Draw a = new Draw(true, x, 0, x, x, x, 0, 0, 6, x);
        verify(List.of());
        verify(java.util.Collections.nCopies(1025, a));
        for (int pass = 0; pass < 100; pass++) {
            List<Draw> stream = new ArrayList<>();
            for (int i = 0; i < 500; i++) {
                int k = random.nextInt(25);
                stream.add(new Draw(k != 0, k == 1 ? y : x, k == 2 ? 1 : 0, k == 3 ? y : x,
                        k == 4 ? y : k == 5 ? null : x, k == 6 ? y : x, random.nextInt(1000),
                        k == 7 ? Integer.MAX_VALUE : i * 6, k == 8 ? 0 : 6,
                        k == 9 ? null : k == 10 ? y : x));
            }
            verify(stream);
        }
        TerrainBatch p = new TerrainBatch();
        TerrainBatch.Sink single = (first, length) -> check(first == 0 && length == 1);
        a.submit(p, single);
        p.reset(); // reload discards unfinished work
        a.submit(p, single);
        p.finish(single);
        a.submit(p, single);
        p.finish(single);
        check(p.groups == 0 && p.rejected == 0);
    }

    public static void main(String[] args) {
        run();
        System.out.println("TerrainBatchCheck passed");
    }
}
