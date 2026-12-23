import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/**
 * Vesper 2.2 mod management, part 1: applies a {@link ConflictResolver} plan so it can be undone. Jars are never
 * deleted: they move to &lt;profile&gt;/disabled-mods/ (where the Content page already lists them as off), Vesper's
 * preset files are switched off in content.properties instead (moving them would only make the preset download
 * them again). Every step is written to a manifest in disabled-mods/.vesper-undo/ as it happens, so Undo works
 * even after a crash halfway through.
 */
final class ModActions {
    /** done/skipped: one line per action, for the UI. */
    record Receipt(Path manifest,List<String> done,List<String> skipped){}
    static final String RESOLVER_OFF="resolver-off";

    static Path undoDir(Engine.Profile p){return p.dir().resolve("disabled-mods").resolve(".vesper-undo");}

    static Receipt apply(Engine.Profile p,List<ConflictResolver.Action> actions,String label)throws IOException{
        var done=new ArrayList<String>();var skipped=new ArrayList<String>();
        Path dir=Files.createDirectories(undoDir(p));
        Instant now=Instant.now();
        Path manifest=dir.resolve(now.toEpochMilli()+".properties");
        while(Files.exists(manifest))manifest=dir.resolve((now=now.plusMillis(1)).toEpochMilli()+".properties");
        var book=new Properties();
        book.setProperty("label",label);book.setProperty("time",now.toString());
        Path stateFile=Content.stateFile(p);
        int n=0;
        for(var a:actions){
            String file=a.file();
            if(a.type()==ConflictResolver.ActionType.INSTALL||a.type()==ConflictResolver.ActionType.ENGINE_AUTO){skipped.add(a.type()+" "+a.target()+": advice only");continue;}
            if(file==null||!RestorePoints.safe(file)){skipped.add(file+": not a plain file name");continue;}
            switch(a.type()){
                case PARK -> {
                    Path from=p.game().resolve("mods").resolve(file);
                    if(!Files.isRegularFile(from,LinkOption.NOFOLLOW_LINKS)){skipped.add(file+": no longer in mods");continue;}
                    Path to=free(Content.parked(p,file));
                    String sha=ModScanner.sha512(from);
                    if(!ModFiles.move(from,to)){skipped.add(file+": in use (close Minecraft and try again)");continue;}
                    String k="step."+n++;
                    book.setProperty(k+".type","move");
                    book.setProperty(k+".from",rel(p,from));book.setProperty(k+".to",rel(p,to));book.setProperty(k+".sha512",sha);
                    book.setProperty(k+".reason",a.reason());
                    done.add(file+" moved to disabled-mods ("+a.reason()+")");
                }
                case KEEP_OFF -> {
                    var state=Engine.read(stateFile);String key="mods/"+file;
                    if(state.containsKey(key)){skipped.add(file+": already off");continue;}
                    state.setProperty(key,RESOLVER_OFF);Engine.save(stateFile,state);
                    String k="step."+n++;
                    book.setProperty(k+".type","control");book.setProperty(k+".key",key);book.setProperty(k+".after",RESOLVER_OFF);
                    book.setProperty(k+".reason",a.reason());
                    done.add(file+" turned off ("+a.reason()+")");
                }
                case RESTORE -> {
                    Path parked=Content.parked(p,file),active=p.game().resolve("mods").resolve(file);
                    var state=Engine.read(stateFile);String key="mods/"+file;
                    if(Files.isRegularFile(parked,LinkOption.NOFOLLOW_LINKS)&&!Files.exists(active)){
                        String sha=ModScanner.sha512(parked);
                        if(!ModFiles.move(parked,active)){skipped.add(file+": in use");continue;}
                        String k="step."+n++;
                        book.setProperty(k+".type","move");
                        book.setProperty(k+".from",rel(p,parked));book.setProperty(k+".to",rel(p,active));book.setProperty(k+".sha512",sha);
                        book.setProperty(k+".reason",a.reason());
                    }
                    String before=state.getProperty(key);
                    if(before!=null&&!"removed".equals(before)){
                        state.remove(key);Engine.save(stateFile,state);
                        String k="step."+n++;
                        book.setProperty(k+".type","control");book.setProperty(k+".key",key);book.setProperty(k+".before",before);
                        book.setProperty(k+".reason",a.reason());
                    }
                    done.add(file+" turned back on ("+a.reason()+")");
                }
                default -> skipped.add(file+": "+a.type()+" is not applied here");
            }
            book.setProperty("steps",Integer.toString(n));
            Engine.save(manifest,book);
        }
        if(n==0){Files.deleteIfExists(manifest);manifest=null;}
        return new Receipt(manifest,List.copyOf(done),List.copyOf(skipped));
    }

