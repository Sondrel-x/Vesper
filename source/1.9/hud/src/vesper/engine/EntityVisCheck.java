package vesper.engine;

import java.util.Map;

/** Pure checks for the entityvis cache: valid only for the exact table instance it came from. */
final class EntityVisCheck {
    private EntityVisCheck() {}
    static final class Fake implements EntityVis.Slot {
        EntityVis.Entry e;
        public EntityVis.Entry vesper$renderer() { return e; }
        public void vesper$renderer(EntityVis.Entry entry) { e = entry; }
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("entityvis: " + what); }
    static void run() {
        Map<String,String> a = Map.of("cow", "A"), b = Map.of("cow", "A");
        Fake f = new Fake();
        check(EntityVis.lookup(f, a) == null, "empty cache misses");
        EntityVis.store(f, a, "rendererA");
        check("rendererA".equals(EntityVis.lookup(f, a)), "same table hits");
        check(EntityVis.lookup(f, b) == null, "equal but new table (reload) misses");
        EntityVis.store(f, b, "rendererB");
        check("rendererB".equals(EntityVis.lookup(f, b)) && EntityVis.lookup(f, a) == null, "reload replaces entry");
        EntityVis.store(f, b, null);
        check("rendererB".equals(EntityVis.lookup(f, b)), "null renderer never cached");
        check(EntityVis.lookup(new Object(), a) == null, "non-slot objects fall through");
        System.out.println("Vesper entity renderer cache verified.");
    }
}
