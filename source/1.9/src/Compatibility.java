import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import javax.swing.*;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

final class Compatibility {
    record Mod(Path jar, JsonObject data, boolean nested) {
        String id(){return Net.str(data,"id");}
        String version(){return Net.str(data,"version");}
    }
    record Issue(String text, String owner, String target, boolean conflict) {}
    record Result(List<Issue> issues,Map<String,Path> files,List<String> warnings) {}
    static List<Mod> read(Path jar)throws Exception {
        var found=new ArrayList<Mod>();
        try(var zip=new ZipFile(jar.toFile())){
            var entry=zip.getEntry("fabric.mod.json");
            if(entry==null)return List.of();
            var meta=Modpack.json(zip.getInputStream(entry),1<<20);
            if(!"server".equals(Net.str(meta,"environment"))){
                found.add(new Mod(jar,meta,false));
                if(meta.has("jars"))for(var el:meta.getAsJsonArray("jars")){
                    var nested=zip.getEntry(Net.str(el.getAsJsonObject(),"file"));
                    if(nested==null||nested.getSize()>64L<<20)continue;
                    try(var in=new ZipInputStream(zip.getInputStream(nested))){
                        ZipEntry e;while((e=in.getNextEntry())!=null)if("fabric.mod.json".equals(e.getName())){
                            var m=Modpack.json(in,1<<20);
                            if(!"server".equals(Net.str(m,"environment")))found.add(new Mod(jar,m,true));break;
                        }
                    }
                }
            }
        }
        return found;
    }
    static boolean matches(String version,JsonElement spec)throws Exception{
        if(spec.isJsonArray()){for(var alternative:spec.getAsJsonArray())if(matches(version,alternative))return true;return false;}
        return VersionPredicate.parse(spec.getAsString()).test(Version.parse(version));
    }
    static List<Mod> loaderMods(Engine engine, Engine.Profile p) throws Exception {
        if (!p.loader().equals("Fabric")) return List.of();
        var game = new Game(engine.base, p);
        for (var entry : game.fabric.getAsJsonArray("libraries")) {
            var library = entry.getAsJsonObject();
            if (!Net.str(library,"name").startsWith("net.fabricmc:fabric-loader:")) continue;
            var artifact = library.getAsJsonObject("downloads").getAsJsonObject("artifact");
            var file = Game.file(artifact, game.root.resolve("libraries").resolve(Net.str(artifact,"path")));
            var stamps = Engine.read(game.root.resolve("verified-game.properties"));
            if (!game.verified(file, stamps)) game.fetch(file, stamps);
            return read(file.path());
        }
        throw new IOException("The Fabric profile is missing its loader library.");
    }

