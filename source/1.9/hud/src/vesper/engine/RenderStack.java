package vesper.engine;

import com.google.gson.JsonObject;
import org.lwjgl.system.MemoryStack;

/**
 * renderstack: thread-checked MemoryStack lookup for Sodium's entity model renderer.
 *
 * Measured (FPS Boost, normal play, JFR): Sodium's EntityRenderer.renderCuboid calls MemoryStack.stackPush() once per
 * cuboid; its ThreadLocal lookup is ~1.7% of the render thread. LWJGL's stackGet() always returns the same stack for a
 * given thread, so remembering (thread, stack) and comparing Thread.currentThread() (an intrinsic) is exactly
 * equivalent. Any other thread simply replaces the remembered pair. On by default with Sodium (AutoRules); there are
 * no conclusive results yet for its effect.
 */
public final class RenderStack {
    private RenderStack() {}
    private record Owned(Thread thread, MemoryStack stack) {}
    private static Owned last;
    static long fast, slow;

    public static MemoryStack push() {
        if (failed) return MemoryStack.stackPush();
        try {
            Thread t = Thread.currentThread();
            Owned o = last;
            if (o != null && o.thread == t) { fast++; return o.stack.push(); }
            slow++;
            MemoryStack s = MemoryStack.stackGet();
            last = new Owned(t, s);
            return s.push();
        } catch (RuntimeException | LinkageError e) {
            // push() is the last step of each path, so nothing was pushed yet.
            ModuleGuard.fail("renderstack", "stack lookup failed", e);
            return MemoryStack.stackPush();
        }
    }

    private static volatile boolean failed;
    static void stop() { failed = true; last = null; }
    static void corruptForCheck() { last = new Owned(Thread.currentThread(), null); }

    static void report(JsonObject entry) {
        entry.addProperty("fastPushes", fast);
        entry.addProperty("threadSwitches", slow);
    }
}
