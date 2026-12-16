package vesper.hud;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import java.lang.management.*;
import java.lang.ref.WeakReference;
import java.nio.file.*;
import java.util.*;

/** Samples actual HUD frame intervals, excluding warm-up. */
public final class Benchmark{
    private Benchmark(){}
    private static final long SECOND=1_000_000_000L,WARMUP=3*SECOND;
    private static final int SECONDS=Integer.getInteger("vesper.bench.length",60);
    static final long LENGTH=(SECONDS>0?SECONDS:60)*SECOND;
    private static final int AUTO=Integer.getInteger("vesper.bench.auto",-1);
    private static boolean pending=AUTO>=0,waiting,spin,measuring;
    private static long spawn,started,sampleStart,last,heapSum,heapMax,gcCount,gcMs;
    private static float yaw,pitch;
    private static WeakReference<class_746> owner;
    private static long[] frames;
    private static int count;
    private static List<GarbageCollectorMXBean> collectors;
    public static boolean running(){return owner!=null;}
    private static boolean local(class_310 mc){
        return mc.method_1496()&&!mc.method_1576().method_3860(); // Exclude worlds open to LAN.
    }
    static void start(){
        var mc=Hud.game();var p=mc.field_1724;if(p==null||running())return;
        pending=false;owner=new WeakReference<>(p);
        spin="spin".equals(System.getProperty("vesper.bench.path"))&&local(mc);
        if(spin){yaw=p.method_36454();pitch=p.method_36455();}
        collectors=ManagementFactory.getGarbageCollectorMXBeans();
        frames=new long[20000];count=0;heapSum=heapMax=0;measuring=false;
        started=System.nanoTime();
        say("Benchmark started. "+(spin?"Camera spinning":"Play normally")+" for "+LENGTH/SECOND+" seconds.");
    }
    private static void stop(){
        var mc=Hud.game();var p=owner.get();
        if(spin&&p!=null&&p==mc.field_1724&&local(mc)){p.method_36456(yaw);p.method_36457(pitch);}
        owner=null;
    }
    static void cancel(){if(running()){stop();frames=null;say("Benchmark cancelled.");}}
    /** Called once per rendered HUD frame. */
    public static void frame(){
        if(!running()&&!pending)return;
        var mc=Hud.game();var p=mc.field_1724;long now=System.nanoTime();
        if(!running()){
            if(p==null){waiting=false;return;}
            if(!waiting){spawn=now;waiting=true;}
            if(now-spawn>=AUTO*SECOND)start();
            return;
        }
        if(p==null||p!=owner.get()||(spin&&!local(mc))){cancel();return;}
        long elapsed=now-started;
        if(spin){p.method_36456(yaw+(float)(elapsed*18.0/SECOND));p.method_36457(0);}
        if(elapsed<WARMUP)return;
        if(!measuring){
            measuring=true;sampleStart=last=now;gcCount=gcMs=0;
            for(var bean:collectors){gcCount-=Math.max(0,bean.getCollectionCount());gcMs-=Math.max(0,bean.getCollectionTime());}
            return;
        }
        if(count==frames.length)frames=Arrays.copyOf(frames,count*2);
        frames[count++]=now-last;last=now;
        Runtime rt=Runtime.getRuntime();long heap=rt.totalMemory()-rt.freeMemory();
        heapSum+=heap;heapMax=Math.max(heapMax,heap);
        if(now-sampleStart>=LENGTH)finish();
    }
    static long remaining(){return running()?Math.max(0,(WARMUP+LENGTH-(System.nanoTime()-started))/SECOND):0;}
    private static String csv(String s){
        return s.matches("[^,\"\\r\\n]*")?s:"\""+s.replace("\"","\"\"")+"\"";
    }
    private static String flag(String key){return System.getProperty("vesper.render"+key,"default");}
    private static void finish(){
        for(var bean:collectors){gcCount+=Math.max(0,bean.getCollectionCount());gcMs+=Math.max(0,bean.getCollectionTime());}
        stop();
        var s=BenchStats.of(frames,count);frames=null;
        var loader=FabricLoader.getInstance();
        String sodium=loader.getModContainer("sodium").map(m->m.getMetadata().getVersion().getFriendlyString()).orElse("");
        String flags="render="+flag("")+";f3="+flag(".f3")+";particles="+flag(".particles");
        String header="time,average_fps,low_1_percent,low_0_1_percent,frames,tuning,preset,frame_time_spread_ms,"
            +"median_fps,p99_ms,p999_ms,gc_count,gc_ms,heap_avg_mb,heap_max_mb,label,path,render_flags,sodium";
        String line=String.format(Locale.ROOT,"%s,%.0f,%.0f,%.0f,%d,%s,%s,%.2f,%.2f,%.3f,%.3f,%d,%d,%.2f,%.2f,%s,%s,%s,%s",
            java.time.LocalDateTime.now().withNano(0),s.average(),s.low1(),s.low01(),count,
            csv(System.getProperty("vesper.tuning","unknown")),csv(System.getProperty("vesper.preset","custom")),
            s.spreadMs(),s.median(),s.p99Ms(),s.p999Ms(),gcCount,gcMs,heapSum/1048576.0/count,heapMax/1048576.0,
            csv(System.getProperty("vesper.bench.label","")),spin?"spin":"free",csv(flags),csv(sodium));
        try{
            Path file=loader.getGameDir().resolve("vesper-benchmarks.csv");
            try{Files.writeString(file,header+"\n",StandardOpenOption.CREATE_NEW);}
            catch(FileAlreadyExistsException existing){/* Preserve legacy headers. */}
            Files.writeString(file,line+"\n",StandardOpenOption.APPEND);
        }catch(Exception ex){System.err.println("Vesper benchmark: "+ex);say("Could not save benchmark.");return;}
        say(String.format(Locale.ROOT,"Benchmark: %.0f FPS average, %.0f FPS 1%% low, %.0f FPS 0.1%% low, frame times vary by %.1f ms.",s.average(),s.low1(),s.low01(),s.spreadMs()));
        if(Boolean.getBoolean("vesper.bench.quit"))Hud.game().method_1592();
    }
    private static void say(String s){var mc=Hud.game();if(mc.field_1705!=null)mc.field_1705.method_1743().method_1812(class_2561.method_43470("[Vesper] "+s));}
}
