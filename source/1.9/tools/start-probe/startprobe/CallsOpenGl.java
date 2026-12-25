package startprobe;

/** Stands for a mod that draws with OpenGL itself. Only its class file is looked at; it never runs. */
final class CallsOpenGl{
    private CallsOpenGl(){}
    static void draw(){org.lwjgl.opengl.GL11C.glEnable(org.lwjgl.opengl.GL11C.GL_BLEND);}
}
