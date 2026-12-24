package vesper.engine.vulkan;

/**
 * Who may touch which of the SLOTS images Vulkan draws and OpenGL shows, and which semaphore the next Vulkan submission
 * on a slot must wait for. Pure Java, thread-safe: the presenter thread writes, the render thread shows.
 *
 *   FREE -> WRITING (beginWrite) -> READY (publish: Vulkan has finished and signalled the slot's "ready" semaphore)
 *   READY -> SHOWN (take: OpenGL waits on "ready") -> FREE (release: OpenGL has signalled "released")
 *   READY -> FREE when a newer frame is published first; its "ready" signal is then still pending
 *
 * Binary semaphores must alternate signal and wait, so a slot remembers its one pending signal. One image can be written,
 * one ready and one shown, so three slots normally always leave one to write. Between take and release two are shown for
 * a moment; beginWrite may then say -1 (try again).
 */
public final class SharedRing{
    public static final int SLOTS=3;
    public enum Wait{NONE, READY, RELEASED}
    private enum State{FREE, WRITING, READY, SHOWN}

    private final State[] states=new State[SLOTS];
    private final Wait[] pending=new Wait[SLOTS];

    public SharedRing(){
        java.util.Arrays.fill(states,State.FREE);
        java.util.Arrays.fill(pending,Wait.NONE);
    }

    private void expect(int slot,State wanted){
        if(states[slot]!=wanted)throw new IllegalStateException("shared image "+slot+" is "+states[slot]+", not "+wanted);
    }
    private int find(State wanted){
        for(int i=0;i<SLOTS;i++)if(states[i]==wanted)return i;
        return -1;
    }

    // ---- presenter thread ----
    /** A slot to draw into, or -1 when none is free right now. */
    public synchronized int beginWrite(){
        int slot=find(State.FREE);
        if(slot>=0)states[slot]=State.WRITING;
        return slot;
    }
    /** The semaphore this submission must wait for. Call once per beginWrite, when the submission is certain. */
    public synchronized Wait takeWait(int slot){
        expect(slot,State.WRITING);
        Wait w=pending[slot];
        pending[slot]=Wait.NONE;
        return w;
    }
    /** The GPU has finished the slot and signalled its "ready" semaphore. Replaces a ready image nobody showed. */
    public synchronized void publish(int slot){
        expect(slot,State.WRITING);
        int unseen=find(State.READY);
        if(unseen>=0)states[unseen]=State.FREE;   // its "ready" signal stays pending
        states[slot]=State.READY;
        pending[slot]=Wait.READY;
    }

    // ---- render thread ----
    /** The newest finished image, now shown (the caller waits on its "ready" semaphore), or -1 when there is none. */
    public synchronized int take(){
        int slot=find(State.READY);
        if(slot<0)return -1;
        states[slot]=State.SHOWN;
        pending[slot]=Wait.NONE;
        return slot;
    }
    /** OpenGL will not read the slot again and has signalled (and flushed) its "released" semaphore. */
    public synchronized void release(int slot){
        expect(slot,State.SHOWN);
        states[slot]=State.FREE;
        pending[slot]=Wait.RELEASED;
    }
}
