import java.lang.management.ManagementFactory;
import java.util.*;

/**
 * Java settings for the game process.
 *
 * Minecraft allocates short-lived objects every frame. The JVM's defaults are
 * tuned for throughput on servers, which shows up in game as periodic frame
 * spikes when the collector pauses. These presets keep pauses short instead.
 * Every flag here exists in Java 21 and Java 25, the two runtimes Vesper ships.
 */
final class Tuning {
    static final String BALANCED="balanced", LOW_LATENCY="low-latency", PLAIN="plain";
    static final String[] MODES={BALANCED,LOW_LATENCY,PLAIN};
    static String label(String mode){
        return switch(mode){
            case LOW_LATENCY -> "Low latency (ZGC) · smoothest frame times, uses more memory";
            case PLAIN -> "Java defaults · only sets the memory limit";
            default -> "Balanced (tuned G1) · recommended for most players";
        };
    }
    static String mode(Properties personal){
        String m=personal.getProperty("collector",BALANCED);
        return Arrays.asList(MODES).contains(m)?m:BALANCED;
    }

    static List<String> jvm(int memoryGb,int javaFeature,String mode){
        var args=new ArrayList<String>();
        args.add("-Xmx"+memoryGb+"G");
        if(mode.equals(PLAIN))return args;
        // A fixed heap avoids resize pauses while you play. Pages are only touched when used.
        args.add("-Xms"+memoryGb+"G");
        if(mode.equals(LOW_LATENCY)){
            args.add("-XX:+UseZGC");
            // Generational ZGC is the default from Java 23 and the only mode from Java 24.
            if(javaFeature<23)args.add("-XX:+ZGenerational");
        }else{
            args.addAll(List.of(
                "-XX:+UnlockExperimentalVMOptions",
                "-XX:+UseG1GC",
                "-XX:MaxGCPauseMillis=40",
                "-XX:G1NewSizePercent=20",
                "-XX:G1ReservePercent=20",
                "-XX:G1HeapRegionSize="+(memoryGb>=8?"32M":"16M"),
                "-XX:+ParallelRefProcEnabled",
                "-XX:+UseStringDeduplication"));
        }
        // Java 25 packs object headers into 8 bytes: less memory and less collector work.
        if(javaFeature>=25)args.add("-XX:+UseCompactObjectHeaders");
        // Mods sometimes call System.gc(), which forces a full pause mid-game.
        args.add("-XX:+DisableExplicitGC");
        // Java writes timing counters to a memory-mapped file; on slow disks that stalls frames.
        args.add("-XX:+PerfDisableSharedMem");
        return args;
    }

    /** Physical memory in GB, or 0 when the platform does not say. */
    static long systemMemoryGb(){
        try{
            if(ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os)
                return Math.round(os.getTotalMemorySize()/(1024.0*1024*1024));
        }catch(Throwable ignored){}
        return 0;
    }

    /**
     * A memory limit that fits the profile and the computer. More is not faster:
     * a heap that is too large makes each collection take longer.
     */
    /** Memory for a profile that has no setting yet: follows this computer's RAM. */
    static String defaultMemory(){return Integer.toString(recommendedMemory(systemMemoryGb(),0,false,false));}
    static int recommendedMemory(long systemGb,int modCount,boolean distantTerrain,boolean shaders){
        int want=modCount>120?8:modCount>60?6:modCount>25?5:4;
        if(distantTerrain)want=Math.max(want,6);
        if(shaders)want+=1;
        if(systemGb<=0)return Math.min(want,4);
        // Leave room for the operating system, the GPU driver and the launcher itself.
        // Never more than half; on 8 GB machines 3 GB keeps Windows and the browser responsive.
        int cap=(int)(systemGb<=8?Math.max(2,Math.min(3,systemGb/2)):systemGb/2);
        return (int)Math.clamp(want,2,Math.max(2,cap));
    }
}
