import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;

/** One profile with unreadable settings never stops the launcher or the other profiles, and its files stay as they are. */
class DamagedProfileTest {
    /** The record of a backend test that did not finish. */
    static final String TRIAL=BackendTrial.REC_ID+"=abcd1\n"+BackendTrial.REC_ORIGINAL+"=opengl\n";
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static Map<String,String> bytes(Path dir)throws Exception{
        var out=new TreeMap<String,String>();
        try(var walk=Files.walk(dir)){for(Path f:walk.toList())out.put(dir.relativize(f).toString(),Files.isRegularFile(f)?HexFormat.of().formatHex(Files.readAllBytes(f)):"dir");}
        return out;
    }
    static List<String> buttons(Container c){
        var out=new ArrayList<String>();
        for(var x:c.getComponents()){
            if(x instanceof AbstractButton b)out.add(b.getText());
            if(x instanceof Container inner)out.addAll(buttons(inner));
        }
        return out;
    }
    /** Why the launch step refuses this profile, or "" if it does not. A stop by the repair step does not count: that is too late. */
    static String refusal(Engine e,Engine.Profile p)throws Exception{
        try{e.prepare(p,s->{});return "";}
        catch(RepairLog.Blocked late){throw new AssertionError("the repair step was entered for "+p,late);}
        catch(java.io.IOException ex){return String.valueOf(ex.getMessage());}
    }
    public static void main(String[] a)throws Exception{
        Path home=Files.createTempDirectory("vesper-damaged").toRealPath();
        System.setProperty("user.home",home.toString());
        try{
            Path base=Files.createDirectories(home.resolve(".vesper-client"));
            var e=new Engine(base);
            var good=e.create("Good","Custom");
            // file, content (null: keep the created one), expected name in the list
            String[][] cases={
                {"vesper.properties","kind=Custom\nname=Broken\nstory=\\uZZZZ\n","Broken"},
                {"vesper.properties","",null},
                {"vesper.properties","name=No kind\n"+TRIAL,"No kind"},
                {"vesper.properties","kind=Custom\n"+TRIAL,null},
                {"personal.properties","nickname=\\uZZZZ\n","Case 4"},
                {"content.properties","mods/x.jar=\\u12\n","Case 5"},
                {"mod-choices.properties","keep.x=\\uZZZZ\n","Case 6"},
                {"personal.properties","ram=lots\n","Case 7"},
                {"personal.properties","accent=blue\n","Case 8"},
                {"vesper.properties","kind= \nname=Blank kind\n","Blank kind"},
                {"vesper.properties","kind=Custom\nname= \n",null}};
            // The field a launch has to report as missing, by case.
            var missing=Map.of(2,"kind",3,"name",9,"kind",10,"name");
            var broken=new ArrayList<Engine.Profile>();var before=new ArrayList<Map<String,String>>();
            for(int i=0;i<cases.length;i++){
                var p=e.create("Case "+i,"Custom");
                Files.writeString(p.dir().resolve(cases[i][0]),cases[i][1]);
                Files.write(p.game().resolve("mods").resolve("own.jar"),new byte[]{1});
                // A repair record that stops the repair step, so a launch that gets that far is noticed.
                Files.createDirectories(ModActions.undoDir(p));
                Files.writeString(ModActions.undoDir(p).resolve("repair-1.properties"),"repair=1\n");
                broken.add(p);before.add(bytes(p.dir()));
            }
            // A folder without Vesper settings is not a profile, damaged or not.
            Files.createDirectories(base.resolve("instances/other"));

            var library=e.library();
            check(library.profiles().equals(List.of(good))&&e.profiles().equals(List.of(good)),"the good profile still loads: "+library.profiles());
            check(library.damaged().size()==cases.length,"every damaged profile is listed: "+library.damaged());
            for(int i=0;i<cases.length;i++){
                Path dir=broken.get(i).dir();
                var d=library.damaged().stream().filter(x->x.dir().equals(dir)).findFirst().orElseThrow();
                check(d.name().equals(cases[i][2]==null?dir.getFileName().toString():cases[i][2]),"case "+i+" name: "+d);
                check(d.reason().contains(cases[i][0]),"case "+i+" names the file: "+d);
                // The profile object is from before the damage, as in a launcher that was already open.
                String refusal=refusal(e,broken.get(i));
                check(refusal.contains(cases[i][0]),"case "+i+" cannot be prepared for launch: "+refusal);
                if(missing.containsKey(i)||i==1)check(refusal.contains("profile's "+missing.getOrDefault(i,"kind")+" is missing"),"case "+i+" names the field: "+refusal);
                check(bytes(dir).equals(before.get(i)),"case "+i+" is untouched by the refused launch");
                check(buttons(Studio.damagedTile(d,null)).equals(List.of("Open folder")),"case "+i+" offers only its folder");
            }
            // The start-up recovery and everything else that walks the profiles.
            var recovery=RepairLog.recoverAll(e.profiles());
            check(recovery.restored().isEmpty()&&recovery.blocked().isEmpty(),"start-up recovery runs");
            check(e.create("Another","Custom")!=null&&e.profiles().size()==2,"profiles can still be created");
            // A damaged play history is only a missing date.
            Files.writeString(good.dir().resolve("play-history.properties"),"started=\\uZZZZ\n");
            check(new PlayHistory().latest(e.profiles())==null,"a damaged play history does not stop the Home page");

            if(!GraphicsEnvironment.isHeadless())window(e,base,cases.length,List.of(broken.get(2),broken.get(3)));
            else System.out.println("Headless: the launcher window was not opened.");
            for(int i=0;i<cases.length;i++)check(bytes(broken.get(i).dir()).equals(before.get(i)),"case "+i+" files are untouched");
            damagedAfterLoading(home);
            damagedWhilePreparing(home);
            damagedAtStart(home);
            launcherSettings(home);
            locked(home);
        }finally{
            try(var walk=Files.walk(home)){for(Path f:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}
        }
        System.out.println("DamagedProfileTest passed");
        System.exit(0);
    }
    interface Attempt{void run()throws Exception;}
    /** What stopped the attempt, or "" if nothing did. */
    static String stopped(Attempt a){try{a.run();return "";}catch(Exception ex){return ex.getMessage()==null?ex.toString():ex.getMessage();}}
    /** Runs on a launcher window that is never shown; skipped without a display. */
    interface InWindow{void run(Vesper app)throws Exception;}
    static void inWindow(Engine e,InWindow body)throws Exception{
        if(GraphicsEnvironment.isHeadless())return;
        var failure=new Throwable[1];
        SwingUtilities.invokeAndWait(()->{
            Vesper app=null;
            try{app=new Vesper(e);body.run(app);}catch(Throwable ex){failure[0]=ex;}
            finally{if(app!=null)app.dispose();}
        });
        if(failure[0]!=null)throw new AssertionError(failure[0]);
    }

    /** Every way the launcher writes to a profile, tried on profiles that were fine when they were loaded. */
    static void damagedAfterLoading(Path home)throws Exception{
        Path base=Files.createDirectories(home.resolve("late"));
        Files.writeString(base.resolve("launcher.properties"),"welcomed=1\n");
        var e=new Engine(base);int n=0,tried=0;
        for(String[] damage:DAMAGE){
            var p=e.create("Late "+n++,"FPS Boost");
            Path mods=Files.createDirectories(p.game().resolve("mods"));
            Files.write(mods.resolve("own.jar"),new byte[]{1});Files.write(mods.resolve("extra.jar"),new byte[]{2});
            Files.writeString(p.game().resolve("options.txt"),"maxFps:120\n");
            Files.createDirectories(p.game().resolve("saves/World"));Files.write(p.game().resolve("saves/World/level.dat"),new byte[]{3});
            Path outside=home.resolve("outside.jar");
            try(var z=new java.util.zip.ZipOutputStream(Files.newOutputStream(outside))){
                z.putNextEntry(new java.util.zip.ZipEntry("fabric.mod.json"));z.write("{\"schemaVersion\":1,\"id\":\"outside\",\"version\":\"1\"}".getBytes());
            }
            Path worlds=Worlds.backup(p,s->{});
            var point=RestorePoints.create(p,"Before");
            var park=new ConflictResolver.Action(ConflictResolver.ActionType.PARK,"extra.jar","extra",true,"test");
            Path manifest=ModActions.apply(p,List.of(park),"test").manifest();
            var own=new Content.Item("mods","own.jar",true,true,false);
            var parkOwn=new ConflictResolver.Action(ConflictResolver.ActionType.PARK,"own.jar","own",true,"test");
            var finding=new ConflictResolver.Finding(ConflictResolver.Kind.SAME_JOB,ConflictResolver.Label.SUSPECTED,"own",List.of("own.jar"),"test",List.of());
            var addon=new Engine.Mod("extra","not-in-any-preset","AAAAtest","not-in-any-preset.jar","00","https://localhost:1/x.jar",List.of());

            var ways=new LinkedHashMap<String,Attempt>();
            ways.put("launch",()->e.prepare(p,s->{}));
            ways.put("delete",()->e.deleteProfile(p));
            ways.put("duplicate",()->e.duplicate(p,"Copy"));
            ways.put("preset choices",()->e.extras(p,Set.of("iris")));
            ways.put("personal settings",()->Engine.personalSettings(p,new Properties()));
            ways.put("import a mod",()->e.importMod(p,outside));
            ways.put("record an import",()->Content.imported(p,"mods","own.jar"));
            ways.put("mod switch",()->Content.change(p,own,false,false));
            ways.put("remove a mod",()->Content.change(p,own,false,true));
            ways.put("clean-up",()->ModActions.apply(p,List.of(parkOwn),"test"));
            ways.put("undo",()->ModActions.undo(p,manifest));
            ways.put("keep a copy",()->ModManager.keep(p,"own","own.jar"));
            ways.put("hide a finding",()->ModManager.ignore(p,finding));
            ways.put("Auto-Fix",()->Compatibility.repair(e,p,s->{},List.of(),List.of(),Map.of()));
            ways.put("publish an Auto-Fix",()->RepairLog.publish(p,p,Map.of()));
            ways.put("catalog install",()->new Catalog(e,p,false).installPerformance(addon,s->{}));
            ways.put("add a pack",()->Packs.add(e,p,outside));
            ways.put("share packs",()->SharedPacks.publish(e,p));
            ways.put("create a restore point",()->RestorePoints.create(p,"After"));
            ways.put("use a restore point",()->RestorePoints.restore(p,point));
            ways.put("back up worlds",()->Worlds.backup(p,s->{}));
            ways.put("restore worlds",()->Worlds.restore(p,worlds));
            ways.put("render backend",()->RenderBackend.write(p,RenderBackend.VULKAN));
            ways.put("choose a setup",()->RenderBackend.choose(e,p,RenderBackend.VULKAN));
            ways.put("Vesper engine switch",()->EngineSwitch.set(p,false));
            ways.put("start a backend test",()->BackendTrial.begin(p,"abcd1",RenderBackend.OPENGL));
            ways.put("mark a warm-up",()->BackendTrial.markWarmup(p,"abcd1"));
            ways.put("Vesper Render",()->GpuRenderer.setRender(p,true));
            ways.put("Vesper Render options",()->GpuRenderer.setOptions(p,"off",true));
            ways.put("start a mod search",()->Bisect.start(e,p));
            ways.put("answer a mod search",()->Bisect.answer(e,p,true));
            ways.put("stop a mod search",()->Bisect.stop(e,p));
            ways.put("tune rendering",()->RenderCompatibility.tune(p));
            ways.put("restore rendering",()->RenderCompatibility.restore(p));
            ways.put("video setting",()->FrameSettings.setOption(p,"maxFps","60"));
            Files.writeString(Battery.backup(p),"maxFps=100\n");
            ways.put("leave laptop mode",()->Battery.restore(p));
            ways.put("menu workaround",()->FrameSettings.menuWorkaround(p,true));
            ways.put("crash fix",()->CrashRepair.apply(e,p,new CrashRepair.Plan("x","x","RAISE_MEMORY","6144","x")));

            Files.writeString(p.dir().resolve(damage[0]),damage[1]);
            var was=bytes(base);
            for(var way:ways.entrySet()){
                String said=stopped(way.getValue());
                check(said.contains(damage[0]),way.getKey()+" is refused because of "+damage[0]+": "+said);
                check(bytes(base).equals(was),way.getKey()+" leaves every file as it was, with a damaged "+damage[0]);
                tried++;
            }
            PlayHistory.started(p); // the game already runs: no error, and nothing written
            check(bytes(base).equals(was),"the play date is left out");
            // The window still has the profile from before the damage: the profile pages' own question says no.
            inWindow(e,app->{
                var before=bytes(p.dir());
                check(!app.editable(p)&&app.status.getText().startsWith(p.name()+" was not changed: ")&&app.status.getText().contains(damage[0]),"the page refuses: "+app.status.getText());
                check(stopped(()->app.personal(p,new Properties())).contains(damage[0])&&bytes(p.dir()).equals(before),"the page's settings are not saved");
            });
        }
        // An unfinished backend test stays recorded when another file of the profile is damaged.
        var trial=e.create("Trial","FPS Boost");
        BackendTrial.begin(trial,"abcd2",RenderBackend.OPENGL);Files.writeString(Content.stateFile(trial),"mods/x.jar=\\u12\n");
        var was=bytes(trial.dir());
        check(stopped(()->BackendTrial.recover(trial)).contains("content.properties")&&bytes(trial.dir()).equals(was),"the backend test is not undone");
        // An outfit that cannot be read is not replaced by an empty one.
        var dressed=e.create("Dressed","FPS Boost");
        Path outfit=dressed.game().resolve("config/vesper-cosmetics.properties");Files.createDirectories(outfit.getParent());
        Files.writeString(outfit,"look=\\uZZZZ\n");
        var piece=new LauncherWardrobe.Item("x","X","Back","","back",List.of());
        check(stopped(()->LauncherWardrobe.toggle(outfit,piece,List.of(piece))).contains("damaged"),"wearing a piece is refused");
        check(stopped(()->LauncherWardrobe.applyPerformancePreset(dressed.game(),"OPTIMAL")).contains("damaged"),"so is a preset's cosmetic quality");
        check(Files.readString(outfit).equals("look=\\uZZZZ\n"),"the outfit file is untouched");
        // The same calls work on a sound profile.
        var sound=e.create("Sound","FPS Boost");
        e.extras(sound,Set.of("iris"));Engine.personalSettings(sound,new Properties());RenderBackend.write(sound,RenderBackend.VULKAN);
        check(RenderBackend.read(sound)==RenderBackend.VULKAN&&e.extras(sound).contains("iris"),"a sound profile can still be changed");
        inWindow(e,app->{
            check(app.editable(sound),"and edited: "+app.status.getText());
            // The "Vesper engine" switch as the player uses it.
            for(boolean on:new boolean[]{false,true}){
                var row=app.engineSwitch(sound);
                JCheckBox box=null;
                var look=new ArrayDeque<Component>(List.of(row));
                while(box==null&&!look.isEmpty()){
                    var c=look.pop();
                    if(c instanceof JCheckBox found)box=found;else if(c instanceof Container inner)look.addAll(List.of(inner.getComponents()));
                }
                check(box!=null&&box.isSelected()!=on&&box.getAccessibleContext().getAccessibleName().equals("Vesper engine"),"the row shows the current choice");
                box.doClick();
                check(box.isSelected()==on&&EngineSwitch.on(sound)==on,"one click changes it: "+app.status.getText());
            }
        });
        System.out.println("Refused on profiles damaged after loading: "+tried+" writes.");
    }

    /** The preset's mods as tiny local files, already in the download cache: prepare() runs completely without a network. */
    static void localMods(Engine e,Engine.Profile p)throws Exception{
        var state=Engine.read(Content.stateFile(p));
        for(var m:e.chosenForOpenGL(p,e.extras(p))){
            Path made=Files.writeString(e.cache.resolve("made.tmp"),"local "+m.slug());
            String hash=Engine.hash(made);Files.move(made,e.cache.resolve(hash+".jar"),StandardCopyOption.REPLACE_EXISTING);
            state.setProperty("override/"+m.id(),Net.JSON.toJson(new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps())));
        }
        Engine.save(Content.stateFile(p),state);
    }
    static final String[][] DAMAGE={{"vesper.properties",""},{"vesper.properties","kind=FPS Boost\nname=Late\nextras=\\uZZZZ\n"},
        {"personal.properties","ram=lots\n"},{"content.properties","mods/x.jar=\\u12\n"},{"mod-choices.properties","keep.x=\\uZZZZ\n"}};

