package vesper.hud;
import java.util.Arrays;

/** Frame intervals in nanoseconds. Percentiles use nearest rank. */
public record BenchStats(double average,double median,double low1,double low01,double spreadMs,double p99Ms,double p999Ms){
    public static String scene(String list){
        var names=Arrays.stream(list.split(",")).map(String::strip).toList();
        return names.contains("f3")?(names.contains("particles")?"f3,particles":"f3"):
            names.contains("particles")?"particles":"";
    }
    public static BenchStats of(long[] frames,int count){
        if(count==0)return new BenchStats(0,0,0,0,0,0,0);
        long[] sorted=Arrays.copyOf(frames,count);Arrays.sort(sorted);
        double mean=fps(sorted,count),ns=1e9/mean,variance=0;
        for(long frame:sorted){double d=frame-ns;variance+=d*d;}
        double median=(1e9/sorted[(count-1)/2]+1e9/sorted[count/2])/2;
        return new BenchStats(mean,median,fps(sorted,Math.max(1,(int)Math.round(count*.01))),
            fps(sorted,Math.max(1,(int)Math.round(count*.001))),Math.sqrt(variance/count)/1e6,
            sorted[count-1-count/100]/1e6,sorted[count-1-count/1000]/1e6);
    }
    /** Median of per-transition maxima in nanoseconds, returned in milliseconds. */
    public static double spikeMedianMs(java.util.List<Long> spikes){
        long[] sorted=spikes.stream().mapToLong(Long::longValue).sorted().toArray();
        int n=sorted.length;
        return n==0?Double.NaN:(sorted[(n-1)/2]/1e6+sorted[n/2]/1e6)/2;
    }
    private static double fps(long[] sorted,int n){
        long sum=0;for(int i=sorted.length-n;i<sorted.length;i++)sum+=sorted[i];
        return n*1e9/sum;
    }
}
