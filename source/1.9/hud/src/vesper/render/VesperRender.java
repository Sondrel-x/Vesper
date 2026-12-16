package vesper.render;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import org.lwjgl.opengl.*;
import java.nio.file.*;

/**
 * Vesper Render, milestone 1. Runs only with -Dvesper.render=on (the launcher
 * toggle). On the first frame it checks the GPU and writes vesper-render.json;
 * after a few hundred good frames it removes the launcher's start marker, which
 * tells the launcher this launch got through. It draws nothing yet: Sodium keeps
 * rendering terrain in every case.
 */
public final class VesperRender{
    private VesperRender(){}
    public static final boolean ON="on".equals(System.getProperty("vesper.render"));
    private static RenderCheck.Result result;
    private static int frames;private static boolean told,cleared;

    private static long frameId;
    /** Increases once per rendered frame (render thread), for per-frame caches. */
    public static long frameId(){return frameId;}
    /** Called at the end of every rendered frame, on the render thread. */
    public static void frame(){
        if(!ON)return;
        frameId++;
        try{
            if(result==null)check();
            if(!cleared&&++frames>=300){cleared=true;Files.deleteIfExists(dir().resolve("vesper-render.starting"));}
            if(!told&&cleared){
                var mc=class_310.method_1551();
                if(mc.field_1724!=null&&mc.field_1705!=null){told=true;
                    String text=result.active()?"GPU check passed ("+result.path()+" path). Milestone 1 only checks your GPU; Sodium still draws terrain."
                        :"Sodium renders: "+result.reason()+".";
                    mc.field_1705.method_1743().method_1812(class_2561.method_43470("[Vesper Render] "+text));}
            }
        }catch(Throwable t){
            // Never take the game down: report and stop.
            result=new RenderCheck.Result("inactive","sodium","check failed: "+t);
            System.err.println("Vesper Render: "+t);
            write(null,"");
        }
    }
    private static Path dir(){return FabricLoader.getInstance().getGameDir();}
    private static void check(){
        var caps=GL.getCapabilities();
        var loader=FabricLoader.getInstance();
        String sodium=loader.getModContainer("sodium").map(c->c.getMetadata().getVersion().getFriendlyString()).orElse(null);
        var in=new RenderCheck.Input(GL11.glGetString(GL11.GL_RENDERER),GL11.glGetString(GL11.GL_VERSION),
            caps.OpenGL43||caps.GL_ARB_compute_shader,caps.OpenGL43||caps.GL_ARB_multi_draw_indirect,
            caps.OpenGL46||caps.GL_ARB_indirect_parameters,caps.OpenGL46||caps.GL_ARB_shader_draw_parameters,
            caps.GL_NV_mesh_shader,sodium,loader.isModLoaded("nvidium"),irisShaders());
        result=RenderCheck.decide(in);
        // Load the classes Vesper Render hooks now, so a hook that cannot apply shows up at the title screen
        // (and trips the launcher's crash guard) rather than later in a world.
        for(String c:new String[]{"net.minecraft.class_11940","net.minecraft.class_340"})
            try{Class.forName(c);}catch(ClassNotFoundException ignored){}
        System.out.println("Vesper Render: GPU check "+result.status()+" path="+result.path()+(result.reason().isEmpty()?"":" ("+result.reason()+")")+" on "+in.renderer()+", OpenGL "+in.version());
        write(in,GL11.glGetString(GL11.GL_VENDOR));
    }
    private static void write(RenderCheck.Input in,String vendor){
        try{
            var data=in==null?new RenderCheck.Input("","",false,false,false,false,false,null,false,false):in;
            Files.writeString(dir().resolve("vesper-render.json"),RenderCheck.json(data,result,vendor==null?"":vendor));
        }catch(Exception ex){System.err.println("Vesper Render report: "+ex.getMessage());}
    }
    /** Iris public API, read by name so Vesper does not need Iris to build or run. */
    static boolean irisShaders(){
        try{
            var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object inst=api.getMethod("getInstance").invoke(null);
            return (Boolean)api.getMethod("isShaderPackInUse").invoke(inst);
        }catch(Throwable t){return false;}
    }
}
