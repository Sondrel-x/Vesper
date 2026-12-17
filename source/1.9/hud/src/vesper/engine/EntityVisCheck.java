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
        // renderstack: the remembered stack is always the calling thread's own stack.
        var main = RenderStack.push(); var again = RenderStack.push();
        check(main == again, "same thread, same stack");
        again.pop(); main.pop();
        Object[] other = new Object[1];
        Thread t = new Thread(() -> { var s = RenderStack.push(); other[0] = s; s.pop(); });
        t.start();
        try { t.join(); } catch (InterruptedException e) { throw new AssertionError(e); }
        check(other[0] != main && other[0] == org.lwjgl.system.MemoryStack.stackGet() == false, "other thread gets its own stack");
        var back = RenderStack.push(); check(back == org.lwjgl.system.MemoryStack.stackGet(), "switching back returns this thread's stack"); back.pop();
        System.out.println("Vesper entity renderer cache + render stack verified.");
    }
}