    static Result inspect(Engine.Profile p,List<Mod> bundled)throws Exception{
        var warnings=new ArrayList<String>();var issues=new ArrayList<Issue>();var files=new TreeMap<String,Path>();
        if(!p.loader().equals("Fabric"))return new Result(issues,files,warnings);
        var versions=new HashMap<String,List<String>>();
        var manifest=Modpack.loader(p,false);
        String loader=Net.str(manifest,"id");
        versions.put("fabricloader",List.of(loader.substring("fabric-loader-".length(),loader.length()-p.version().length()-1)));
        versions.put("minecraft",List.of(p.version()));
        versions.put("java",List.of(Game.resource(p.resource("game")).getAsJsonObject("javaVersion").get("majorVersion").getAsString()));
        return inspectMods(p,bundled,versions);
    }
    static Result inspectMods(Engine.Profile p,List<Mod> bundled,Map<String,List<String>> versions)throws Exception{
        var warnings=new ArrayList<String>();var issues=new ArrayList<Issue>();var files=new TreeMap<String,Path>();
        var mods=new ArrayList<Mod>();
        for (var mod : bundled) {
            if (!mod.nested()) continue;
            versions.computeIfAbsent(mod.id(), k -> new ArrayList<>()).add(mod.version());
            if (mod.data().has("provides")) for (var id : mod.data().getAsJsonArray("provides"))
                versions.computeIfAbsent(id.getAsString(), k -> new ArrayList<>()).add(mod.version());
        }
        var controls=Engine.read(Content.stateFile(p));
        if(p.hud()&&Content.active(controls,p.hudName())){
            try(var zip=new ZipInputStream(Objects.requireNonNull(Compatibility.class.getResourceAsStream("/vesper-hud.jar")))){
                ZipEntry entry;
                while((entry=zip.getNextEntry())!=null){
                    if(!entry.getName().equals("fabric.mod.json"))continue;
                    var hud=new Mod(p.game().resolve("mods").resolve(p.hudName()),Modpack.json(zip,1<<20),false);
                    mods.add(hud);
                    versions.computeIfAbsent(hud.id(),k->new ArrayList<>()).add(hud.version());
                    files.put(hud.id(),hud.jar());
                    break;
                }
            }
        }
        try(var paths=Files.list(p.game().resolve("mods"))){
            for(Path path:paths.filter(Files::isRegularFile).filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")).sorted().toList()){
                if(p.hud()&&(ProfileUpgrade.isHud(path.getFileName().toString())||!Content.active(controls,path.getFileName().toString())))continue;
                for(var m:read(path)){
                    mods.add(m);var ids=new ArrayList<String>();ids.add(m.id());
                    if(m.data.has("provides"))for(var id:m.data.getAsJsonArray("provides"))ids.add(id.getAsString());
                    for(String id:ids)versions.computeIfAbsent(id,k->new ArrayList<>()).add(m.version());
                    if(!m.nested&&files.put(m.id(),path)!=null)issues.add(new Issue("Multiple installed JARs provide "+m.id(),m.id(),m.id(),false));
                }
            }
        }
        // No verified bridge is available for this release.
        if(versions.containsKey("sodium")&&versions.containsKey("vulkanmod"))
            issues.add(new Issue(RenderBackend.NEVER_BOTH,"sodium","vulkanmod",true));
        for(var m:mods){
            if(m.nested)continue;
            for(String rule:List.of("depends","breaks","conflicts")){
                if(!m.data.has(rule))continue;
                for(var entry:m.data.getAsJsonObject(rule).entrySet()){
                    var found=versions.getOrDefault(entry.getKey(),List.of());
                    int matching=0;for(String v:found)if(matches(v,entry.getValue()))matching++;
                    if(rule.equals("conflicts")){
                        if(matching>0)warnings.add(m.id()+" "+m.version()+" declares a possible conflict with "+entry.getKey()+" "+String.join(", ",found)+".");
                        continue;
                    }
                    boolean broken=rule.equals("depends")?matching==0:matching>0&&matching==found.size();
                    if(broken)issues.add(new Issue(m.id()+" "+m.version()+(rule.equals("depends")?" requires ":" conflicts with ")+entry.getKey()+" "+entry.getValue()+" (installed: "+(found.isEmpty()?"none":String.join(", ",found))+")",m.id(),entry.getKey(),rule.equals("breaks")));
                }
            }
        }
        return new Result(issues,files,warnings);
    }
    static void check(Engine engine,Engine.Profile profile,Consumer<String> progress)throws Exception{
        if(!profile.loader().equals("Fabric"))return;
        if(RenderBackend.settle(engine,profile,RenderBackend::ask)){
            engine.prepare(profile,progress); // installs the chosen setup's renderer
            if(RenderBackend.clash(profile)!=null)throw new IOException("Sodium and VulkanMod are both still on. Close Minecraft for this profile, then launch again.");
        }
        RenderBackend.unchecked(profile,RenderBackend::askUnchecked);
        // Include the conflict dialog in the interval guarded by the snapshot.
        Map<String,String> baseline;
        try{baseline=RepairLog.inventory(profile);}
        catch(ModActions.Redirected linked){baseline=null;}
        var bundled=loaderMods(engine,profile);Result r=inspect(profile,bundled);if(!r.warnings.isEmpty()){
            boolean[] proceed={false};
            SwingUtilities.invokeAndWait(()->proceed[0]=PerformanceWarnings.confirm(null,r.warnings));
            if(!proceed[0])throw new IOException("Launch cancelled. Review the conflicting mods under Content.");
        }
        if(r.issues.isEmpty()){
            if(baseline!=null&&!Bisect.running(profile)
                    &&!ModManager.check(engine,profile,ModManager.RunPoint.PRE_LAUNCH).plan().safeActions().isEmpty())
                repair(engine,profile,progress,bundled,List.of(),baseline);
            return;
        }
        if(baseline==null)throw new IOException(r.issues.getFirst().text+" Automatic repair cannot modify linked paths.");
        for (Issue issue : r.issues) {
            if (!issue.conflict || issue.owner.equals(issue.target)) continue;
            Path left=r.files.get(issue.owner), right=r.files.get(issue.target);
            if (left==null || right==null || !Files.isRegularFile(left) || !Files.isRegularFile(right)
                    || ProfileUpgrade.isHud(left.getFileName().toString()) || ProfileUpgrade.isHud(right.getFileName().toString())) continue;
            Mod a=top(left,issue.owner), b=top(right,issue.target);
            var state=Engine.read(Content.stateFile(profile));
            var dependents=new TreeSet<String>();
            for(Path file:r.files.values()) if(Files.isRegularFile(file)) for(Mod mod:read(file)){
                if(mod.nested || !mod.data.has("depends"))continue;
                var deps=mod.data.getAsJsonObject("depends");
                if(deps.has(a.id()) || deps.has(b.id()))dependents.add(mod.id());
            }
            var advice=advice(profile,a,b);
            var choice=new ConflictPopup.Choice[]{ConflictPopup.Choice.CANCEL};
            SwingUtilities.invokeAndWait(()->choice[0]=ConflictPopup.show(null,card(a,state),card(b,state),
                "Confirmed incompatibility - "+issue.text,advice,
                "Keeping one disables the other and its features. Auto-Fix checks dependencies before launch.",
                dependents.isEmpty()?"No direct dependents detected":String.join(", ",dependents),null));
            List<Path> disable=switch(choice[0]){
                case FIRST -> List.of(right);
                case SECOND -> List.of(left);
                case BOTH_OFF -> List.of(left,right);
                case SEARCH -> List.of();
                default -> throw new IOException("Launch cancelled. Review mods under Content.");
            };
            repair(engine,profile,progress,bundled,disable,baseline);
            return;
        }
        String text=r.issues.stream().map(Issue::text).limit(10).reduce((a,b)->a+"\n"+b).orElse("");
        int[] answer={1};
        SwingUtilities.invokeAndWait(()->answer[0]=JOptionPane.showOptionDialog(null,text+"\n\nRe-enable matching installed dependencies first, then check Modrinth if needed?", "Incompatible mods found",0,JOptionPane.WARNING_MESSAGE,null,new String[]{"Auto-fix","Cancel launch"},"Auto-fix"));
        if(answer[0]!=0)throw new IOException("Launch cancelled. Open the profile to manage its mods.");
        repair(engine,profile,progress,bundled,List.of(),baseline);
    }