    /** A file damaged while the mods download: prepare() is held at its first download until the damage is there. */
    static void damagedWhilePreparing(Path home)throws Exception{
        var e=new Engine(Files.createDirectories(home.resolve("preparing")));int n=0;
        for(String[] damage:DAMAGE){
            var p=e.create("Preparing "+n++,"FPS Boost");localMods(e,p);
            var damaged=new java.util.concurrent.atomic.AtomicBoolean();var was=new Object[1];
            String said=stopped(()->e.prepare(p,s->{
                if(!s.startsWith("Preparing "))return;
                // The other download threads wait here too, so every download ends after the damage.
                synchronized(damaged){
                    if(damaged.getAndSet(true))return;
                    try{Files.writeString(p.dir().resolve(damage[0]),damage[1]);was[0]=bytes(p.dir());}catch(Exception ex){throw new RuntimeException(ex);}
                }
            }));
            check(damaged.get(),"the downloads were reached");
            check(said.contains(damage[0])&&said.contains("were not changed")&&said.contains("Repair or restore"),"preparing stops with a clear message: "+said);
            check(bytes(p.dir()).equals(was[0]),"nothing was written after the damage to "+damage[0]);
        }
        var sound=e.create("Prepared","FPS Boost");localMods(e,sound);e.prepare(sound,s->{});
        try(var mods=Files.list(sound.game().resolve("mods"))){check(mods.count()==e.chosen(sound,e.extras(sound)).size(),"a sound profile gets all its mods");}
        check(Files.exists(sound.dir().resolve("verified-mods.properties")),"and their record");
        System.out.println("Preparing stopped for "+DAMAGE.length+" kinds of damage during the downloads.");
    }

