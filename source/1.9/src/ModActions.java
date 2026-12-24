import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/**
 * Vesper 2.2 mod management, part 1: applies a {@link ConflictResolver} plan so it can be undone. Jars are never
 * deleted: they move to &lt;profile&gt;/disabled-mods/ (where the Content page already lists them as off), Vesper's
 * preset files are switched off in content.properties instead (moving them would only make the preset download
 * them again).
 *
 * Every step is written to a manifest in disabled-mods/.vesper-undo/ BEFORE the file or setting is touched, so a
 * crash or a failed write never leaves an unrecorded change. A recorded step may therefore not have happened;
 * {@link #undo} looks at the profile itself to tell. Steps that cannot be put back yet (file in use, name taken)
 * stay in the manifest and can be tried again.
 */
final class ModActions {
    /** done/skipped/pending: one line per action, for the UI. pending: undo steps that can be tried again later. */
    record Receipt(Path manifest,List<String> done,List<String> skipped,List<String> pending){}
    static final String RESOLVER_OFF="resolver-off";
    /** Test seam, called around every change ("recorded" before it, "applied" and "undone" after it). */
    interface Probe{void at(String phase,int step)throws IOException;}
    private static final Probe NONE=(phase,step)->{};

    static Path undoDir(Engine.Profile p){return p.dir().resolve("disabled-mods").resolve(".vesper-undo");}

    /** The manifest of one apply run. add() is on disk before it returns; drop() forgets a step that did not happen. */
    private static final class Log{
        final Path file;final Properties book=new Properties();final Probe probe;int steps=0;
        Log(Path file,Probe probe){this.file=file;this.probe=probe;}
        void add(String reason,Map<String,String> fields)throws IOException{
            String k="step."+steps+".";
            fields.forEach((name,value)->{if(value!=null)book.setProperty(k+name,value);});
            book.setProperty(k+"reason",reason);
            book.setProperty("steps",Integer.toString(++steps));
            Engine.save(file,book);
            probe.at("recorded",steps-1);
        }
        void drop()throws IOException{
            String k="step."+--steps+".";
            book.keySet().removeIf(key->key.toString().startsWith(k));
            book.setProperty("steps",Integer.toString(steps));
            if(steps==0)Files.deleteIfExists(file);else Engine.save(file,book);
        }
        /** False when the file is in use; nothing is recorded then. */
        boolean move(Engine.Profile p,Path from,Path to,String reason,String expected)throws IOException{
            validate(p,from);validate(p,to);
            String digest=ModScanner.sha512(from);
            if(expected!=null&&!expected.equals(digest))throw new IOException("Changed since scan: "+from);
            add(reason,Map.of("type","move","from",rel(p,from),"to",rel(p,to),"sha512",digest));
            boolean moved;
            try{
                if(!digest.equals(ModScanner.sha512(from)))throw new IOException("Changed before move: "+from);
                moved=ModFiles.move(from,to);
            }
            catch(IOException|RuntimeException ex){
                if(Files.exists(from)&&!Files.exists(to))try{drop();}catch(IOException again){ex.addSuppressed(again);}
                throw ex;
            }
            if(!moved){drop();return false;}
            probe.at("applied",steps-1);
            return true;
        }
        /** Sets (or with after null removes) one content.properties key. */
        void control(Path stateFile,String key,String after,String reason)throws IOException{
            var state=Engine.read(stateFile);
            var fields=new HashMap<String,String>();
            fields.put("type","control");fields.put("key",key);fields.put("before",state.getProperty(key));fields.put("after",after);
            add(reason,fields);
            if(after==null)state.remove(key);else state.setProperty(key,after);
            try{Engine.save(stateFile,state);}
            catch(IOException|RuntimeException ex){try{drop();}catch(IOException again){ex.addSuppressed(again);}throw ex;}
            probe.at("applied",steps-1);
        }
    }

