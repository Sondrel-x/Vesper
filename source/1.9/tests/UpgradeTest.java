import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.*;

/**
 * Updates to 2.2 and back, on throwaway folders only. The 2.1 data is written by the released 2.1 launcher itself:
 * its sources come from the tag v2.1 (git show) and run in their own process (tests/upgrade/OldLauncher.java).
 * The preview data is written here, from the file names and settings the preview commits used.
 *
 * Not covered: the installers, real sign-ins, real mods and the game itself.
 * Usage: UpgradeTest <repository root>
 */
class UpgradeTest {
    static Path root,work,oldClasses;
    static final String CP=System.getProperty("java.class.path");
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    // ---- Fixtures ----------------------------------------------------------------------------------------
    static byte[] jar(String slug,String file)throws IOException{
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){
            var entry=new ZipEntry("fabric.mod.json");entry.setTime(0);zip.putNextEntry(entry);
            zip.write(("{\"schemaVersion\":1,\"id\":\""+slug.toLowerCase(Locale.ROOT)+"\",\"version\":\"1.0.0\",\"name\":\""+file+"\"}").getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }
    static Engine local(Path base,boolean downloaded)throws Exception{
        var e=new Engine(base);var mods=new ArrayList<Engine.Mod>();
        for(var m:e.catalog){
            Path made=Files.write(e.cache.resolve("made.tmp"),jar(m.slug(),m.file()));String hash=Engine.hash(made);
            if(downloaded)Files.move(made,e.cache.resolve(hash+".jar"),StandardCopyOption.REPLACE_EXISTING);else Files.delete(made);
            mods.add(new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps()));
        }
        var field=Engine.class.getDeclaredField("catalog");field.setAccessible(true);field.set(e,List.copyOf(mods));
        return e;
    }
    static byte[] git(String what)throws Exception{
        var p=new ProcessBuilder("git","-C",root.toString(),"show","v2.1:"+what).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        p.getOutputStream().close();byte[] out=p.getInputStream().readAllBytes();
        check(p.waitFor()==0,"git show v2.1:"+what+" failed. This test needs the tag v2.1 (git fetch --tags).");
        return out;
    }
    /** The 2.1 launcher, compiled from its tag. */
    static void buildOld()throws Exception{
        Path src=Files.createDirectories(work.resolve("old/src"));oldClasses=Files.createDirectories(work.resolve("old/classes"));
        var files=new ArrayList<String>();
        for(String name:new String(git("source/1.9/src"),StandardCharsets.UTF_8).lines().filter(l->l.matches("[A-Za-z]+\\.java")).toList()){
            files.add(Files.write(src.resolve(name),git("source/1.9/src/"+name)).toString());
        }
        check(files.size()>30,"2.1 sources: "+files.size());
        for(String name:List.of("catalog.tsv","wardrobe.tsv","optis-intermediary.jar"))Files.write(oldClasses.resolve(name),git("source/1.9/resources/"+name));
        Files.write(oldClasses.resolve("sonder-hud.jar"),oldHud(git("source/1.9/resources/sonder-hud.jar")));
        files.add(root.resolve("source/1.9/tests/upgrade/OldLauncher.java").toString());
        // The current classes stay out of the class path; only the libraries are shared.
        var args=new ArrayList<>(List.of("--release","21","-proc:none","-encoding","UTF-8","-nowarn","-cp",libraries(),"-d",oldClasses.toString()));args.addAll(files);
        check(javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,System.err,args.toArray(String[]::new))==0,"2.1 compiles");
    }
    /** The class path without this launcher: jars, and a folder that only holds the FlatLaf classes if there is one. */
    static String libraries()throws Exception{
        if(libraryCache!=null)return libraryCache;
        var out=new ArrayList<String>();
        for(String part:CP.split(File.pathSeparator)){
            Path p=Path.of(part.endsWith("*")?part.substring(0,part.length()-1):part);
            if(part.endsWith(".jar")||part.endsWith("*"))out.add(part.endsWith("*")?p.toAbsolutePath()+File.separator+"*":p.toAbsolutePath().toString());
            else if(Files.isDirectory(p.resolve("com/formdev"))){
                Path only=work.resolve("flatlaf");
                try(var walk=Files.walk(p.resolve("com"))){for(Path f:walk.filter(Files::isRegularFile).toList()){Path to=only.resolve(p.relativize(f).toString());Files.createDirectories(to.getParent());Files.copy(f,to);}}
                out.add(only.toString());
            }
        }
        return libraryCache=String.join(File.pathSeparator,out);
    }
    /** CI built the released HUD from the 2.1 sources, so its hash is in no list. The content decides. */
    static byte[] oldHud(byte[] committed)throws IOException{
        var out=new ByteArrayOutputStream();var names=new HashSet<String>();
        try(var in=new ZipInputStream(new ByteArrayInputStream(committed));var zip=new ZipOutputStream(out)){
            for(ZipEntry e;(e=in.getNextEntry())!=null;){names.add(e.getName());zip.putNextEntry(new ZipEntry(e.getName()));in.transferTo(zip);}
            zip.putNextEntry(new ZipEntry("built-by-ci.txt"));zip.write(1);
        }
        check(names.containsAll(List.of("sonder/hud/Menu.class","vesper/cosmetics/WardrobeScreen.class","vesper-wardrobe.mixins.json")),"the 2.1 HUD has its classes");
        return out.toByteArray();
    }
    static Map<String,String> old(String action,Path base)throws Exception{return old(action,base,180);}
    static Map<String,String> old(String action,Path base,int seconds)throws Exception{
        Path said=work.resolve("old-"+action+".txt");
        var p=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-ea","-Djava.awt.headless=true","-Dfile.encoding=UTF-8","-Dstdout.encoding=UTF-8",
            "-cp",oldClasses+File.pathSeparator+libraries(),"OldLauncher",action,base.toString()).redirectErrorStream(true).redirectOutput(said.toFile()).start();
        lastOld=p;
        try{check(p.waitFor(seconds,TimeUnit.SECONDS),"2.1 "+action+" did not end within "+seconds+" seconds");}
        // A process that still runs would write into the folder, or keep its files open, while it is deleted.
        finally{if(p.isAlive()){p.descendants().forEach(ProcessHandle::destroyForcibly);p.destroyForcibly().waitFor();}}
        String text=Files.readString(said);check(p.exitValue()==0,"2.1 "+action+":\n"+text);
        var out=new TreeMap<String,String>();for(String line:text.split("\\R")){int at=line.indexOf('\t');if(at>0)out.put(line.substring(0,at),line.substring(at+1));}
        return out;
    }
    static Process lastOld;
    static void timedOut()throws Exception{
        Path dir=Files.createDirectories(work.resolve("hang"));String said="";
        try{old("hang",dir,5);}catch(AssertionError ex){said=ex.getMessage();}
        check(said.contains("did not end within"),"a 2.1 process that hangs fails the test: "+said);
        check(!lastOld.isAlive(),"and is ended first");
        Modpack.removeTree(dir);check(Files.notExists(dir),"so that its folder can be deleted");
    }
    static String libraryCache;
    static Map<String,String> bytes(Path dir)throws Exception{
        var out=new TreeMap<String,String>();
        try(var walk=Files.walk(dir)){for(Path f:walk.filter(Files::isRegularFile).toList())out.put(dir.relativize(f).toString().replace('\\','/'),Engine.hash(f));}
        return out;
    }
    /** What belongs to the player. Mods and Vesper's own records are checked one by one instead. */
    static boolean players(String file){
        return file.contains("/saves/")||file.contains("/resourcepacks/")||file.contains("/shaderpacks/")||file.contains("/config/")
            ||file.endsWith("options.txt")||file.endsWith("servers.dat")||file.endsWith("personal.properties")
            ||file.startsWith("accounts/")||file.startsWith("shared-resourcepacks/")||!file.contains("/")&&!file.equals("launcher.lock");
    }
    static Map<String,String> playerFiles(Path base)throws Exception{var out=bytes(base);out.keySet().removeIf(f->!players(f));return out;}
    static Engine.Profile named(Engine e,String name)throws Exception{return e.profiles().stream().filter(p->p.name().equals(name)).findFirst().orElseThrow(()->new AssertionError("profile "+name+" is missing"));}
    static Path mods(Engine.Profile p){return p.game().resolve("mods");}
    static String file(Engine e,String slug){return e.catalog.stream().filter(m->m.slug().equals(slug)).findFirst().orElseThrow().file();}
    static Set<String> loading(Engine.Profile p)throws Exception{
        var state=Engine.read(Content.stateFile(p));var out=new TreeSet<String>();
        try(var files=Files.list(mods(p))){for(Path f:files.toList()){String n=f.getFileName().toString();if(n.endsWith(".jar")&&Content.active(state,n)&&!ProfileUpgrade.isHud(n))out.add(n);}}
        return out;
    }
    static String stopped(DamagedProfileTestAttempt a){try{a.run();return "";}catch(Exception ex){return ex.getMessage()==null?ex.toString():ex.getMessage();}}
    interface DamagedProfileTestAttempt{void run()throws Exception;}
    static byte[] resource(String name)throws IOException{try(var in=UpgradeTest.class.getResourceAsStream(name)){return Objects.requireNonNull(in,name).readAllBytes();}}

    public static void main(String[] a)throws Exception{
        root=Path.of(a.length==0?".":a[0]).toAbsolutePath().normalize();
        // No test here may reach the internet: every address but localhost goes to a proxy that is not there.
        for(String scheme:List.of("http","https")){System.setProperty(scheme+".proxyHost","localhost");System.setProperty(scheme+".proxyPort","1");}
        work=Files.createTempDirectory("vesper-upgrade").toRealPath();
        try{
            buildOld();
            timedOut();
            Path base=Files.createDirectories(work.resolve("player/.vesper-client"));
            old("setup",base);
            from21(base);
            backTo21(base);
            fromPreview();
            offline();
        }catch(Throwable ex){ex.printStackTrace();Modpack.removeTree(work);System.exit(1);} // the window's threads would keep a failed run alive
        Modpack.removeTree(work);
        System.out.println("UpgradeTest passed");System.exit(0);
    }

    // ---- 2.1 -> 2.2 --------------------------------------------------------------------------------------
    static void from21(Path base)throws Exception{
        var before=playerFiles(base);
        var e=local(base,true);var library=e.library();
        check(library.damaged().isEmpty()&&library.profiles().stream().map(Engine.Profile::name).toList().equals(List.of("Arena","Horizon","Velocity","Workshop")),"every 2.1 profile is there: "+library);
        check(playerFiles(base).equals(before),"opening the launcher changes nothing of the player's");
        var fps=named(e,"Velocity");var qol=named(e,"Horizon");var own=named(e,"Workshop");var pvp=named(e,"Arena");
        check(pvp.kind().equals("Competitive PvP")&&own.kind().equals("Custom"),"kinds");

        // Accounts and settings.
        var shelf=new AccountShelf(base);
        check(shelf.saved().size()==2&&"Second".equals(shelf.current().profile().getProperty("name")),"both accounts, and the active one");
        check(Files.readString(shelf.current().vault()).equals("fake second account"),"its sign-in");
        var prefs=Engine.launcherSettings(base);
        check(qol.dir().getFileName().toString().equals(prefs.getProperty("lastProfile"))&&"true".equals(prefs.getProperty("discordPresence")),"launcher settings");
        var personal=Engine.personalSettings(qol);check("6".equals(personal.getProperty("ram"))&&"Main".equals(personal.getProperty("nickname")),"profile settings");
        // The setup and the engine: nothing chosen in 2.1 means the defaults of 2.2.
        for(var p:e.profiles())check(RenderBackend.read(p)==RenderBackend.OPENGL&&EngineSwitch.on(p)&&Files.notExists(EngineSwitch.file(p)),"Sodium + engine for "+p.name());

        for(var p:e.profiles())e.prepare(p,s->{});
        e.prepare(qol,s->{}); // a second launch
        check(playerFiles(base).equals(before),"the first launch leaves worlds, packs, options, settings and accounts as they were");

        // Mods.
        for(String slug:List.of("fabric-api","immediatelyfast"))for(var p:List.of(fps,qol,pvp)){
            var same=loading(p).stream().filter(n->n.toLowerCase(Locale.ROOT).startsWith(slug.equals("fabric-api")?"fabric-api-":"immediatelyfast-")).toList();
            check(same.equals(List.of(file(e,slug))),p.name()+" loads only the new "+slug+": "+same);
        }
        check(loading(own).equals(Set.of("own-on.jar"))&&loading(qol).contains("own-on.jar")&&!loading(qol).contains("own-off.jar"),"the player's own mods keep their switches");
        check(Files.exists(mods(qol).resolve("own-off.jar")),"and their files");
        check(!loading(qol).contains(file(e,"appleskin")),"a preset mod with the same file name stays off");
        var load=loading(qol);
        check(load.stream().noneMatch(n->n.startsWith("voicechat")),"voice chat was switched off in 2.1 and stays off under its new file name: "+load);
        check(load.stream().noneMatch(n->n.startsWith("entityculling")),"a removed preset mod stays removed under its new file name: "+load);
        check("disabled".equals(Engine.read(Content.stateFile(qol)).getProperty("mods/"+file(e,"simple-voice-chat"))),"Content shows it as off");
        // The player can still switch it on.
        Content.change(qol,new Content.Item("mods",file(e,"simple-voice-chat"),true,false,true),true,false);e.prepare(qol,s->{});
        check(loading(qol).contains(file(e,"simple-voice-chat")),"and it can be switched on again");e.prepare(qol,s->{});
        check(loading(qol).contains(file(e,"simple-voice-chat")),"for good");
        check(Content.enabledPacks(qol).contains("file/Mine.zip")&&Content.enabledPacks(own).contains("file/Mine.zip"),"packs stay on");

        // Outfit: the 2.1 "style" list is read, and written as "look" on the first change.
        Path outfit=qol.game().resolve("config/vesper-cosmetics.properties");var items=LauncherWardrobe.items("");
        // Ash Phoenix and Cinder Horns have new designs (the last column of wardrobe.tsv), Envy is the same piece.
        check(LauncherWardrobe.equipped(Engine.read(outfit),items).keySet().equals(Set.of("phoenix_wings","demon_horns","sin_envy")),"the outfit: "+LauncherWardrobe.equipped(Engine.read(outfit),items));
        var lost=new TreeSet<String>();
        for(String line:Files.readAllLines(oldClasses.resolve("wardrobe.tsv"))){
            String id=line.split("\t")[0];if(!CapeAccess.allows(id,""))continue;
            var one=new Properties();one.setProperty("style",id);if(LauncherWardrobe.equipped(one,items).size()!=1)lost.add(id);
        }
        check(lost.isEmpty(),"every 2.1 piece still leads to a piece: "+lost);

        // The HUD. A launch from Vesper always brings the launcher's own HUD, whatever file is in mods.
        for(var p:List.of(fps,qol,own,pvp)){
            try(var launch=RenderCompatibility.launchMods(p)){
                boolean on=p!=pvp;
                // Without a HUD and without switched-off jars Fabric simply loads the mods folder.
                if(launch.dir()==null){check(!on&&Files.notExists(mods(p).resolve(p.hudName())),p.name()+" has no HUD to load");continue;}
                Path hud=launch.dir().resolve("Vesper-HUD.jar");
                check(on?Arrays.equals(Files.readAllBytes(hud),resource("/vesper-hud.jar")):Files.notExists(hud),p.name()+(on?" starts with the new HUD":" keeps its HUD off"));
                check(Files.readAllLines(launch.dir().resolve("active.txt")).stream().noneMatch(l->l.toLowerCase(Locale.ROOT).endsWith("-hud.jar")),"and no second one");
            }
        }
        // "Play via Minecraft Launcher" replaces the installed file.
        Path installed=mods(fps).resolve(fps.hudName());byte[] was=Files.readAllBytes(installed);
        check(fps.hudName().equals("Sonder-HUD.jar"),"a 2.1 profile keeps its HUD file name");
        e.installHud(fps);
        check(Arrays.equals(Files.readAllBytes(installed),resource("/vesper-hud.jar")),"the 2.1 HUD file is replaced");
        try(var kept=Files.list(fps.dir().resolve("wardrobe-preview-backup"))){check(kept.anyMatch(f->{try{return Arrays.equals(Files.readAllBytes(f),was);}catch(IOException ex){return false;}}),"and kept as a backup");}
        // A file of somebody else under that name is still refused.
        Files.write(installed,jar("foreign","foreign"));
        check(stopped(()->e.installHud(fps)).contains("Move the conflicting"),"a foreign file is not replaced");Files.delete(installed);e.installHud(fps);
        // A setup chosen after the update is saved in the 2.1 settings file.
        RenderBackend.choose(e,pvp,RenderBackend.VULKAN);e.prepare(pvp,s->{});
        check(RenderBackend.read(named(e,"Arena"))==RenderBackend.VULKAN&&loading(pvp).contains(file(e,"vulkanmod"))&&!loading(pvp).contains(file(e,"sodium")),"VulkanMod loads without Sodium: "+loading(pvp));
        System.out.println("2.1 -> 2.2: 4 profiles, 2 accounts, own and preset mods, packs, outfit, settings and the HUD checked.");
    }

    // ---- 2.2 -> 2.1: what the released 2.1 launcher does with the folder ------------------------------------
    static void backTo21(Path base)throws Exception{
        var e=local(base,true);
        var fresh=e.create("Made in 2.2","FPS Boost");e.prepare(fresh,s->{});
        // The HUD that CI builds for 2.2 has its classes in vesper/hud (the jar in resources is still an older build).
        var fps=named(e,"Velocity");Files.write(mods(fps).resolve(fps.hudName()),previewHud());
        var before=playerFiles(base);var said=old("back",base);
        System.out.println("Back to 2.1:");said.forEach((k,v)->{if(!k.startsWith("off "))System.out.println("  "+k+": "+v);});
        check(playerFiles(base).equals(before),"2.1 leaves worlds, packs, options, settings and accounts as they were");
        check("Second".equals(said.get("account")),"the active account");
        check(said.get("profiles").equals("[Arena, Horizon, Velocity, Workshop]"),"2.1 profiles are listed, one made in 2.2 is not: "+said.get("profiles"));
        check(Files.exists(fresh.dir().resolve("vesper.properties")),"the 2.2 profile's folder is untouched");
        // Known limits of the released 2.1, written down in RELEASE-2.2.md. If one of these fails, change the text there too.
        check(said.get("launch hud Velocity").equals("ok"),"2.1 starts with its own HUD: "+said.get("launch hud Velocity"));
        check(said.get("hud file Velocity").contains("Move the conflicting"),"2.1 refuses a HUD file installed by 2.2: "+said.get("hud file Velocity"));
        check(said.get("twice Velocity").contains("fabric-api")&&said.get("twice Workshop").equals("[]"),"2.1 leaves 2.2's versions of renamed preset mods beside its own: "+said.get("twice Velocity"));
    }

    // ---- Previews -> 2.2 -------------------------------------------------------------------------------
    static void fromPreview()throws Exception{
        Path base=Files.createDirectories(work.resolve("preview/.vesper-client"));var e=local(base,true);
        var gl=e.create("Preview GL","FPS + QoL");var vk=e.create("Preview VK","FPS Boost",RenderBackend.VULKAN);
        // An early preview knew no setup and other versions of some preset mods (catalog of preview 3 and 7).
        for(var p:List.of(gl,vk)){
            var settings=Engine.read(p.dir().resolve("vesper.properties"));if(p==gl)settings.remove("renderBackend");
            settings.setProperty("preset","Optimal FPS");Engine.save(p.dir().resolve("vesper.properties"),settings);
        }
        String oldSodium="sodium-fabric-0.8.15+mc1.21.11.jar",oldExtra="sodium-extra-fabric-0.9.6+mc1.21.11.jar",oldText="tekst-2.3.0+1.21.11.jar";
        var verified=new Properties();
        for(String name:List.of(oldSodium,oldExtra,oldText)){Files.write(mods(gl).resolve(name),jar(name.replaceAll("-(fabric-)?[0-9].*",""),name));verified.setProperty(name,"old");}
        Engine.save(gl.dir().resolve("verified-mods.properties"),verified);
        var state=new Properties();state.setProperty("mods/"+oldExtra,"disabled");Engine.save(Content.stateFile(gl),state);
        // The engine switched off, the outfit in the new format, the HUD file of an earlier preview.
        EngineSwitch.set(vk,false);
        Path outfit=gl.game().resolve("config/vesper-cosmetics.properties");Files.createDirectories(outfit.getParent());Files.writeString(outfit,"look=phoenix_wings~c1,demon_horns\n");
        Files.write(mods(gl).resolve("Vesper-HUD.jar"),previewHud());
        Files.createDirectories(gl.game().resolve("saves/World"));Files.writeString(gl.game().resolve("saves/World/level.dat"),"world");
        var before=playerFiles(base);

        e=local(base,true);check(e.library().damaged().isEmpty()&&e.profiles().size()==2,"preview profiles open");
        for(var p:e.profiles())e.prepare(p,s->{});
        check(playerFiles(base).equals(before),"player files unchanged");
        check(RenderBackend.read(gl)==RenderBackend.OPENGL&&RenderBackend.read(vk)==RenderBackend.VULKAN,"the setup is kept");
        check(EngineSwitch.on(gl)&&!EngineSwitch.on(vk),"the engine switch is kept");
        check(loading(vk).contains(file(e,"vulkanmod"))&&!loading(vk).contains(file(e,"sodium")),"VulkanMod without Sodium");
        var load=loading(gl);
        check(load.contains(file(e,"sodium"))&&!load.contains(oldSodium)&&!load.contains(oldText),"old preset versions are gone: "+load);
        check(Files.exists(gl.dir().resolve("retired-mods").resolve(oldSodium)),"and kept in retired-mods");
        check(load.stream().noneMatch(n->n.startsWith("sodium-extra")),"a mod switched off in a preview stays off: "+load);
        check(LauncherWardrobe.equipped(Engine.read(outfit),LauncherWardrobe.items("")).equals(Map.of("phoenix_wings","phoenix_wings~c1","demon_horns","demon_horns")),"outfit with colours");
        e.installHud(gl);check(Arrays.equals(Files.readAllBytes(mods(gl).resolve("Vesper-HUD.jar")),resource("/vesper-hud.jar")),"a preview HUD file is replaced");

        // The update feed: a preview is offered the final 2.2 release and nothing else.
        String name="Vesper-Launcher-Setup-2.2-Windows-x64.exe";
        if(!Mac.active){
            var offer=feed("v2.2",name,false,false);
            check(ReleaseUpdates.numeric(ReleaseUpdates.VERSION)>=ReleaseUpdates.numeric("2.2")?ReleaseUpdates.newer(offer)==null:ReleaseUpdates.newer(offer)!=null,"2.2 is offered to previews only");
            check(ReleaseUpdates.newer(feed("v2.1","Vesper-Launcher-Setup-2.1-Windows-x64.exe",false,false))==null,"never an older one");
            check(ReleaseUpdates.newer(feed("v2.3","Vesper-Launcher-Setup-2.3-Windows-x64.exe",true,false))==null&&ReleaseUpdates.newer(feed("v2.3","Vesper-Launcher-Setup-2.3-Windows-x64.exe",false,true))==null,"no drafts or pre-releases");
        }
        System.out.println("Previews -> 2.2: setup, engine switch, switched-off and replaced mods, outfit and HUD checked.");
    }
    static JsonObject feed(String tag,String file,boolean draft,boolean pre){
        var asset=new JsonObject();asset.addProperty("name",file);asset.addProperty("digest","sha256:"+"a".repeat(64));
        asset.addProperty("browser_download_url","https://github.com/"+ReleaseUpdates.REPO+"/releases/download/"+tag+"/"+file);
        var assets=new JsonArray();assets.add(asset);var o=new JsonObject();
        o.addProperty("draft",draft);o.addProperty("prerelease",pre);o.addProperty("tag_name",tag);o.add("assets",assets);return o;
    }
    static byte[] previewHud()throws IOException{
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){for(String n:List.of("vesper/cosmetics/WardrobeScreen.class","vesper/hud/Menu.class","vesper-wardrobe.mixins.json")){zip.putNextEntry(new ZipEntry(n));zip.write(1);}}
        return out.toByteArray();
    }

    // ---- First start without internet ----------------------------------------------------------------------
    static void offline()throws Exception{
        Path base=Files.createDirectories(work.resolve("offline/.vesper-client"));var e=local(base,false);
        if(java.awt.GraphicsEnvironment.isHeadless()){
            System.out.println("Headless: the first window was not opened; its three profiles are created here.");
            e.create("Velocity","FPS Boost");e.create("Horizon","FPS + QoL");e.create("Workshop","Custom");
        }else{
            var failure=new Throwable[1];
            javax.swing.SwingUtilities.invokeAndWait(()->{
                Vesper app=null;
                try{app=new Vesper(e);check(app.model.size()==3&&app.settingsNotice()==null,"the first window opens with three profiles: "+app.model);}
                catch(Throwable ex){failure[0]=ex;}finally{if(app!=null)app.dispose();}
            });
            if(failure[0]!=null)throw new AssertionError(failure[0]);
        }
        check(!stopped(()->Net.get("https://api.github.com/repos/"+ReleaseUpdates.REPO)).isEmpty(),"the test itself is offline");
        // https://localhost:1 refuses every connection, like a computer without internet.
        var p=named(e,"Velocity");var before=bytes(p.dir());
        String said=stopped(()->e.prepare(p,s->{}));
        check(said.contains("Could not download"),"a preset says what is missing: "+said);
        var left=bytes(p.dir());
        try(var files=Files.list(mods(p))){check(files.findAny().isEmpty(),"no half installed mods");}
        left.keySet().removeAll(before.keySet());check(left.keySet().stream().allMatch(f->f.equals("mod-choices.properties")||f.equals("wardrobe-preview-migrated")),"nothing else left behind: "+left.keySet());
        e.prepare(named(e,"Workshop"),s->{}); // needs no mods
        // Back online.
        var online=local(base,true);online.prepare(p,s->{});
        check(loading(p).size()==online.chosen(p,online.extras(p)).size(),"the next try installs everything");
        System.out.println("First start without internet: clear message, nothing half installed, the next try works.");
    }
}