    /** Stands in for Minecraft: leaves a file behind, with a variable from the profile's own settings in it. */
    static final class FakeGame{
        public static void main(String[] a)throws Exception{Files.writeString(Path.of(a[0]),String.valueOf(System.getenv("VESPER_TEST")));}
    }
    /** The process start itself, with a stand-in for the game. */
    static void damagedAtStart(Path home)throws Exception{
        var e=new Engine(Files.createDirectories(home.resolve("starting")));int n=0;
        Path ran=home.resolve("game-ran");
        // The game runs in the profile's folder, so the class folder needs its full path.
        String classes=Path.of(DamagedProfileTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        var command=List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",classes,FakeGame.class.getName(),ran.toString());
        for(String[] damage:DAMAGE){
            var p=e.create("Starting "+n++,"FPS Boost");
            Files.writeString(p.dir().resolve(damage[0]),damage[1]);var was=bytes(p.dir());
            String said=stopped(()->Game.startProcess(p,command).waitFor());
            check(said.startsWith("Minecraft was not started.")&&said.contains(damage[0]),"the start is refused: "+said);
            check(Files.notExists(ran)&&bytes(p.dir()).equals(was),"no process ran, nothing changed");
        }
        var p=e.create("Starts","FPS Boost");
        Files.writeString(p.dir().resolve("personal.properties"),"env=VESPER_TEST=mine\n");
        var held=hold(p.dir().resolve("personal.properties"));
        if(held!=null){
            String said;try(held){said=stopped(()->Game.startProcess(p,command).waitFor());}
            check(said.contains("could not be opened")&&!said.contains("Repair")&&Files.notExists(ran),"a held file stops the start too: "+said);
        }
        check(Game.startProcess(p,command).waitFor()==0&&Files.readString(ran).equals("mine"),"a sound profile starts, with its own settings");
        System.out.println("The game process was refused for "+DAMAGE.length+" kinds of damage and started once.");
    }

    /** A damaged launcher.properties: safe defaults, and a copy before anything is written over it. */
    static void launcherSettings(Path home)throws Exception{
        Path base=Files.createDirectories(home.resolve("launcher"));var e=new Engine(base);var p=e.create("Player","Custom");
        Path file=base.resolve("launcher.properties"),copy=base.resolve("launcher.properties.damaged"),second=base.resolve("launcher.properties.damaged-2");
        String first="lastProfile=x\nenv=\\uZZZZ\n",other="clientId=\\u12\n";
        Files.writeString(file,first);
        check(Engine.launcherSettings(base).equals(Engine.launcherDefaults())&&!GamePresence.enabled(base),"defaults are used");
        check(new Accounts(base).client()!=null,"the account page can still ask for its ID");
        check(Files.readString(file).equals(first)&&Files.notExists(copy),"reading changes nothing");
        var prefs=Engine.launcherSettings(base);prefs.setProperty("laptopMode","true");
        Engine.saveLauncher(base,prefs);
        check(Files.readString(copy).equals(first),"the damaged file is kept byte for byte");
        check("true".equals(Engine.read(file).getProperty("laptopMode")),"the new settings are saved");
        Engine.saveLauncher(base,prefs);check(Files.notExists(second),"a sound file is not copied");
        Files.writeString(file,first);Engine.saveLauncher(base,prefs);check(Files.notExists(second),"one copy of the same damage is enough");
        Files.writeString(file,other);Engine.saveLauncher(base,prefs);
        check(Files.readString(copy).equals(first)&&Files.readString(second).equals(other),"an earlier copy is never replaced");

        Files.writeString(file,other+"#again\n");
        inWindow(e,app->{
            check(app.model.size()==1&&app.damaged.isEmpty(),"the launcher opens with its profiles");
            check(app.settingsNotice().contains("launcher.properties is damaged")&&app.settingsNotice().contains("launcher.properties.damaged-3"),"the player is told, and where the copy is: "+app.settingsNotice());
            check(app.status.getText().contains("launcher.properties is damaged"),"the status line too: "+app.status.getText());
            check(Files.readString(base.resolve("launcher.properties.damaged-3")).equals(other+"#again\n"),"the copy is complete");
            app.refresh();
        });
        inWindow(e,app->check(app.settingsNotice()==null||!Files.readString(file).equals(other+"#again\n"),"start-up saves over the damage only after the copy"));
        check(e.profiles().equals(List.of(p)),"the profile is unaffected");
    }

    /** Makes a file unreadable until closed, or returns null where that is not possible (a POSIX administrator). */
    static AutoCloseable hold(Path file)throws Exception{
        if(System.getProperty("os.name").startsWith("Windows")){
            var channel=java.nio.channels.FileChannel.open(file,StandardOpenOption.READ,StandardOpenOption.WRITE);channel.lock();return channel;
        }
        var before=Files.getPosixFilePermissions(file);Files.setPosixFilePermissions(file,Set.of());
        if(Files.isReadable(file)){Files.setPosixFilePermissions(file,before);return null;}
        return ()->Files.setPosixFilePermissions(file,before);
    }
    static List<String> labels(Container c){
        var out=new ArrayList<String>();
        for(var x:c.getComponents()){if(x instanceof JLabel l)out.add(String.valueOf(l.getText()));if(x instanceof Container inner)out.addAll(labels(inner));}
        return out;
    }
    /** A file another program holds: wait a moment, then say that it could not be opened, never that it is damaged. */
    static void locked(Path home)throws Exception{
        Path base=Files.createDirectories(home.resolve("locked"));var e=new Engine(base);var p=e.create("Held","Custom");
        Path file=p.dir().resolve("vesper.properties"),launcher=base.resolve("launcher.properties");
        Files.writeString(launcher,"welcomed=1\nlastProfile=other\n");
        var brief=hold(file);
        if(brief==null){System.out.println("Locked files not checked: this user can read everything.");return;}
        var release=new Thread(()->{try{Thread.sleep(150);brief.close();}catch(Exception ex){throw new RuntimeException(ex);}});
        release.start();
        var library=e.library();release.join();
        check(library.profiles().equals(List.of(p))&&library.damaged().isEmpty(),"a short lock is waited out: "+library);

        var was=bytes(p.dir());
        try(var held=hold(file)){
            var d=e.library().damaged().getFirst();
            check(d.locked()&&d.reason().contains("vesper.properties could not be opened"),"a held file is reported as such: "+d);
            String shown=d.reason()+d.problem()+labels(Studio.damagedTile(d,null));
            check(!shown.toLowerCase(Locale.ROOT).contains("damaged")&&shown.contains("In use"),"nothing calls it damaged: "+shown);
            check(stopped(()->Content.change(p,new Content.Item("mods","x.jar",true,true,false),false,false)).contains("could not be opened"),"and nothing is written meanwhile");
            inWindow(e,app->check(app.status.getText().contains("could not be opened")&&!app.status.getText().contains("damaged"),"status line: "+app.status.getText()));
        }
        check(bytes(p.dir()).equals(was),"the held profile is unchanged");
        check(e.library().damaged().isEmpty(),"it is back once released");

        String saved=Files.readString(launcher);
        try(var held=hold(launcher)){
            check(stopped(()->Engine.saveLauncher(base,new Properties())).contains("could not be opened"),"held launcher settings are not replaced");
            inWindow(e,app->check(app.model.size()==1&&app.settingsNotice().contains("could not be opened")&&!app.settingsNotice().contains("damaged"),"the launcher opens: "+app.settingsNotice()));
        }
        check(Files.readString(launcher).equals(saved)&&Files.notExists(base.resolve("launcher.properties.damaged")),"and stay as they were");
        System.out.println("Locked files are retried and never called damaged.");
    }
    /** The real launcher window (never shown): with a good profile next to the damaged ones, and with only damaged ones. */
    static void window(Engine e,Path base,int damaged,List<Engine.Profile> stale)throws Exception{
        Files.writeString(base.resolve("launcher.properties"),"welcomed=1\n");
        var failure=new Throwable[1];
        SwingUtilities.invokeAndWait(()->{
            Vesper app=null;
            try{
                app=new Vesper(e);
                check(app.model.size()==2&&app.damaged.size()==damaged,"window lists: "+app.model+" "+app.damaged);
                check(app.status.getText().contains("damaged"),"the status line says so: "+app.status.getText());
                for(String page:List.of("Play","Profiles")){app.studio.page=page;app.refresh();}
                check(Collections.frequency(buttons(app.studio.canvas),"Open folder")==damaged,"library shows the damaged profiles");
                check(Collections.frequency(buttons(app.studio.canvas),"Play")==2,"only the good ones can be played");
                app.commandLine(new String[]{"--launch","Broken"});
                check(!app.busy&&app.status.getText().contains("damaged"),"the command line cannot launch one: "+app.status.getText());
                // Play on a profile damaged while the window was open: its unfinished backend test is not undone either.
                for(var p:stale){
                    var was=bytes(p.dir());String said="";
                    try{app.runGame(p,true);}catch(java.io.IOException ex){said=String.valueOf(ex.getMessage());}
                    check(said.contains("is missing")&&!app.busy&&bytes(p.dir()).equals(was),"Play stops first: "+said);
                }
                app.dispose();app=null;
                for(var p:e.profiles())Files.move(p.dir(),base.resolve(p.dir().getFileName()));
                app=new Vesper(e);
                check(app.model.isEmpty()&&e.profiles().isEmpty(),"no default profiles are created beside damaged ones");
                check(Collections.frequency(buttons(app.studio.canvas),"Open folder")==damaged,"the empty library shows them too");
            }catch(Throwable ex){failure[0]=ex;}
            finally{if(app!=null)app.dispose();}
        });
        if(failure[0]!=null)throw new AssertionError(failure[0]);
        System.out.println("Launcher window opened with damaged profiles.");
    }
}
