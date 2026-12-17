import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/**
 * "Find the fastest setup": measures OpenGL (Sodium) and VulkanMod on this computer, with this profile's own video
 * settings, and recommends one. Minecraft is started a few times on its own: a warm-up that builds a seeded
 * benchmark world, then three runs per backend in the order OpenGL, VulkanMod, VulkanMod, OpenGL, OpenGL, VulkanMod
 * so heat and caching affect both alike. Each run is the HUD's 40-second camera-spin benchmark.
 *
 * A backend is only called faster when every one of its runs beat every run of the other on average FPS or on the
 * 1% low (the exact one-sided permutation p for 3 vs 3 is 0.05), by at least 5% in the median, and the other
 * smoothness measures are not clearly worse. Otherwise the result is "no clear difference" and OpenGL is suggested,
 * because more mods (shaders, distant terrain) work with it. Nothing is estimated; every number comes from the runs.
 *
 * The profile's backend is restored afterwards unless the person picks the suggested one. The benchmark world is
 * removed. options.txt is never changed.
 */
final class BackendTrial {
    private BackendTrial(){}
    static final String WORLD="vesper-backend-trial", SEED="8675309", MARK="backendTrialWorld";
    static final int RUN_SECONDS=40;

    record Step(RenderBackend backend,boolean warmup){}
    static List<Step> plan(){
        var o=RenderBackend.OPENGL;var v=RenderBackend.VULKAN;
        return List.of(new Step(o,true),new Step(o,false),new Step(v,false),new Step(v,false),new Step(o,false),new Step(o,false),new Step(v,false));
    }
    static String label(String id,Step s){return "backend-trial-"+id+(s.warmup()?"-warmup":"");}
    static Map<String,String> props(String id,Step s){
        var m=new LinkedHashMap<String,String>();
        m.put("vesper.bench.trial","true");m.put("vesper.bench.join",WORLD);m.put("vesper.bench.create",SEED);
        m.put("vesper.bench.auto",s.warmup()?"30":"20");m.put("vesper.bench.length",s.warmup()?"20":String.valueOf(RUN_SECONDS));
        m.put("vesper.bench.path","spin");m.put("vesper.bench.quit","true");m.put("vesper.bench.label",label(id,s));
        return m;
    }

    // ---- Decision (pure) --------------------------------------------------------------------------------
    record Stats(int runs,double average,double low1,double low01,double spread){}
    record Verdict(RenderBackend best,boolean clear,String headline,Stats opengl,Stats vulkan,List<String> notes){}

    static Stats stats(List<BenchmarkAdvisor.Row> rows){
        return new Stats(rows.size(),median(rows,BenchmarkAdvisor.Row::average),median(rows,BenchmarkAdvisor.Row::low1),
            median(rows,BenchmarkAdvisor.Row::low01),median(rows,BenchmarkAdvisor.Row::spread));
    }
    private static double median(List<BenchmarkAdvisor.Row> rows,java.util.function.ToDoubleFunction<BenchmarkAdvisor.Row> f){
        double[] v=rows.stream().mapToDouble(f).filter(Double::isFinite).sorted().toArray();
        return v.length==0?Double.NaN:(v[(v.length-1)/2]+v[v.length/2])/2;
    }
    static double pct(double before,double after){return before>0?(after-before)*100/before:Double.NaN;}
    /** Every run of a beats every run of b on this measure. */
    static boolean separated(List<BenchmarkAdvisor.Row> a,List<BenchmarkAdvisor.Row> b,java.util.function.ToDoubleFunction<BenchmarkAdvisor.Row> f){
        if(a.isEmpty()||b.isEmpty())return false;
        double minA=a.stream().mapToDouble(f).min().orElse(Double.NaN),maxB=b.stream().mapToDouble(f).max().orElse(Double.NaN);
        return minA>maxB;
    }
    /** a is clearly better than b. */
    static boolean beats(List<BenchmarkAdvisor.Row> a,List<BenchmarkAdvisor.Row> b){
        if(a.size()<3||b.size()<3)return false;
        Stats x=stats(a),y=stats(b);
        boolean faster=separated(a,b,BenchmarkAdvisor.Row::average)&&pct(y.average(),x.average())>=5;
        boolean smoother=separated(a,b,BenchmarkAdvisor.Row::low1)&&pct(y.low1(),x.low1())>=5;
        boolean noWorse=pct(y.low1(),x.low1())>=-3&&pct(y.average(),x.average())>=-3
            &&!(pct(y.low01(),x.low01())<-10)&&!(Double.isFinite(x.spread())&&Double.isFinite(y.spread())&&x.spread()>y.spread()*1.15+0.05);
        return (faster||smoother)&&noWorse;
    }
    static Verdict decide(List<BenchmarkAdvisor.Row> gl,List<BenchmarkAdvisor.Row> vk,String vulkanProblem){
        Stats g=stats(gl),v=stats(vk);var notes=new ArrayList<String>();
        if(vulkanProblem!=null)
            return new Verdict(RenderBackend.OPENGL,true,"Use OpenGL (Sodium): VulkanMod did not finish a run on this computer ("+vulkanProblem+").",g,v,notes);
        if(gl.size()<3||vk.size()<3)
            return new Verdict(RenderBackend.OPENGL,false,"Not enough runs finished to compare. Nothing was changed.",g,v,notes);
        notes.add(String.format(Locale.ROOT,"VulkanMod vs OpenGL (medians): average %+.0f%%, 1%% low %+.0f%%, 0.1%% low %+.0f%%.",
            pct(g.average(),v.average()),pct(g.low1(),v.low1()),pct(g.low01(),v.low01())));
        if(beats(vk,gl))return new Verdict(RenderBackend.VULKAN,true,"VulkanMod is faster on this computer.",g,v,notes);
        if(beats(gl,vk))return new Verdict(RenderBackend.OPENGL,true,"OpenGL (Sodium) is faster on this computer.",g,v,notes);
        // Same speed within the noise, e.g. both at an FPS limit or V-Sync.
        notes.add("Both reached about the same speed (an FPS limit or V-Sync can cause this). OpenGL works with more mods, such as shaders and distant terrain.");
        return new Verdict(RenderBackend.OPENGL,false,"No clear difference on this computer.",g,v,notes);
    }

