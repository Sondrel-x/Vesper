package vesper.engine;

import java.lang.reflect.*;

/**
 * Adapts Voxy's distant terrain worker threads to how the game is running.
 * The launcher turns this on with -Dvesper.adaptiveTerrain=<most threads> when
 * a profile uses the Distant Terrain tuning. Each second it looks at the real
 * frame rate against the target (-Dvesper.targetFps):
 *  - frames below target, a long frame, or taking damage: one thread fewer
 *    (down to one), so terrain building stops competing with the game;
 *  - steady headroom for three seconds: one thread more (up to the most);
 *  - moving fast (flying, elytra, boats) with headroom: straight to the most,
 *    because that is when new chunks need converting.
 * It belongs to the engine: engine=off leaves Voxy's own worker setting alone.
 * If Voxy's classes change and anything here can't be found, it switches off
 * and leaves Voxy's own settings alone.
 */
public final class AdaptiveTerrain {
    private AdaptiveTerrain(){}
    private static final int MAX=Integer.getInteger("vesper.adaptiveTerrain",0);
    private static final int TARGET=Math.max(30,Integer.getInteger("vesper.targetFps",60));
    private static boolean off=MAX<=0||Modules.switchedOff(),ready;
    private static Object config;private static Field threads;private static Method instance,update;
    private static long windowStart,lastFrame,worst;private static int frames,good,current,calm;
    private static double lastX=Double.NaN,lastZ;

    /** Called once per rendered frame on the render thread (Vesper Engine frame hook). */
    public static void frame(){
        if(off)return;
        // The optional request controller leaves the configured pool steady. Voxy's
        // synchronous worker retirement can sleep on this thread during a shrink.
        if(vesper.engine.FarBudgetHook.controlsTerrain())return;
        long now=System.nanoTime();
        if(lastFrame!=0)worst=Math.max(worst,now-lastFrame);
        lastFrame=now;frames++;
        if(windowStart==0){windowStart=now;return;}
        long span=now-windowStart;
        if(span<1_000_000_000L)return;
        double fps=frames*1e9/span;long longest=worst;
        windowStart=now;frames=0;worst=0;
        try{step(fps,longest);}catch(Throwable t){stop("disabled: "+t);}
    }

    private static void step(double fps,long longest)throws Exception{
        if(!ready&&!resolve())return;
        Object voxy=instance.invoke(null);
        if(voxy==null)return; // Not in a world yet.
        var mc=net.minecraft.class_310.method_1551();var player=mc.field_1724;
        if(player==null||mc.field_1755!=null){lastX=Double.NaN;return;} // Menus: leave threads as they are.
        double x=player.method_23317(),z=player.method_23321();
        double speed=Double.isNaN(lastX)?0:Math.hypot(x-lastX,z-lastZ); // blocks per second
        lastX=x;lastZ=z;
        boolean hurt=player.field_6235>0;
        boolean slow=fps<TARGET*0.92||longest>50_000_000L;
        int next=current;
        if(hurt){next=1;calm=0;good=0;}
        else if(slow){next=current-1;good=0;}
        else if(fps>TARGET*1.1){
            good++;
            if(speed>12&&fps>TARGET*1.2)next=MAX;
            else if(good>=3){next=current+1;good=0;}
        }else good=0;
        next=Math.max(1,Math.min(MAX,next));
        if(next!=current)apply(voxy,next);
    }

    private static void apply(Object voxy,int n)throws Exception{
        threads.setInt(config,n);
        update.invoke(voxy);
        current=n;
    }

    private static boolean resolve(){
        try{
            Class<?> cfg=Class.forName("me.cortex.voxy.client.config.VoxyConfig");
            config=cfg.getField("CONFIG").get(null);
            threads=cfg.getField("serviceThreads");
            instance=Class.forName("me.cortex.voxy.commonImpl.VoxyCommon").getMethod("getInstance");
            update=Class.forName("me.cortex.voxy.commonImpl.VoxyInstance").getMethod("updateDedicatedThreads");
            current=Math.max(1,Math.min(MAX,threads.getInt(config)));
            ready=true;
            System.out.println("[Vesper] Adaptive distant terrain ready: 1-"+MAX+" Voxy threads, target "+TARGET+" FPS");
            return true;
        }catch(ClassNotFoundException e){stop("Voxy is not installed");return false;}
        catch(Throwable t){stop("Voxy changed ("+t+")");return false;}
    }
    private static void stop(String why){
        off=true;
        System.out.println("[Vesper] Adaptive distant terrain off: "+why);
    }
}
