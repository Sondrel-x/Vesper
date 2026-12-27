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
 * 1% low, by at least 5% in the median, and the other smoothness measures are not clearly worse. (For one fixed
 * direction and measure, complete separation at 3 vs 3 has chance 1/20; checking both directions and two measures
 * makes this a strict screening rule rather than an exact p = 0.05 test.) Otherwise the result is "no clear difference"
 * and OpenGL is suggested, because more mods (shaders, distant terrain) work with it. Nothing is estimated; every
 * number comes from the runs.
 *
 * The profile's backend is restored afterwards unless the person picks the suggested one, and its mods are brought back
 * in line. The trial's own benchmark world is removed. The launcher never edits options.txt; the trial refuses to run
 * on battery, where laptop mode would change settings between runs.
 */
final class BackendTrial {
    private BackendTrial(){}
    static final String SEED="8675309";
    static final int RUN_SECONDS=40;

    record Step(RenderBackend backend,boolean warmup){}
    static List<Step> plan(){
        var o=RenderBackend.OPENGL;var v=RenderBackend.VULKAN;
        return List.of(new Step(o,true),new Step(o,false),new Step(v,false),new Step(v,false),new Step(o,false),new Step(o,false),new Step(v,false));
    }
    static String label(String id,Step s){return "backend-trial-"+id+(s.warmup()?"-warmup":"");}
    static Map<String,String> props(String id,Step s){
        var m=new LinkedHashMap<String,String>();
        m.put("vesper.bench.trial","true");m.put("vesper.bench.join",worldName(id));m.put("vesper.bench.create",SEED);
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
    // Safety (Codex review of 2fa014f): one trial per profile at a time; a recovery record is written before anything
    // changes, so a closed launcher is repaired on the next launch; the trial's world has a unique name and is only
    // deleted when it carries this trial's token (written after the trial's own game created it), never through links.
    static final String PREFIX="vesper-backend-trial-", TOKEN="vesper-backend-trial.token", REC_ID="backendTrial.id", REC_ORIGINAL="backendTrial.original";
    static final long RUN_LIMIT_MS=8*60_000;
    private static final Set<Path> ACTIVE=new HashSet<>();

    static boolean hudActive(Engine.Profile p){
        try{return Content.active(Engine.read(Content.stateFile(p)),p.hudName());}catch(IOException e){return false;}
    }
    static boolean available(Vesper app,Engine.Profile p){
        // Benchmark.csv currently distinguishes only VulkanMod and OpenGL. Never score an engine run as OpenGL.
        try{if(p!=null&&RenderBackend.requested(p))return false;}catch(IOException unreadable){return false;}
        return p!=null&&p.hud()&&!p.kind().equals("Custom")&&hudActive(p)&&app.e.catalog.stream().anyMatch(m->m.slug().equals("vulkanmod"));
    }
    static String worldName(String id){return PREFIX+id;}
    // Resolve ancestors independently so links above the profile are allowed, but junctions inside it are not.
    static boolean plainDirectory(Path path)throws IOException{
        Path parent=path.toAbsolutePath().getParent();
        return parent!=null&&Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)
            &&path.toRealPath().equals(parent.toRealPath().resolve(path.getFileName()));
    }
    static void checkTrialPath(Engine.Profile p)throws IOException{
        for(Path path:List.of(p.dir(),p.game(),saves(p))){
            if(Files.notExists(path,LinkOption.NOFOLLOW_LINKS))continue;
            if(!plainDirectory(path))
                throw new IOException("Unsafe trial path: "+path);
        }
    }
    static Path saves(Engine.Profile p){return p.game().resolve("saves");}

