package vesper.hud;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import java.nio.file.*;
import java.util.*;

/** Records 60 seconds of real frame times in a world and saves the result for the launcher. */
public final class Benchmark{
    private Benchmark(){}
    static final long WARMUP=3_000_000_000L,LENGTH=60_000_000_000L;
    private static long started=-1,last;private static long[] frames=new long[0];private static int count;
    public static boolean running(){return started>=0;}
    static void start(){started=System.nanoTime();last=0;frames=new long[20000];count=0;say("Benchmark started. Play normally for 60 seconds.");}
    static void cancel(){if(running()){started=-1;say("Benchmark cancelled.");}}
    /** Called once per rendered HUD frame. */
    public static void frame(){
        if(started<0)return;long now=System.nanoTime();
        if(Hud.game().field_1724==null){cancel();return;}
        if(now-started<WARMUP){last=now;return;}
        if(last!=0){if(count==frames.length)frames=Arrays.copyOf(frames,count*2);frames[count++]=now-last;}last=now;
        if(now-started>=WARMUP+LENGTH)finish();
    }
    static long remaining(){return running()?Math.max(0,(WARMUP+LENGTH-(System.nanoTime()-started))/1_000_000_000L):0;}
    private static void finish(){
        started=-1;if(count<30){say("Benchmark needs more frames. Try again in a world.");return;}
        long total=0;for(int i=0;i<count;i++)total+=frames[i];
        var sorted=Arrays.copyOf(frames,count);Arrays.sort(sorted);
        double avg=count*1e9/total,low1=low(sorted,0.01),low01=low(sorted,0.001);
        String tuning=System.getProperty("vesper.tuning","unknown");
        String line=String.format(Locale.ROOT,"%s,%.0f,%.0f,%.0f,%d,%s",java.time.LocalDateTime.now().withNano(0),avg,low1,low01,count,tuning);
        try{Path file=FabricLoader.getInstance().getGameDir().resolve("vesper-benchmarks.csv");
            if(!Files.exists(file))Files.writeString(file,"time,average_fps,low_1_percent,low_0_1_percent,frames,tuning\n");
            Files.writeString(file,line+"\n",StandardOpenOption.APPEND);}catch(Exception ex){System.err.println("Vesper benchmark: "+ex.getMessage());}
        say(String.format(Locale.ROOT,"Benchmark: %.0f FPS average, %.0f FPS 1%% low, %.0f FPS 0.1%% low.",avg,low1,low01));
    }
    /** Average FPS over the slowest share of frames. */
    static double low(long[] sorted,double share){int n=Math.max(1,(int)Math.round(sorted.length*share));long sum=0;for(int i=sorted.length-n;i<sorted.length;i++)sum+=sorted[i];return n*1e9/sum;}
    private static void say(String s){var mc=Hud.game();if(mc.field_1705!=null)mc.field_1705.method_1743().method_1812(class_2561.method_43470("[Vesper] "+s));}
}
