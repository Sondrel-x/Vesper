package vesper.engine.vulkan;

/** GlScan's rules for one name, for checks of the game's own classes. */
public final class GameUse{
    private GameUse(){}
    /** A class of the game's OpenGL backend, with its inner classes. */
    public static boolean backend(String owner){return GlScan.backend(owner)||owner.startsWith(GlScan.STATE);}
    /** The first thing in a class file that needs OpenGL; null = nothing. */
    public static String use(byte[] file) throws java.io.IOException{return GlScan.use(file);}
    /** owner.member as in a class file; a type alone is "owner." */
    public static boolean openGl(String use){
        int dot=use.lastIndexOf('.');
        String owner=use.substring(0,dot);
        return backend(owner)||owner.startsWith(GlScan.LWJGL)||owner.equals(GlScan.GLFW)&&GlScan.CONTEXT.contains(use.substring(dot+1));
    }
}
