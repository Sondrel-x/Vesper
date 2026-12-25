package vesper.engine.vulkan;

/**
 * How far a VulkanGpu has come, for code that needs many cheap fences (Sodium's staging buffer makes one per upload). The
 * game's own fence sends off the recorded work as soon as it is made; a mark only remembers a place in it. As with an OpenGL
 * fence that nobody flushed, a mark is not reached before the work is sent: at the latest with the frame, or by await.
 * Render thread only, outside render passes.
 */
public final class GpuProgress{
    private GpuProgress(){}

    /** A place after everything recorded up to now. */
    public static long mark(VulkanGpu device){return device.gpu.number();}
    /** Whether the GPU is past the mark. Neither waits nor sends anything off. */
    public static boolean reached(VulkanGpu device,long mark){
        return mark<device.gpu.number()&&device.gpu.await(mark,0);
    }
    /** Sends off what is recorded if the mark is in it, and waits at most `ns`. True if the GPU is past the mark. */
    public static boolean await(VulkanGpu device,long mark,long ns){
        // With nothing recorded since the last batch, that one is all there is to wait for.
        long last=mark>=device.gpu.number()?device.gpu.submit():mark;
        return device.gpu.await(Math.min(mark,last),ns);
    }
    /** Sends off what is recorded, as glFlush does. */
    public static void send(VulkanGpu device){device.gpu.submit();}
}
