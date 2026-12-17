package vesper.engine;

import com.google.gson.JsonObject;
import org.lwjgl.system.MemoryStack;

/**
 * renderstack: thread-checked MemoryStack lookup for Sodium's entity model renderer.
 *
 * Measured (FPS Boost, normal play, JFR): Sodium's EntityRenderer.renderCuboid calls MemoryStack.stackPush() once per
 * cuboid; its ThreadLocal lookup is ~1.7% of the render thread. LWJGL's stackGet() always returns the same stack for a
 * given thread, so remembering (thread, stack) and comparing Thread.currentThread() (an intrinsic) is exactly
 * equivalent. Any other thread simply replaces the remembered pair. Off by default until measured.
 */
public final class RenderStack {
    private RenderStack() {}
    private record Owned(Thread thread, MemoryStack stack) {}
    private static Owned last;
    static long fast, slow;

    public static MemoryStack push() {
        Thread t = Thread.currentThread();
        Owned o = last;
        if (o != null && o.thread == t) { fast++; return o.stack.push(); }
        slow++;
        MemoryStack s = MemoryStack.stackGet();
        last = new Owned(t, s);
        return s.push();
    }

    static void report(JsonObject entry) {
        entry.addProperty("fastPushes", fast);
        entry.addProperty("threadSwitches", slow);
    }
}
