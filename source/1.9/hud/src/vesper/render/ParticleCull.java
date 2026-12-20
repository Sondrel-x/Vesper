package vesper.render;
import java.lang.invoke.*;
import java.lang.ref.WeakReference;
import vesper.engine.ProviderPolicy;

/**
 * Vesper Render quick win: particles inside chunk sections that Sodium has
 * already found hidden (behind terrain, in caves out of sight) are skipped,
 * on top of the game's own view check. Uses Sodium's public
 * SodiumWorldRenderer.isBoxVisible, looked up by name so Vesper builds
 * without Sodium. Switch: -Dvesper.render.particles=on (off by default).
 * -Dvesper.render.particles.adaptive=on adds ParticleWindow: queries pause while they find nothing to skip.
 */
public final class ParticleCull{
    private ParticleCull(){}
    // Off by default since 2026-12-16: measured on an RTX 5060 it skipped 0 of 14.9 M (Velocity) and 0 of 20.5 M (Sodium only,
    // normal terrain, particles spawned inside solid ground) particles. Sodium marks the first solid sections around visible
    // space, and missing sections, as visible, so particles near the player are never in a hidden section; the check only
    // cost one call per particle. Kept as an explicit experiment: -Dvesper.render.particles=on.
    public static final boolean ON=VesperRender.ON&&"on".equals(System.getProperty("vesper.render.particles"));
    /** Adaptive sampling (experiment, off by default): only with the hook itself on. */
    public static final boolean ADAPTIVE=ON&&"on".equals(System.getProperty("vesper.render.particles.adaptive"));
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
        // Counters reach the log once per run even without the debug screen or a benchmark (no file IO, no per-frame work).
        if(ON)try{
            Runtime.getRuntime().addShutdownHook(new Thread(()->System.out.println(stats()+" (at exit)"),"Vesper particle stats"));
        }catch(RuntimeException ignored){ /* already shutting down */ }
    }
    private static final ParticleWindow WINDOW=new ParticleWindow();
    // Render thread only. calls: times the wrapped view check ran (proves the hook is applied); checked: Sodium queries.
    private static long calls,checked,culled,failed;
    private static boolean unavailable;
    // Weak: a renderer of a world that was left must not stay reachable through this cache while no particle renders.
    private static WeakReference<Object> renderer=new WeakReference<>(null);
    private static long rendererFrame=-1;

    /** The game's point-in-view test passed; also ask Sodium whether the section is visible. */
    public static boolean visible(boolean inView,double x,double y,double z){
        calls++;
        if(!inView||VISIBLE==null||unavailable)return inView;
        try{
            long f=VesperRender.frameId();
            Object r;
            if(f!=rendererFrame){ // once per frame, not per particle
                r=(Object)INSTANCE.invokeExact();
                rendererFrame=f;
                if(r!=renderer.get()){renderer=new WeakReference<>(r);WINDOW.reset();} // new world or renderer: fresh history
            }else r=renderer.get();
            if(r==null)return true;
            if(ADAPTIVE&&!WINDOW.query(f))return true; // paused: keep the game's own decision (in view)
            checked++;
            boolean seen=(boolean)VISIBLE.invokeExact(r,x-0.5,y-0.5,z-0.5,x+0.5,y+0.5,z+0.5);
            if(ADAPTIVE)WINDOW.record(f,seen);
            if(!seen)culled++;
            return seen;
        }catch(Throwable t){
            if(t instanceof VirtualMachineError e)throw e;
            // Fail open for the rest of the run: particles render exactly as without the hook.
            failed++;unavailable=true;
            renderer=new WeakReference<>(null);WINDOW.reset();
            System.err.println("Vesper Render: particle culling stopped after an error, particles render normally: "+t);
            return true;
        }
    }
    /**
     * Counters for the benchmark log line and the exit line. "engaged=yes" only when Sodium was actually queried;
     * a loaded Sodium or an applied hook alone is not engagement.
     */
    public static String stats(){
        String mode=!ON?"off":ADAPTIVE?"adaptive":"fixed";
        return String.format(java.util.Locale.ROOT,
            "Vesper particle hook: mode=%s calls=%d checked=%d culled=%d bypassed=%d probes=%d failed=%d windows=%d resets=%d engaged=%s selection=\"%s\"",
            mode,calls,checked,culled,WINDOW.bypassed(),WINDOW.probes(),failed,WINDOW.windows(),WINDOW.resets(),
            checked>0?"yes":"no",ProviderPolicy.particleSelection());
    }
}
