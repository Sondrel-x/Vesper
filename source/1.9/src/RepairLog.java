import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Immutable preimages and a write-ahead manifest survive removal of the search directory. */
final class RepairLog {
    static final String STATE="content.properties";
    static String hash(Path f)throws IOException{
        return Files.notExists(f,LinkOption.NOFOLLOW_LINKS)?"-":ModScanner.sha512(f);
    }
    static Map<String,String> inventory(Engine.Profile p)throws IOException{
        var out=new TreeMap<String,String>();
        ModActions.validate(p,Content.stateFile(p));
        out.put(STATE,hash(Content.stateFile(p)));
        for(String folder:List.of(".minecraft/mods","disabled-mods")){
            Path dir=p.dir().resolve(folder);
            ModActions.validate(p,dir);
            if(Files.notExists(dir))continue;
            try(var files=Files.list(dir)){
                for(Path f:files.toList()){
                    if(!f.toString().toLowerCase(Locale.ROOT).endsWith(".jar"))continue;
                    ModActions.validate(p,f);
                    if(Files.isRegularFile(f))out.put(ModActions.rel(p,f),hash(f));
                }
            }
        }
        return out;
    }
    static void verify(Path f,String expected)throws IOException{
        if(!hash(f).equals(expected))throw new IOException("Changed file: "+f);
    }
    record Changes(Engine.Profile profile,Path manifest,List<String> summary){
        void undo()throws IOException{
            if(manifest==null||Files.notExists(manifest))return;
            var result=ModActions.undo(profile,manifest);
            if(!result.pending().isEmpty())throw new IOException(String.join("\n",result.pending()));
        }
    }
    static Changes publish(Engine.Profile p,Engine.Profile trial,Map<String,String> before)throws IOException{
        while(true)try{return apply(p,trial,before,(phase,index)->{});}
        catch(LockedRemoval locked){
            if(!p.hud()||locked.getSuppressed().length!=0)throw locked;
            Path jar=trial.dir().resolve(locked.name);
            Files.copy(p.dir().resolve(locked.name),jar);
            verify(jar,before.get(locked.name));
            var state=Engine.read(Content.stateFile(trial));
            state.setProperty("mods/"+jar.getFileName(),ModFiles.LOCKED);
            Engine.save(Content.stateFile(trial),state);
        }
    }
    private static final class LockedRemoval extends IOException{
        final String name;
        LockedRemoval(String name){super(ModFiles.stillRunning(name));this.name=name;}
    }
    private static void install(Path src,Path dest,String digest)throws IOException{
        Path part=Files.createTempFile(dest.getParent(),".repair-",".part");
        try{
            Files.copy(src,part,StandardCopyOption.REPLACE_EXISTING);
            force(part);
            verify(part,digest);
            Files.move(part,dest);
        }finally{Files.deleteIfExists(part);}
    }
    /** After a power loss a renamed file can be empty unless its bytes were flushed first. */
    private static void force(Path f)throws IOException{
        try(var channel=java.nio.channels.FileChannel.open(f,StandardOpenOption.WRITE)){channel.force(true);}
        catch(AccessDeniedException readOnly){/* A copy of a read-only jar cannot be opened for writing; it is still verified. */}
    }
    /** Engine.save, but flushed to disk before it replaces the old file. */
    private static void store(Path f,Properties book)throws IOException{
        Path temp=Files.createTempFile(f.getParent(),"settings",".part");
        try{
            try(var out=Files.newOutputStream(temp)){book.store(out,null);}
            force(temp);
            Engine.commit(temp,f);
        }finally{Files.deleteIfExists(temp);}
    }

