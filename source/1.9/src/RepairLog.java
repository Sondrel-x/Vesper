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
            verify(part,digest);
            Files.move(part,dest);
        }finally{Files.deleteIfExists(part);}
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
                    verify(saved,old);
                }
                if(name.equals(STATE)&&!fresh.equals("-")){
                    verify(Files.copy(Content.stateFile(trial),data.resolve("state.after")),fresh);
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
                    Engine.save(manifest,book);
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
                Engine.save(manifest,book);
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
        if(changed)Engine.save(live,current);
    }
    static ModActions.Receipt undo(Engine.Profile p,Path manifest,Properties book)throws IOException{
        String file=manifest.getFileName().toString();
        if(!file.matches("repair-[0-9]+[.]properties"))throw new IOException("Invalid repair manifest");
        Path data=manifest.resolveSibling(file.substring(0,file.lastIndexOf('.')));
        var done=new ArrayList<String>();
        var pending=new ArrayList<String>();
        for(int i=Integer.parseInt(book.getProperty("steps"))-1;i>=0;i--){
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
                    if(!now.equals("-"))verify(Files.move(live,retired),fresh);
                    if(!old.equals("-"))install(saved,live,old);
                }
                done.add(name);
                book.setProperty(k+"undone","true");
                Engine.save(manifest,book);
            }catch(IOException ex){pending.add(name+": "+ex.getMessage());}
        }
        if(pending.isEmpty()){
            book.setProperty("undone","true");
            Engine.save(manifest,book);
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