    static Receipt apply(Engine.Profile p,List<ConflictResolver.Action> actions,String label)throws IOException{return apply(p,actions,label,NONE);}
    /** If this throws, the steps finished so far are still in {@link #history} and can be undone. */
    static Receipt apply(Engine.Profile p,List<ConflictResolver.Action> actions,String label,Probe probe)throws IOException{
        Engine.checkSettings(p);
        var done=new ArrayList<String>();var skipped=new ArrayList<String>();
        validate(p,undoDir(p));
        validate(p,Content.stateFile(p));
        validate(p,p.game().resolve("mods"));
        Path dir=Files.createDirectories(undoDir(p));
        Instant now=Instant.now();
        Path manifest=dir.resolve(now.toEpochMilli()+".properties");
        while(Files.exists(manifest))manifest=dir.resolve((now=now.plusMillis(1)).toEpochMilli()+".properties");
        var log=new Log(manifest,probe);
        log.book.setProperty("label",label);log.book.setProperty("time",now.toString());
        Path stateFile=Content.stateFile(p);
        for(var a:actions){
            String file=a.file();
            if(a.type()==ConflictResolver.ActionType.INSTALL||a.type()==ConflictResolver.ActionType.ENGINE_AUTO){skipped.add(a.type()+" "+a.target()+": advice only");continue;}
            if(file==null||!RestorePoints.safe(file)){skipped.add(file+": not a plain file name");continue;}
            if(!file.toLowerCase(Locale.ROOT).endsWith(".jar")||file.contains(":")){
                skipped.add(file+": invalid mod filename");continue;
            }
            String key="mods/"+file;
            Path scanned=p.game().resolve("mods").resolve(file);
            if(a.digest()!=null&&!Files.isRegularFile(scanned,LinkOption.NOFOLLOW_LINKS)){
                skipped.add(file+": no longer in mods");continue;
            }
            if(a.digest()!=null&&!a.digest().equals(ModScanner.sha512(scanned))){
                skipped.add(file+": changed since scan");continue;
            }
            switch(a.type()){
                case PARK -> {
                    Path from=p.game().resolve("mods").resolve(file);
                    if(!Files.isRegularFile(from,LinkOption.NOFOLLOW_LINKS)){skipped.add(file+": no longer in mods");continue;}
                    if(log.move(p,from,free(Content.parked(p,file)),a.reason(),a.digest()))done.add(file+" moved to disabled-mods ("+a.reason()+")");
                    else if(p.hud()&&Content.active(Engine.read(stateFile),file)){
                        // Fabric-HUD profiles launch from an explicit file list, so a jar in use can simply be left out.
                        log.control(stateFile,key,ModFiles.LOCKED,a.reason());
                        done.add(file+" left out while it is in use ("+a.reason()+")");
                    }else skipped.add(file+": in use (close Minecraft and try again)");
                }
                case KEEP_OFF -> {
                    if(!Content.active(Engine.read(stateFile),file)){skipped.add(file+": already off");continue;}
                    log.control(stateFile,key,a.duplicate()?RESOLVER_OFF:"disabled",a.reason());
                    done.add(file+" turned off ("+a.reason()+")");
                }
                case RESTORE -> {
                    Path parked=Content.parked(p,file),active=p.game().resolve("mods").resolve(file);
                    boolean changed=false;
                    if(Files.isRegularFile(parked,LinkOption.NOFOLLOW_LINKS)&&!Files.exists(active)){
                        if(!log.move(p,parked,active,a.reason(),a.digest())){skipped.add(file+": in use");continue;}
                        changed=true;
                    }
                    String before=Engine.read(stateFile).getProperty(key);
                    if(before!=null&&!"removed".equals(before)){log.control(stateFile,key,null,a.reason());changed=true;}
                    if(changed)done.add(file+" turned back on ("+a.reason()+")");else skipped.add(file+": nothing to turn back on");
                }
                default -> skipped.add(file+": "+a.type()+" is not applied here");
            }
        }
        return new Receipt(log.steps==0?null:manifest,List.copyOf(done),List.copyOf(skipped),List.of());
    }

