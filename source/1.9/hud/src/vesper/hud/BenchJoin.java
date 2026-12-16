package vesper.hud;
import net.minecraft.class_310;
import net.minecraft.class_442;
/** Benchmark only: -Dvesper.bench.join=<world folder> opens that singleplayer world from the title screen once
 *  it has been shown for vesper.bench.join.delay ms (default 5000), as a player would. Quick-play joins before some
 *  mods finish client setup (Xaero's lib: "Registry is not frozen yet!"), so the runner uses this instead. */
public final class BenchJoin{
    static final String WORLD=System.getProperty("vesper.bench.join","");
    static final long DELAY=Long.getLong("vesper.bench.join.delay",5000);
    static long since;static boolean done=WORLD.isBlank();
    private BenchJoin(){}
    public static void frame(){
        if(done)return;
        class_310 mc=class_310.method_1551();
        if(!(mc.field_1755 instanceof class_442)){since=0;return;}
        long now=System.currentTimeMillis();if(since==0){since=now;return;}
        if(now-since<DELAY)return;
        done=true;
        if(BenchWorld.createIfMissing(mc,WORLD))return;
        try{var m=Class.forName("net.minecraft.class_8496").getDeclaredMethod("method_51261",class_310.class,String.class);
            m.setAccessible(true);m.invoke(null,mc,WORLD);
            System.out.println("Vesper benchmark: joined world "+WORLD+" from the title screen");
        }catch(ReflectiveOperationException|RuntimeException e){System.out.println("Vesper benchmark: could not join "+WORLD+": "+e);}
    }
}
