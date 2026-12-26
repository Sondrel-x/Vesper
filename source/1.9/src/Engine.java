import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.jar.JarFile;
import java.util.concurrent.*;
import java.nio.file.attribute.BasicFileAttributes;

final class Engine {
    static final String MC="1.21.11", LOADER="0.20.1";
    static final String[] VERSIONS={"26.3","26.2","26.1.2","26.1.1","26.1",MC,"1.21.10","1.21.8","1.21.4","1.21.1"};
    final Path base, root, cache;
    final List<Mod> catalog;
    record Mod(String group,String slug,String id,String file,String hash,String url,List<String> deps) {}
    record Profile(Path dir,String name,String kind,String version,String loader) {
        String hudName(){return ProfileUpgrade.hud(dir,"Vesper-HUD.jar");}
        boolean hud(){return version.equals(MC)&&loader.equals("Fabric");}
        String resource(String prefix){return "/"+prefix+(version.equals(MC)?"":"-"+version)+".json";}
        Path game(){return dir.resolve(".minecraft");}
        public String toString(){return name;}
    }
    Engine(Path base) throws Exception {
        this.base=base; root=base; cache=base.resolve("downloads");
        Files.createDirectories(root.resolve("instances")); Files.createDirectories(cache);
        try(var r=new BufferedReader(new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream("/catalog.tsv")),StandardCharsets.UTF_8))){
            catalog=r.lines().map(line->{String[] a=line.split("\t",-1);
                return new Mod(a[0],a[1],a[2],a[3],a[4],a[5],a.length==6||a[6].isBlank()?List.of():List.of(a[6].split(",")));}).toList();
        }
    }
    /** The contents of a settings file make no sense. */
    static final class DamagedFile extends IOException{DamagedFile(String message,Throwable cause){super(message,cause);}}
    /** A settings file could not be opened, usually because another program holds it. That says nothing about its contents. */
    static final class Unopened extends IOException{
        Unopened(Path file,IOException cause){super(file.getFileName()+" could not be opened. Another program may be using it. Try again in a moment.",cause);}
    }
    /** A file that is locked for a moment (virus scanner, backup, editor) gets a few more tries, well under a second in all. */
    static Properties read(Path p)throws IOException{
        for(int attempt=1;;attempt++){
            var props=new Properties();
            if(!Files.exists(p))return props;
            byte[] data;
            // Windows reports a lock on part of a file only when it is read, as a plain IOException.
            try{data=Files.readAllBytes(p);}
            catch(IOException ex){
                if(attempt>=4)throw new Unopened(p,ex);
                try{Thread.sleep(100L*attempt);}catch(InterruptedException stop){Thread.currentThread().interrupt();throw new Unopened(p,ex);}
                continue;
            }
            try{props.load(new ByteArrayInputStream(data));}
            catch(IllegalArgumentException ex){throw new DamagedFile(p.getFileName()+" is damaged and cannot be read: "+ex.getMessage(),ex);}
            return props;
        }
    }

    // ---- launcher.properties: the settings of the launcher itself ----
    static Path launcherFile(Path base){return base.resolve("launcher.properties");}
    /** What the launcher uses when launcher.properties cannot be read. This is not a first start, so no setup dialog. */
    static Properties launcherDefaults(){var props=new Properties();props.setProperty("welcomed","1");return props;}
    /** Reads launcher.properties; a damaged one counts as defaults. Throws {@link Unopened} rather than guess at a file that is only in use. */
    static Properties launcherSettings(Path base)throws IOException{
        try{return read(launcherFile(base));}catch(DamagedFile ex){return launcherDefaults();}
    }
    /** Saves launcher.properties. A damaged one is copied first; if that fails, nothing is overwritten. */
    static void saveLauncher(Path base,Properties props)throws IOException{
        try{read(launcherFile(base));}catch(DamagedFile ex){keepDamaged(launcherFile(base));}
        save(launcherFile(base),props);
    }
    /** Copies a damaged file next to itself, once, and returns the copy. */
    static Path keepDamaged(Path file)throws IOException{
        for(int n=1;;n++){
            Path copy=file.resolveSibling(file.getFileName()+".damaged"+(n==1?"":"-"+n));
            if(Files.exists(copy)){
                if(Files.isRegularFile(copy)&&Files.mismatch(file,copy)==-1)return copy;
                continue;
            }
            Path temp=Files.createTempFile(file.getParent(),"damaged",".part");
            try{Files.copy(file,temp,StandardCopyOption.REPLACE_EXISTING);Files.move(temp,copy);}finally{Files.deleteIfExists(temp);}
            return copy;
        }
    }
    static void commit(Path temp,Path target)throws IOException{
        try{Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException e){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
    }
    static void save(Path p,Properties props)throws IOException{
        Path temp=Files.createTempFile(p.getParent(),"settings",".part");
        try{try(var out=Files.newOutputStream(temp)){props.store(out,null);}commit(temp,p);}finally{Files.deleteIfExists(temp);}
    }
    /** A profile folder whose settings cannot be read. It is only listed: nothing in it is launched, changed or removed.
     *  locked: a file could not be opened, which does not mean that anything is damaged. */
    record Damaged(Path dir,String name,String reason,boolean locked){
        String problem(){return locked?"could not be opened":"is damaged and cannot be launched";}
    }
    record Library(List<Profile> profiles,List<Damaged> damaged){}
    List<Profile> profiles()throws Exception{return library().profiles();}
    /** Every settings file the launcher pages and a launch depend on. One unreadable file, or a profile without its name or
     *  kind, means the profile is damaged. Used to list profiles, before each launch and before everything that writes to a
     *  profile: a profile object can be older than the damage, and one write would replace what is left of the file. */
    static void checkSettings(Profile p)throws IOException{checkSettings(p.dir());}
    static void checkSettings(Path dir)throws IOException{
        Path file=ProfileUpgrade.settings(dir,"vesper.properties");
        var props=read(file);
        for(String key:List.of("kind","name"))if(props.getProperty(key,"").isBlank())
            throw new DamagedFile(file.getFileName()+" is damaged: the profile's "+key+" is missing.",null);
        for(String name:RestorePoints.PROFILE_FILES)
            read(name.equals("vesper.properties")?ProfileUpgrade.settings(dir,name):dir.resolve(name));
        var personal=read(dir.resolve("personal.properties"));
        try{
            if(personal.getProperty("ram") instanceof String ram)Integer.parseInt(ram);
            if(personal.getProperty("accent") instanceof String accent)java.awt.Color.decode(accent);
        }catch(NumberFormatException ex){throw new DamagedFile("personal.properties has a value that cannot be read: "+ex.getMessage(),ex);}
    }
    /** The same check at a point of a launch where minutes may have passed since the last one. step: what is stopped. */
    static void checkAgain(Profile p,String step)throws IOException{
        try{checkSettings(p);}
        catch(IOException ex){throw new IOException(step+" "+ex.getMessage()+(ex instanceof Unopened?"":"\nRepair or restore that file in the profile folder, then try again: "+p.dir()),ex);}
    }
    /** For writes nobody asked for, which are simply left out. */
    static boolean intact(Profile p){try{checkSettings(p);return true;}catch(IOException ex){return false;}}
    /** The name line of a settings file that cannot be parsed, or the folder's name. */
    private static String savedName(Path dir,Path file){
        try{
            for(String line:Files.readAllLines(file,StandardCharsets.ISO_8859_1))
                if(line.startsWith("name=")&&!line.contains("\\")&&!line.substring(5).isBlank())return line.substring(5).strip();
        }catch(IOException unreadable){/* The folder name still identifies it. */}
        return dir.getFileName().toString();
    }
    Library library()throws Exception{
        List<Profile> list=new ArrayList<>();List<Damaged> damaged=new ArrayList<>();
        for(Path parent:List.of(root.resolve("instances"),base.resolve("Prism/instances"))){
            if(!Files.isDirectory(parent))continue;
            try(var dirs=Files.list(parent)){for(var dir:dirs.filter(Files::isDirectory).toList()){
                var file=ProfileUpgrade.settings(dir,"vesper.properties");
                if(!Files.exists(file))continue;
                try{
                    checkSettings(dir);
                    var props=read(file);
                    list.add(new Profile(dir,props.getProperty("name"),props.getProperty("kind"),props.getProperty("version",MC),props.getProperty("loader","Fabric")));
                }catch(IOException ex){
                    damaged.add(new Damaged(dir,savedName(dir,file),ex.getMessage(),ex instanceof Unopened));
                }
            }}
        }
        Set<String> used=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(var p:list)used.add(p.name());
        list.sort(Comparator.comparing(p->p.dir.toString()));
        for(int i=0;i<list.size();i++){
            var p=list.get(i);
            String next=legacyPreset(p.kind(),p.name());
            if(next==null)continue;
            String title=next;
            for(int n=2;!used.add(title);n++)title=next+" ("+n+")";
            Path file=ProfileUpgrade.settings(p.dir,"vesper.properties");
            // One folder that cannot be written keeps its old name for now; the other profiles still load.
            try{var props=read(file);props.setProperty("name",title);save(file,props);}catch(IOException ex){continue;}
            list.set(i,new Profile(p.dir,title,p.kind,p.version,p.loader));
        }
        list.sort(Comparator.comparing(Profile::name,String.CASE_INSENSITIVE_ORDER));
        damaged.sort(Comparator.comparing(Damaged::name,String.CASE_INSENSITIVE_ORDER));return new Library(list,damaged);
    }
    Path deletedProfiles(){return base.resolve("deleted-profiles");}

    void deleteProfile(Profile profile)throws IOException{
        Path dir=profile.dir().toAbsolutePath().normalize();
        Path parent=dir.getParent();
        if(!(root.resolve("instances").toAbsolutePath().normalize().equals(parent)
                ||base.resolve("Prism/instances").toAbsolutePath().normalize().equals(parent))
                ||Files.isSymbolicLink(dir)||!Files.isRegularFile(ProfileUpgrade.settings(dir,"vesper.properties"))){
            throw new IOException("This profile folder could not be verified.");
        }
        checkSettings(dir);
        Path archive=Files.createDirectories(deletedProfiles());
        Files.move(dir,archive.resolve(UUID.randomUUID().toString()));
    }
    /** Copies a profile, including worlds, mods and settings, under a new name. */
    Profile duplicate(Profile source,String name)throws Exception{
        checkSettings(source); // before the copy exists: it would be left behind half made
        var copy=create(name,source.kind(),source.version(),source.loader());
        Path from=source.dir().toAbsolutePath().normalize(),to=copy.dir();
        Path settings=ProfileUpgrade.settings(to,"vesper.properties");
        try(var walk=Files.walk(from)){
            for(Path path:walk.toList()){
                if(Files.isSymbolicLink(path))continue;
                Path rel=from.relativize(path);
                String first=rel.getNameCount()>0?rel.getName(0).toString():"";
                if(first.equals("vesper.properties")||first.equals("sonder.properties")||first.equals("launcher.lock"))continue;
                Path target=to.resolve(rel.toString());
                if(Files.isDirectory(path))Files.createDirectories(target);
                else Files.copy(path,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
        var props=read(ProfileUpgrade.settings(from,"vesper.properties"));
        props.setProperty("name",copy.name());
        save(settings,props);
        return copy;
    }
    static String legacyPreset(String kind,String name){
        String normalized=name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return switch(kind){
            case "Custom" -> normalized.equals("mymods")?"Workshop":null;
            case "FPS Boost" -> Set.of("sonderfps","vesperfps").contains(normalized)?"Velocity":null;
            case "FPS + QoL" -> Set.of("sondersmp","sonderfps+qol","vesperfps+qol").contains(normalized)?"Horizon":null;
            default -> null;
        };
    }
    static Properties personalSettings(Profile p)throws IOException{
        Path file=p.dir.resolve("personal.properties");
        var settings=read(file);
        if(legacyPreset(p.kind,settings.getProperty("nickname",""))!=null){
            settings.remove("nickname");
            if(intact(p))save(file,settings); // this runs whenever a page is shown
        }
        return settings;
    }
    static void personalSettings(Profile p,Properties settings)throws IOException{
        checkSettings(p);save(p.dir.resolve("personal.properties"),settings);
    }
    Profile create(String name,String kind)throws Exception{
        return create(name,kind,MC,"Fabric");
    }
    /** A new preset profile with one of the two setups. Custom profiles bring their own renderer. */
    Profile create(String name,String kind,RenderBackend setup)throws Exception{return create(name,kind,MC,"Fabric",setup);}
    Profile create(String name,String kind,String version,String loader)throws Exception{return create(name,kind,version,loader,PresetOptions.DEFAULT_BACKEND);}
    private Profile create(String name,String kind,String version,String loader,RenderBackend setup)throws Exception{
        if(!List.of(VERSIONS).contains(version)||!List.of("Vanilla","Fabric").contains(loader))throw new IOException("Unsupported game setup.");
        if(!kind.equals("Custom")&&(!version.equals(MC)||!loader.equals("Fabric")))throw new IOException("The preset requires Fabric "+MC);
        name=name.strip();
        if(name.isEmpty()||name.length()>48||name.chars().anyMatch(c->c<32||c=='\\'||c=='='))throw new IOException("Use a profile name of 1 to 48 characters without control characters, backslashes or equals signs.");
        if(!List.of("FPS Boost","FPS + QoL","Competitive PvP","Custom").contains(kind))throw new IOException("Unknown preset.");
        for(var p:profiles())if(p.name.equalsIgnoreCase(name))throw new IOException("That profile name already exists.");
        Path dir=root.resolve("instances/vesper-"+UUID.randomUUID());Profile p=new Profile(dir,name,kind,version,loader);
        Files.createDirectories(p.game().resolve("mods"));
        var props=new Properties();props.setProperty("name",name);props.setProperty("kind",kind);props.setProperty("version",version);props.setProperty("loader",loader);
        if(kind.equals("FPS Boost")||kind.equals("FPS + QoL"))
            props.setProperty("extras","fps-defaults,krypton");
        if(!kind.equals("Custom"))props.setProperty("renderBackend",setup.name().toLowerCase(Locale.ROOT));
        save(ProfileUpgrade.settings(dir,"vesper.properties"),props);return p;
    }
    Set<String> extras(Profile p)throws IOException{
        var props=read(ProfileUpgrade.settings(p.dir,"vesper.properties"));
        String value=props.getProperty("extras","");
        Set<String> groups=value.isBlank()?new HashSet<>():new HashSet<>(List.of(value.split(",")));
        if(!p.kind.equals("Custom")&&!p.kind.equals("Competitive PvP")&&!props.containsKey("visualDefaults"))groups.add("reload");
        return groups;
    }
    void extras(Profile p,Set<String> groups)throws IOException{
        checkSettings(p);
        Path f=ProfileUpgrade.settings(p.dir,"vesper.properties");var props=read(f);props.setProperty("visualDefaults","2");props.setProperty("extras",String.join(",",groups));save(f,props);
    }
    /** Fixes picked for this computer's operating system, like OneClient's bundle does. */
    static Set<String> osGroups(boolean optimal){
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);var out=new HashSet<String>();
        if(os.contains("win"))out.add("os-windows");
        else if(os.contains("mac")){out.add("os-mac");
            // GLA and Slipstream need Apple Silicon on macOS 15.4 or newer.
            if(optimal&&System.getProperty("os.arch","").equals("aarch64")&&macAtLeast(System.getProperty("os.version",""),15,4))out.add("mac-boost");}
        else out.add("os-linux");
        return out;
    }
    static boolean macAtLeast(String version,int major,int minor){
        try{var parts=version.split("\\.");int a=Integer.parseInt(parts[0]),b=parts.length>1?Integer.parseInt(parts[1]):0;return a>major||(a==major&&b>=minor);}catch(RuntimeException e){return false;}
    }
    List<Mod> chosen(Profile p,Set<String> groups)throws IOException{
        return RenderBackend.apply(chosenForOpenGL(p,groups),catalog,RenderBackend.read(p));
    }
    /** The profile's mods before the rendering backend is applied (what OpenGL + Sodium would load). */
    List<Mod> chosenForOpenGL(Profile p,Set<String> groups)throws IOException{
        if(p.kind.equals("Custom"))return List.of();
        var gs=new HashSet<>(groups);gs.add("core");if(p.kind.equals("FPS + QoL"))gs.add("qol");gs.addAll(osGroups(gs.contains("fps-defaults")));
        Set<String> ids=new HashSet<>();for(var m:catalog)if(gs.contains(m.group)||(gs.contains("fps-defaults")&&PerformanceChoices.FPS_MODS.contains(m.slug))||(p.kind.equals("Competitive PvP")&&m.slug.equals("modernfix")))ids.add(m.id);
        boolean added;do{added=false;for(var m:catalog)if(ids.contains(m.id))added|=ids.addAll(m.deps);}while(added);
        var state=read(Content.stateFile(p));var result=new ArrayList<Mod>();
        for(var m:catalog)if(ids.contains(m.id)){
            String data=state.getProperty("override/"+m.id);result.add(data==null?m:Net.JSON.fromJson(data,Mod.class));
        }
        return result;
    }
    static String hash(Path path)throws Exception{
        var d=MessageDigest.getInstance("SHA-512");try(var in=new DigestInputStream(Files.newInputStream(path),d)){in.transferTo(OutputStream.nullOutputStream());}
        return HexFormat.of().formatHex(d.digest());
    }
    Path download(Mod mod)throws Exception{
        return ModDownload.get(this,new ModDownload.Request(mod.file,mod.hash,-1,List.of(mod.url)));
    }
    // Rebuilding the same HUD changes ZIP timestamps. Compare the decompressed
    // entries before asking Windows to replace an otherwise identical JAR.
    static boolean sameHud(Path installed,byte[] bundled)throws IOException{
        try(var zip=new java.util.zip.ZipFile(installed.toFile());
            var expected=new java.util.zip.ZipInputStream(new ByteArrayInputStream(bundled))){
            Set<String> seen=new HashSet<>();
            for(java.util.zip.ZipEntry entry;(entry=expected.getNextEntry())!=null;){
                String name=entry.getName();
                var actual=zip.getEntry(name);
                if(actual==null||!seen.add(name))return false;
                byte[] data=expected.readAllBytes();
                if(actual.getSize()!=data.length)return false;
                try(var stream=zip.getInputStream(actual)){
                    if(!Arrays.equals(data,stream.readNBytes(data.length+1)))return false;
                }
            }
            return !seen.isEmpty()&&seen.size()==zip.size();
        }catch(java.util.zip.ZipException unreadable){return false;}
    }
    /**
     * Whether a jar is a HUD made by Vesper, by its metadata and its classes. Every HUD up to now has one of these two ids,
     * this name and no authors or contributors; a jar that names somebody is that person's. A HUD that gets authors
     * has to be added here.
     */
    static boolean vesperHud(Path jar)throws IOException{
        try(var zip=new java.util.zip.ZipFile(jar.toFile())){
            // Up to 2.1 the HUD's classes were in sonder/hud.
            if(zip.getEntry("vesper/cosmetics/WardrobeScreen.class")==null||zip.getEntry("vesper-wardrobe.mixins.json")==null
                ||zip.getEntry("vesper/hud/Menu.class")==null&&zip.getEntry("sonder/hud/Menu.class")==null)return false;
            var meta=zip.getEntry("fabric.mod.json");if(meta==null||meta.getSize()>1<<16)return false;
            try(var in=zip.getInputStream(meta)){
                var mod=Modpack.json(in,1<<16);
                for(String people:List.of("authors","contributors"))if(mod.has(people)&&!mod.getAsJsonArray(people).isEmpty())return false;
                return Set.of("vesperhud","sonderhud").contains(Net.str(mod,"id"))&&"Vesper HUD".equals(Net.str(mod,"name"));
            }
        }catch(java.util.zip.ZipException|RuntimeException malformed){return false;}
    }
    /** Keeps a HUD file under its hash. Returns only when a complete copy is there; one that was cut off is made again. */
    static void backupHud(Profile p,Path hud,String hash)throws Exception{
        Path folder=Files.createDirectories(p.dir().resolve("wardrobe-preview-backup")),backup=folder.resolve(hash+".jar");
        if(Files.isRegularFile(backup)&&hash(backup).equals(hash))return;
        Path tmp=Files.createTempFile(folder,"hud",".part");
        try{
            Files.copy(hud,tmp,StandardCopyOption.REPLACE_EXISTING);
            try(var out=java.nio.channels.FileChannel.open(tmp,StandardOpenOption.WRITE)){out.force(true);}
            if(!hash(tmp).equals(hash))throw new IOException("Vesper could not make a complete backup of "+hud.getFileName()+", so it was not replaced. Try again.");
            commit(tmp,backup);
        }finally{Files.deleteIfExists(tmp);}
    }
    /** Fabric would load a HUD of Vesper's under the other file name too when the official launcher starts the game. */
    private static void retireSecondHud(Profile p,Path mods)throws Exception{
        for(String name:List.of("Vesper-HUD.jar","Sonder-HUD.jar")){
            Path other=mods.resolve(name);
            if(name.equals(p.hudName())||!Files.isRegularFile(other)||!vesperHud(other))continue;
            backupHud(p,other,hash(other));
            if(!ModFiles.delete(other))throw new IOException(ModFiles.stillRunning(name));
        }
    }
    static void replaceHud(Path tmp,Path dst)throws Exception{
        for(int attempt=0;;attempt++){
            try{commit(tmp,dst);return;}
            catch(FileSystemException ex){
                if(attempt>=3)throw new IOException("Vesper could not update the HUD. Close Minecraft for this profile, check that its mods folder is writable, then try again.\n"+dst,ex);
                Thread.sleep(200L<<attempt);
            }
        }
    }
    void installHud(Profile p)throws Exception{
        Path mods=p.game().resolve("mods");Files.createDirectories(mods);
        Path dst=mods.resolve(p.hudName());
        try(var in=Objects.requireNonNull(getClass().getResourceAsStream("/vesper-hud.jar"))){
            byte[] bytes=in.readAllBytes();String wanted=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(bytes));
            String installed=Files.exists(dst)?hash(dst):null;
            if(wanted.equals(installed)||(installed!=null&&sameHud(dst,bytes))){retireSecondHud(p,mods);retireWardrobePreview(p,mods,read(Content.stateFile(p)));return;}
            if(installed!=null&&!"4ba922dcdbdb02d9b7b75b4606b17c5aa39e115948f916784b24ec541521042fc9d9ff9b6c21030e848ede2061328974c7d0919a262b7042824bd5f45873fd3b".equals(installed)&&!"d964efd49d926589b7a73282c9aac90f5f0af6759300bcb867c1b8ea880c500a57f35950575aa6766b038d6cbbc1b1f34e2754bff5f9170a58635fced4691d75".equals(installed)&&!"f2796a04d37d6d97a545460c135c4f6c5b115b39aafc20c94c61f91d3c7cc512db995fe7950e6b11bddc5187c45c2860a30a01721ef307a0995f49ceb5f12161".equals(installed)&&!"128418eda6d80ea66b62ed801aaac37fe895fccfc7b1aa57c2d1d998037dd65b9b7704d2ae62cac77ab58810695c370c25d619688c110d699f6966c560b0ada2".equals(installed)&&!"f4cd3919240f47357535ed3a059c8ad7b28da797870692b2c36e80506a28f6e48c7a5351dab7e93c1f15d7dbf16dd2ef11c3b4c21fc9d0e07b8709b7e81c0be9".equals(installed)){
                if(!vesperHud(dst))throw new IOException("Move the conflicting "+dst.getFileName()+" out of this profile's mods folder to install the bundled HUD.");
                backupHud(p,dst,installed);
            }
            Path tmp=Files.createTempFile(mods,"hud",".part");
            try{Files.write(tmp,bytes);replaceHud(tmp,dst);}finally{Files.deleteIfExists(tmp);}
            retireSecondHud(p,mods);
            retireWardrobePreview(p,mods,read(Content.stateFile(p)));
        }
    }
    private void retireWardrobePreview(Profile p,Path mods,Properties controls)throws IOException{
        Path marker=p.dir().resolve("wardrobe-preview-migrated");
        if(Files.exists(marker))return;
        try(var files=Files.newDirectoryStream(mods,"*.jar")){
            for(Path path:files){
                String name=path.getFileName().toString();
                if(ProfileUpgrade.isHud(name)||!Content.active(controls,name))continue;
                try(var zip=new java.util.zip.ZipFile(path.toFile())){
                    var meta=zip.getEntry("fabric.mod.json");
                    if(meta==null||meta.getSize()>65536)continue;
                    try(var in=zip.getInputStream(meta)){
                        var mod=com.google.gson.JsonParser.parseString(new String(in.readNBytes(65537),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                        if(!"vesper_cosmetics".equals(Net.str(mod,"id"))||
                            !Set.of("0.1.0-preview","0.2.0-preview").contains(Net.str(mod,"version")))continue;
                    }
                }catch(java.util.zip.ZipException|RuntimeException malformed){continue;}
                Path backup=p.dir().resolve("wardrobe-preview-backup");Files.createDirectories(backup);
                Path dest=backup.resolve(name);
                if(Files.exists(dest))dest=backup.resolve(UUID.randomUUID()+"-"+name);
                Files.move(path,dest);
            }
        }
        Files.writeString(marker,"1");
    }
    static String stamp(Mod m,Path path)throws IOException{
        var attrs=Files.readAttributes(path,BasicFileAttributes.class);
        return m.hash+"|"+attrs.size()+"|"+attrs.lastModifiedTime()+"|"+attrs.creationTime();
    }
    /** Every preset mod that is on needs its dependencies on too: the preset's own file, or the player's copy in its place. */
    void checkDependencies(Profile p,Properties controls,List<Mod> chosen)throws IOException{
        var selected=chosen.stream().filter(m->Content.active(controls,m.file)).toList();
        var activeIds=new HashSet<String>();for(var m:selected)activeIds.add(m.id);
        activeIds.addAll(ModManager.liveReplacements(p,controls,chosen));
        for(var m:selected)for(String id:m.deps)if(!activeIds.contains(id)){
            String name=catalog.stream().filter(v->v.id.equals(id)).map(v->v.file).findFirst().orElse(id);
            throw new IOException(m.file+" needs "+name+". Enable the dependency or disable the dependent mod.");
        }
    }
    void prepare(Profile p,Consumer<String> status)throws Exception{
        // Every launch comes through here. Settings damaged since the launcher started stop it before anything is changed.
        checkSettings(p);
        // Then, before the rest: anything below would build on half-changed mods.
        if(RepairLog.recover(p))status.accept("An interrupted Auto-Fix was undone. Your mods are as they were before it.");
        SharedPacks.apply(this,p);
        var controls=read(Content.stateFile(p));
        if(p.hud()){
            Path folder=Files.createDirectories(p.game().resolve("mods"));
            if(Content.active(controls,p.hudName()))retireWardrobePreview(p,folder,controls);
        }
        if(p.kind.equals("Custom"))return;
        var groups=extras(p);
        // Jars that were locked last time get another try below.
        boolean unlocked=controls.entrySet().removeIf(e->ModFiles.LOCKED.equals(e.getValue()));
        if(unlocked)save(Content.stateFile(p),controls);
        // Exclude previously managed rendering jars without deleting a file held open by Windows.
        var verifiedBefore=read(p.dir.resolve("verified-mods.properties"));
        boolean changed=false;
        for(var m:catalog)if(Set.of("voxy","voxy-extra","lKiXKLvv","better-block-entities","badoptimizations").contains(m.slug)){
            String key="mods/"+m.file;
            if(groups.contains(m.group)){
                if("preset-off".equals(controls.getProperty(key))){controls.remove(key);changed=true;}
            }else if(verifiedBefore.containsKey(m.file)&&!controls.containsKey(key)){
                controls.setProperty(key,"preset-off");changed=true;
            }
        }
        changed|=ModManager.restoreMissingCopies(p,controls,chosen(p,groups));
        changed|=RenderBackend.sync(controls,catalog,RenderBackend.read(p));
        // A preset mod the player turned off stays off when a preset update renames its file.
        boolean saved=ModManager.carryPresetOffs(p,controls,chosen(p,groups));
        if(changed&&!saved)save(Content.stateFile(p),controls);
        var selected=chosen(p,groups).stream().filter(m->Content.active(controls,m.file)).toList();
        checkDependencies(p,controls,chosen(p,groups));
        Path mods=p.game().resolve("mods");Files.createDirectories(mods);
        var wanted=new HashSet<String>();Path manifest=p.dir.resolve("verified-mods.properties");
        var previous=verifiedBefore;var verified=new Properties();
        var tasks=new LinkedHashMap<Path,Future<Path>>();
        try(var pool=Executors.newFixedThreadPool(4)){
            for(Mod m:selected){
                wanted.add(m.file);Path dst=mods.resolve(m.file);
                if(Files.isRegularFile(dst)){
                    String stamp=stamp(m,dst);
                    if(stamp.equals(previous.getProperty(m.file))||hash(dst).equals(m.hash)){verified.setProperty(m.file,stamp);continue;}
                }
                tasks.put(dst,pool.submit(()->{status.accept("Preparing "+m.file);return download(m);}));
            }
            var ready=new LinkedHashMap<Path,Path>();
            for(var entry:tasks.entrySet())ready.put(entry.getKey(),entry.getValue().get());
            // Everything below changes the profile, and the downloads above can take minutes.
            checkAgain(p,"The mods of "+p.name()+" were not changed.");
            for(var entry:ready.entrySet()){
                // A different build under the preset's file name may be the player's own, so it is kept.
                if(Files.isRegularFile(entry.getKey())&&!retire(p,entry.getKey()))throw new IOException(ModFiles.stillRunning(entry.getKey().getFileName().toString()));
                Path tmp=Files.createTempFile(mods,"install",".part");
                try{Files.copy(entry.getValue(),tmp,StandardCopyOption.REPLACE_EXISTING);commit(tmp,entry.getKey());}finally{Files.deleteIfExists(tmp);}}
        }
        for(Mod m:selected)if(!verified.containsKey(m.file))verified.setProperty(m.file,stamp(m,mods.resolve(m.file)));
        var lockedNow=new ArrayList<String>();
        for(Mod m:catalog)if(Content.active(controls,m.file)&&!wanted.contains(m.file)&&previous.containsKey(m.file)){Path dst=mods.resolve(m.file);if(Files.exists(dst)&&hash(dst).equals(m.hash)&&!retire(p,dst))lockedNow.add(m.file);}
        // Files Vesper placed for an older catalog (a mod updated to a new version) are no
        // longer catalog entries: move them out so the old and new versions never load together.
        var catalogFiles=new HashSet<String>();for(Mod m:catalog)catalogFiles.add(m.file);
        for(String name:previous.stringPropertyNames()){
            if(wanted.contains(name)||catalogFiles.contains(name)||!RestorePoints.safe(name))continue;
            Path old=mods.resolve(name);
            if(!Files.isRegularFile(old))continue;
            // The record starts with the hash of what Vesper installed. Anything else under that name is the player's: it
            // stays, and leaves the record. If it is a second copy of a preset mod, the mod check before the launch says so.
            String record=previous.getProperty(name);int end=record.indexOf('|');
            if(end>0&&!hash(old).equals(record.substring(0,end))){status.accept(name+" is not the file Vesper installed, so it stays in mods.");continue;}
            if(!retire(p,old))lockedNow.add(name);
            else if(end<=0)status.accept(name+" belongs to an earlier preset. It was moved to retired-mods.");
        }
        if(!lockedNow.isEmpty()){
            // Fabric-HUD profiles launch from an explicit file list, so a locked jar can simply be left out.
            if(!p.hud())throw new IOException(ModFiles.stillRunning(lockedNow.getFirst()));
            for(String name:lockedNow)controls.setProperty("mods/"+name,ModFiles.LOCKED);
            save(Content.stateFile(p),controls);
            for(String name:lockedNow)verified.setProperty(name,previous.getProperty(name)); // with its hash, for the next try
        }
        if(!verified.equals(previous))save(manifest,verified);
    }
    /** Takes a jar out of mods and keeps it in retired-mods, one copy of the same contents. False when it is in use. */
    static boolean retire(Profile p,Path jar)throws IOException{
        Path folder=p.dir.resolve("retired-mods");
        if(Files.isDirectory(folder))try(var kept=Files.list(folder)){
            for(Path copy:kept.filter(Files::isRegularFile).toList())if(Files.mismatch(jar,copy)==-1)return ModFiles.delete(jar);
        }
        return ModFiles.move(jar,ModActions.free(folder.resolve(jar.getFileName())));
    }
    List<Path> importSources(Path source)throws IOException{
        if(!Files.isDirectory(source))return List.of(source);
        Path dir=source;
        for(String candidate:List.of("mods",".minecraft/mods","minecraft/mods")){
            if(Files.isDirectory(source.resolve(candidate))){dir=source.resolve(candidate);break;}
        }
        try(var paths=Files.list(dir)){
            var jars=paths.filter(Files::isRegularFile).filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")).sorted().toList();
            if(jars.isEmpty())throw new IOException("No mod JARs found in "+dir);return jars;
        }
    }
    void importMod(Profile p,Path src)throws Exception{
        checkSettings(p);
        if(!src.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))throw new IOException("Choose a .jar file.");
        try(var jar=new JarFile(src.toFile())){if(jar.getEntry("fabric.mod.json")==null)throw new IOException(src.getFileName()+" is missing Fabric mod metadata.");}
        Path mods=p.game().resolve("mods"), dst=mods.resolve(src.getFileName());String name=dst.getFileName().toString();
        if(Files.exists(Content.parked(p,name))){if(Files.mismatch(src,Content.parked(p,name))!= -1)throw new IOException(name+" already exists as a disabled mod.");Content.change(p,new Content.Item("mods",name,true,false,false),true,false);return;}
        if(Files.exists(dst)){if(Files.mismatch(src,dst)==-1){Content.imported(p,"mods",name);return;}throw new IOException(name+" already exists.");}
        Path tmp=Files.createTempFile(mods,"import",".part");try{Files.copy(src,tmp,StandardCopyOption.REPLACE_EXISTING);Files.move(tmp,dst);Content.imported(p,"mods",name);}finally{Files.deleteIfExists(tmp);}
    }
}
