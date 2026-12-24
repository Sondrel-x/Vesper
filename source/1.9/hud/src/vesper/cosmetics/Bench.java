package vesper.cosmetics;

import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

/**
 * Repeatable cosmetic benchmark. Draws N copies of your current outfit in front of you through the
 * real cosmetic renderer (same LOD, texture cache and render layers) and records frame times for
 * N = 0, 1, 5, 10, 25 and 50. Stand still in the same spot, same settings, and compare runs.
 * Results go to .minecraft/vesper-benchmarks/cosmetics-*.csv; nothing is uploaded.
 */
public final class Bench {
    private static final int[] COUNTS={0,1,5,10,25,50};
    private static final long WARMUP=2_000_000_000L, MEASURE=8_000_000_000L;
    private static boolean running;
    private static int stage;
    private static long stageStart;
    private static final long[] samples=new long[20000];
    private static int sampleCount;
    private static long cosmeticNanos, pendingNanos;   // pending: this frame's cost, counted only if the frame is sampled
    private static final List<String> rows=new ArrayList<>();
    static String status="";
    private Bench(){}

    static boolean running(){return running;}
    static void start(){
        if(running||class_310.method_1551().field_1724==null)return;
        running=true;stage=0;stageStart=System.nanoTime();sampleCount=0;cosmeticNanos=pendingNanos=0;rows.clear();
        rows.add("copies,avg_fps,low1_fps,low01_fps,p50_ms,p99_ms,max_ms,cosmetic_us_per_frame,frames,heap_mb,preset,outfit");
        status="Benchmark: warming up…";
    }
    static void stop(String why){running=false;status=why;}

    static void frame(long frameNanos,long now){
        if(!running)return;
        if(class_310.method_1551().field_1724==null){stop("Benchmark stopped: left the world");return;}
        long t=now-stageStart;
        long cost=pendingNanos;
        pendingNanos=0;
        if(t<WARMUP){status="Benchmark: "+COUNTS[stage]+" copies, warming up";return;}
        if(sampleCount<samples.length){
            samples[sampleCount++]=frameNanos;
            cosmeticNanos+=cost;
        }
        if(t<WARMUP+MEASURE){status="Benchmark: "+COUNTS[stage]+" copies, "+(int)((WARMUP+MEASURE-t)/1e9)+" s";return;}
        rows.add(summary());
        sampleCount=0;cosmeticNanos=0;stage++;stageStart=now;
        if(stage>=COUNTS.length)finish();
    }

    private static String summary(){
        long[] s=Arrays.copyOf(samples,sampleCount);
        Arrays.sort(s);
        double total=0;for(long v:s)total+=v;
        int n=Math.max(1,s.length);
        double avg=n/(total/1e9);
        double low1=avgOfWorst(s,.01),low01=avgOfWorst(s,.001);
        long heap=(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())>>20;
        return String.format(Locale.ROOT,"%d,%.1f,%.1f,%.1f,%.2f,%.2f,%.2f,%.1f,%d,%d,%s,%s",COUNTS[stage],avg,low1,low01,
            s.length==0?0:s[n/2]/1e6,s.length==0?0:s[Math.min(n-1,(int)(n*.99))]/1e6,s.length==0?0:s[n-1]/1e6,
            cosmeticNanos/1000.0/n,s.length,heap,Cosmetics.quality.preset,Wardrobe.selected().toString().replace(',',' '));
    }
    /** "1% low" as the average FPS of the slowest 1% of frames. */
    private static double avgOfWorst(long[] sorted,double share){
        int k=Math.max(1,(int)Math.ceil(sorted.length*share));
        double t=0;for(int i=sorted.length-k;i<sorted.length;i++)t+=sorted[i];
        return t<=0?0:k/(t/1e9);
    }
    private static void finish(){
        running=false;
        try{
            Path dir=FabricLoader.getInstance().getGameDir().resolve("vesper-benchmarks");
            Files.createDirectories(dir);
            Path out=dir.resolve("cosmetics-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))+".csv");
            Files.write(out,rows);
            var last=rows.get(rows.size()-1).split(",");var first=rows.get(1).split(",");
            status="Benchmark saved: "+out.getFileName()+" · 0 copies "+first[1]+" FPS, 50 copies "+last[1]+" FPS";
        }catch(Exception e){status="Benchmark finished, could not save: "+e.getMessage();}
    }

    /** World pass: draw the copies for the current stage. */
    public static void draw(class_4587 matrices,class_11658 world,class_11659 queue){
        if(!running)return;
        var mc=class_310.method_1551();
        var player=mc.field_1724;
        var camera=world.field_63082;
        if(player==null||camera==null||camera.field_63078==null)return;
        var av=Cosmetics.avatar(player.method_5628());
        int copies=COUNTS[stage];
        if(av==null||copies==0)return;
        long t0=System.nanoTime();
        var pos=camera.field_63078;
        double yaw=Math.toRadians(player.method_36454());
        double fx=-Math.sin(yaw),fz=Math.cos(yaw),rx=-fz,rz=fx;
        var bands=Cosmetics.quality.bands();
        for(int i=0;i<copies;i++){
            int row=i/10,col=i%10;
            double ahead=4+row*3,side=(col-4.5)*1.6;
            double x=player.method_23317()+fx*ahead+rx*side,y=player.method_23318(),z=player.method_23321()+fz*ahead+rz*side;
            double dist=Math.sqrt((x-pos.field_1352)*(x-pos.field_1352)+(y-pos.field_1351)*(y-pos.field_1351)+(z-pos.field_1350)*(z-pos.field_1350));
            if(dist>bands.cull())continue;
            int lod=dist<=bands.full()?0:dist<=bands.simple()?1:2;
            matrices.method_22903();
            matrices.method_22904(x-pos.field_1352,y-pos.field_1351,z-pos.field_1350);
            // Entity model space: flipped and turned to face away from the camera, 1.5 blocks up.
            matrices.method_22907(class_7833.field_40716.rotationDegrees(180f-player.method_36454()));
            matrices.method_22905(-1f,-1f,1f);
            matrices.method_46416(0,-1.501f,0);
            Cosmetics.drawOutfit(av,matrices,queue,0xF000F0,null,null,lod,bands,t0);
            matrices.method_22909();
        }
        pendingNanos+=System.nanoTime()-t0;
    }
}