    /** The world, only if it is this trial's: a plain folder (no links) directly in a plain saves folder, with our token. */
    static Path owned(Engine.Profile p,String id){
        try{
            if(id==null||!id.matches("[a-z0-9]{4,16}"))return null;
            Path dir=saves(p),w=dir.resolve(worldName(id));
            checkTrialPath(p);
            if(!plainDirectory(w))return null;
            Path t=w.resolve(TOKEN);
            if(!Files.isRegularFile(t,LinkOption.NOFOLLOW_LINKS)||!Files.readString(t).strip().equals(id))return null;
            return w;
        }catch(IOException e){return null;}
    }
    // Only called on process exit for a warm-up whose destination was absent at launch.
    static void markWarmup(Engine.Profile p,String id)throws IOException{
        if(!id.matches("[a-z0-9]{4,16}"))throw new IOException("Invalid trial id");
        Engine.checkSettings(p);
        Path w=saves(p).resolve(worldName(id));
        if(Files.notExists(w,LinkOption.NOFOLLOW_LINKS))return;
        checkTrialPath(p);
        if(!plainDirectory(w))
            throw new IOException("Unsafe trial world path");
        Files.writeString(w.resolve(TOKEN),id,StandardOpenOption.CREATE_NEW);
    }
    static void deleteOwned(Engine.Profile p,String id)throws IOException{
        Path w=owned(p,id);if(w==null)return;
        Path token=w.resolve(TOKEN);
        try(var walk=Files.walk(w)){ // walk does not follow links; a link inside is deleted as a link
            // The token goes last, so a delete that stops halfway can still be recognised and finished later.
            for(Path f:walk.sorted(Comparator.reverseOrder()).toList())if(!f.equals(w)&&!f.equals(token))Files.deleteIfExists(f);
        }catch(java.io.UncheckedIOException e){throw e.getCause();}
        Files.deleteIfExists(token);Files.deleteIfExists(w);
    }
    static Path settings(Engine.Profile p){return ProfileUpgrade.settings(p.dir(),"vesper.properties");}
    /** Write the recovery record. Never replaces one that is still there: it holds the only copy of the real backend. */
    static void begin(Engine.Profile p,String id,RenderBackend original)throws IOException{
        Engine.checkSettings(p);
        var props=Engine.read(settings(p));
        if(props.containsKey(REC_ID)||props.containsKey(REC_ORIGINAL))throw new IOException("An earlier backend test has not been fully undone yet. Try again in a moment.");
        // Setting the profile back afterwards would replace a value Vesper does not know.
        String now=props.getProperty("renderBackend");
        if(now!=null)saved("renderBackend",now);
        props.setProperty(REC_ID,id);props.setProperty(REC_ORIGINAL,original.name().toLowerCase(Locale.ROOT));Engine.save(settings(p),props);
    }
    /**
     * Put the backend back and remove the trial's world. The backend and its half of the record change in one save: if
     * that fails this throws with the record intact, and once it succeeds nothing later can revert the backend again.
     * A world that can't be deleted yet is returned as a message; the id stays recorded so it is retried.
     */
    private static String undo(Engine.Profile p,String id,RenderBackend original)throws IOException{
        Engine.checkSettings(p);
        if(original!=null){
            var props=Engine.read(settings(p));
            if(p.hud()&&!p.kind().equals("Custom"))props.setProperty("renderBackend",original.name().toLowerCase(Locale.ROOT));
            props.remove(REC_ORIGINAL);Engine.save(settings(p),props);
        }
        try{
            deleteOwned(p,id);
            var props=Engine.read(settings(p));props.remove(REC_ID);props.remove("backendTrialWorld");Engine.save(settings(p),props);
            if(id!=null&&id.matches("[a-z0-9]{4,16}")&&Files.exists(saves(p).resolve(worldName(id)),LinkOption.NOFOLLOW_LINKS))
                return "Vesper could not verify ownership of "+worldName(id)+" in saves. The folder was left untouched.";
            return null;
        }catch(IOException e){return "The backend test world could not be cleaned up yet ("+Vesper.message(e)+"). Vesper will try again later.";}
    }
    /**
     * Undo a trial that did not finish (launcher closed mid-trial); returns what happened, or null if there was nothing
     * to undo. Throws while the profile's backend is not its own (restore failed, or a trial is running): callers must
     * then not launch, save preferences or start a trial, since a later recovery would revert them.
     */
    static String recover(Engine.Profile p)throws IOException{
        synchronized(ACTIVE){if(ACTIVE.contains(p.dir()))throw new IOException("A backend test is running for "+p.name()+". Wait until it finishes.");}
        return recover0(p);
    }
    /** A backend name from the profile's settings. An unknown one is reported, never replaced by a guess. */
    private static RenderBackend saved(String key,String value)throws UnknownBackend{
        for(var b:RenderBackend.values())if(b.name().toLowerCase(Locale.ROOT).equals(value))return b;
        throw new UnknownBackend(key,value);
    }
    private static final class UnknownBackend extends IOException{
        UnknownBackend(String key,String value){
            super("This profile's saved rendering backend is not one Vesper knows (\""+value+"\"), so nothing was changed.\n"
                +"Open the profile folder and set "+key+" in vesper.properties to opengl or vulkan, then try again.");
        }
    }
    // start() holds the ACTIVE reservation, so it calls this unguarded body.
    private static String recover0(Engine.Profile p)throws IOException{
        try{
            var props=Engine.read(settings(p));
            String id=props.getProperty(REC_ID),was=props.getProperty(REC_ORIGINAL);
            if(id==null&&was==null)return null;
            var original=was==null?null:saved(REC_ORIGINAL,was);
            String leftover=undo(p,id,original);
            if(leftover!=null)return leftover;
            return original==null?"The leftover backend test world was cleaned up.":"An unfinished backend test was undone; "+p.name()+" is back on "+name(original)+".";
        }catch(UnknownBackend e){throw e;}
        catch(IOException e){
            throw new IOException("Could not undo an unfinished backend test, so nothing else was changed: "+Vesper.message(e)+"\nClose programs that use this profile's folder and try again.",e);
        }
    }