    // ---- Running it -------------------------------------------------------------------------------------
    static boolean available(Vesper app,Engine.Profile p){
        return p!=null&&p.hud()&&!p.kind().equals("Custom")&&app.e.catalog.stream().anyMatch(m->m.slug().equals("vulkanmod"));
    }
    static Path world(Engine.Profile p){return p.game().resolve("saves").resolve(WORLD);}

    static void start(Vesper app,Engine.Profile p){
        if(!available(app,p)){JOptionPane.showMessageDialog(app,"This profile can't switch rendering backends.","Find the fastest setup",JOptionPane.INFORMATION_MESSAGE);return;}
        try{
            var settings=ProfileUpgrade.settings(p.dir(),"vesper.properties");
            boolean ours="created".equals(Engine.read(settings).getProperty(MARK));
            if(Files.exists(world(p))&&!ours){
                JOptionPane.showMessageDialog(app,"This profile already has a world called \""+WORLD+"\". Rename it to run the test.","Find the fastest setup",JOptionPane.WARNING_MESSAGE);return;
            }
            var off=new ArrayList<String>();
            var loads=app.e.chosenForOpenGL(p,new HashSet<>(app.e.extras(p))).stream().map(Engine.Mod::slug).collect(java.util.stream.Collectors.toSet());
            RenderBackend.reasons(app.e.catalog).forEach((slug,why)->{if(loads.contains(slug)&&!slug.equals("sodium"))off.add(PerformanceChoices.names.getOrDefault(slug,slug));});
            int minutes=plan().size()*2+1;
            String text="<html><body style='width:420px'>Vesper will start Minecraft "+plan().size()+" times (about "+minutes+" minutes) to measure "
                +"OpenGL (Sodium) and VulkanMod on this computer with your video settings, then recommend the faster one."
                +"<br><br>Each run opens a benchmark world (removed afterwards), turns the camera for "+RUN_SECONDS+" seconds and closes."
                +" Please leave the computer alone and close other games until it finishes; they would make the result unreliable."
                +(off.isEmpty()?"":"<br><br>Turned off during the VulkanMod runs: "+String.join(", ",off)+".")
                +"<br><br>Your profile is set back to how it is now unless you choose the recommended setup.</body></html>";
            if(JOptionPane.showOptionDialog(app,text,"Find the fastest setup",JOptionPane.DEFAULT_OPTION,JOptionPane.QUESTION_MESSAGE,null,
                new String[]{"Start","Cancel"},"Start")!=0)return;
            var props=Engine.read(settings);props.setProperty(MARK,"created");Engine.save(settings,props);
            new Run(app,p,RenderBackend.read(p),Long.toString(System.currentTimeMillis(),36)).next();
        }catch(IOException ex){JOptionPane.showMessageDialog(app,Vesper.message(ex),"Find the fastest setup",JOptionPane.ERROR_MESSAGE);}
    }

