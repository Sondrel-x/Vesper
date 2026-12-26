package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;

/**
 * How far a VulkanGpu has come, for code that needs many cheap fences (Sodium's staging buffer makes one per upload). The
 * game's own fence sends off the recorded work as soon as it is made; a mark only remembers a place in it. As with an OpenGL
 * fence that nobody flushed, a mark is not reached before the work is sent: at the latest with the frame, or by await.
 * Render thread only, outside render passes.
 */
public final class GpuProgress{
    private GpuProgress(){}

    /** A place after everything recorded up to now. With nothing recorded since the last batch, that is the end of that one. */
    public static long mark(VulkanGpu device){return device.gpu.last();}
    /** Whether the GPU is past the mark. Neither waits nor sends anything off. */
    public static boolean reached(VulkanGpu device,long mark){
        return mark<device.gpu.number()&&device.gpu.await(mark,0);
    }
    /** Sends off what is recorded if the mark is in it, and waits at most `ns`. True if the GPU is past the mark. */
    public static boolean await(VulkanGpu device,long mark,long ns){return device.gpu.await(mark,ns);}
    /**
     * Sends off what is recorded if it uses the buffer, and waits until the GPU neither reads nor writes it any more. For
     * writing into mapped memory without fences of one's own: mapBuffer does not wait for that. A buffer never used costs nothing.
     */
    public static void awaitUnused(VulkanGpu device,GpuBuffer buffer){
        long used=VulkanEncoder.buffer(device.gpu,buffer,0,"").used;
        if(!device.gpu.await(used,Long.MAX_VALUE))throw new IllegalStateException("the GPU still uses the buffer");
    }
    /** Sends off what is recorded, as glFlush does. */
    public static void send(VulkanGpu device){device.gpu.submit();}
}
