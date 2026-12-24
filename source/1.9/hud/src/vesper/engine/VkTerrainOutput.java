package vesper.engine;

import com.google.gson.JsonObject;
import vesper.engine.vulkan.GlOutput;
import vesper.engine.vulkan.OutputMode;
import vesper.engine.vulkan.TestWindowHost;

/**
 * vkterrain's picture in the game's own window instead of a test window. To VkDevice this is a window host, so starting,
 * resizing, stopping and exit work as they do for the test window; "destroying" it lets go of the shared images. Render
 * thread only.
 */
final class VkTerrainOutput implements TestWindowHost{
    /** The game window's framebuffer size. */
    interface Size{void get(int[] width,int[] height);}

    final OutputMode mode;
    private final GlOutput gl;
    private final Size size;
    volatile long framesShown;
    private boolean closed;
    private final int[] w=new int[1], h=new int[1], box=new int[4];

    VkTerrainOutput(OutputMode mode,GlOutput gl,Size size){this.mode=mode;this.gl=gl;this.size=size;}

    @Override public long create(int width,int height,String title){return 1;}
    @Override public void destroy(long window){closed=true;gl.close();}
    @Override public boolean closeRequested(long window){return false;}
    @Override public long function(String name){return 0;}
    /** The size Vulkan should draw at: the part of the window it fills. */
    @Override public void framebufferSize(long window,int[] width,int[] height){
        size.get(w,h);
        mode.box(w[0],h[0],box);
        width[0]=box[2];
        height[0]=box[3];
    }

    /** Right before the game's buffer swap, when framebuffer 0 holds its finished frame. */
    void show(){
        if(closed)return;
        size.get(w,h);
        if(w[0]>0&&h[0]>0&&gl.show(0,mode,w[0],h[0]))framesShown++;
    }

    void json(JsonObject e){e.addProperty("framesShownInGameWindow",framesShown);}
}
