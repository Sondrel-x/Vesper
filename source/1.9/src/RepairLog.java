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
        Path data=Files.createTempDirectory(dir,"repair-");
        Path manifest=dir.resolve(data.getFileName()+".properties");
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
                verify(live,old);
                if(!old.equals("-"))verify(Files.move(live,data.resolve(i+".previous")),old);
                if(after.containsKey(name)){
                    Files.createDirectories(live.getParent());
                    verify(Files.copy(trial.dir().resolve(name),live),after.get(name));
                }
                i++;
            }
            book.setProperty("complete","true");
            Engine.save(manifest,book);
            return changes;
        }catch(IOException|RuntimeException ex){
            try{changes.undo();}catch(IOException failure){ex.addSuppressed(failure);}
            throw ex;
        }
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
                if(!now.equals(old)){
                    boolean withdrawn=now.equals("-")&&hash(retired).equals(fresh);
                    boolean interrupted=now.equals("-")&&!book.containsKey("complete");
                    if(!withdrawn&&!interrupted&&!now.equals(fresh))throw new IOException("changed since repair");
                    if(!old.equals("-"))verify(saved,old);
                    if(!now.equals("-"))verify(Files.move(live,retired),fresh);
                    if(!old.equals("-"))Files.copy(saved,live);
                }
                done.add(name);
                book.setProperty(k+"undone","true");
                Engine.save(manifest,book);
            }catch(IOException ex){pending.add(name+": "+ex.getMessage());}
        }
        if(pending.isEmpty()){
            book.setProperty("undone","true");
            Engine.save(manifest,book);
        }
        return new ModActions.Receipt(manifest,done,List.of(),pending);
    }
}
