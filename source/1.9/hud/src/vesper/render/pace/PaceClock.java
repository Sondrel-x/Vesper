package vesper.render.pace;

/**
 * Frame-cap timing, pure logic (unit-tested with a fake clock). Keeps a steady cadence: each frame's deadline is the
 * previous deadline plus one period, so a frame that finishes early does not shift the next one; a frame that is
 * late by more than a period resets the cadence instead of rushing several frames to catch up.
 * The wait sleeps until {@code spin} nanoseconds before the deadline and spins the rest. {@code spin} adapts to how
 * late the OS wakes this thread (overshoot): about twice the recent overshoot, clamped to 0.25 - 2 ms.
 */
public final class PaceClock{
    public interface Clock{long now();void sleep(long nanos);void spin();}
    private final Clock clock;private long deadline;private long overshoot=500_000;private int lastFps;
    /** Caps this clock paces; others (unlimited, nonsense) are left to the game. */
    public static boolean paces(int fps){return fps>0&&fps<=1000;}
    public PaceClock(Clock clock){this.clock=clock;}
    public long spinNanos(){return Math.max(250_000,Math.min(2_000_000,overshoot*2));}
    /** Waits for the next frame slot at {@code fps}; returns how late the slot was met (ns, >= 0). */
    public long waitFrame(int fps){
        long period=1_000_000_000L/fps;
        long now=clock.now();
        if(deadline==0||fps!=lastFps){deadline=now;lastFps=fps;} // first frame or a new cap: start the cadence here
        long target=deadline+period;
        if(now>=target){ // the frame itself took longer than a period: never add a wait on top
            deadline=now-target>period?now:target; // slightly late keeps the cadence; far behind restarts it
            return now-target;
        }
        while(true){
            long left=target-clock.now();
            if(left<=spinNanos())break;
            long ask=left-spinNanos(),before=clock.now();
            clock.sleep(ask);
            long late=clock.now()-before-ask;
            overshoot=(overshoot*7+Math.max(0,late))/8;
        }
        while(clock.now()<target)clock.spin();
        long end=clock.now();
        deadline=target;
        return end-target;
    }
}
