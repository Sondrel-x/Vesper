package vesper.engine.vulkan;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL41C;

/**
 * Changes and puts back the viewport and scissor test our drawing uses. With viewport arrays (OpenGL 4.1 or
 * ARB_viewport_array) there are several of each: glViewport and glDisable would overwrite all of them, and a viewport can
 * have fractions that an integer query loses. So only number 0 is touched there. Without them there is only one.
 * Render thread only.
 */
final class GlViewport{
    private final float[] old=new float[4];
    private boolean scissor;

    static boolean arrays(){return GL.getCapabilities().glViewportIndexedf!=0;}

    void save(){
        if(arrays()){
            GL41C.glGetFloati_v(GL11C.GL_VIEWPORT,0,old);
            scissor=GL30C.glIsEnabledi(GL11C.GL_SCISSOR_TEST,0);
        }else{
            GL11C.glGetFloatv(GL11C.GL_VIEWPORT,old);
            scissor=GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
        }
    }
    void set(int width,int height){viewport(0,0,width,height);}
    void noScissor(){if(scissor)scissorTest(false);}
    void restoreViewport(){viewport(old[0],old[1],old[2],old[3]);}
    void restoreScissor(){if(scissor)scissorTest(true);}

    private static void viewport(float x,float y,float w,float h){
        if(arrays())GL41C.glViewportIndexedf(0,x,y,w,h);
        else GL11C.glViewport((int)x,(int)y,(int)w,(int)h);
    }
    private static void scissorTest(boolean on){
        if(arrays()){
            if(on)GL30C.glEnablei(GL11C.GL_SCISSOR_TEST,0);else GL30C.glDisablei(GL11C.GL_SCISSOR_TEST,0);
        }else if(on)GL11C.glEnable(GL11C.GL_SCISSOR_TEST);else GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
    }
}
