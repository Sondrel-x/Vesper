import java.util.Arrays;
import vesper.hud.BenchStats;

public class BenchmarkStatsTest{
    public static void main(String[] args){
        assert BenchStats.scene("particles, f3,f3").equals("f3,particles");
        assert BenchStats.scene("particles").equals("particles");
        assert BenchStats.scene("nof3").isEmpty();
        long[] frames=new long[1000];Arrays.fill(frames,10_000_000);
        assert BenchStats.of(frames,1000).equals(new BenchStats(100,100,100,100,0,10,10));
        frames[0]=100_000_000;
        var s=BenchStats.of(frames,1000);
        assert s.low01()==10 && s.low1()==1e4/190;
        assert s.median()==100 && s.average()==1e6/10090;
        assert s.p999Ms()==10 && s.p99Ms()==10; // Rank 999 excludes the single worst frame.
        assert Math.abs(s.spreadMs()-90*Math.sqrt(.001*.999))<1e-9;
        assert BenchStats.of(frames,999).p999Ms()==100;
        assert BenchStats.of(frames,1).low1()==10;
        assert BenchStats.of(frames,2).median()==55;
        assert BenchStats.of(new long[0],0).average()==0;
        assert BenchStats.spikeMedianMs(java.util.List.of(900_000_000L,3_000_000L,12_000_000L))==12;
        assert BenchStats.spikeMedianMs(java.util.List.of(900_000_000L,3_000_000L,12_000_000L,5_000_000L))==8.5;
        assert Double.isNaN(BenchStats.spikeMedianMs(java.util.List.of()));
        System.out.println("BenchmarkStatsTest passed.");
    }
}
