package vesper.engine;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import net.minecraft.class_310;

/** No Voxy linkage when the experiment is off. Only the render thread mutates the policy. */
public final class FarBudgetHook {
    private static volatile FarBudgetHook active;
    private final FarBudget budget=new FarBudget(Integer.getInteger("vesper.targetFps",60));
    private final MethodHandle flawless;
    private WeakReference<Object> owner=new WeakReference<>(null);

    private FarBudgetHook() throws ReflectiveOperationException {
        Class<?> client=Class.forName("me.cortex.voxy.client.VoxyClient",false,getClass().getClassLoader());
        flawless=MethodHandles.publicLookup().findStatic(client,"isFrexActive",MethodType.methodType(boolean.class));
    }

    static void install() throws ReflectiveOperationException {
        active=new FarBudgetHook();
    }

    static FarBudget counters() {
        var hook=active;
        return hook==null?null:hook.budget;
    }

    /** Keep the shipped controller as fallback if the optional injection never fires. */
    public static boolean controlsTerrain() {
        var budget=counters();
        return budget!=null&&budget.failure==null&&budget.observed();
    }

    public static void nodeSync(long ns) {
        var budget=counters();
        if(budget!=null&&budget.failure==null)budget.nodeSync(ns);
    }

    public static int limit(Object source,int stock) {
        var hook=active;
        if(hook==null||hook.budget.failure!=null)return stock;
        try {
            var mc=class_310.method_1551();
            if(mc==null||!mc.method_18854())return stock;
            if(hook.owner.get()!=source) {
                hook.owner=new WeakReference<>(source);
                hook.budget.reset();
            }
            boolean playing=mc.field_1687!=null&&mc.field_1724!=null&&mc.field_1755==null
                    &&mc.method_18506()==null&&!mc.method_1493()&&!(boolean)hook.flawless.invokeExact();
            return hook.budget.admit(stock,System.nanoTime(),playing,benchRunning());
        } catch(Throwable e) {
            if(e instanceof Error error&&!(error instanceof LinkageError))throw error;
            hook.budget.failure="Voxy guard unavailable: "+e;
            return stock;
        }
    }

    public static int observe(Object source,int count) {
        var hook=active;
        if(hook!=null&&hook.owner.get()==source&&hook.budget.failure==null)hook.budget.readback(count);
        return count;
    }
    // The HUD's benchmark, looked up by name: Vesper Engine is its own mod and must load without the HUD (counters only).
    private static final java.lang.invoke.MethodHandle BENCH=benchHandle();
    private static java.lang.invoke.MethodHandle benchHandle(){
        try{return java.lang.invoke.MethodHandles.publicLookup().findStatic(Class.forName("vesper.hud.Benchmark"),"running",java.lang.invoke.MethodType.methodType(boolean.class));}
        catch(ReflectiveOperationException|LinkageError absent){return null;}
    }
    private static boolean benchRunning(){
        if(BENCH==null)return false;
        try{return (boolean)BENCH.invokeExact();}catch(Throwable t){return false;}
    }
}
