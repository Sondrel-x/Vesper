package vesper.engine.bridge;

/**
 * Decides, once per frame, whether the game's own solid and cutout terrain draw is skipped because another picture of the
 * same terrain is already in the frame. Pure Java, render thread only; it knows neither OpenGL nor Vulkan nor the renderer.
 *
 * Per frame:
 *   clear     before the frame's terrain, and after the frame: nothing is offered and nothing is skipped
 *   offer     a picture that could stand in for the named renderer's draw ("vanilla", "sodium")
 *   taken     the renderer, right before it draws these layers: true = it must not draw them, false = it must
 *
 * The picture is drawn inside the first taken call and nowhere else. If it got into the frame, that call and the first
 * call for the other layer are skipped; if it did not (late, incomplete, failed, an exception), every call of that frame is
 * told to draw. So for a renderer that draws each layer once a frame, a layer is never drawn by both and never by neither. A
 * layer drawn a second time in one frame is drawn, not skipped: too much is better than a hole.
 */
public final class TerrainHandover{
    /** Layers, as bits. OTHER = anything the picture does not hold (another layer, another target). */
    public static final int SOLID=1, CUTOUT=2, OTHER=4;

    /** Puts the whole picture, solid and cutout, into the frame now. False = nothing was drawn. */
    public interface Picture{boolean draw();}

    private enum State{NOTHING,OFFERED,REPLACED,ORIGINAL}
    private State state=State.NOTHING;
    private String renderer;
    private Picture picture;
    private int skipped;

    // ---- counters: frames, except drawsSkipped ----
    public volatile long offered, replaced, original, neverAsked, drawsSkipped;
    /** Why the last frame that was offered a picture kept the original draw. */
    public volatile String lastReason="";

    public void clear(){
        if(state==State.OFFERED)neverAsked++;   // the renderer has no hook, or drew nothing
        state=State.NOTHING;
        renderer=null;
        picture=null;
        skipped=0;
    }

    /** Only the first offer of a frame counts, and none after a draw was decided. */
    public void offer(String renderer,Picture picture){
        if(state!=State.NOTHING||renderer==null||picture==null)return;
        this.renderer=renderer;
        this.picture=picture;
        state=State.OFFERED;
        offered++;
    }

    /** The named renderer is about to draw these layers. True = skip exactly this draw. Never throws. */
    public boolean taken(String by,int layers){
        if(layers==0||state==State.ORIGINAL)return false;
        if(state==State.NOTHING){
            state=State.ORIGINAL;   // drawn before any offer: a picture that came later would show this layer a second time
            return false;
        }
        if(state==State.OFFERED)decide(by,layers);
        if(state!=State.REPLACED||!by.equals(renderer)||(layers&~(SOLID|CUTOUT))!=0||(layers&skipped)!=0)return false;
        skipped|=layers;
        drawsSkipped++;
        return true;
    }

    private void decide(String by,int layers){
        Picture p=picture;
        picture=null;
        String why=null;
        // Decided before the picture is asked: whatever it does, this frame has an answer.
        state=State.ORIGINAL;
        if(!renderer.equals(by))why="drawn by "+by+", offered to "+renderer;
        else if((layers&~(SOLID|CUTOUT))!=0)why="drawn together with something the picture does not hold";
        else try{
            if(p.draw())state=State.REPLACED;
            else why="no finished picture";
        }catch(RuntimeException|LinkageError|OutOfMemoryError e){
            why="picture failed: "+e;
        }
        if(state==State.REPLACED)replaced++;
        else{
            original++;
            lastReason=why;
        }
    }
}
