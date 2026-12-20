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

    private static void verify(List<Draw> source, int invalid, Integer... expected) {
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
        if (expected.length > 0) check(lengths.equals(List.of(expected)));
        long groups = lengths.stream().filter(n -> n > 1).count();
        check(p.groups == groups && p.potential == source.size() - lengths.size()
                && p.rejected == Math.max(0, lengths.size() - 1) && p.invalid == invalid);
    }
    static void run() {
        Random random = new Random(2047);
        Object x = new String("same"), y = new String("same");
        Draw a = new Draw(true, x, 0, x, x, x, 0, 0, 6, x);
        verify(List.of(), 0);
        verify(java.util.Collections.nCopies(1025, a), 0, 256, 256, 256, 256, 1);
        // Repeat each malformed draw so identical bad keys cannot silently coalesce.
        for (Draw bad : List.of(
                new Draw(false,x,0,x,x,x,0,0,6,x),
                new Draw(true,null,0,x,x,x,0,0,6,x),
                new Draw(true,x,-1,x,x,x,0,0,6,x),
                new Draw(true,x,0,null,x,x,0,0,6,x),
                new Draw(true,x,0,x,null,x,0,0,6,x),
                new Draw(true,x,0,x,x,null,0,0,6,x),
                new Draw(true,x,0,x,x,x,-1,0,6,x),
                new Draw(true,x,0,x,x,x,0,-1,6,x),
                new Draw(true,x,0,x,x,x,0,0,0,x),
                new Draw(true,x,0,x,x,x,0,0,-1,x),
                new Draw(true,x,0,x,x,x,0,Integer.MAX_VALUE-5,6,x),
                new Draw(true,x,0,x,x,x,0,0,6,null)))
            verify(List.of(a,a,bad,bad,a,a), 2, 2,1,1,2);
        verify(List.of(a,new Draw(true,x,0,x,x,x,1,Integer.MAX_VALUE-6,6,x)), 0, 2);
        for (Draw other : List.of(
                new Draw(true,y,0,x,x,x,0,0,6,x),
                new Draw(true,x,1,x,x,x,0,0,6,x),
                new Draw(true,x,0,y,x,x,0,0,6,x),
                new Draw(true,x,0,x,y,x,0,0,6,x),
                new Draw(true,x,0,x,x,y,0,0,6,x),
                new Draw(true,x,0,x,x,x,0,0,6,y)))
            verify(List.of(a,other,other,a), 0, 1,2,1);
        for (int pass = 0; pass < 100; pass++) {
            int invalid = 0;
            List<Draw> stream = new ArrayList<>();
            for (int i = 0; i < 500; i++) {
                int k = random.nextInt(25);
                if (k == 0 || k == 5 || k == 7 || k == 8 || k == 9) invalid++;
                stream.add(new Draw(k != 0, k == 1 ? y : x, k == 2 ? 1 : 0, k == 3 ? y : x,
                        k == 4 ? y : k == 5 ? null : x, k == 6 ? y : x, random.nextInt(1000),
                        k == 7 ? Integer.MAX_VALUE : i * 6, k == 8 ? 0 : 6,
                        k == 9 ? null : k == 10 ? y : x));
            }
            verify(stream, invalid);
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
