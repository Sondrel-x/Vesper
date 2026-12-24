package vesper.engine.vulkan;

/** Shows finished Vulkan frames in the game's window (GlShare live, a fake in the unit check). Render thread only. */
public interface GlOutput{
    /** Copies the newest finished frame over `target` (a framebuffer of this size); false = nothing to show yet. */
    boolean show(int target,OutputMode mode,int width,int height);
    void close();
}