    private enum State{DONE,SETTLED,PENDING}
    private record Outcome(State state,String text){}

    static Receipt undo(Engine.Profile p,Path manifest)throws IOException{return undo(p,manifest,NONE);}
    /**
     * Puts back every step of a manifest, newest first. Files or switches the player changed since are left alone and
     * reported as skipped. Steps blocked for now (file in use, another file has the name) are reported as pending and
     * the change stays in {@link #history}, so calling this again finishes the job.
     */
    static Receipt undo(Engine.Profile p,Path manifest,Probe probe)throws IOException{
        if(!undoDir(p).equals(manifest.getParent()))throw new IOException("Invalid manifest");
        Engine.checkSettings(p);
        validate(p,manifest);validate(p,Content.stateFile(p));
        var book=Engine.read(manifest);
        if(book.containsKey("undone"))throw new IOException("This change was already undone.");
        if(book.containsKey("repair"))return RepairLog.undo(p,manifest,book,probe);
        var done=new ArrayList<String>();var skipped=new ArrayList<String>();var pending=new ArrayList<String>();
        // What a pending newer step touches: older steps on the same file must wait for it.
        var waiting=new HashSet<String>();
        for(int i=Integer.parseInt(book.getProperty("steps","0"))-1;i>=0;i--){
            String k="step."+i+".";
            if(book.containsKey(k+"undone"))continue;
            var touches=new ArrayList<String>();
            for(String field:List.of("from","to","key"))if(book.getProperty(k+field)!=null)touches.add(book.getProperty(k+field));
            Outcome o;
            if(touches.stream().anyMatch(waiting::contains))o=new Outcome(State.PENDING,touches.getFirst()+": waits for a later step");
            else try{o="move".equals(book.getProperty(k+"type"))?undoMove(p,book,k):undoControl(p,book,k);}
            catch(IOException ex){o=new Outcome(State.PENDING,touches.getFirst()+": "+ex.getMessage());}
            if(o.state()==State.PENDING){waiting.addAll(touches);pending.add(o.text());continue;}
            (o.state()==State.DONE?done:skipped).add(o.text());
            if(o.state()==State.DONE)probe.at("undone",i);
            book.setProperty(k+"undone",Instant.now().toString());
            Engine.save(manifest,book);
        }
        if(pending.isEmpty()){
            book.setProperty("undone",Instant.now().toString());
            Engine.save(manifest,book);
        }
        return new Receipt(manifest,List.copyOf(done),List.copyOf(skipped),List.copyOf(pending));
    }
    private static Outcome undoMove(Engine.Profile p,Properties book,String k)throws IOException{
        Path from=inside(p,book.getProperty(k+"from")),to=inside(p,book.getProperty(k+"to"));
        if(from==null||to==null)return new Outcome(State.SETTLED,book.getProperty(k+"from")+": outside the profile");
        String name=from.getFileName().toString(),sha=book.getProperty(k+"sha512");
        // The move never happened (interrupted before it), or an interrupted undo already put the file back.
        if(Files.isRegularFile(from,LinkOption.NOFOLLOW_LINKS)&&ModScanner.sha512(from).equals(sha))return new Outcome(State.SETTLED,name+": already in place");
        if(!Files.isRegularFile(to,LinkOption.NOFOLLOW_LINKS))return new Outcome(State.SETTLED,name+": no longer where Vesper put it");
        if(!ModScanner.sha512(to).equals(sha))return new Outcome(State.SETTLED,name+": changed since");
        if(Files.exists(from,LinkOption.NOFOLLOW_LINKS))return new Outcome(State.PENDING,name+": another file has that name now (move it away and undo again)");
        if(!ModFiles.move(to,from))return new Outcome(State.PENDING,name+": in use (close Minecraft and undo again)");
        return new Outcome(State.DONE,name+" put back");
    }
    private static Outcome undoControl(Engine.Profile p,Properties book,String k)throws IOException{
        String key=book.getProperty(k+"key"),before=book.getProperty(k+"before"),after=book.getProperty(k+"after");
        if(key==null||!key.startsWith("mods/")||!RestorePoints.safe(key.substring(5)))return new Outcome(State.SETTLED,"unknown step");
        Path stateFile=Content.stateFile(p);
        var state=Engine.read(stateFile);String now=state.getProperty(key);
        if(Objects.equals(now,before))return new Outcome(State.SETTLED,key+": already as it was");
        if(!Objects.equals(now,after))return new Outcome(State.SETTLED,key+": changed since");
        if(before==null)state.remove(key);else state.setProperty(key,before);
        Engine.save(stateFile,state);
        return new Outcome(State.DONE,key+(before==null?" on again":" back to "+before));
    }

