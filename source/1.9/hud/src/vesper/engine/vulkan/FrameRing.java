package vesper.engine.vulkan;

import java.util.Arrays;

/**
 * Frames-in-flight bookkeeping without Vulkan handles. Frame slot f owns one fence, one acquire semaphore and one
 * command buffer; slots cycle 0..slots-1. A swapchain image can come back from acquire while a different slot's
 * submission still renders to it (more images than slots, or out-of-order acquire), so before slot f records into image
 * i the loop must wait on the slot that last used i. claim() answers which slot that is.
 */
public final class FrameRing{
    private final int slots;
    private int[] owner=new int[0];
    private int frame;

    public FrameRing(int slots){
        if(slots<1)throw new IllegalArgumentException("slots "+slots);
        this.slots=slots;
    }

    public int slots(){return slots;}
    public int frame(){return frame;}
    /** Advances to the next slot and returns it. */
    public int advance(){frame=(frame+1)%slots;return frame;}

    /** New swapchain: no image is owned by any slot. */
    public void reset(int images){
        owner=new int[Math.max(images,0)];
        Arrays.fill(owner,-1);
    }

    /**
     * Slot `slot` is about to render into `image`. Returns the other slot whose fence must be waited on first, or -1
     * (image unused, or last used by this same slot, whose fence was already waited on). Records the new owner.
     */
    public int claim(int image,int slot){
        if(image<0||image>=owner.length)throw new IllegalArgumentException("image "+image+" of "+owner.length);
        int prior=owner[image];
        owner[image]=slot;
        return prior==slot?-1:prior;
    }
}
