package vesper.render.gui;

/**
 * Decides, once per frame, whether the world behind an open screen is drawn again or the last
 * captured world image is reused. Pure logic (no game classes), so it is unit-tested.
 *
 * Rules:
 *  - Only a frame that drew the world normally, with the same pause state and window size, can be
 *    captured, and only a captured image is ever reused.
 *  - Paused (singleplayer pause or options screens): nothing in the world moves, so reuse is
 *    invisible. The image is still redrawn every {@code pausedMaxNanos} as a safety net.
 *  - Menus (opt-in, visible): behind a screen that does not pause, the world is redrawn at most
 *    every {@code menuMaxNanos} (for example 30 times a second) and reused in between.
 *  - Leaving the pause or menu state, a size change, an option change or {@link #invalidate()}
 *    drops the image, so the next frame always draws the world.
 */
public final class ReusePolicy{
    public enum State{PLAY,PAUSED,MENU}
    private final long pausedMaxNanos,menuMaxNanos;
    private boolean valid;private State capturedIn;private int w,h;private long capturedAt;
    private long reused,drawn;

    /** menuMaxNanos &lt;= 0 turns the menus mode off (only paused frames are reused). */
    public ReusePolicy(long pausedMaxNanos,long menuMaxNanos){this.pausedMaxNanos=pausedMaxNanos;this.menuMaxNanos=menuMaxNanos;}

    /** Start of the world pass: true when the world can be skipped and the captured image restored. */
    public boolean reuse(State s,int width,int height,long now){
        if(s==State.PLAY||(s==State.MENU&&menuMaxNanos<=0)){valid=false;return false;}
        if(!valid||capturedIn!=s||width!=w||height!=h){valid=false;drawn++;return false;}
        long age=now-capturedAt;
        if(age<0||age>=(s==State.PAUSED?pausedMaxNanos:menuMaxNanos)){drawn++;return false;}
        reused++;return true;
    }
    /** Whether a frame that drew the world in state {@code s} should be captured. */
    public boolean wantsCapture(State s){return s==State.PAUSED||(s==State.MENU&&menuMaxNanos>0);}
    /** The world image of a normally drawn frame was copied away. */
    public void captured(State s,int width,int height,long now){valid=true;capturedIn=s;w=width;h=height;capturedAt=now;}
    public void invalidate(){valid=false;}
    public boolean valid(){return valid;}
    public long reusedFrames(){return reused;}
    public long drawnFrames(){return drawn;}
}
