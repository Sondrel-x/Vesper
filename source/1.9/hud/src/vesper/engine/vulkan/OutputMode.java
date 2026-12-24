package vesper.engine.vulkan;

import java.util.Locale;

/** Where vkterrain's picture goes (vesper.vkterrain.output). */
public enum OutputMode{
    /** Its own test window (default). */ WINDOW,
    /** The top right corner of the game's window, a third of its size. */ INSET,
    /** All of the game's window: hides everything Vulkan does not draw yet, including menus. */ FULL,
    /** Inside the game's own frame, with depth, before OpenGL draws the rest of the world into it. */ FRAME;

    static final int MARGIN=8;

    /** Anything unknown is the test window. */
    public static OutputMode of(String raw){
        if(raw!=null)for(OutputMode m:values())if(m.id().equals(raw.trim().toLowerCase(Locale.ROOT)))return m;
        return WINDOW;
    }
    public String id(){return name().toLowerCase(Locale.ROOT);}
    public boolean inGame(){return this!=WINDOW;}
    /** For logs and reports. */
    public String place(){
        return switch(this){
            case WINDOW->"separate test window";
            case INSET->"inset over the game's picture";
            case FULL->"picture over the game's whole window";
            case FRAME->"terrain inside the game's frame";
        };
    }

    /** {x, y, width, height} inside a w x h framebuffer, origin bottom left; no size while the window is minimised. */
    public void box(int w,int h,int[] out){
        if(w<=0||h<=0){out[0]=out[1]=out[2]=out[3]=0;return;}
        if(this!=INSET){out[0]=out[1]=0;out[2]=w;out[3]=h;return;}
        out[2]=Math.max(1,w/3);
        out[3]=Math.max(1,h/3);
        out[0]=Math.max(0,w-out[2]-MARGIN);
        out[1]=Math.max(0,h-out[3]-MARGIN);
    }
}