    private static Mod top(Path file,String id)throws Exception{
        return read(file).stream().filter(m->!m.nested && id.equals(m.id())).findFirst()
                .orElseThrow(()->new IOException("Mod changed during inspection: "+id));
    }

    private static ConflictPopup.Mod card(Mod m,Properties state){
        String name=Net.str(m.data,"name"), file=m.jar.getFileName().toString();
        return new ConflictPopup.Mod(name.isBlank()?m.id():name,null,m.version(),
                state.getProperty("source/"+file,"Source unknown")+" - "+file,Net.str(m.data,"description"));
    }

    static ConflictPopup.Advice advice(Engine.Profile p,Mod a,Mod b){
        try{
            var rows=BenchmarkAdvisor.read(p.game().resolve("vesper-benchmarks.csv"));
            String prefix="mod:"+p.version()+":";
            return ConflictPopup.measured(rows,prefix+a.id()+"@"+a.version(),prefix+b.id()+"@"+b.version());
        }catch(IOException unavailable){return null;}
    }
    // Work on private copies. Publish only a set that passes the complete profile check.
    static Engine.Profile snapshot(Engine.Profile original,Path dir)throws IOException{
        return snapshot(original,dir,false);
    }
    static Engine.Profile snapshot(Engine.Profile original,Path dir,boolean candidate)throws IOException{
        var copy=new Engine.Profile(dir,original.name(),original.kind(),original.version(),original.loader());
        Files.createDirectories(copy.game().resolve("mods"));
        for(String name:List.of(ProfileUpgrade.settings(original.dir(),"vesper.properties").getFileName().toString(),"content.properties","mod-choices.properties","fabric-import.json","fabric-official-import.json")){
            Path src=original.dir().resolve(name);if(Files.isRegularFile(src))Files.copy(src,dir.resolve(name));
        }

        for(String rel:List.of(".minecraft/mods","disabled-mods")){
            Path src=original.dir().resolve(rel),dst=dir.resolve(rel);Files.createDirectories(dst);
            if(Files.isDirectory(src))try(var paths=Files.list(src)){
                for(Path f:paths.filter(Files::isRegularFile).filter(x->x.toString().toLowerCase(Locale.ROOT).endsWith(".jar")).toList()){
                    Path target=dst.resolve(f.getFileName());
                    // Catalog replaces staged jars by rename. Never link the live profile.
                    if(candidate)try{Files.createLink(target,f);continue;}
                    catch(IOException|UnsupportedOperationException ignored){}
                    Files.copy(f,target);
                }
            }
        }
        return copy;
    }
    // Resolve duplicates only inside the trial profile. A failed search or Undo must not
    // strand the original profile with an earlier, separately applied duplicate fix.
    static Engine.Profile stageRepair(Engine engine,Engine.Profile p,Path dir,List<Path> disable)throws Exception{
        return stageRepair(engine,p,dir,disable,RepairLog.inventory(p));
    }
    static Engine.Profile stageRepair(Engine engine,Engine.Profile p,Path dir,List<Path> disable,Map<String,String> baseline)throws Exception{
        var current=snapshot(p,dir);
        if(!RepairLog.inventory(current).equals(baseline))throw new IOException("Mods changed during snapshot.");
        if(disable.isEmpty()){
            if(!Bisect.running(p))ModManager.run(engine,current,ModManager.RunPoint.PRE_LAUNCH);
            ModManager.resolveDuplicates(engine,current);
        }
        else for(Path file:disable)
            Content.change(current,new Content.Item("mods",file.getFileName().toString(),true,true,false),false,false);
        return current;
    }
    // Operates only on a disposable snapshot. A trial is published through RepairLog
    // only when the full dependency graph passes, and the user can still undo it.
    static boolean restoreLocal(Engine.Profile trial,List<Mod> bundled,Result initial)throws Exception{
        var result=initial;
        if(result.issues.isEmpty())return false;
        var ctx=new ModScanner.Context();
        ctx.controls=Engine.read(Content.stateFile(trial));
        var mods=trial.game().resolve("mods");
        var scan=ModScanner.scan(mods,trial.dir().resolve("disabled-mods"),ctx);
        var restored=new HashSet<String>();
        for(int round=0;round<16;round++){
            var pending=new LinkedHashSet<String>();
            for(var issue:result.issues){
                if(issue.conflict||issue.owner.equals(issue.target)||result.files.containsKey(issue.target))continue;
                var file=result.files.get(issue.owner);
                if(file==null||!Files.isRegularFile(file))continue;
                var owner=top(file,issue.owner);
                if(!owner.data.has("depends"))continue;
                var spec=owner.data.getAsJsonObject("depends").get(issue.target);
                if(spec==null)continue;
                var eligible=new ArrayList<String>();
                for(var entry:ConflictResolver.inactiveProviders(scan,issue.target)){
                    var name=entry.file();
                    String status=ctx.controls.getProperty("mods/"+name);
                    if(entry.unknown()||!entry.mod().clientSide()||name.startsWith(".")||
                        restored.contains(name)||ProfileUpgrade.isHud(name)||
                        !(status==null&&entry.parked()||"disabled".equals(status))||
                        entry.parked()&&Files.exists(mods.resolve(name))||
                        !entry.parked()&&!trial.hud()||!matches(entry.version(),spec))continue;
                    eligible.add(name);
                }
                if(eligible.size()==1)pending.add(eligible.getFirst());
            }
            if(pending.isEmpty())return false;
            for(var name:pending){
                Content.change(trial,new Content.Item("mods",name,true,false,false),true,false);
                restored.add(name);
            }
            result=inspect(trial,bundled);
            if(result.issues.isEmpty()){
                if(!initial.warnings.containsAll(result.warnings))return false;
                try{RenderBackend.neverBoth(trial);}catch(IOException conflict){return false;}
                return true;
            }
        }
        return false;
    }
    static void repair(Engine engine,Engine.Profile p,Consumer<String> progress,List<Mod> bundled,List<Path> disable,Map<String,String> baseline)throws Exception{
        Engine.checkSettings(p);
        Path stage=Files.createTempDirectory(p.dir(),"repair-");
        try{
            var current=stageRepair(engine,p,stage.resolve("start"),disable,baseline);
            Result before=inspect(current,bundled);
            if(!disable.isEmpty() && !before.issues.isEmpty())
                throw new IOException("No changes applied. "+before.issues.getFirst().text);
            if(disable.isEmpty()&&!Bisect.running(p)&&!before.issues.isEmpty()){
                progress.accept("Checking for disabled dependencies…");
                var local=snapshot(current,stage.resolve("local"),true);
                if(restoreLocal(local,bundled,before)){
                    confirm(p,local,baseline,Compatibility::showSummary);
                    return;
                }
            }
            var tried=new HashSet<String>();int attempts=0;
            while(!before.issues.isEmpty()){
                var ids=new LinkedHashSet<String>();for(var issue:before.issues){ids.add(issue.target);ids.add(issue.owner);}
                boolean improved=false;
                search: for(String id:ids){
                    if(Set.of("minecraft","java","fabricloader").contains(id))continue;
                    Path file=before.files.get(id);
                    String project=id;
                    if(file!=null){
                        String known=Engine.read(Content.stateFile(current)).getProperty("source/"+file.getFileName(),"");
                        if(known.startsWith("mr/"))project=known.substring(3);
                        else try{project=Net.str(Net.get(Catalog.MR+"version_file/"+Engine.hash(file)+"?algorithm=sha512").getAsJsonObject(),"project_id");}catch(IOException ex){continue;}
                    }
                    if(!project.matches("[A-Za-z0-9_-]+"))continue;
                    if(file==null)try{
                        project=Net.str(Net.get(Catalog.MR+"project/"+project).getAsJsonObject(),"id");
                    }catch(IOException ex){continue;}
                    var cat=new Catalog(engine,current,false);List<Catalog.Release> versions;
                    try{versions=cat.versions(project);}catch(IOException ex){continue;}
                    for(var v:versions.stream().limit(16).toList()){
                        if(!tried.add(project+"/"+v.id()))continue;
                        if(++attempts>64)break search;
                        progress.accept("Checking "+id+" "+v.label());
                        Path trial=Files.createTempDirectory(stage,"candidate-");boolean keep=false;
                        try{
                            var candidate=snapshot(current,trial,true);
                            new Catalog(engine,candidate,false).install(new Catalog.Hit(project,id,"",""),v.id(),progress,true);
                            var after=inspect(candidate,bundled);
                            if(after.issues.size()<before.issues.size()){
                                current=candidate;before=after;improved=true;keep=true;break search;
                            }
                        }catch(IOException ignored){/* Try another published version. */}
                        finally{if(!keep)Modpack.removeTree(trial);}
                    }
                }
                if(!improved)throw new IOException("No compatible set was found in the checked Modrinth versions. Your mods were kept.\n"+before.issues.getFirst().text);
            }
            confirm(p,current,baseline,Compatibility::showSummary);
        }finally{Modpack.removeTree(stage);}
    }
    static void confirm(Engine.Profile p,Engine.Profile current,Map<String,String> baseline,
                        java.util.function.Predicate<String> dialog)throws Exception{
        var changes=RepairLog.publish(p,current,baseline);
        boolean[] keep={false};
        try{
            String summary="Auto-Fix applied\n"+String.join("\n",changes.summary());
            SwingUtilities.invokeAndWait(()->keep[0]=dialog.test(summary));
        }finally{
            if(!keep[0])changes.undo();
        }
        if(!keep[0])throw new IOException("Auto-Fix undone. Launch cancelled.");
        if(!RepairLog.inventory(p).equals(RepairLog.inventory(current)))
            throw new IOException("Mods changed during confirmation. Review before launching.");
    }
    static boolean showSummary(String summary){
        return showSummary(summary,pane->{
            var dialog=pane.createDialog(null,"Vesper Auto-Fix");
            try{dialog.setVisible(true);}finally{dialog.dispose();}
        });
    }
    static boolean showSummary(String summary,Consumer<JOptionPane> display){
        var details=new JTextArea(summary,10,48);
        details.setEditable(false);
        details.setFont(Look.font(13,false));
        details.setCaretPosition(0);
        var pane=new JOptionPane(new JScrollPane(details),JOptionPane.INFORMATION_MESSAGE,
                JOptionPane.DEFAULT_OPTION,null,new String[]{"Continue launch","Undo"},"Continue launch");
        display.accept(pane);
        return "Continue launch".equals(pane.getValue());
    }
}
