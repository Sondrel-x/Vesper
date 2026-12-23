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
    record Stamp(Path path,long size,java.nio.file.attribute.FileTime modified){}
    private static final Map<Stamp,List<Mod>> cache=Collections.synchronizedMap(new LinkedHashMap<>(256,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Stamp,List<Mod>> entry){return size()>512;}
    });
    static List<Mod> read(Path jar)throws Exception {
        var key=new Stamp(jar,Files.size(jar),Files.getLastModifiedTime(jar));var cached=cache.get(key);
        if(cached!=null)return cached;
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
        cache.put(key,found);return found;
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
        var mods=new ArrayList<Mod>();var versions=new HashMap<String,List<String>>();
        var manifest=Modpack.loader(p,false);
        String loader=Net.str(manifest,"id");
        versions.put("fabricloader",List.of(loader.substring("fabric-loader-".length(),loader.length()-p.version().length()-1)));
        versions.put("minecraft",List.of(p.version()));
        versions.put("java",List.of(Game.resource(p.resource("game")).getAsJsonObject("javaVersion").get("majorVersion").getAsString()));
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
    /**
     * When two or more active jars are the same mod (an old version left beside a new
     * one), keep one and move the others to duplicate-mods/<time>/ in the profile. Never
     * deletes. Keeps the copy Vesper's current preset wants, else the newest version.
     * Returns a line per mod that was cleaned up.
     */
    static List<String> resolveDuplicates(Engine engine,Engine.Profile p)throws Exception{
        var out=new ArrayList<String>();
        Path mods=p.game().resolve("mods");
        if(!p.loader().equals("Fabric")||!Files.isDirectory(mods))return out;
        var controls=Engine.read(Content.stateFile(p));
        var groups=new TreeMap<String,List<Mod>>();
        try(var paths=Files.list(mods)){
            for(Path path:paths.filter(Files::isRegularFile).filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")).sorted().toList()){
                String name=path.getFileName().toString();
                if(p.hud()&&(ProfileUpgrade.isHud(name)||!Content.active(controls,name)))continue;
                for(var m:read(path))if(!m.nested())groups.computeIfAbsent(m.id(),k->new ArrayList<>()).add(m);
            }
        }
        var wanted=new HashSet<String>();
        if(!p.kind().equals("Custom"))try{for(var m:engine.chosen(p,engine.extras(p)))wanted.add(m.file());}catch(IOException ignored){}
        Path backup=null;
        var verifiedFile=p.dir().resolve("verified-mods.properties");var verified=Engine.read(verifiedFile);boolean verifiedChanged=false,controlsChanged=false;
        for(var entry:groups.entrySet()){
            var copies=entry.getValue();
            if(copies.size()<2)continue;
            Mod keep=copies.stream().filter(m->wanted.contains(m.jar().getFileName().toString())).findFirst()
                .orElseGet(()->copies.stream().max((a,b)->compareVersions(a.version(),b.version())).orElseThrow());
            var moved=new ArrayList<String>();
            for(var m:copies){
                if(m==keep||!Files.exists(m.jar()))continue;
                if(backup==null)backup=Files.createDirectories(p.dir().resolve("duplicate-mods").resolve(java.time.LocalDateTime.now().withNano(0).toString().replace(':','-')));
                String name=m.jar().getFileName().toString();
                if(ModFiles.move(m.jar(),backup.resolve(name))){
                    if(verified.remove(name)!=null)verifiedChanged=true;
                    moved.add(m.version());
                }else if(p.hud()){
                    // Locked by a running game: leave it out of this launch and try again next time.
                    controls.setProperty("mods/"+name,ModFiles.LOCKED);controlsChanged=true;
                    moved.add(m.version()+" (left out: in use)");
                }else throw new IOException(ModFiles.stillRunning(name));
            }
            if(!moved.isEmpty())out.add(entry.getKey()+": kept "+keep.version()+", moved "+String.join(", ",moved));
        }
        if(verifiedChanged)Engine.save(verifiedFile,verified);
        if(controlsChanged)Engine.save(Content.stateFile(p),controls);
        return out;
    }
    static int compareVersions(String a,String b){
        try{return Version.parse(a).compareTo(Version.parse(b));}
        catch(Exception ex){return a.compareTo(b);}
    }
    static void check(Engine engine,Engine.Profile profile,Consumer<String> progress)throws Exception{
        var cleaned=resolveDuplicates(engine,profile);
        if(!cleaned.isEmpty())progress.accept("Removed "+cleaned.size()+(cleaned.size()==1?" duplicate mod":" duplicate mods")+" (kept the right version; extras moved to duplicate-mods)");
        var bundled=loaderMods(engine,profile);Result r=inspect(profile,bundled);if(!r.warnings.isEmpty()){
            boolean[] proceed={false};
            SwingUtilities.invokeAndWait(()->proceed[0]=PerformanceWarnings.confirm(null,r.warnings));
            if(!proceed[0])throw new IOException("Launch cancelled. Review the conflicting mods under Content.");
        }
        if(r.issues.isEmpty())return;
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
            repair(engine,profile,progress,bundled,disable);
            return;
        }
        String text=r.issues.stream().map(Issue::text).limit(10).reduce((a,b)->a+"\n"+b).orElse("");
        int[] answer={1};
        SwingUtilities.invokeAndWait(()->answer[0]=JOptionPane.showOptionDialog(null,text+"\n\nSearch Modrinth for compatible versions?", "Incompatible mods found",0,JOptionPane.WARNING_MESSAGE,null,new String[]{"Auto-fix","Cancel launch"},"Auto-fix"));
        if(answer[0]!=0)throw new IOException("Launch cancelled. Open the profile to manage its mods.");
        repair(engine,profile,progress,bundled,List.of());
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
        var copy=new Engine.Profile(dir,original.name(),original.kind(),original.version(),original.loader());
        Files.createDirectories(copy.game().resolve("mods"));
        for(String name:List.of(ProfileUpgrade.settings(original.dir(),"vesper.properties").getFileName().toString(),"content.properties","fabric-import.json","fabric-official-import.json")){
            Path src=original.dir().resolve(name);if(Files.isRegularFile(src))Files.copy(src,dir.resolve(name));
        }
        var controls=Engine.read(Content.stateFile(original));
        for(String rel:List.of(".minecraft/mods","disabled-mods")){
            Path src=original.dir().resolve(rel),dst=dir.resolve(rel);Files.createDirectories(dst);
            if(Files.isDirectory(src))try(var paths=Files.list(src)){
                for(Path f:paths.filter(Files::isRegularFile).filter(x->x.toString().toLowerCase(Locale.ROOT).endsWith(".jar")).toList()){
                    if(original.hud()&&rel.equals(".minecraft/mods")&&!Content.active(controls,f.getFileName().toString()))continue;
                    Path target=dst.resolve(f.getFileName());
                    try{Files.createLink(target,f);}catch(IOException|UnsupportedOperationException ex){Files.copy(f,target);}
                }
            }
        }
        return copy;
    }
    static void repair(Engine engine,Engine.Profile p,Consumer<String> progress,List<Mod> bundled,List<Path> disable)throws Exception{
        Path stage=Files.createTempDirectory(p.dir(),"repair-");
        boolean publishing=false;
        try{
            var current=snapshot(p,stage.resolve("start"));
            for(Path file:disable)
                Content.change(current,new Content.Item("mods",file.getFileName().toString(),true,true,false),false,false);
            Result before=inspect(current,bundled);
            if(!disable.isEmpty() && !before.issues.isEmpty())
                throw new IOException("No changes applied. "+before.issues.getFirst().text);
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
                            var candidate=snapshot(current,trial);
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
            publishing=true;
            var changes=apply(p,current,stage.resolve("backup"));
            boolean[] keep={false};
            try{
                for(Path file:disable)changes.summary.add("Disabled "+file.getFileName());
                String summary="Auto-Fix applied\n"+String.join("\n",changes.summary);
                SwingUtilities.invokeAndWait(()->{
                    var details=new JTextArea(summary,10,48);
                    details.setEditable(false);
                    details.setFont(Look.font(13,false));
                    details.setCaretPosition(0);
                    keep[0]=JOptionPane.showOptionDialog(null,new JScrollPane(details),"Vesper Auto-Fix",
                        JOptionPane.DEFAULT_OPTION,JOptionPane.INFORMATION_MESSAGE,null,
                        new String[]{"Continue launch","Undo"},"Continue launch")==0;
                });
            }finally{
                if(!keep[0])changes.undo();
            }
            publishing=false;
            if(!keep[0])throw new IOException("Auto-Fix undone. Launch cancelled.");
        }finally{
            // Preserve original jars if a filesystem failure interrupted rollback.
            if(!publishing) Modpack.removeTree(stage);
        }
    }
    record Changes(Map<Path,Path> originals,List<Path> added,List<String> summary){
        void undo()throws IOException{
            for(Path path:added)Files.deleteIfExists(path);
            for(var entry:originals.entrySet())Files.move(entry.getValue(),entry.getKey());
        }
    }
    static Changes apply(Engine.Profile real,Engine.Profile fixed,Path backup)throws IOException{
        var originals=new LinkedHashMap<Path,Path>();var added=new ArrayList<Path>();Files.createDirectories(backup);
        var summary=new ArrayList<String>();
        var changes=new Changes(originals,added,summary);
        var names=new LinkedHashSet<Path>();names.add(Path.of("content.properties"));
        for(String sub:List.of(".minecraft/mods","disabled-mods"))for(Path root:List.of(real.dir(),fixed.dir())){
            Path dir=root.resolve(sub);if(Files.isDirectory(dir))try(var files=Files.list(dir)){
                for(Path f:files.filter(Files::isRegularFile).filter(x->x.toString().toLowerCase(Locale.ROOT).endsWith(".jar")).toList())names.add(root.relativize(f));
            }
        }
        try{
            var controls=Engine.read(Content.stateFile(real));
            for(Path name:names){
                if(real.hud()&&name.startsWith(".minecraft/mods")&&!Content.active(controls,name.getFileName().toString()))continue;
                Path old=real.dir().resolve(name),fresh=fixed.dir().resolve(name);
                if(Files.exists(old)&&Files.exists(fresh)&&Files.mismatch(old,fresh)==-1)continue;
                summary.add((Files.exists(old) ? Files.exists(fresh) ? "Updated " : "Removed " : "Added ")+name);
                if(Files.exists(old)){Path saved=backup.resolve(name);Files.createDirectories(saved.getParent());Files.move(old,saved);originals.put(old,saved);}
                if(Files.exists(fresh)){Files.createDirectories(old.getParent());Files.move(fresh,old);added.add(old);}
            }
            return changes;
        }catch(IOException | RuntimeException ex){changes.undo();throw ex;}
    }
}