    /** An interrupted repair that cannot be rolled back. Minecraft must not start with the half-changed mods. */
    static final class Blocked extends IOException{
        final Path folder;
        Blocked(Engine.Profile p,Path manifest,String detail,Throwable cause){
            super("Vesper's Auto-Fix for \""+p.name()+"\" was interrupted, and the original mods could not all be put back. "
                +"Minecraft will not start with a half-changed set of mods.\n\n"+detail
                +"\n\nClose any open Minecraft window and launch again to retry. If a file above was changed since, move it out of the profile folder first."
                +"\nThe record and the original files are in "+ModActions.rel(p,manifest)
                +(manifest.toString().endsWith(".properties")?" and the folder of the same name. To keep the mods exactly as they are now, move that .properties file elsewhere.":"."),cause);
            folder=p.dir();
        }
    }
    /** restored: names of the profiles that were rolled back. */
    record Recovery(List<String> restored,List<Blocked> blocked){}
    /** Launcher start: one profile that cannot be rolled back does not keep the others from being recovered. */
    static Recovery recoverAll(List<Engine.Profile> profiles){
        var restored=new ArrayList<String>();var blocked=new ArrayList<Blocked>();
        for(var p:profiles)try{if(recover(p))restored.add(p.name());}catch(Blocked ex){blocked.add(ex);}
        return new Recovery(restored,blocked);
    }
    /**
     * Rolls back repairs that stopped before their "complete" mark (crash, power loss, locked file). A finished repair
     * is never touched, whether or not the player confirmed it. True when something was rolled back.
     */
    static boolean recover(Engine.Profile p)throws Blocked{return recover(p,(phase,index)->{});}
    static boolean recover(Engine.Profile p,ModActions.Probe probe)throws Blocked{
        Path dir=ModActions.undoDir(p);
        if(Files.notExists(dir))return false;
        var open=new ArrayList<Map.Entry<Instant,Path>>();
        try(var files=Files.newDirectoryStream(dir,"repair-*.properties")){
            for(Path f:files){
                if(!f.getFileName().toString().matches("repair-[0-9]+[.]properties"))continue;
                try{
                    var book=Engine.read(f);
                    if(!book.containsKey("repair")||!book.containsKey("steps"))throw new IOException("The repair record is damaged.");
                    if(!book.containsKey("complete")&&!book.containsKey("undone")){
                        steps(p,f,book);
                        open.add(Map.entry(Instant.parse(book.getProperty("time","")),f));
                    }
                }catch(IOException|RuntimeException ex){throw new Blocked(p,f,"The repair record cannot be read: "+ex.getMessage(),ex);}
            }
        }catch(Blocked ex){throw ex;}
        catch(IOException|DirectoryIteratorException ex){throw new Blocked(p,dir,"The repair records cannot be read: "+ex.getMessage(),ex);}
        open.sort(Map.Entry.<Instant,Path>comparingByKey().reversed());
        for(var entry:open){
            Path manifest=entry.getValue();
            try{
                var result=ModActions.undo(p,manifest,probe);
                if(!result.pending().isEmpty())throw new Blocked(p,manifest,String.join("\n",result.pending()),null);
            }catch(Blocked ex){throw ex;}
            catch(IOException|RuntimeException ex){throw new Blocked(p,manifest,String.valueOf(ex.getMessage()),ex);}
        }
        if(!open.isEmpty())sweepParts(p);
        return !open.isEmpty();
    }
    /**
     * The recorded step count, checked before any file is touched. A record is first written with step 1, so a smaller
     * count or a step without its fields is damage: rolling it back would skip changes and still mark them undone. So is
     * a count that is too low, which would also delete the saved originals of the skipped steps.
     */
    private static int steps(Engine.Profile p,Path manifest,Properties book)throws IOException{
        int steps;
        try{steps=Integer.parseInt(book.getProperty("steps",""));}
        catch(NumberFormatException ex){throw new IOException("The repair record is damaged.",ex);}
        if(steps<1)throw new IOException("The repair record is damaged.");
        for(int i=0;i<steps;i++)for(String field:List.of("path","old","new"))
            if(book.getProperty("step."+i+"."+field)==null)throw new IOException("The repair record is damaged.");
        String check=book.getProperty("check");
        if(check!=null?!check.equals(checksum(book)):laterSteps(p,manifest,book,steps))
            throw new IOException("The repair record is damaged: its step count does not match the changes that were made.");
        return steps;
    }
    /** Covers what a rollback relies on. The "undone" marks are left out: they are added later. */
    private static String checksum(Properties book){
        var crc=new java.util.zip.CRC32();
        for(String key:new TreeSet<>(book.stringPropertyNames()))
            if(key.matches("steps|complete|merge|step[.][0-9]+[.](path|old|new)"))
                crc.update((key+"="+book.getProperty(key)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return Long.toHexString(crc.getValue());
    }
    /** Records written before the checksum: is there a trace of a change at or after the recorded count? */
    private static boolean laterSteps(Engine.Profile p,Path manifest,Properties book,int steps)throws IOException{
        // Every planned step is listed from the start; a finished repair has done them all.
        if(book.containsKey("complete")&&book.containsKey("step."+steps+".path"))return true;
        String file=manifest.getFileName().toString();
        Path data=manifest.resolveSibling(file.substring(0,file.lastIndexOf('.')));
        if(Files.isDirectory(data))try(var moved=Files.newDirectoryStream(data,"*.{previous,withdrawn}")){
            for(Path f:moved){
                String name=f.getFileName().toString();
                if(name.matches("[0-9]{1,9}[.](previous|withdrawn)")&&Integer.parseInt(name.substring(0,name.indexOf('.')))>=steps)return true;
            }
        }catch(DirectoryIteratorException ex){throw ex.getCause();}
        // An added file replaced nothing, so the installed file itself is the only trace.
        for(int i=steps;book.containsKey("step."+i+".path");i++){
            String name=book.getProperty("step."+i+".path"),fresh=book.getProperty("step."+i+".new","-");
            if(!"-".equals(book.getProperty("step."+i+".old"))||fresh.equals("-"))continue;
            Path live=STATE.equals(name)?Content.stateFile(p):ModActions.inside(p,name);
            if(live!=null&&hash(live).equals(fresh))return true;
        }
        return false;
    }
    /** Copies the interrupted repair had not renamed into place yet. Fabric ignores them; they only take up space. */
    private static void sweepParts(Engine.Profile p){
        for(Path dir:List.of(p.dir(),p.game().resolve("mods"),p.dir().resolve("disabled-mods"))){
            if(!Files.isDirectory(dir))continue;
            try{
                ModActions.validate(p,dir);
                try(var parts=Files.newDirectoryStream(dir,".repair-*.part")){
                    for(Path f:parts)if(f.getFileName().toString().matches("[.]repair-[0-9]+[.]part")&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(f);
                }
            }catch(IOException|DirectoryIteratorException ignored){}
        }
    }
    // Only pre-manifest copies can be abandoned safely. Never sweep moved user files.
    private static void prune(Path dir){
        try(var entries=Files.newDirectoryStream(dir,"repair-*")){
            for(Path data:entries){
                if(!data.getFileName().toString().matches("repair-[0-9]+")||
                        !Files.isDirectory(data,LinkOption.NOFOLLOW_LINKS)||
                        Files.getLastModifiedTime(data).toInstant().isAfter(Instant.now().minusSeconds(86400))||
                        !Files.notExists(data.resolveSibling(data.getFileName()+".properties")))continue;
                try(var copies=Files.newDirectoryStream(data)){
                    for(Path f:copies)if(f.getFileName().toString().matches("[0-9]+[.]original|state[.]after"))Files.deleteIfExists(f);
                }
                Files.deleteIfExists(data);
            }
        }catch(IOException ignored){}
    }
    static Changes apply(Engine.Profile p,Engine.Profile trial,Map<String,String> before,ModActions.Probe probe)throws IOException{
        Engine.checkSettings(p);
        var after=inventory(trial);
        var names=new TreeSet<>(before.keySet());
        names.addAll(after.keySet());
        names.removeIf(n->Objects.equals(before.get(n),after.get(n)));
        var summary=new ArrayList<String>();
        if(names.isEmpty()){
            if(!inventory(p).equals(before))throw new IOException("Mods changed during repair. Retry.");
            return new Changes(p,null,summary);
        }
        Path dir=ModActions.undoDir(p);
        ModActions.validate(p,dir);
        Files.createDirectories(dir);
        prune(dir);
        Path data=Files.createTempDirectory(dir,"repair-");
        Path manifest=dir.resolve(data.getFileName()+".properties");
        try{
            var book=new Properties();
            book.setProperty("repair","1");
            book.setProperty("time",Instant.now().toString());
            book.setProperty("label","Auto-Fix");
            int i=0;
            for(String name:names){
                String key="step."+i+".";
                String old=before.getOrDefault(name,"-"),fresh=after.getOrDefault(name,"-");
                book.setProperty(key+"path",name);
                book.setProperty(key+"old",old);
                book.setProperty(key+"new",fresh);
                if(!name.equals(STATE)&&ModActions.inside(p,name)==null)throw new IOException("Invalid mod path");
                if(!old.equals("-")){
                    Path saved=Files.copy(p.dir().resolve(name),data.resolve(i+".original"));
                    force(saved);
                    verify(saved,old);
                }
                if(name.equals(STATE)&&!fresh.equals("-")){
                    Path post=Files.copy(Content.stateFile(trial),data.resolve("state.after"));
                    force(post);
                    verify(post,fresh);
                    book.setProperty("merge","true");
                }
                summary.add((old.equals("-")?"Added ":fresh.equals("-")?"Removed ":"Updated ")+name);
                i++;
            }
            if(!inventory(p).equals(before))throw new IOException("Mods changed during repair. Retry.");
            var changes=new Changes(p,manifest,summary);
            try{
                i=0;
                for(String name:names){
                    Path live=p.dir().resolve(name);
                    ModActions.validate(p,live);
                    String old=before.getOrDefault(name,"-");
                    book.setProperty("steps",""+(i+1));
                    book.setProperty("check",checksum(book));
                    store(manifest,book);
                    probe.at("recorded",i);
                    verify(live,old);
                    if(!old.equals("-")){
                        Path previous=data.resolve(i+".previous");
                        int step=i;
                        if(!ModFiles.move(live,previous,()->probe.at("locked",step))){
                            if(name.startsWith(".minecraft/mods/")&&!after.containsKey(name))throw new LockedRemoval(name);
                            throw new IOException(ModFiles.stillRunning(name));
                        }
                        if(!hash(previous).equals(old)){
                            // Replaced while the move waited for a lock: this is the player's new file. Only this run
                            // knows that, so it goes back here; Undo never restores a set-aside file it cannot verify.
                            var replaced=new IOException("Changed file: "+live);
                            try{if(!ModFiles.move(previous,live))replaced.addSuppressed(new IOException("Kept at "+previous));}
                            catch(IOException ex){replaced.addSuppressed(ex);}
                            throw replaced;
                        }
                        probe.at("removed",i);
                    }
                    if(!after.getOrDefault(name,"-").equals("-")){
                        Files.createDirectories(live.getParent());
                        install(trial.dir().resolve(name),live,after.get(name));
                    }
                    probe.at("installed",i);
                    i++;
                }
                book.setProperty("complete","true");
                book.setProperty("check",checksum(book));
                store(manifest,book);
                return changes;
            }catch(IOException|RuntimeException ex){
                try{changes.undo();}catch(IOException failure){ex.addSuppressed(failure);}
                throw ex;
            }
        }finally{
            if(Files.notExists(manifest))Modpack.removeTree(data);
        }
    }
    private static void merge(Path live,Path saved,Path post,String old,String fresh)throws IOException{
        verify(saved,old);
        verify(post,fresh);
        String digest=hash(live);
        var current=Engine.read(live);
        var before=Engine.read(saved);
        var after=Engine.read(post);
        var keys=new HashSet<>(before.stringPropertyNames());
        keys.addAll(after.stringPropertyNames());
        boolean changed=false;
        for(String key:keys){
            if(Objects.equals(before.get(key),after.get(key))||!Objects.equals(current.get(key),after.get(key)))continue;
            if(before.containsKey(key))current.put(key,before.get(key));
            else current.remove(key);
            changed=true;
        }
        verify(live,digest);
        if(changed)store(live,current);
    }
    /** probe: "withdrawn" when the repaired file is out of the way, "restored" before the step is marked undone. */
    static ModActions.Receipt undo(Engine.Profile p,Path manifest,Properties book,ModActions.Probe probe)throws IOException{
        String file=manifest.getFileName().toString();
        if(!file.matches("repair-[0-9]+[.]properties"))throw new IOException("Invalid repair manifest");
        Path data=manifest.resolveSibling(file.substring(0,file.lastIndexOf('.')));
        var done=new ArrayList<String>();
        var pending=new ArrayList<String>();
        for(int i=steps(p,manifest,book)-1;i>=0;i--){
            String k="step."+i+".";
            if(book.containsKey(k+"undone"))continue;
            String name=book.getProperty(k+"path"),old=book.getProperty(k+"old"),fresh=book.getProperty(k+"new");
            Path live=STATE.equals(name)?Content.stateFile(p):ModActions.inside(p,name);
            if(live==null)throw new IOException("Invalid repair path");
            Path saved=data.resolve(i+".original"),retired=data.resolve(i+".withdrawn");
            ModActions.validate(p,saved);
            ModActions.validate(p,retired);
            try{
                String now=hash(live);
                if(STATE.equals(name)&&book.containsKey("merge")&&!now.equals("-")&&!now.equals(old)&&!now.equals(fresh)){
                    Path post=data.resolve("state.after");
                    ModActions.validate(p,post);
                    merge(live,saved,post,old,fresh);
                }else if(!now.equals(old)){
                    boolean withdrawn=now.equals("-")&&hash(retired).equals(fresh);
                    boolean interrupted=now.equals("-")&&!book.containsKey("complete");
                    if(!withdrawn&&!interrupted&&!now.equals(fresh))throw new IOException("changed since repair");
                    if(!old.equals("-"))verify(saved,old);
                    if(!now.equals("-")){
                        if(!ModFiles.move(live,retired))throw new IOException(ModFiles.stillRunning(name));
                        verify(retired,fresh);
                    }
                    probe.at("withdrawn",i);
                    if(!old.equals("-"))install(saved,live,old);
                }
                probe.at("restored",i);
                done.add(name);
                book.setProperty(k+"undone","true");
                store(manifest,book);
            }catch(IOException ex){pending.add(name+": "+ex.getMessage());}
        }
        if(pending.isEmpty()){
            book.setProperty("undone","true");
            store(manifest,book);
            try{
                for(int i=0;book.containsKey("step."+i+".path");i++){
                    for(String suffix:List.of(".original",".previous",".withdrawn")){
                        Path f=data.resolve(i+suffix);
                        ModActions.validate(p,f);
                        if(Files.notExists(f))continue;
                        verify(f,book.getProperty("step."+i+(suffix.equals(".withdrawn")?".new":".old")));
                        Files.delete(f);
                    }
                }
                Files.deleteIfExists(data.resolve("state.after"));
                Files.deleteIfExists(data);
            }catch(IOException ignored){}
        }
        return new ModActions.Receipt(manifest,done,List.of(),pending);
    }
}