    /** steps: how many are still to undo. */
    record Change(Path manifest,String label,Instant time,int steps){}
    /** Changes that can still be undone, newest first. Includes runs that were interrupted halfway. */
    static List<Change> history(Engine.Profile p){
        var out=new ArrayList<Change>();Path dir=undoDir(p);
        try{validate(p,dir);}catch(IOException ex){return out;}
        if(!Files.isDirectory(dir))return out;
        try(Stream<Path> files=Files.list(dir)){
            for(Path f:files.filter(x->x.getFileName().toString().endsWith(".properties")).toList())try{
                validate(p,f);
                var r=Engine.read(f);
                if(r.containsKey("undone")||!r.containsKey("time"))continue;
                int left=0;
                for(int i=Integer.parseInt(r.getProperty("steps","0"))-1;i>=0;i--)if(!r.containsKey("step."+i+".undone"))left++;
                out.add(new Change(f,r.getProperty("label",""),Instant.parse(r.getProperty("time")),left));
            }catch(IOException|RuntimeException ignored){}
        }catch(IOException ignored){}
        out.sort(Comparator.comparing(Change::time).reversed());
        return out;
    }

    /** A free name in disabled-mods: never overwrite a jar that is already parked there. */
    static Path free(Path wanted){
        if(!Files.exists(wanted))return wanted;
        String name=wanted.getFileName().toString(),stem=name.endsWith(".jar")?name.substring(0,name.length()-4):name;
        for(int i=2;;i++){Path next=wanted.resolveSibling(stem+" (vesper "+i+").jar");if(!Files.exists(next))return next;}
    }
    static String rel(Engine.Profile p,Path f){return p.dir().relativize(f).toString().replace('\\','/');}
    static final class Redirected extends IOException{
        Redirected(Path path){super("Redirected path: "+path);}
    }
    /** No link from the profile folder down. Links above it (Vesper moved to another drive, macOS /var) are fine. */
    static void validate(Engine.Profile p,Path path)throws IOException{
        Path root=p.dir().toAbsolutePath().normalize(),target=path.toAbsolutePath().normalize();
        if(!target.startsWith(root))throw new IOException("Outside profile");
        for(Path f=target;;f=f.getParent()){
            if(Files.exists(f,LinkOption.NOFOLLOW_LINKS)){
                var attr=Files.readAttributes(f,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                Path above=root.getParent();
                if(attr.isSymbolicLink()||attr.isOther()||!f.toRealPath().equals(above.toRealPath().resolve(above.relativize(f))))
                    throw new Redirected(f);
            }
            if(f.equals(root))break;
        }
    }
    static Path inside(Engine.Profile p,String rel)throws IOException{
        if(rel==null)return null;
        if(!rel.matches("(?:[.]minecraft/mods|disabled-mods)/[^/:\\\\]+"))return null;
        Path root=p.dir().toAbsolutePath().normalize(),f=root.resolve(rel).normalize();
        String name=f.getFileName().toString();
        if(!RestorePoints.safe(name)||!name.toLowerCase(Locale.ROOT).endsWith(".jar")
                ||!(rel.equals(".minecraft/mods/"+name)||rel.equals("disabled-mods/"+name)))return null;
        validate(p,f);
        return f;
    }
}