    /** One trial, stepped on the UI thread from each game's exit. */
    static final class Run{
        final Vesper app;final Engine.Profile p;final RenderBackend original;final String id;final List<Step> steps=plan();
        int index;String vulkanProblem;
        Run(Vesper app,Engine.Profile p,RenderBackend original,String id){this.app=app;this.p=p;this.original=original;this.id=id;}
        Path csv(){return p.game().resolve("vesper-benchmarks.csv");}
        List<BenchmarkAdvisor.Row> rows(String label,RenderBackend backend){
            try{
                if(Files.notExists(csv()))return List.of();
                String b=backend==RenderBackend.VULKAN?"vulkan":"opengl";
                return BenchmarkAdvisor.read(csv()).stream().filter(r->r.setup().label().equals(label)&&r.setup().backend().equals(b)).toList();
            }catch(IOException e){return List.of();}
        }
        void next(){
            if(index>=steps.size()){finish(null);return;}
            Step s=steps.get(index);
            if(s.backend()==RenderBackend.VULKAN&&vulkanProblem!=null){index++;next();return;}
            int before=rows(label(id,s),s.backend()).size();long started=System.currentTimeMillis();
            try{RenderBackend.write(p,s.backend());}catch(IOException e){finish("Could not switch backend: "+Vesper.message(e));return;}
            app.status.setText("Finding the fastest setup: run "+(index+1)+" of "+steps.size()+" ("+(s.backend()==RenderBackend.VULKAN?"VulkanMod":"OpenGL")+(s.warmup()?", warm-up":"")+")…");
            try{
                app.runGame(p,false,null,new Vesper.Watch(props(id,s),proc->{
                    boolean measured=rows(label(id,s),s.backend()).size()>before;
                    if(!measured){
                        int code=proc.exitValue();
                        boolean crashed=code!=0||CrashReport.find(p,started)!=null;
                        if(!crashed){finish("Minecraft was closed before run "+(index+1)+" finished.");return;}
                        if(s.backend()!=RenderBackend.VULKAN){finish("The OpenGL run did not finish (exit code "+code+").");return;}
                        vulkanProblem="it stopped with exit code "+code;index=steps.size();next();return;
                    }
                    index++;
                    // A short pause so the previous game's files and GPU memory are released before the next start.
                    var t=new javax.swing.Timer(4000,ev->next());t.setRepeats(false);t.start();
                },problem->finish(problem)));
            }catch(Exception e){finish(Vesper.message(e));}
        }
        void finish(String stopped){
            try{RenderBackend.write(p,original);}catch(IOException ignored){}
            cleanup();
            var gl=rows(label(id,new Step(RenderBackend.OPENGL,false)),RenderBackend.OPENGL);
            var vk=rows(label(id,new Step(RenderBackend.VULKAN,false)),RenderBackend.VULKAN);
            if(stopped!=null){
                app.status.setText("Finding the fastest setup stopped.");
                JOptionPane.showMessageDialog(app,stopped+"\nNothing was changed; "+p.name()+" is set back to "+name(original)+".","Find the fastest setup",JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            var v=decide(gl,vk,vulkanProblem);
            app.status.setText(v.headline());
            show(v);
        }
        void cleanup(){
            Path w=world(p);
            try{
                if(Files.isDirectory(w,LinkOption.NOFOLLOW_LINKS)&&w.toRealPath().getParent().equals(p.game().resolve("saves").toRealPath()))
                    try(var walk=Files.walk(w)){for(Path f:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}
                var settings=ProfileUpgrade.settings(p.dir(),"vesper.properties");
                var props=Engine.read(settings);props.remove(MARK);Engine.save(settings,props);
            }catch(IOException ignored){ /* Removed on the next trial (the mark stays). */ }
        }
        void show(Verdict v){
            var text=new StringBuilder("<html><body style='width:440px'><b>").append(esc(v.headline())).append("</b><br><br><table cellpadding=3>")
                .append("<tr><td></td><td>Average</td><td>1% low</td><td>0.1% low</td><td>Runs</td></tr>");
            row(text,"OpenGL (Sodium)",v.opengl());row(text,"VulkanMod",v.vulkan());
            text.append("</table>");
            for(String n:v.notes())text.append("<br>").append(esc(n));
            text.append("<br><br>Measured with your video settings in a seeded test world. Results are saved with your other benchmarks.</body></html>");
            boolean offer=v.clear()&&v.best()!=original;
            String[] choices=offer?new String[]{"Use "+name(v.best()),"Keep "+name(original)}:new String[]{"OK"};
            int choice=JOptionPane.showOptionDialog(app,text.toString(),"Find the fastest setup",JOptionPane.DEFAULT_OPTION,JOptionPane.INFORMATION_MESSAGE,null,choices,choices[0]);
            if(offer&&choice==0){
                try{RenderBackend.write(p,v.best());app.status.setText(p.name()+" now uses "+name(v.best())+". Press Play.");}
                catch(IOException e){JOptionPane.showMessageDialog(app,Vesper.message(e),"Find the fastest setup",JOptionPane.ERROR_MESSAGE);}
            }
        }
        private static void row(StringBuilder t,String name,Stats s){
            t.append("<tr><td>").append(name).append("</td>");
            for(double d:new double[]{s.average(),s.low1(),s.low01()})t.append("<td>").append(Double.isFinite(d)?Math.round(d)+" FPS":"-").append("</td>");
            t.append("<td>").append(s.runs()).append("</td></tr>");
        }
        private static String esc(String s){return s.replace("&","&amp;").replace("<","&lt;");}
    }
    static String name(RenderBackend b){return b==RenderBackend.VULKAN?"VulkanMod":"OpenGL (Sodium)";}
}
