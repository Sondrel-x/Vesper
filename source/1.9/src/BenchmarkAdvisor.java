import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.ToDoubleFunction;

final class BenchmarkAdvisor {
    private BenchmarkAdvisor(){}
    record Setup(String label,String path,String preset,String tuning,String flags,String sodium,String scene,String backend){}
    record Row(Setup setup,double average,double low1,double low01,double spread,double menuOpen){}
    record Group(Setup setup,int runs,double average,double low1,double low01,double spread,double menuOpen){
        int needed(){return Math.max(0,3-runs);}
        String description(){
            return (setup.backend.equals("vulkan")?"VulkanMod ":setup.backend.equals("opengl")?"OpenGL ":"")+(setup.label.isEmpty()?"":setup.label+" ")+setup.tuning+" "+setup.flags+
                String.format(Locale.ROOT," (%d runs, %.1f avg FPS, %.1f 1%% low)",runs,average,low1);
        }
    }
    record Change(double before,double after){
        double percent(){return before==0?Double.NaN:(after-before)*100/before;}
        boolean withinNoise(){return Math.abs(percent())<3;}
    }
    record Comparison(Change average,Change low1,Change low01,Change spread,Change menuOpen){
        boolean wins(){
            double avg=average.percent(), low=low1.percent();
            return (avg>=3 || low>=3) && avg>=-3 && low>=-3;
        }
    }

    // Benchmark.finish appends fixed-position fields even under the original header.
    static List<Row> read(Path csv)throws IOException{
        var rows=new ArrayList<Row>();
        try(var reader=Files.newBufferedReader(csv)){
            for(String line;(line=reader.readLine())!=null;){
                try{
                    var c=fields(line);
                    if(c.size()<7 || c.get(0).isEmpty() || Long.parseLong(c.get(4))<=0)continue;
                    while(c.size()<26)c.add("");
                    var setup=new Setup(c.get(15),c.get(16),c.get(6),c.get(5),c.get(17),c.get(18),c.get(24),c.get(25));
                    double avg=number(c.get(1)), low=number(c.get(2)), tail=number(c.get(3));
                    if(!(avg>0 && low>=0 && tail>=0))continue;
                    rows.add(new Row(setup,avg,low,tail,number(c.get(7)),number(c.get(19))));
                }catch(IllegalArgumentException malformed){/* Skip headers and incomplete writes. */}
            }
        }
        return rows;
    }
    private static double number(String field){
        if(field.isEmpty())return Double.NaN;
        double n=Double.parseDouble(field);
        if(!Double.isFinite(n)||n<0)throw new IllegalArgumentException();
        return n;
    }
    private static List<String> fields(String line){
        var out=new ArrayList<String>();
        var value=new StringBuilder();
        boolean quoted=false,closed=false;
        for(int i=0;i<line.length();i++){
            char ch=line.charAt(i);
            if(quoted){
                if(ch!='"')value.append(ch);
                else if(i+1<line.length() && line.charAt(i+1)=='"'){value.append('"');i++;}
                else {quoted=false;closed=true;}
            }else if(ch==','){
                out.add(value.toString().strip());value.setLength(0);closed=false;
            }else if(closed)throw new IllegalArgumentException();
            else if(ch=='"' && value.isEmpty())quoted=true;
            else if(ch=='"')throw new IllegalArgumentException();
            else value.append(ch);
        }
        if(quoted)throw new IllegalArgumentException();
        out.add(value.toString().strip());
        return out;
    }

    private static double median(List<Row> rows,ToDoubleFunction<Row> metric){
        double[] v=rows.stream().mapToDouble(metric).filter(Double::isFinite).sorted().toArray();
        return v.length==0?Double.NaN:(v[(v.length-1)/2]+v[v.length/2])/2;
    }
    static List<Group> groups(List<Row> rows){
        var buckets=new LinkedHashMap<Setup,List<Row>>();
        for(var r:rows)buckets.computeIfAbsent(r.setup,k->new ArrayList<>()).add(r);
        var result=new ArrayList<Group>();
        buckets.forEach((s,r)->result.add(new Group(s,r.size(),median(r,Row::average),
            median(r,Row::low1),median(r,Row::low01),median(r,Row::spread),median(r,Row::menuOpen))));
        return result;
    }
    static Comparison compare(Group a,Group b){
        return new Comparison(new Change(a.average,b.average),new Change(a.low1,b.low1),
            new Change(a.low01,b.low01),new Change(a.spread,b.spread),new Change(a.menuOpen,b.menuOpen));
    }

    // Labels identify sample sets. Only recorded settings can establish a one-variable test.
    private static boolean eligible(Setup s){
        return !s.path.isEmpty() && !s.preset.isEmpty() && !s.tuning.isEmpty() && !s.tuning.equals("unknown")
            && s.flags.matches("render=(on|off|default);f3=(default|off|100|250|500|1000);particles=(default|on|off)");
    }
    private static boolean pair(Setup a,Setup b){
        if(!a.path.equals(b.path)||!a.preset.equals(b.preset)||!a.scene.equals(b.scene))return false;
        if(!a.backend.equals(b.backend))
            return Set.of(a.backend,b.backend).equals(Set.of("vulkan","opengl"))
                && a.tuning.equals(b.tuning)&&a.flags.equals(b.flags);
        if(!a.sodium.equals(b.sodium))return false;
        String[] x=a.flags.split(";"), y=b.flags.split(";");
        int changes=a.tuning.equals(b.tuning)?0:1;
        for(int i=0;i<x.length;i++)if(!x[i].equals(y[i]))changes++;
        return changes==1;
    }
    static List<String> recommend(List<Row> rows){
        // Backend-trial runs report their own, stricter verdict (BackendTrial); keep them out of these pairings.
        var setups=groups(rows).stream().filter(g->eligible(g.setup)&&!g.setup.label.startsWith("backend-trial-")).toList();
        var lines=new ArrayList<String>();
        int needed=6;
        for(int i=0;i<setups.size();i++){
            Group a=setups.get(i);
            needed=Math.min(needed,a.needed()+3);
            for(int j=i+1;j<setups.size();j++){
                Group b=setups.get(j);
                if(!pair(a.setup,b.setup))continue;
                int missing=a.needed()+b.needed();
                String context=a.setup.path+" / "+a.setup.preset+" - ";
                Group winner=null;
                if(missing==0){
                    if(compare(a,b).wins())winner=b;
                    else if(compare(b,a).wins())winner=a;
                }
                if(winner!=null){
                    Group other=winner==a?b:a;
                    lines.addFirst(context+"Prefer "+winner.description()+" over "+other.description());
                }else lines.add(context+"no measured difference yet. "+a.description()+" vs "+b.description()+
                    ". More runs needed for minimum: "+a.needed()+" and "+b.needed()+".");
            }
        }
        if(lines.isEmpty())lines.add("no measured difference yet. Need at least "+needed+
            " more runs for a matched pair (3 per setup, change one setting).");
        return lines;
    }
    static String[] lines(Path gameDir){
        try{
            Path csv=gameDir.resolve("vesper-benchmarks.csv");
            List<Row> rows=Files.notExists(csv)?List.of():read(csv);
            var out=new ArrayList<String>();
            out.add(rows.size()+" runs measured on this computer. Comparing medians.");
            var advice=recommend(rows);
            advice.stream().limit(3).forEach(out::add);

            return out.toArray(String[]::new);
        }catch(IOException e){return new String[]{"Could not read benchmarks measured on this computer."};}
    }
}
