import java.nio.file.*;
import java.util.*;

class BenchmarkAdvisorTest {
    static String run(int avg,int low,String label,String render){
        return "now,"+avg+","+low+",20,6000,balanced,fast,2.5,,,,,,,,"+label+
            ",menus,render="+render+";f3=default;particles=default,0.6,12,18,9,14,6\n";
    }
    static String advice(Path csv,String text)throws Exception{
        Files.writeString(csv,text);
        return String.join("\n",BenchmarkAdvisor.lines(csv.getParent()));
    }
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("advisor"),csv=dir.resolve("vesper-benchmarks.csv");
        try{
            String header="time,average_fps,low_1_percent,low_0_1_percent,frames,tuning,preset\n";
            String old=header+"then,90,40,10,100,plain,fast\nthen,91,41,11,101,plain,fast,3\n";
            String a=run(100,50,"\"A, \"\"old\"\"\"","default");
            String b=run(99,60,"B","on");
            String bad="broken\n"+b.replace("99","NaN")+b.replace("60,","oops,")+"\"unfinished\n";
            String shortSet=old+bad+a.repeat(3)+b.repeat(2);
            String result=advice(csv,shortSet);
            assert result.contains("no measured difference yet") && result.contains("0 and 1"):result;
            assert BenchmarkAdvisor.read(csv).size()==7;
            result=advice(csv,shortSet+run(75,35,"B","on"));
            assert result.contains("measured on this computer") && result.contains("Prefer B")
                && result.contains("3 runs, 99.0 avg FPS, 60.0 1% low") && result.contains("A, \"old\""):result;
            var groups=BenchmarkAdvisor.groups(BenchmarkAdvisor.read(csv));
            var diff=BenchmarkAdvisor.compare(groups.get(1),groups.get(2));
            assert diff.average().withinNoise() && diff.low1().percent()==20;
            assert diff.menuOpen().after()==12 && diff.spread().before()==2.5 && diff.low01().after()==20;
            assert Double.isNaN(groups.getFirst().menuOpen());
            String base=header+a.repeat(3);
            for(String other:List.of(run(102,51,"B","on"),run(95,60,"B","on"),
                    b.replace("menus","spin"),b.replace("balanced","plain"),b.replace("0.6","0.7"))){
                result=advice(csv,base+other.repeat(3));
                assert result.contains("no measured difference yet") && !result.contains("Prefer"):result;
            }
            assert advice(csv,base+b.replace("render=on","render=default").replace("balanced","plain").repeat(3))
                .contains("Prefer B plain");
            String gl=run(100,50,"","default").strip()+",world,opengl\n";
            String vk=run(120,60,"","default").replace(",0.6,",",,").strip()+",world,vulkan\n";
            assert advice(csv,gl.repeat(3)+vk.repeat(3)).contains("Prefer VulkanMod");
            assert advice(csv,gl.repeat(3)+vk.replace("120","80").replace(",60,",",40,").repeat(3)).contains("Prefer OpenGL");
            assert !advice(csv,gl.repeat(3)+vk.repeat(2)).contains("Prefer");
            assert !advice(csv,gl.repeat(3)+vk.replace("world","other").repeat(3)).contains("Prefer");
            System.out.println("BenchmarkAdvisorTest passed");
        }finally{Files.deleteIfExists(csv);Files.deleteIfExists(dir);}
    }
}
