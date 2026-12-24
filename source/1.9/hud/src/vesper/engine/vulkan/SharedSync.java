package vesper.engine.vulkan;

/**
 * OpenGL's half of the semaphore hand-over: which image is on screen, and moving on to a newer one. An image goes back to
 * Vulkan, and a new one may be read, only after the driver has accepted both the signal and the wait. No GL class is used
 * here, so the unit check can fail each step. Render thread only.
 */
public final class SharedSync{
    /** The driver calls (GlShare live, a fake in the unit check). */
    public interface Driver{
        /** Signals the slot's "released" semaphore. */
        void signalReleased(int slot);
        /** Makes later commands wait for the slot's "ready" semaphore. */
        void waitReady(int slot);
        void flush();
        /** Takes the oldest recorded error; 0 = none. */
        int error();
    }

    private static final int NO_ERROR=0, MAX_ERRORS=64;
    private final Driver gl;
    private int shown=-1;

    public SharedSync(Driver gl){this.gl=gl;}

    /** The image OpenGL may read, or -1. */
    public int shown(){return shown;}
    void reset(){shown=-1;}

    /**
     * Moves to the newest finished image if there is one. Throws when the driver refused a semaphore operation: then the
     * old image is not given back (Vulkan would wait for a signal that never comes), the new one stays taken, and nothing
     * may be shown until reset() and a new set of images.
     *
     * Asking for errors can stall the driver. This does so once per new Vulkan frame, not once per game frame.
     *
     * True when there was a newer image, which is then the one shown.
     */
    public boolean advance(SharedRing ring){
        int next=ring.take();
        if(next<0)return false;
        int old=shown;
        shown=-1;
        drainErrors();
        if(old>=0){
            gl.signalReleased(old);
            requireNoError("signalling that a shared image is released");
        }
        gl.waitReady(next);
        gl.flush();   // the signal must have been submitted before Vulkan submits a wait for it
        requireNoError("waiting for a shared image");
        if(old>=0)ring.release(old);
        shown=next;
        return true;
    }

    /** Errors from before are not ours. Bounded: a lost context reports errors forever. */
    void drainErrors(){
        for(int i=0;i<MAX_ERRORS&&gl.error()!=NO_ERROR;i++){}
    }
    void requireNoError(String what){
        int error=gl.error();
        if(error!=NO_ERROR)throw new IllegalStateException("OpenGL error 0x"+Integer.toHexString(error)+" while "+what);
    }
}
