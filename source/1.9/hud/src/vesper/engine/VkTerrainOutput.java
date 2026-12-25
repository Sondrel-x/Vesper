package vesper.engine;

import com.google.gson.JsonObject;
import vesper.engine.vulkan.FrameDemand;
import vesper.engine.vulkan.GlOutput;
import vesper.engine.vulkan.OutputMode;
import vesper.engine.vulkan.TestWindowHost;

/**
 * vkterrain's picture in the game's own window instead of a test window. To VkDevice this is a window host, so starting,
 * resizing, stopping and exit work as they do for the test window; "destroying" it lets go of the shared images. Render
 * thread only.
 *
 * inset and full copy the newest finished picture over the finished frame (show). frame asks Vulkan for the current frame
 * and draws it into the world with depth (compose). That makes OpenGL wait for Vulkan, so the wait is bounded: a frame that
 * is late is left out and counted, and after MAX_TIMEOUTS late ones in a row this gives up for the session.
 */
final class VkTerrainOutput implements TestWindowHost{
    /** The game window's framebuffer size. */
    interface Size{void get(int[] width,int[] height);}

    static final int MAX_TIMEOUTS=30;

    final OutputMode mode;
    private final GlOutput gl;
    private final Size size;
    /** Only for OutputMode.FRAME. */
    private final FrameDemand demand;
    private final long timeoutNs;
    volatile long framesShown;
    volatile long framesAsked, framesLate, framesNotReady, framesStopped, framesUnusable, framesPartial, waitNsTotal, waitNsMax;
    private int lateInARow;
    private boolean closed;
    private final int[] w=new int[1], h=new int[1], box=new int[4];

    VkTerrainOutput(OutputMode mode,GlOutput gl,Size size){this(mode,gl,size,null,0);}
    VkTerrainOutput(OutputMode mode,GlOutput gl,Size size,FrameDemand demand,long timeoutNs){
        this.mode=mode;
        this.gl=gl;
        this.size=size;
        this.demand=demand;
        this.timeoutNs=timeoutNs;
    }

    @Override public long create(int width,int height,String title){return 1;}
    @Override public void destroy(long window){closed=true;gl.close();}
    @Override public boolean closeRequested(long window){return false;}
    @Override public long function(String name){return 0;}
    @Override public String label(){return mode.place();}
    /** The size Vulkan should draw at: the part of the window it fills. */
    @Override public void framebufferSize(long window,int[] width,int[] height){
        size.get(w,h);
        mode.box(w[0],h[0],box);
        width[0]=box[2];
        height[0]=box[3];
    }

    /** Right before the game's buffer swap, when framebuffer 0 holds its finished frame. */
    void show(){
        if(closed||demand!=null)return;
        size.get(w,h);
        if(w[0]>0&&h[0]>0&&gl.show(0,mode,w[0],h[0]))framesShown++;
    }

    /**
     * While the game draws its world, after sky and before terrain and entities: this frame's Vulkan terrain into the
     * game's colour and depth textures. Whatever goes wrong, nothing has been drawn into them. alone: the picture is to stand
     * in for the game's own terrain, so one that lacks any of it is not used. True = the picture is in the frame.
     */
    boolean compose(int color,int depth,int width,int height,boolean alone){
        if(closed||demand==null||width<=0||height<=0)return false;
        long t0=System.nanoTime();
        FrameDemand.Result r=demand.draw(width,height,timeoutNs);
        if(r==FrameDemand.Result.NOT_READY){framesNotReady++;return false;}
        long waited=System.nanoTime()-t0;
        framesAsked++;
        waitNsTotal+=waited;
        waitNsMax=Math.max(waitNsMax,waited);
        switch(r){
            case DONE->{
                lateInARow=0;
                if(alone&&!demand.whole()){framesPartial++;return false;}
                if(gl.compose(color,depth,width,height,alone)){framesShown++;return true;}
                framesUnusable++;
            }
            case TIMEOUT->{
                framesLate++;
                if(++lateInARow>=MAX_TIMEOUTS)throw new IllegalStateException(MAX_TIMEOUTS+" Vulkan frames in a row took longer than "
                        +timeoutNs/1_000_000L+" ms");
            }
            default->framesStopped++;
        }
        return false;
    }

    void json(JsonObject e){
        e.addProperty("framesShownInGameWindow",framesShown);
        if(demand==null)return;
        JsonObject f=new JsonObject();
        f.addProperty("asked",framesAsked);
        f.addProperty("waitLimitMs",timeoutNs/1e6);
        f.addProperty("late",framesLate);
        f.addProperty("sessionEndedMeanwhile",framesStopped);
        f.addProperty("finishedButUnusable",framesUnusable);
        f.addProperty("finishedButIncomplete",framesPartial);
        f.addProperty("notAskedNoSession",framesNotReady);
        f.addProperty("waitMsAverage",framesAsked==0?0:waitNsTotal/1e6/framesAsked);
        f.addProperty("waitMsMax",waitNsMax/1e6);
        e.add("frameInWorld",f);
    }
}