    /** Puts back every step of a manifest, newest first. Files or switches changed since then are left alone and reported. */
    static Receipt undo(Engine.Profile p,Path manifest)throws IOException{
        var book=Engine.read(manifest);
        if(book.containsKey("undone"))throw new IOException("This change was already undone.");
        var done=new ArrayList<String>();var skipped=new ArrayList<String>();
        int steps=Integer.parseInt(book.getProperty("steps","0"));
        Path stateFile=Content.stateFile(p);
        for(int i=steps-1;i>=0;i--){
            String k="step."+i;
            if("move".equals(book.getProperty(k+".type"))){
                Path from=inside(p,book.getProperty(k+".from")),to=inside(p,book.getProperty(k+".to"));
                if(from==null||to==null){skipped.add(book.getProperty(k+".from")+": outside the profile");continue;}
                String name=from.getFileName().toString();
                if(!Files.isRegularFile(to,LinkOption.NOFOLLOW_LINKS)){skipped.add(name+": no longer where Vesper put it");continue;}
                if(Files.exists(from)){skipped.add(name+": a file with that name is back in place");continue;}
                if(!ModScanner.sha512(to).equals(book.getProperty(k+".sha512"))){skipped.add(name+": changed since");continue;}
                if(!ModFiles.move(to,from)){skipped.add(name+": in use");continue;}
                done.add(name+" put back");
            }else if("control".equals(book.getProperty(k+".type"))){
                String key=book.getProperty(k+".key"),before=book.getProperty(k+".before"),after=book.getProperty(k+".after");
                var state=Engine.read(stateFile);
                if(!Objects.equals(state.getProperty(key),after)){skipped.add(key+": changed since");continue;}
                if(before==null)state.remove(key);else state.setProperty(key,before);
                Engine.save(stateFile,state);
                done.add(key+(before==null?" on again":" back to "+before));
            }
        }
        book.setProperty("undone",Instant.now().toString());
        Engine.save(manifest,book);
        return new Receipt(manifest,List.copyOf(done),List.copyOf(skipped));
    }

    record Change(Path manifest,String label,Instant time,int steps){}
    /** Changes that can still be undone, newest first. */
    static List<Change> history(Engine.Profile p){
        var out=new ArrayList<Change>();Path dir=undoDir(p);
        if(!Files.isDirectory(dir))return out;
        try(Stream<Path> files=Files.list(dir)){
            for(Path f:files.filter(x->x.getFileName().toString().endsWith(".properties")).toList())try{
                var r=Engine.read(f);
                if(r.containsKey("undone")||!r.containsKey("time"))continue;
                out.add(new Change(f,r.getProperty("label",""),Instant.parse(r.getProperty("time")),Integer.parseInt(r.getProperty("steps","0"))));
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
    static Path inside(Engine.Profile p,String rel){
        if(rel==null)return null;
        Path root=p.dir().toAbsolutePath().normalize(),f=root.resolve(rel).normalize();
        return f.startsWith(root)&&!f.equals(root)?f:null;
    }
}