    static void start(Vesper app,Engine.Profile p){
        String title="Find the fastest setup";
        if(!available(app,p)){JOptionPane.showMessageDialog(app,"This profile can't switch rendering backends (the Vesper HUD must be on).",title,JOptionPane.INFORMATION_MESSAGE);return;}
        if(Battery.onBattery()){JOptionPane.showMessageDialog(app,"Plug in the charger first: on battery Vesper lowers settings, which would change the result.",title,JOptionPane.INFORMATION_MESSAGE);return;}
        if(app.busy||app.running.containsKey(p.dir())&&app.running.get(p.dir()).isAlive()){
            JOptionPane.showMessageDialog(app,"Close Minecraft for this profile first.",title,JOptionPane.INFORMATION_MESSAGE);return;}
        synchronized(ACTIVE){if(!ACTIVE.add(p.dir())){JOptionPane.showMessageDialog(app,"A test is already running for this profile.",title,JOptionPane.INFORMATION_MESSAGE);return;}}
        boolean started=false;
        try{
            checkTrialPath(p);
            String undone=recover0(p);if(undone!=null)app.status.setText(undone);
            if(Engine.read(settings(p)).containsKey(REC_ID))throw new IOException(undone); // its world is still there; keep its record
            String id=Long.toString(System.currentTimeMillis(),36);
            if(Files.exists(saves(p).resolve(worldName(id)),LinkOption.NOFOLLOW_LINKS))throw new IOException("Try again in a moment.");
            var off=new ArrayList<String>();
            var loads=app.e.chosenForOpenGL(p,new HashSet<>(app.e.extras(p))).stream().map(Engine.Mod::slug).collect(java.util.stream.Collectors.toSet());
            RenderBackend.reasons(app.e.catalog).forEach((slug,why)->{if(loads.contains(slug)&&!slug.equals("sodium"))off.add(PerformanceChoices.names.getOrDefault(slug,slug));});
            int minutes=plan().size()*2+1;
            String text="<html><body style='width:420px'>Vesper will start Minecraft "+plan().size()+" times (about "+minutes+" minutes) to measure "
                +"OpenGL (Sodium) and VulkanMod on this computer with your video settings, then recommend the faster one."
                +"<br><br>Each run opens a new benchmark world (removed afterwards), turns the camera for "+RUN_SECONDS+" seconds and closes."
                +" Please leave the computer alone and close other games until it finishes; they would make the result unreliable."
                +(off.isEmpty()?"":"<br><br>Turned off during the VulkanMod runs: "+String.join(", ",off)+".")
                +"<br><br>Your profile is set back to how it is now unless you choose the recommended setup.</body></html>";
            if(JOptionPane.showOptionDialog(app,text,title,JOptionPane.DEFAULT_OPTION,JOptionPane.QUESTION_MESSAGE,null,new String[]{"Start","Cancel"},"Start")!=0)return;
            var original=RenderBackend.read(p);
            begin(p,id,original);
            started=true;
            new Run(app,p,original,id).next();
        }catch(IOException ex){JOptionPane.showMessageDialog(app,Vesper.message(ex),title,JOptionPane.ERROR_MESSAGE);}
        finally{if(!started)synchronized(ACTIVE){ACTIVE.remove(p.dir());}}
    }

