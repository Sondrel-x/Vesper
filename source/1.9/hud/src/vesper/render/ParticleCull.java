package vesper.render;
import java.lang.invoke.*;

/**
 * Vesper Render quick win: particles inside chunk sections that Sodium has
 * already found hidden (behind terrain, in caves out of sight) are skipped,
 * on top of the game's own view check. Uses Sodium's public
 * SodiumWorldRenderer.isBoxVisible, looked up by name so Vesper builds
 * without Sodium. Switch: -Dvesper.render.particles=off.
 */
public final class ParticleCull{
    private ParticleCull(){}
    public static final boolean ON=VesperRender.ON&&!"off".equals(System.getProperty("vesper.render.particles"));
    private static final MethodHandle INSTANCE,VISIBLE;
    static{
        MethodHandle i=null,v=null;
        if(ON)try{
            var c=Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
            var l=MethodHandles.publicLookup();
            // Exact generic types so each call is a plain invokeExact with no per-call adaptation or boxing.
            i=l.findStatic(c,"instanceNullable",MethodType.methodType(c)).asType(MethodType.methodType(Object.class));
            v=l.findVirtual(c,"isBoxVisible",MethodType.methodType(boolean.class,double.class,double.class,double.class,double.class,double.class,double.class))
                .asType(MethodType.methodType(boolean.class,Object.class,double.class,double.class,double.class,double.class,double.class,double.class));
        }catch(Throwable t){System.err.println("Vesper Render: particle culling off, Sodium API not found: "+t);}
        INSTANCE=i;VISIBLE=v;
    }
    private static long checked,culled;
    private static Object renderer;private static long rendererFrame=-1;

    /** The game's point-in-view test passed; also ask Sodium whether the section is visible. */
    public static boolean visible(boolean inView,double x,double y,double z){
        if(!inView||VISIBLE==null)return inView;
        try{
            long f=VesperRender.frameId();
            if(f!=rendererFrame){renderer=(Object)INSTANCE.invokeExact();rendererFrame=f;} // once per frame, not per particle
            Object r=renderer;
            if(r==null)return true;
            checked++;
            boolean seen=(boolean)VISIBLE.invokeExact(r,x-0.5,y-0.5,z-0.5,x+0.5,y+0.5,z+0.5);
            if(!seen)culled++;
            return seen;
        }catch(Throwable t){return true;}
    }
    /** Share of particles skipped so far, for the debug screen and benchmarks. */
    public static String stats(){return checked==0?"":String.format(java.util.Locale.ROOT,"Vesper particle culling: %d of %d skipped",culled,checked);}
}
