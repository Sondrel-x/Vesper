package vesper.engine.vulkan;

/** Shows finished Vulkan frames in the game's window (GlShare live, a fake in the unit check). Render thread only. */
public interface GlOutput{
    /** Copies the newest finished frame over `target` (a framebuffer of this size); false = nothing to show yet. */
    boolean show(int target,OutputMode mode,int width,int height);
    /**
     * Draws the frame Vulkan has just finished into the game's colour and depth textures (both of this size): only where
     * it has terrain, and only where that is not behind what is already there. False = there is no new frame of exactly
     * this size, nothing was drawn. alone: the game will not draw the same terrain again, so the depth is used as it is
     * instead of a little nearer.
     */
    boolean compose(int color,int depth,int width,int height,boolean alone);
    void close();
}