    /** One run's time limit. It counts from the game process starting, so slow sign-in or downloads neither use it up nor
     *  let it expire before there is a process to stop. */
    static final class RunLimit{
        private final int ms;private final Runnable expired;private javax.swing.Timer timer;
        RunLimit(int ms,Runnable expired){this.ms=ms;this.expired=expired;}
        void started(Process game){
            stop();
            timer=new javax.swing.Timer(ms,ev->{if(game.isAlive()){expired.run();game.destroy();}});
            timer.setRepeats(false);timer.start();
        }
        void stop(){if(timer!=null)timer.stop();}
    }

    static boolean crashEvidence(Engine.Profile p,long since){
        if(CrashReport.find(p,since)!=null)return true;
        try(var files=Files.newDirectoryStream(p.game(),"hs_err_pid*.log")){
            for(Path f:files)if(Files.getLastModifiedTime(f).toMillis()>=since)return true;
        }catch(IOException ignored){}
        return false;
    }

    /** One trial, stepped on the UI thread from each game's exit. */
    static final class Run{
        final Vesper app;final Engine.Profile p;final RenderBackend original;final String id;final List<Step> steps=plan();
        int index;String vulkanProblem;boolean done,timedOut;
        Run(Vesper app,Engine.Profile p,RenderBackend original,String id){this.app=app;this.p=p;this.original=original;this.id=id;}
        Path csv(){return p.game().resolve("vesper-benchmarks.csv");}
        List<BenchmarkAdvisor.Row> rows(String label,RenderBackend backend){
            try{
                if(Files.notExists(csv()))return List.of();
                String b=backend==RenderBackend.VULKAN?"vulkan":"opengl";
                return BenchmarkAdvisor.read(csv()).stream().filter(r->r.setup().label().equals(label)&&r.setup().backend().equals(b)&&r.setup().path().equals("spin")).toList();
            }catch(IOException e){return List.of();}
        }
        void next(){
            if(done)return;
            if(index>=steps.size()){finish(null);return;}
            Step s=steps.get(index);final int at=index;
            int before=rows(label(id,s),s.backend()).size();long started=System.currentTimeMillis();
            try{checkTrialPath(p);RenderBackend.write(p,s.backend());}catch(IOException e){finish("Could not switch backend: "+Vesper.message(e));return;}
            app.status.setText("Finding the fastest setup: run "+(index+1)+" of "+steps.size()+" ("+(s.backend()==RenderBackend.VULKAN?"VulkanMod":"OpenGL")+(s.warmup()?", warm-up":"")+")…");
            var limit=new RunLimit((int)RUN_LIMIT_MS,()->timedOut=true);
            try{
                if(s.warmup()&&!Files.notExists(saves(p).resolve(worldName(id)),LinkOption.NOFOLLOW_LINKS)){
                    finish("The test world name is already in use.");return;
                }
                app.runGame(p,false,null,new Vesper.Watch(props(id,s),limit::started,proc->{
                    limit.stop();
                    if(done||index!=at)return; // stale callback
                    boolean measured=rows(label(id,s),s.backend()).size()>before;
                    boolean crashed=crashEvidence(p,started);
                    int code=proc.exitValue();
                    String vk=s.backend()==RenderBackend.VULKAN?"VulkanMod":"OpenGL";
                    if(s.warmup())try{
                        // The trial's own game just created this world (its name is unique to this trial): mark it ours.
                        markWarmup(p,id);
                    }catch(IOException e){finish("Could not prepare the test world: "+Vesper.message(e));return;}
                    if(crashed){
                        if(s.backend()==RenderBackend.VULKAN){vulkanProblem="it crashed";index=steps.size();next();return;}
                        finish("The OpenGL run crashed, so the test stopped. Open the Performance page or the crash report for details.");return;
                    }
                    if(timedOut){finish("Run "+(at+1)+" ("+vk+") took too long and was stopped.");return;}
                    if(!measured||code!=0){finish("Run "+(at+1)+" ("+vk+") was interrupted before it finished"+(code!=0?" (exit code "+code+")":"")+".");return;}
                    index++;
                    // A short pause so the previous game's files and GPU memory are released before the next start.
                    var t=new javax.swing.Timer(4000,ev->next());t.setRepeats(false);t.start();
                },problem->{limit.stop();if(!done&&index==at)finish(problem);}));
            }catch(Exception e){limit.stop();finish(Vesper.message(e));}
        }
        void finish(String stopped){
            if(done)return;done=true;
            String restoreProblem=null,leftover=null;
            boolean cleaning=owned(p,id)!=null;
            try{leftover=undo(p,id,original);}catch(IOException e){restoreProblem=Vesper.message(e);}
            var gl=rows(label(id,new Step(RenderBackend.OPENGL,false)),RenderBackend.OPENGL);
            var vk=rows(label(id,new Step(RenderBackend.VULKAN,false)),RenderBackend.VULKAN);
            synchronized(ACTIVE){ACTIVE.remove(p.dir());}
            if(restoreProblem!=null)
                JOptionPane.showMessageDialog(app,"The profile could not be set back ("+restoreProblem+"). Vesper will try again before the next launch.","Find the fastest setup",JOptionPane.WARNING_MESSAGE);
            else if(leftover!=null)JOptionPane.showMessageDialog(app,leftover,"Find the fastest setup",JOptionPane.WARNING_MESSAGE);
            if(stopped!=null){
                if(cleaning&&restoreProblem==null&&leftover==null)stopped+="\nThe test world was removed.";
                app.status.setText("Finding the fastest setup stopped.");
                JOptionPane.showMessageDialog(app,restoreProblem!=null?stopped:stopped+"\nNothing was changed; "+p.name()+" is set back to "+name(original)+".","Find the fastest setup",JOptionPane.INFORMATION_MESSAGE);
            }else{
                var v=decide(gl,vk,vulkanProblem);
                app.status.setText(v.headline());
                show(v,restoreProblem==null);
            }
            if(restoreProblem==null)resync(); // otherwise the next launch restores the backend first, then prepares
        }
        /** Bring installed mods in line with the backend now chosen (the last run may have been VulkanMod). */
        void resync(){
            if(app.busy)return; // the next Play prepares the profile anyway
            app.work("Setting "+p.name()+" back…",updates->{app.e.prepare(p,updates);return p.name()+" is ready.";});
        }
        /** restored: the recovery record no longer holds a backend, so a choice made here can't be reverted by it. */
        void show(Verdict v,boolean restored){
            var text=new StringBuilder("<html><body style='width:440px'><b>").append(esc(v.headline())).append("</b><br><br><table cellpadding=3>")
                .append("<tr><td></td><td>Average</td><td>1% low</td><td>0.1% low</td><td>Runs</td></tr>");
            row(text,"OpenGL (Sodium)",v.opengl());row(text,"VulkanMod",v.vulkan());
            text.append("</table>");
            for(String n:v.notes())text.append("<br>").append(esc(n));
            text.append("<br><br>Measured with your video settings in a seeded test world. Results are saved with your other benchmarks.</body></html>");
            boolean offer=restored&&v.clear()&&v.best()!=original;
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
    static String name(RenderBackend b){return b==RenderBackend.ENGINE_VULKAN?b.setup:b==RenderBackend.VULKAN?"VulkanMod":"OpenGL (Sodium)";}
}
