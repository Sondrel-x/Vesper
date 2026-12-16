package vesper.render.startup;

import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_310;
import vesper.render.VesperRender;

public final class StartupTimer{
    private StartupTimer(){}
    private static StartupReport report;
    private static Path path;
    private static long baseMs,baseNs;
    private static boolean loaded,screen,joined,playerFrame;

    public static void init(){
        try{
            String option=System.getProperty("vesper.render.startup");
            if("off".equals(option)||!("on".equals(option)||VesperRender.ON)||report!=null)return;
            var runtime=ManagementFactory.getRuntimeMXBean();
            baseMs=runtime.getUptime();
            baseNs=System.nanoTime();
            path=FabricLoader.getInstance().getGameDir().resolve("vesper-startup.json");
            String previous=Files.exists(path)?Files.readString(path):"{}";
            report=new StartupReport(runtime.getStartTime(),previous);
            mark("clientInit",baseMs);
        }catch(Throwable ignored){}
    }

    private static long now(){return baseMs+(System.nanoTime()-baseNs)/1_000_000L;}

    private static synchronized void mark(String name,long ms){
        try{
            if(report.mark(name,ms))Files.writeString(path,report.json());
        }catch(Throwable ignored){}
    }

    public static void loaded(){
        try{
            if(report==null||loaded)return;
            loaded=true;
            mark("loadFinished",now());
        }catch(Throwable ignored){}
    }

    public static void join(){
        try{
            if(report==null||joined)return;
            joined=true;
            mark("worldJoin",now());
        }catch(Throwable ignored){}
    }

    public static void frame(class_310 client){
        try{
            if(report==null||(screen&&playerFrame))return;
            if(!screen&&loaded&&client.field_1755!=null){
                screen=true;
                mark("firstScreen",now());
                System.out.println("Vesper Render startup: "+report.summary());
            }
            if(!playerFrame&&joined&&client.field_1687!=null&&client.field_1724!=null){
                playerFrame=true;
                mark("playerFrame",now());
            }
        }catch(Throwable ignored){}
    }

    public static long reloadStart(){return loaded?System.nanoTime():0;}

    public static void observe(long start,CompletableFuture<?> future){
        try{
            if(start!=0&&future!=null)future.whenComplete((value,error)->{
                try{
                    long duration=(System.nanoTime()-start)/1_000_000L;
                    synchronized(StartupTimer.class){
                        report.reload(duration);
                        Files.writeString(path,report.json());
                    }
                }catch(Throwable ignored){}
            });
        }catch(Throwable ignored){}
    }
}
