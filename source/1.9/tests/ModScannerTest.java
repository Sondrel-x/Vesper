import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Vesper 2.2 mod management, part 1: ModScanner, ConflictResolver and ModActions against fixture mod folders.
 * Every file lives under one temporary folder that is removed at the end; no real profile is touched.
 */
class ModScannerTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static String j(String s){return s.replace('\'','"');}
    static String meta(String id,String version,String rest){
        return j("{'schemaVersion':1,'id':'"+id+"','version':'"+version+"','environment':'*'"+(rest.isEmpty()?"":","+rest)+"}");
    }
    static byte[] jar(String fabricJson,Map<String,byte[]> extra)throws IOException{
        var bytes=new ByteArrayOutputStream();
        try(var z=new ZipOutputStream(bytes)){
            if(fabricJson!=null){z.putNextEntry(new ZipEntry("fabric.mod.json"));z.write(fabricJson.getBytes(StandardCharsets.UTF_8));z.closeEntry();}
            for(var e:new TreeMap<>(extra).entrySet()){z.putNextEntry(new ZipEntry(e.getKey()));z.write(e.getValue());z.closeEntry();}
        }
        return bytes.toByteArray();
    }
    static byte[] mod(String id,String version,String rest)throws IOException{return jar(meta(id,version,rest),Map.of());}
    static Path put(Path dir,String name,byte[] bytes)throws IOException{Files.createDirectories(dir);return Files.write(dir.resolve(name),bytes);}
    static ModScanner.Context ctx(){var c=new ModScanner.Context();c.preset=false;return c;}
    static Engine.Profile profile(Path root,String name)throws IOException{return settled(new Engine.Profile(root.resolve(name),"Fixture "+name,"Custom",Engine.MC,"Fabric"));}
    /** Vesper changes nothing in a profile without its own settings file, so every fixture has one. */
    static Engine.Profile settled(Engine.Profile p)throws IOException{
        Path file=p.dir().resolve("vesper.properties");
        if(!Files.exists(file)){Files.createDirectories(p.dir());Files.writeString(file,"name="+p.name()+"\nkind="+p.kind()+"\n");}
        return p;
    }
    static Path mods(Engine.Profile p){return p.game().resolve("mods");}
    static Path parked(Engine.Profile p){return p.dir().resolve("disabled-mods");}
    static ConflictResolver.Plan analyze(Engine.Profile p,ModScanner.Context c)throws IOException{
        c.controls=Engine.read(Content.stateFile(p));
        return ConflictResolver.analyze(ModScanner.scan(mods(p),parked(p),c),c);
    }
    static List<ConflictResolver.Finding> of(ConflictResolver.Plan plan,String kind){
        return plan.findings().stream().filter(f->f.kind().name().equals(kind)).toList();
    }
    static String dump(ConflictResolver.Plan plan){
        var sb=new StringBuilder();
        for(var f:plan.findings())sb.append("\n  ").append(f.label()).append(' ').append(f.kind()).append(": ").append(f.reason()).append(" ").append(f.actions());
        return sb.toString();
    }
    static ConflictResolver.Finding only(ConflictResolver.Plan plan,String kind){
        var hits=of(plan,kind);
        check(hits.size()==1,"expected one "+kind+":"+dump(plan));
        return hits.getFirst();
    }

    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("vesper-modscan");
        try{
            duplicateSodium(root);
            replacedDependency(root);
            lithiumAndFabricApi(root);
            sodiumAndVulkan(root);
            missingDependencies(root);
            wrongLoader(root);
            nestedLibraries(root);
            disabledPresetMods(root);
            updatedDependencies(root);
            overlapsAndEngine(root);
            conflictingPin(root);
            interruptedChanges(root);
            undoRetry(root);
            runPoints(root);
            stagedRepair(root);
            restartRestore(root);
            repairRecovery(root);
            concurrentChanges(root);
            cancelCleanup(root);
            launchRenderers(root);
            migrationRetry(root);
            pathSafety(root);
            stalePlan(root);
            launcherUndo(root);
            repairManifestPaths(root);
            linkedFolders(root);
            lockedRepair(root);
            tamperedBackups(root);
            unfinishedRepair(root);
            blockedRecovery(root);
            lowStepCount(root);
        }finally{
            try(var walk=Files.walk(root)){for(Path f:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}
        }
        System.out.println("Mod scanner, conflict resolver and undo verified.");
    }

    static final String PINNED="sodium-fabric-0.8.12+mc1.21.11.jar";
    static void duplicateSodium(Path root)throws Exception{
        var p=profile(root,"sodium");
        byte[] pinned=mod("sodium","0.8.12+mc1.21.11",j("'depends':{'minecraft':'~1.21.11','fabricloader':'>=0.16.0'}"));
        put(mods(p),PINNED,pinned);
        put(mods(p),"sodium-fabric-0.8.12+mc1.21.11 (1).jar",pinned);
        put(mods(p),"fast-renderer.jar",mod("sodium","0.8.13+mc1.21.11",j("'depends':{'minecraft':'~1.21.11'}")));
        var c=ctx();c.preset=true;c.presetFiles.add(PINNED);c.presetPins.put("sodium","0.8.12+mc1.21.11");
        var plan=analyze(p,c);
        var dups=of(plan,"DUPLICATE");
        check(dups.size()==2&&dups.stream().allMatch(f->f.label()==ConflictResolver.Label.CONFIRMED),"identical copy and renamed copy are both found:"+dump(plan));
        check(PINNED.equals(plan.kept().get("sodium")),"the preset's pinned Sodium is kept, not the newer renamed copy:"+dump(plan));
        var renamed=dups.stream().filter(f->f.files().contains("fast-renderer.jar")).findFirst().orElseThrow();
        check(renamed.reason().contains("pins"),"the reason names the preset pin: "+renamed.reason());
        var safe=plan.safeActions();
        check(safe.size()==2&&safe.stream().allMatch(a->a.type()==ConflictResolver.ActionType.PARK),"both extra copies are parked: "+safe);
        check(safe.stream().noneMatch(a->a.file().equals(PINNED)),"the kept copy is never targeted");

        // Apply, check, undo: files come back byte for byte.
        var receipt=ModActions.apply(p,safe,"test");
        check(receipt.done().size()==2&&receipt.manifest()!=null,"two moves recorded: "+receipt);
        check(Files.isRegularFile(parked(p).resolve("fast-renderer.jar"))&&!Files.exists(mods(p).resolve("fast-renderer.jar")),"moved into disabled-mods");
        check(Files.isRegularFile(mods(p).resolve(PINNED)),"the kept copy stays in mods");
        check(analyze(p,c).clean(),"nothing left after the clean-up:"+dump(analyze(p,c)));
        check(ModActions.history(p).size()==1,"one undo entry");
        var undone=ModActions.undo(p,receipt.manifest());
        check(undone.done().size()==2&&undone.skipped().isEmpty(),"undo puts both back: "+undone);
        check(Arrays.equals(Files.readAllBytes(mods(p).resolve("sodium-fabric-0.8.12+mc1.21.11 (1).jar")),pinned),"bytes unchanged after undo");
        check(Files.isRegularFile(mods(p).resolve("fast-renderer.jar"))&&ModActions.history(p).isEmpty(),"undo entry used up");
        boolean refused=false;try{ModActions.undo(p,receipt.manifest());}catch(IOException ex){refused=true;}
        check(refused,"a change cannot be undone twice");

        // The player's per-profile choice beats the preset pin.
        c.choices.setProperty("keep.sodium","fast-renderer.jar");
        plan=analyze(p,c);
        check("fast-renderer.jar".equals(plan.kept().get("sodium")),"the player's choice is kept:"+dump(plan));
        var keepOff=plan.safeActions().stream().filter(a->a.file().equals(PINNED)).findFirst().orElseThrow();
        check(keepOff.type()==ConflictResolver.ActionType.KEEP_OFF,"a preset file is switched off, not moved (the preset would download it again)");
        c.choices.clear();

        // A parked jar with the same name is never overwritten.
        put(parked(p),"fast-renderer.jar",mod("sodium","0.8.9+mc1.21.11",""));
        var again=ModActions.apply(p,List.of(new ConflictResolver.Action(ConflictResolver.ActionType.PARK,"fast-renderer.jar","sodium",true,"test")),"test");
        check(Files.isRegularFile(parked(p).resolve("fast-renderer (vesper 2).jar"))&&Files.isRegularFile(parked(p).resolve("fast-renderer.jar")),"second name used: "+again);
        ModActions.undo(p,again.manifest());
        check(Files.isRegularFile(mods(p).resolve("fast-renderer.jar")),"undo restores the original name");

        // A preset Sodium that is not downloaded yet still counts: the renamed copy would clash with it at launch.
        var q=profile(root,"pending");
        put(mods(q),"my-sodium.jar",mod("sodium","0.8.10+mc1.21.11",j("'depends':{'minecraft':'~1.21.11'}")));
        var pc=ctx();pc.preset=true;pc.presetFiles.add(PINNED);pc.presetPins.put("sodium","0.8.12+mc1.21.11");
        pc.pending.put(PINNED,new ModScanner.ModInfo("sodium","0.8.12+mc1.21.11",Set.of(),Map.of(),Map.of(),Map.of(),"*",List.of()));
        plan=analyze(q,pc);
        check(PINNED.equals(plan.kept().get("sodium")),"pending preset copy wins:"+dump(plan));
        check(plan.safeActions().size()==1&&plan.safeActions().getFirst().file().equals("my-sodium.jar"),"the hand-added copy is parked");
        // If the player keeps their own copy, the preset entry is switched off, and Undo switches it back on.
        pc.choices.setProperty("keep.sodium","my-sodium.jar");
        plan=analyze(q,pc);
        var r=ModActions.apply(q,plan.safeActions(),"test");
        check(ModActions.RESOLVER_OFF.equals(Engine.read(Content.stateFile(q)).getProperty("mods/"+PINNED)),"preset entry switched off: "+r);
        var controls=Engine.read(Content.stateFile(q));
        var chosen=List.of(new Engine.Mod("core","sodium","AANobbMI",PINNED,"","",List.of()));
        check(!ModManager.restoreMissingCopies(q,controls,chosen),"live replacement stays selected");
        // The player turns their own copy off: the mod stays off, the preset's copy does not come back in its place.
        var own=new Content.Item("mods","my-sodium.jar",true,true,false);
        Content.change(q,own,false,false);
        var playerOff=Engine.read(Content.stateFile(q));
        check(!ModManager.restoreMissingCopies(q,playerOff,chosen)&&!Content.active(playerOff,PINNED),"a mod the player turned off stays off");
        Content.change(q,own,true,false);
        // The same in a profile that parks its files (not Fabric 1.21.11).
        var parks=settled(new Engine.Profile(root.resolve("pending-parks"),"Fixture parks","FPS Boost","1.20.1","Fabric"));
        put(mods(parks),"my-sodium.jar",mod("sodium","0.5.0",""));
        Engine.save(Content.stateFile(parks),controls);
        Content.change(parks,own,false,false);
        var parkedOff=Engine.read(Content.stateFile(parks));
        check(Files.isRegularFile(parked(parks).resolve("my-sodium.jar"))&&!ModManager.restoreMissingCopies(parks,parkedOff,chosen),"a parked copy the player turned off stays off");
        // A copy Vesper itself parked is not the player's choice: without a live copy the preset's returns.
        parkedOff.remove("mods/my-sodium.jar");
        check(ModManager.restoreMissingCopies(parks,parkedOff,chosen)&&Content.active(parkedOff,PINNED),"a copy parked by Vesper does not count as turned off");
        Files.delete(mods(q).resolve("my-sodium.jar"));
        check(ModManager.restoreMissingCopies(q,controls,chosen)&&Content.active(controls,PINNED),"missing replacement restores preset");
        ModActions.undo(q,r.manifest());
        check(!Engine.read(Content.stateFile(q)).containsKey("mods/"+PINNED),"undo switches it back on");
    }

    /** Iris is on and needs Sodium; the preset's Sodium is off in favour of the player's copy. Only a live copy will do. */
    static void replacedDependency(Path root)throws Exception{
        var engine=new Engine(root.resolve("replaced-engine"));
        // Fabric 1.21.11 leaves a switched-off jar in mods, the other profile moves it to disabled-mods.
        for(String version:List.of(Engine.MC,"1.20.1")){
            var p=new Engine.Profile(root.resolve("replaced-"+version),"Fixture replaced","FPS Boost",version,"Fabric");
            put(mods(p),"my-sodium.jar",mod("sodium","0.8.10",""));
            var settings=new Properties();settings.setProperty("name",p.name());settings.setProperty("kind",p.kind());settings.setProperty("extras","iris");Engine.save(ProfileUpgrade.settings(p.dir(),"vesper.properties"),settings);
            var state=new Properties();state.setProperty("mods/"+PINNED,ModActions.RESOLVER_OFF);Engine.save(Content.stateFile(p),state);
            var chosen=engine.chosen(p,engine.extras(p));
            var iris=chosen.stream().filter(m->m.slug().equals("iris")).findFirst().orElseThrow();
            check(iris.deps().contains("AANobbMI")&&chosen.stream().anyMatch(m->m.file().equals(PINNED)),"fixture: Iris needs the preset's Sodium");
            engine.checkDependencies(p,Engine.read(Content.stateFile(p)),chosen);

            var own=new Content.Item("mods","my-sodium.jar",true,true,false);
            Content.change(p,own,false,false);
            check(Files.exists((p.hud()?mods(p):parked(p)).resolve("my-sodium.jar")),version+": storage mode");
            // The whole launch step: it must stop here, before anything is downloaded.
            String said="";
            try{engine.prepare(p,s->{});}catch(IOException ex){said=String.valueOf(ex.getMessage());}
            check(said.contains(" needs "+PINNED),version+": a dependent without a live Sodium is refused: "+said);
            check(ModActions.RESOLVER_OFF.equals(Engine.read(Content.stateFile(p)).getProperty("mods/"+PINNED)),version+": the player's off is still kept");

            // Turning the dependents off as well, or the player's copy back on, settles it.
            var off=Engine.read(Content.stateFile(p));
            for(var m:chosen)if(m.deps().contains("AANobbMI"))off.setProperty("mods/"+m.file(),"disabled");
            engine.checkDependencies(p,off,chosen);
            Content.change(p,own,true,false);
            engine.checkDependencies(p,Engine.read(Content.stateFile(p)),chosen);
        }
    }

    static void lithiumAndFabricApi(Path root)throws Exception{
        var p=profile(root,"lithium");
        put(mods(p),"lithium-fabric-0.21.4+mc1.21.11.jar",mod("lithium","0.21.4+mc1.21.11",j("'depends':{'minecraft':'1.21.11'}")));
        put(mods(p),"lithium-fabric-0.22.1+mc26.1.jar",mod("lithium","0.22.1+mc26.1",j("'depends':{'minecraft':'>=26.1'}")));
        var plan=analyze(p,ctx());
        check("lithium-fabric-0.21.4+mc1.21.11.jar".equals(plan.kept().get("lithium")),"the copy for this Minecraft is kept, not the newest:"+dump(plan));
        check(only(plan,"DUPLICATE").reason().contains("Minecraft 1.21.11"),"reason names Minecraft:"+dump(plan));
        check(of(plan,"WRONG_MINECRAFT").isEmpty(),"the dropped copy is not reported twice:"+dump(plan));

        var a=profile(root,"fabric-api");
        put(mods(a),"fabric-api-0.141.7+1.21.11.jar",mod("fabric-api","0.141.7+1.21.11",j("'depends':{'minecraft':'~1.21.11'}")));
        put(mods(a),"fabric-api-0.141.9+1.21.11.jar",mod("fabric-api","0.141.9+1.21.11",j("'depends':{'minecraft':'~1.21.11'}")));
        put(mods(a),"fabric-api-0.142.0+26.1.jar",mod("fabric-api","0.142.0+26.1",j("'depends':{'minecraft':'~26.1'}")));
        put(mods(a),"old-addon.jar",mod("oldaddon","1.0.0",j("'depends':{'fabric-api':'<0.141.8'}")));
        plan=analyze(a,ctx());
        check("fabric-api-0.141.7+1.21.11.jar".equals(plan.kept().get("fabric-api")),"the copy other mods accept is kept:"+dump(plan));
        check(only(plan,"DUPLICATE").reason().contains("other mods require"),"reason names the dependency range:"+dump(plan));
        check(of(plan,"OUTDATED_DEPENDENCY").isEmpty()&&plan.safeActions().size()==2,"after the choice old-addon is satisfied:"+dump(plan));
    }

    static void sodiumAndVulkan(Path root)throws Exception{
        var p=profile(root,"render");
        put(mods(p),"sodium.jar",mod("sodium","0.8.12+mc1.21.11",j("'breaks':{'vulkanmod':'*'}")));
        put(mods(p),"iris.jar",mod("iris","1.10.8+mc1.21.11",j("'depends':{'sodium':'*'}")));
        put(mods(p),"vulkanmod.jar",mod("vulkanmod","0.6.8+1.21.11",""));
        var c=ctx();c.preset=true;
        var plan=analyze(p,c);
        var f=only(plan,"RENDER_BACKEND");
        check(f.label()==ConflictResolver.Label.CONFIRMED&&f.actions().size()==1&&f.actions().getFirst().file().equals("vulkanmod.jar")&&!f.actions().getFirst().safe(),
            "OpenGL profile: VulkanMod is offered for removal, with a click:"+dump(plan));
        check(of(plan,"BREAKS").isEmpty(),"the Sodium/VulkanMod break is reported once, as a backend conflict:"+dump(plan));
        c.backend=RenderBackend.VULKAN;
        plan=analyze(p,c);
        check(of(plan,"RENDER_BACKEND").size()==2&&of(plan,"RENDER_BACKEND").stream().allMatch(x->!x.files().contains("vulkanmod.jar")),
            "VulkanMod profile: Sodium and Iris (which needs Sodium) are the conflict:"+dump(plan));
        c.vulkanBridge=true;
        plan=analyze(p,c);
        check(of(plan,"RENDER_BACKEND").isEmpty(),"a verified bridge lifts the backend rule");
        check(of(plan,"BREAKS").size()==1,"but Fabric's own breaks rule still stands:"+dump(plan));
        // Custom profile with only VulkanMod: nothing to report.
        var q=profile(root,"vulkan-only");
        put(mods(q),"vulkanmod.jar",mod("vulkanmod","0.6.8+1.21.11",""));
        check(analyze(q,ctx()).clean(),"VulkanMod alone in a Custom profile is fine");
    }

    static void missingDependencies(Path root)throws Exception{
        var p=profile(root,"deps");
        put(mods(p),"modmenu-17.0.1.jar",mod("modmenu","17.0.1",j("'depends':{'fabric-api':'*','placeholder-api':'>=2.0','minecraft':'~1.21.11'}")));
        put(parked(p),"fabric-api-0.141.7+1.21.11.jar",mod("fabric-api","0.141.7+1.21.11",""));
        var plan=analyze(p,ctx());
        var missing=of(plan,"MISSING_DEPENDENCY");
        check(missing.size()==2&&missing.stream().allMatch(f->f.label()==ConflictResolver.Label.CONFIRMED),"two missing:"+dump(plan));
        var api=missing.stream().filter(f->f.reason().contains("needs fabric-api")).findFirst().orElseThrow();
        check(api.reason().contains("turned off")&&api.actions().getFirst().type()==ConflictResolver.ActionType.RESTORE,"a parked dependency is offered back: "+api);
        var ph=missing.stream().filter(f->f.reason().contains("placeholder-api")).findFirst().orElseThrow();
        check(ph.reason().contains("not installed")&&ph.actions().getFirst().type()==ConflictResolver.ActionType.INSTALL,"a missing one is advice to install: "+ph);
        check(plan.safeActions().isEmpty(),"nothing about dependencies happens without a click");
        var r=ModActions.apply(p,List.of(api.actions().getFirst()),"test");
        check(Files.isRegularFile(mods(p).resolve("fabric-api-0.141.7+1.21.11.jar")),"restored: "+r);
        check(of(analyze(p,ctx()),"MISSING_DEPENDENCY").size()==1,"only placeholder-api is still missing");
        ModActions.undo(p,r.manifest());
        check(Files.isRegularFile(parked(p).resolve("fabric-api-0.141.7+1.21.11.jar")),"undo parks it again");

        // A preset dependency the player switched off (not downloaded at all) is found the same way.
        var q=profile(root,"deps-preset");
        put(mods(q),"modmenu-17.0.1.jar",mod("modmenu","17.0.1",j("'depends':{'fabric-api':'*'}")));
        var state=new Properties();state.setProperty("mods/fabric-api-0.141.7+1.21.11.jar","disabled");
        Files.createDirectories(q.dir());Engine.save(Content.stateFile(q),state);
        var c=ctx();c.preset=true;c.presetFiles.add("fabric-api-0.141.7+1.21.11.jar");
        c.pending.put("fabric-api-0.141.7+1.21.11.jar",new ModScanner.ModInfo("fabric-api","0.141.7+1.21.11",Set.of(),Map.of(),Map.of(),Map.of(),"*",List.of()));
        plan=analyze(q,c);
        var f=only(plan,"MISSING_DEPENDENCY");
        check(f.reason().contains("turned off")&&f.actions().getFirst().type()==ConflictResolver.ActionType.RESTORE,"switched-off preset entry: "+f);
        r=ModActions.apply(q,List.of(f.actions().getFirst()),"test");
        check(!Engine.read(Content.stateFile(q)).containsKey("mods/fabric-api-0.141.7+1.21.11.jar"),"switched back on: "+r);
        ModActions.undo(q,r.manifest());
        check("disabled".equals(Engine.read(Content.stateFile(q)).getProperty("mods/fabric-api-0.141.7+1.21.11.jar")),"undo restores the player's switch");
    }

    static void wrongLoader(Path root)throws Exception{
        var p=profile(root,"loader");
        put(mods(p),"create-neoforge.jar",jar(null,Map.of("META-INF/neoforge.mods.toml","modLoader=\"javafml\"".getBytes(StandardCharsets.UTF_8))));
        put(mods(p),"quilted.jar",jar(null,Map.of("quilt.mod.json","{}".getBytes(StandardCharsets.UTF_8))));
        put(mods(p),"readme-library.jar",jar(null,Map.of("a.txt","x".getBytes(StandardCharsets.UTF_8))));
        put(mods(p),"old-mod.jar",mod("oldmod","1.0",j("'depends':{'minecraft':'1.20.1'}")));
        put(mods(p),"future-mod.jar",mod("futuremod","1.0",j("'depends':{'fabricloader':'>=0.99.0'}")));
        put(mods(p),"java-mod.jar",mod("javamod","1.0",j("'depends':{'java':'>=25'}")));
        put(mods(p),"server-only.jar",jar(j("{'schemaVersion':1,'id':'serveronly','version':'1','environment':'server','depends':{'minecraft':'1.8'}}"),Map.of()));
        var plan=analyze(p,ctx());
        var wrong=of(plan,"WRONG_LOADER");
        check(wrong.size()==2&&wrong.stream().allMatch(f->f.label()==ConflictResolver.Label.CONFIRMED&&f.actions().getFirst().safe()),"NeoForge and Quilt jars:"+dump(plan));
        check(only(plan,"NOT_A_MOD").label()==ConflictResolver.Label.SUSPECTED,"a jar without metadata is only suspected");
        check(only(plan,"WRONG_MINECRAFT").reason().contains("1.20.1"),"wrong Minecraft");
        check(only(plan,"LOADER_TOO_OLD").reason().contains("0.99.0"),"Fabric Loader requirement");
        check(only(plan,"JAVA_TOO_OLD").reason().contains("25"),"Java requirement");
        check(plan.findings().stream().noneMatch(f->f.files().contains("server-only.jar")),"server-only mods are not loaded on the client:"+dump(plan));
        var c=ctx();c.loader="Vanilla";
        check(of(analyze(p,c),"WRONG_LOADER").size()==7,"a Vanilla profile loads no mods");
    }

    static void nestedLibraries(Path root)throws Exception{
        var p=profile(root,"nested");
        byte[] deep=mod("deep-lib","1.0.0","");
        byte[] cloth17=jar(meta("cloth-config","17.0.0",j("'jars':[{'file':'META-INF/jars/deep.jar'}]")),Map.of("META-INF/jars/deep.jar",deep));
        put(mods(p),"mod-a.jar",jar(meta("moda","1.0",j("'jars':[{'file':'META-INF/jars/cloth.jar'}]")),Map.of("META-INF/jars/cloth.jar",mod("cloth-config","15.0.0",""))));
        put(mods(p),"mod-b.jar",jar(meta("modb","1.0",j("'jars':[{'file':'META-INF/jars/cloth.jar'}]")),Map.of("META-INF/jars/cloth.jar",cloth17)));
        put(mods(p),"cloth-config-17.0.1.jar",mod("cloth-config","17.0.1",""));
        put(mods(p),"fabric-api.jar",jar(meta("fabric-api","0.141.7+1.21.11",j("'provides':['fabric'],'jars':[{'file':'META-INF/jars/base.jar'}]")),
            Map.of("META-INF/jars/base.jar",mod("fabric-api-base","1.0.4",""))));
        put(mods(p),"mod-c.jar",mod("modc","1.0",j("'depends':{'deep-lib':'>=1.0','fabric-api-base':'*','fabric':'*','cloth-config':'>=17'}")));
        var scan=ModScanner.scan(mods(p),parked(p),ctx());
        var b=scan.entries().stream().filter(e->e.file().equals("mod-b.jar")).findFirst().orElseThrow();
        check(b.mod().nested().size()==1&&b.mod().nested().getFirst().nested().getFirst().id().equals("deep-lib"),"nested jars of nested jars are read");
        check(b.sha512().length()==128,"SHA-512 recorded");
        var plan=analyze(p,ctx());
        check(plan.clean(),"bundled libraries are neither duplicates nor missing:"+dump(plan));
    }

    static void disabledPresetMods(Path root)throws Exception{
        var controls=new Properties();var choices=new Properties();
        controls.setProperty("mods/sodium-old.jar","disabled");
        controls.setProperty("mods/voxy-old.jar","preset-off");
        choices.setProperty("presetFile.AANobbMI","sodium-old.jar");
        choices.setProperty("presetFile.fxxUqruK","voxy-old.jar");
        var chosen=List.of(new Engine.Mod("core","sodium","AANobbMI","sodium-new.jar","h","u",List.of()),
            new Engine.Mod("terrain","voxy","fxxUqruK","voxy-new.jar","h","u",List.of("AANobbMI")),
            new Engine.Mod("core","lithium","gvQqBUqZ","lithium-new.jar","h","u",List.of()));
        check(ModManager.carryPresetOffs(controls,choices,chosen,f->false),"a renamed preset file inherits the player's off switch");
        check("disabled".equals(controls.getProperty("mods/sodium-new.jar")),"Sodium stays off after the preset update");
        check(!controls.containsKey("mods/voxy-new.jar"),"Vesper's own preset-off is not carried (the preset decides again)");
        check(!controls.containsKey("mods/lithium-new.jar")&&"lithium-new.jar".equals(choices.getProperty("presetFile.gvQqBUqZ")),"first sighting is only recorded");
        check(!ModManager.carryPresetOffs(controls,choices,chosen,f->false),"running again changes nothing");
        controls.remove("mods/sodium-new.jar");
        check(!ModManager.carryPresetOffs(controls,choices,chosen,f->false)&&!controls.containsKey("mods/sodium-new.jar"),"turning it back on sticks");
        var p=profile(root,"choices");Files.createDirectories(p.dir());
        var fresh=new Properties();fresh.setProperty("mods/sodium-old.jar","removed");
        var saved=new Properties();saved.setProperty("presetFile.AANobbMI","sodium-old.jar");Engine.save(ModManager.choicesFile(p),saved);
        check(ModManager.carryPresetOffs(p,fresh,chosen)&&"removed".equals(fresh.getProperty("mods/sodium-new.jar")),"removed entries stay removed");
        check("sodium-new.jar".equals(Engine.read(ModManager.choicesFile(p)).getProperty("presetFile.AANobbMI")),"choices file updated");
    }

    static void updatedDependencies(Path root)throws Exception{
        var p=profile(root,"update");
        put(mods(p),"xaerolib-1.1.0.jar",mod("xaerolib","1.1.0",""));
        put(mods(p),"xaerominimap-26.6.2.jar",mod("xaerominimap","26.6.2",j("'depends':{'xaerolib':'>=1.2.0'}")));
        put(mods(p),"xaeroworldmap-1.47.2.jar",mod("xaeroworldmap","1.47.2",j("'breaks':{'xaerominimap':'<26.7.0'}")));
        var plan=analyze(p,ctx());
        var outdated=only(plan,"OUTDATED_DEPENDENCY");
        check(outdated.label()==ConflictResolver.Label.CONFIRMED&&outdated.reason().contains("1.1.0")&&outdated.reason().contains(">=1.2.0"),"updated mod needs a newer library: "+outdated);
        var breaks=only(plan,"BREAKS");
        check(breaks.label()==ConflictResolver.Label.CONFIRMED&&breaks.actions().size()==2&&breaks.actions().stream().noneMatch(ConflictResolver.Action::safe),"breaks: both sides offered, nothing automatic: "+breaks);
        Files.delete(mods(p).resolve("xaerolib-1.1.0.jar"));
        put(mods(p),"xaerolib-1.2.3.jar",mod("xaerolib","1.2.3",""));
        Files.delete(mods(p).resolve("xaeroworldmap-1.47.2.jar"));
        put(mods(p),"xaeroworldmap-1.48.0.jar",mod("xaeroworldmap","1.48.0",j("'breaks':{'xaerominimap':'<26.4.0'}")));
        plan=analyze(p,ctx());
        check(plan.clean(),"after updating the library and the map, nothing is left:"+dump(plan));
    }

    static final String API7="fabric-api-0.141.7+1.21.11.jar",API9="fabric-api-0.141.9+1.21.11.jar";
    /** The preset pins a version another mod refuses: nothing may be switched off without asking. */
    static void conflictingPin(Path root)throws Exception{
        var p=profile(root,"pin");
        put(mods(p),API7,mod("fabric-api","0.141.7+1.21.11",""));
        put(mods(p),API9,mod("fabric-api","0.141.9+1.21.11",""));
        put(mods(p),"addon.jar",mod("addon","1.0",j("'depends':{'fabric-api':'>=0.141.8'}")));
        var c=ctx();c.preset=true;c.presetFiles.add(API7);c.presetPins.put("fabric-api","0.141.7+1.21.11");
        var plan=analyze(p,c);
        check(plan.safeActions().isEmpty(),"a pin that breaks addon is never resolved automatically:"+dump(plan));
        check(API9.equals(plan.kept().get("fabric-api")),"the copy addon can use is suggested:"+dump(plan));
        var dup=only(plan,"DUPLICATE");
        check(dup.reason().contains("suggests")&&dup.reason().contains("preset's "+API7),"the reason says why it asks: "+dup.reason());
        check(dup.actions().size()==1&&dup.actions().getFirst().type()==ConflictResolver.ActionType.KEEP_OFF&&!dup.actions().getFirst().safe(),"offered with a click: "+dup);
        // Once the player chose that copy, it is applied.
        c.choices.setProperty("keep.fabric-api",API9);
        check(analyze(p,c).safeActions().size()==1,"the player's compatible choice is applied:"+dump(analyze(p,c)));
        // ... but not a choice that cannot start.
        c.choices.setProperty("keep.fabric-api",API7);
        plan=analyze(p,c);
        check(plan.safeActions().isEmpty()&&only(plan,"DUPLICATE").reason().contains("addon needs fabric-api >=0.141.8"),"an incompatible choice waits:"+dump(plan));
        c.choices.clear();
        // Another mod that breaks the pinned version counts the same way.
        put(mods(p),"addon.jar",mod("addon","1.0",j("'breaks':{'fabric-api':'<0.141.8'}")));
        check(analyze(p,c).safeActions().isEmpty(),"a pin addon breaks with is not automatic either:"+dump(analyze(p,c)));
        // The pin works for everyone: the extra copy goes by itself, as before.
        put(mods(p),"addon.jar",mod("addon","1.0",j("'depends':{'fabric-api':'>=0.141.0'}")));
        plan=analyze(p,c);
        check(API7.equals(plan.kept().get("fabric-api"))&&plan.safeActions().size()==1&&plan.safeActions().getFirst().file().equals(API9),"a compatible pin is kept:"+dump(plan));

        // No copy suits both mods: keep hands off.
        var q=profile(root,"pin-none");
        put(mods(q),API7,mod("fabric-api","0.141.7+1.21.11",""));
        put(mods(q),API9,mod("fabric-api","0.141.9+1.21.11",""));
        put(mods(q),"old.jar",mod("old","1.0",j("'depends':{'fabric-api':'<0.141.8'}")));
        put(mods(q),"new.jar",mod("new","1.0",j("'depends':{'fabric-api':'>=0.141.8'}")));
        check(analyze(q,ctx()).safeActions().isEmpty(),"no copy suits both:"+dump(analyze(q,ctx())));

        // A library only the dropped copy bundles is a dependency too.
        var n=profile(root,"pin-nested");
        put(mods(n),"lib-1.jar",jar(meta("lib","1.0.0",j("'jars':[{'file':'m.jar'}]")),Map.of("m.jar",mod("lib-module","1.0.0",""))));
        put(mods(n),"lib-2.jar",mod("lib","2.0.0",""));
        put(mods(n),"user.jar",mod("user","1.0",j("'depends':{'lib-module':'*'}")));
        plan=analyze(n,ctx());
        check("lib-1.jar".equals(plan.kept().get("lib")),"the copy that bundles lib-module is kept, not the newest:"+dump(plan));

        // A preset Fabric API that is not downloaded yet has unread modules: say nothing instead of "missing".
        var w=profile(root,"pin-pending");
        put(mods(w),"user.jar",mod("user","1.0",j("'depends':{'fabric-rendering-v1':'*'}")));
        var wc=ctx();wc.preset=true;wc.presetFiles.add(API7);
        wc.pending.put(API7,new ModScanner.ModInfo("fabric-api","0.141.7+1.21.11",Set.of(),Map.of(),Map.of(),Map.of(),"*",List.of()));
        check(analyze(w,wc).clean(),"modules of a pending mod are not reported missing:"+dump(analyze(w,wc)));
    }

    /** Stands for the process being killed: an Error, so no clean-up code in ModActions runs. */
    static final class Killed extends Error{}
    static ModActions.Probe killAt(String phase,int step){return (at,i)->{if(at.equals(phase)&&i==step)throw new Killed();};}
    static ConflictResolver.Action park(String file){return new ConflictResolver.Action(ConflictResolver.ActionType.PARK,file,"x",true,"test");}
    static ConflictResolver.Action keepOff(String file){return new ConflictResolver.Action(ConflictResolver.ActionType.KEEP_OFF,file,"x",true,"test");}
    static void interruptedChanges(Path root)throws Exception{
        var actions=List.of(park("a.jar"),keepOff("b.jar"),park("c.jar"));
        // Killed right before or right after each of the three changes: the manifest covers it, undo restores everything.
        int n=0;
        for(String phase:List.of("recorded","applied"))for(int step=0;step<3;step++){
            var p=profile(root,"kill-"+n++);
            for(String f:List.of("a.jar","b.jar","c.jar"))put(mods(p),f,mod(f.substring(0,1),"1.0",""));
            boolean killed=false;
            try{ModActions.apply(p,actions,"test",killAt(phase,step));}catch(Killed ex){killed=true;}
            String where=phase+" "+step;
            check(killed,"interrupted at "+where);
            check(Files.exists(mods(p).resolve("a.jar"))==(phase.equals("recorded")&&step==0),"the first change is on disk or not as expected at "+where);
            var history=ModActions.history(p);
            check(history.size()==1&&history.getFirst().steps()==step+1,"the interrupted run is in the history at "+where+": "+history);
            var r=ModActions.undo(p,history.getFirst().manifest());
            check(r.pending().isEmpty()&&ModActions.history(p).isEmpty(),"undone at "+where+": "+r);
            for(String f:List.of("a.jar","b.jar","c.jar"))check(Files.isRegularFile(mods(p).resolve(f)),f+" is back at "+where);
            check(Engine.read(Content.stateFile(p)).isEmpty(),"switches are back at "+where);
        }
        // An undo that is killed halfway can be finished.
        for(int step=0;step<3;step++){
            var p=profile(root,"kill-undo-"+step);
            for(String f:List.of("a.jar","b.jar","c.jar"))put(mods(p),f,mod(f.substring(0,1),"1.0",""));
            var receipt=ModActions.apply(p,actions,"test");
            boolean killed=false;
            try{ModActions.undo(p,receipt.manifest(),killAt("undone",step));}catch(Killed ex){killed=true;}
            check(killed&&ModActions.history(p).size()==1,"undo interrupted at "+step);
            check(ModActions.undo(p,receipt.manifest()).pending().isEmpty(),"undo finished after "+step);
            for(String f:List.of("a.jar","b.jar","c.jar"))check(Files.isRegularFile(mods(p).resolve(f)),f+" is back after undo "+step);
            check(Engine.read(Content.stateFile(p)).isEmpty()&&ModActions.history(p).isEmpty(),"all undone after "+step);
        }
        // The manifest cannot be written: the file is not touched.
        var p=profile(root,"no-manifest");
        for(String f:List.of("a.jar","c.jar"))put(mods(p),f,mod(f.substring(0,1),"1.0",""));
        boolean failed=false;
        try{
            ModActions.apply(p,List.of(park("a.jar"),park("c.jar")),"test",(phase,step)->{
                if(!phase.equals("applied")||step!=0)return;
                // From here on every manifest write fails: a folder that is not empty sits at its path.
                Path manifest=ModActions.history(p).getFirst().manifest();
                Files.move(manifest,manifest.resolveSibling("saved.txt"));
                Files.createDirectories(manifest.resolve("x"));
            });
        }catch(IOException ex){failed=true;}
        check(failed&&Files.isRegularFile(mods(p).resolve("c.jar"))&&!Files.exists(parked(p).resolve("c.jar")),"no record, no change");
        check(!Files.exists(mods(p).resolve("a.jar")),"the recorded change before it stands");
    }

    static void undoRetry(Path root)throws Exception{
        var p=profile(root,"retry");
        byte[] a=mod("a","1.0","");
        put(mods(p),"a.jar",a);put(mods(p),"b.jar",mod("b","1.0",""));
        var receipt=ModActions.apply(p,List.of(park("a.jar"),park("b.jar")),"test");
        put(mods(p),"a.jar",mod("a","2.0",""));
        var r=ModActions.undo(p,receipt.manifest());
        check(r.done().size()==1&&r.pending().size()==1&&r.pending().getFirst().startsWith("a.jar"),"b is back, a waits: "+r);
        check(ModActions.history(p).size()==1&&ModActions.history(p).getFirst().steps()==1,"the change is still listed with one step");
        check(Files.isRegularFile(parked(p).resolve("a.jar")),"nothing overwritten");
        r=ModActions.undo(p,receipt.manifest());
        check(r.done().isEmpty()&&r.pending().size()==1,"still blocked, b is not touched again: "+r);
        Files.delete(mods(p).resolve("a.jar"));
        r=ModActions.undo(p,receipt.manifest());
        check(r.done().size()==1&&r.pending().isEmpty()&&Arrays.equals(Files.readAllBytes(mods(p).resolve("a.jar")),a),"retry puts a back: "+r);
        check(ModActions.history(p).isEmpty(),"now it is finished");
        // A change the player made since is final, not pending. Only a duplicate's switch has its own value to tell them apart.
        receipt=ModActions.apply(p,List.of(new ConflictResolver.Action(ConflictResolver.ActionType.KEEP_OFF,"b.jar","x",true,"test",null,true)),"test");
        var state=Engine.read(Content.stateFile(p));state.setProperty("mods/b.jar","disabled");Engine.save(Content.stateFile(p),state);
        r=ModActions.undo(p,receipt.manifest());
        check(r.skipped().size()==1&&r.pending().isEmpty()&&ModActions.history(p).isEmpty(),"the player's own switch wins: "+r);
        // A file held open. Only Windows refuses to move it.
        if(!System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win"))return;
        var q=profile(root,"locked");
        put(mods(q),"a.jar",a);
        receipt=ModActions.apply(q,List.of(park("a.jar")),"test");
        try(var held=new FileInputStream(parked(q).resolve("a.jar").toFile())){
            r=ModActions.undo(q,receipt.manifest());
            check(r.pending().size()==1&&ModActions.history(q).size()==1,"a locked file stays pending: "+r);
        }
        r=ModActions.undo(q,receipt.manifest());
        check(r.done().size()==1&&Files.isRegularFile(mods(q).resolve("a.jar")),"retry after the lock clears: "+r);
        try(var held=new FileInputStream(mods(q).resolve("a.jar").toFile())){
            r=ModActions.apply(q,List.of(park("a.jar")),"test");
            check(ModFiles.LOCKED.equals(Engine.read(Content.stateFile(q)).getProperty("mods/a.jar"))&&r.done().size()==1,"a jar in use is left out of the launch: "+r);
        }
        ModActions.undo(q,r.manifest());
        check(Engine.read(Content.stateFile(q)).isEmpty()&&ModActions.history(q).isEmpty(),"and undo turns it back on");
    }

    /** The calls the launcher makes, with a real Engine (its folders are inside the fixture root). */
    static void runPoints(Path root)throws Exception{
        var engine=new Engine(root.resolve("engine"));
        for(var point:ModManager.RunPoint.values()){
            var p=profile(root,"run-"+point);
            put(mods(p),"lib-1.jar",mod("lib","1.0.0",""));put(mods(p),"lib-2.jar",mod("lib","2.0.0",""));
            var notice=ModManager.auto(engine,p,point);
            check(notice.changed()&&notice.text().contains("lib-1.jar")&&Files.isRegularFile(parked(p).resolve("lib-1.jar")),point+" cleans up: "+notice);
            check(ModActions.history(p).getFirst().label().equals(ModManager.label(point)),point+" can be undone");
            check(ModManager.auto(engine,p,point).equals(new ModManager.Notice("",false)),point+" has nothing left to do");
        }
        var p=profile(root,"run-blocked");
        put(mods(p),"lib-1.jar",mod("lib","1.0.0",""));put(mods(p),"lib-2.jar",mod("lib","2.0.0",""));
        put(mods(p),"old.jar",mod("old","1.0",j("'depends':{'lib':'<2'}")));put(mods(p),"new.jar",mod("new","1.0",j("'depends':{'lib':'>=2'}")));
        var notice=ModManager.auto(engine,p,ModManager.RunPoint.IMPORT);
        check(!notice.changed()&&notice.text().contains("copies of lib"),"an unclear duplicate is reported, not changed: "+notice);
        check(Files.exists(mods(p).resolve("lib-1.jar"))&&Files.exists(mods(p).resolve("lib-2.jar"))&&ModActions.history(p).isEmpty(),"no file moved");
        check(ModManager.resolveDuplicates(engine,p).size()==1&&ModActions.history(p).size()==1,"Auto-fix settles it, with an undo entry");
        // While a crash search runs, its own switches are left alone.
        var b=profile(root,"run-bisect");
        put(mods(b),"lib-1.jar",mod("lib","1.0.0",""));put(mods(b),"lib-2.jar",mod("lib","2.0.0",""));
        Files.writeString(Bisect.file(b),"");
        check(!ModManager.auto(engine,b,ModManager.RunPoint.PRE_LAUNCH).changed()&&Files.exists(mods(b).resolve("lib-1.jar")),"nothing moves during a crash search");
    }

    interface Attempt{void run()throws Exception;}
    static void rejected(Attempt a)throws Exception{
        try{a.run();throw new AssertionError("Expected refusal");}catch(IOException expected){}
    }
    static void repairRecovery(Path root)throws Exception{
        class Crash extends Error{}
        for(String stop:java.util.List.of("recorded","removed","installed")){
            var p=profile(root,"crash-"+stop);
            Path jar=put(mods(p),"a.jar",new byte[]{1});
            var initial=RepairLog.inventory(p);
            var trial=Compatibility.snapshot(p,root.resolve("trial-"+stop));
            Files.write(mods(trial).resolve("a.jar"),new byte[]{2});
            try{
                RepairLog.apply(p,trial,initial,(phase,i)->{if(stop.equals(phase))throw new Crash();});
                throw new AssertionError(stop);
            }catch(Crash simulated){}
            ModActions.undo(p,ModActions.history(p).getFirst().manifest());
            check(Files.readAllBytes(jar)[0]==1&&initial.equals(RepairLog.inventory(p)),stop);
        }
        var p=profile(root,"merge-settings");
        Files.createDirectories(mods(p));
        var trial=Compatibility.snapshot(p,root.resolve("trial-settings"));
        Files.writeString(Content.stateFile(trial),"mods/a.jar=off\n");
        var change=RepairLog.publish(p,trial,RepairLog.inventory(p));
        Files.writeString(Content.stateFile(p),"mods/a.jar=off\nlater=yes\n");
        change.undo();
        var state=Engine.read(Content.stateFile(p));
        check(state.size()==1&&"yes".equals(state.getProperty("later")),"preserve later settings");
    }
    static void restartRestore(Path root)throws Exception{
        var p=profile(root,"restart");
        var jar=put(mods(p),"lib.jar",mod("lib","1",""));
        var initial=RepairLog.inventory(p);
        var trial=Compatibility.snapshot(p,root.resolve("replacement"));
        put(mods(trial),"lib.jar",mod("lib","2",""));
        Compatibility.confirm(p,trial,initial,text->true);
        Modpack.removeTree(trial.dir());
        check(!initial.equals(RepairLog.inventory(p)),"replacement accepted");
        var restarted=profile(root,"restart");
        ModManager.undo(restarted,ModActions.history(restarted).getFirst());
        check(initial.equals(RepairLog.inventory(p))&&Files.exists(jar),"restart restored exact original");
    }
    static void concurrentChanges(Path root)throws Exception{
        var added=profile(root,"dialog-add");
        Files.createDirectories(mods(added));
        var baseline=RepairLog.inventory(added);
        var candidate=Compatibility.snapshot(added,root.resolve("add-candidate"));
        put(mods(candidate),"new.jar",new byte[]{1});
        rejected(()->Compatibility.confirm(added,candidate,baseline,text->{
            try{put(mods(added),"new.jar",new byte[]{2});}
            catch(IOException failure){throw new UncheckedIOException(failure);}
            return false;
        }));
        check(Files.readAllBytes(mods(added).resolve("new.jar"))[0]==2
            &&!ModActions.history(added).isEmpty(),"Undo preserves user replacement of newly installed file");
        for(boolean staged:List.of(true,false))for(String op:List.of("add","replace","remove")){
            var p=profile(root,"race-"+staged+op);
            Path f=put(mods(p),"a.jar",new byte[]{1});
            var initial=RepairLog.inventory(p);
            var trial=Compatibility.snapshot(p,root.resolve("trial-"+staged+op));
            put(mods(trial),"a.jar",new byte[]{2});
            Runnable edit=()->{
                try{
                    switch(op){
                        case "add"->put(mods(p),"extra.jar",new byte[]{3});
                        case "replace"->Files.write(f,new byte[]{3});
                        default->Files.delete(f);
                    }
                }catch(IOException ex){throw new UncheckedIOException(ex);}
            };
            if(staged)edit.run();
            rejected(()->Compatibility.confirm(p,trial,initial,text->{if(!staged)edit.run();return false;}));
            check(switch(op){
                case "add"->Files.exists(mods(p).resolve("extra.jar"))&&Files.readAllBytes(f)[0]==1;
                case "replace"->Files.readAllBytes(f)[0]==3;
                default->Files.notExists(f);
            },"preserve "+op+" during "+staged);
            if(staged)check(ModActions.history(p).isEmpty(),"reject stale snapshot before publish");
        }
    }
    static void cancelCleanup(Path root)throws Exception{
        var p=profile(root,"cancel");
        var bytes=mod("lib","1","");
        put(mods(p),"a.jar",bytes);put(mods(p),"b.jar",bytes);
        put(p.game().resolve("config"),"keep",bytes);
        var initial=RepairLog.inventory(p);
        var trial=Compatibility.stageRepair(new Engine(root.resolve("cancel-engine")),p,root.resolve("cancel-stage"),List.of());
        check(!initial.equals(RepairLog.inventory(trial)),"cleanup staged");
        Modpack.removeTree(trial.dir());
        try(var files=Files.walk(p.dir())){
            check(files.filter(Files::isRegularFile).count()==4&&initial.equals(RepairLog.inventory(p))
                &&Arrays.equals(bytes,Files.readAllBytes(p.game().resolve("config/keep"))),"cancel leaves entire profile intact");
        }
    }
    static void launchRenderers(Path root)throws Exception{
        var p=new Engine.Profile(root.resolve("renderer"),"fixture","Custom","1.20.1","Fabric");
        for(String id:List.of("sodium","vulkanmod"))put(mods(p),id+".jar",mod(id,"1",""));
        var result=Compatibility.inspectMods(p,List.of(),new HashMap<>());
        check(result.issues().stream().anyMatch(i->i.conflict()&&i.owner().equals("sodium")&&i.target().equals("vulkanmod")),"renderer guard without breaks");
    }
    static void migrationRetry(Path root)throws Exception{
        var p=profile(root,"migration");Files.createDirectories(p.dir());
        var choices=new Properties();choices.setProperty("presetFile.id","old.jar");Engine.save(ModManager.choicesFile(p),choices);
        var controls=new Properties();controls.setProperty("mods/old.jar","disabled");Engine.save(Content.stateFile(p),controls);
        var chosen=List.of(new Engine.Mod("core","lib","id","new.jar","h","u",List.of()));
        rejected(()->ModManager.carryPresetOffs(p,controls,chosen,(phase,i)->{throw new IOException("interrupt");}));
        check(choices.equals(Engine.read(ModManager.choicesFile(p))),"mapping delayed");
        ModManager.carryPresetOffs(p,Engine.read(Content.stateFile(p)),chosen);
        check("disabled".equals(Engine.read(Content.stateFile(p)).getProperty("mods/new.jar"))
            &&"new.jar".equals(Engine.read(ModManager.choicesFile(p)).getProperty("presetFile.id")),"retry preserves off");
    }
    static void pathSafety(Path root)throws Exception{
        var p=profile(root,"paths");
        Path f=put(mods(p),"x.jar",new byte[]{4});
        for(String name:List.of(".minecraft/config/x.jar",".minecraft/saves/world/x.jar","disabled-mods/../x.jar")){
            var manifest=Files.createTempFile(Files.createDirectories(ModActions.undoDir(p)),"bad",".properties");
            var book=new Properties();
            book.setProperty("steps","1");book.setProperty("step.0.type","move");
            book.setProperty("step.0.from",name);book.setProperty("step.0.to",".minecraft/mods/x.jar");
            book.setProperty("step.0.sha512",ModScanner.sha512(f));
            Engine.save(manifest,book);
            check(ModActions.undo(p,manifest).done().isEmpty()&&Files.exists(f)&&Files.notExists(p.dir().resolve(name)),"reject "+name);
        }
        Path occupied=put(parked(p),"x.jar",new byte[]{5});
        rejected(()->ModFiles.move(f,occupied));
        check(Files.readAllBytes(occupied)[0]==5&&Files.exists(f),"occupied destination");
        var linked=profile(root,"linked");Files.createDirectories(linked.dir());
        try{Files.createSymbolicLink(parked(linked),mods(p));}
        catch(IOException|UnsupportedOperationException ex){
            if(File.separatorChar!='\\')throw ex;
            var junction=new ProcessBuilder("powershell.exe","-NoProfile","-Command",
                "New-Item -ItemType Junction -Path $env:FIXTURE_LINK -Target $env:FIXTURE_TARGET | Out-Null");
            junction.environment().put("FIXTURE_LINK",parked(linked).toString());
            junction.environment().put("FIXTURE_TARGET",mods(p).toString());
            check(junction.start().waitFor()==0&&Files.exists(parked(linked)),"create fixture junction");
        }
        try{rejected(()->ModActions.inside(linked,"disabled-mods/x.jar"));}
        finally{Files.delete(parked(linked));}
    }
    static void stalePlan(Path root)throws Exception{
        var p=profile(root,"stale");
        byte[] bytes=Arrays.copyOf(mod("lib","1",""),512);
        put(mods(p),"a.jar",bytes);put(mods(p),"b.jar",bytes);
        var action=analyze(p,ctx()).safeActions().getFirst();
        Path f=mods(p).resolve(action.file());var time=Files.getLastModifiedTime(f);
        var old=ModScanner.read(f);
        Files.write(f,Arrays.copyOf(mod("other","2",""),512));Files.setLastModifiedTime(f,time);
        check(ModScanner.read(f).mod().id().equals("other")&&!ModScanner.read(f).sha512().equals(old.sha512()),"same stamp invalidated");
        check(ModManager.apply(p,List.of(action)).done().isEmpty()&&Files.exists(f),"stale action refused");
    }
    static void launcherUndo(Path root)throws Exception{
        var p=profile(root,"ui");
        byte[] bytes=mod("lib","1","");
        put(mods(p),"a.jar",bytes);put(mods(p),"b.jar",bytes);
        var initial=RepairLog.inventory(p);
        var trial=Compatibility.stageRepair(new Engine(root.resolve("ui-engine")),p,root.resolve("ui-stage"),List.of());
        Compatibility.confirm(p,trial,initial,text->Compatibility.showSummary(text,pane->{
            check(text.contains("disabled-mods"),"summary includes cleanup");
            pane.setValue(pane.getOptions()[0]);
        }));
        Modpack.removeTree(trial.dir());
        var reopened=profile(root,"ui");
        javax.swing.SwingUtilities.invokeAndWait(()->Vesper.undoButton(reopened,change->{
            try{Vesper.undoMods(reopened,change);}catch(IOException ex){throw new UncheckedIOException(ex);}
        }).doClick());
        check(initial.equals(RepairLog.inventory(p))&&ModActions.history(p).isEmpty(),"Mods button restores persisted transaction");
    }
    /** A forged repair manifest never reaches configs, worlds or anything outside the profile. */
    static void repairManifestPaths(Path root)throws Exception{
        int n=0;
        for(String path:List.of(".minecraft/config/x.jar",".minecraft/saves/w/level.dat",".minecraft/mods/../saves/x.jar","../other/x.jar","vesper.properties")){
            var p=profile(root,"repair-path-"+n++);
            Path target=p.dir().resolve(path).normalize();
            put(target.getParent(),target.getFileName().toString(),"\7=x\nname=Fixture\nkind=Custom\n".getBytes(StandardCharsets.UTF_8)); // also valid as profile settings
            Path dir=ModActions.undoDir(p),saved=put(dir.resolve("repair-1"),"0.original",new byte[]{9});
            var book=new Properties();
            for(String[] e:new String[][]{{"repair","1"},{"steps","1"},{"complete","true"},{"step.0.path",path},
                {"step.0.old",ModScanner.sha512(saved)},{"step.0.new",ModScanner.sha512(target)}})book.setProperty(e[0],e[1]);
            Path manifest=dir.resolve("repair-1.properties");Engine.save(manifest,book);
            rejected(()->ModActions.undo(p,manifest));
            check(Files.readAllBytes(target)[0]==7,"repair manifest leaves "+path);
        }
    }
    static void link(Path link,Path target)throws Exception{
        try{Files.createSymbolicLink(link,target);}
        catch(IOException|UnsupportedOperationException ex){
            if(File.separatorChar!='\\')throw ex;
            var junction=new ProcessBuilder("powershell.exe","-NoProfile","-Command",
                "New-Item -ItemType Junction -Path $env:FIXTURE_LINK -Target $env:FIXTURE_TARGET | Out-Null");
            junction.environment().put("FIXTURE_LINK",link.toString());
            junction.environment().put("FIXTURE_TARGET",target.toString());
            check(junction.start().waitFor()==0&&Files.exists(link),"create fixture junction");
        }
    }
    /** A link inside or at the profile is refused; Vesper's own folder may sit behind one (moved to another drive). */
    static void linkedFolders(Path root)throws Exception{
        Path real=Files.createDirectories(root.resolve("drive-d")),moved=root.resolve("moved-vesper");
        byte[] m=mod("lib","1","");
        link(moved,real);
        try{
            var p=profile(moved,"player");
            put(mods(p),"a.jar",m);put(mods(p),"b.jar",m);
            var notice=ModManager.auto(new Engine(root.resolve("moved-engine")),p,ModManager.RunPoint.IMPORT);
            check(notice.changed()&&Files.notExists(mods(p).resolve("b.jar")),"clean-up works behind a link: "+notice);
            check(ModActions.undo(p,ModActions.history(p).getFirst().manifest()).done().size()==1&&Files.exists(mods(p).resolve("b.jar")),"so does Undo");
        }finally{Files.delete(moved);}
        Path alias=root.resolve("linked-profile");
        link(alias,real.resolve("player"));
        try{
            var p=profile(root,"linked-profile");
            rejected(()->RepairLog.inventory(p));
            rejected(()->ModActions.apply(p,List.of(park("a.jar")),"test"));
            check(Files.exists(mods(p).resolve("a.jar")),"a linked profile folder is left alone");
        }finally{Files.delete(alias);}
        var q=profile(root,"linked-mods");Files.createDirectories(q.game());
        link(mods(q),real.resolve("player/.minecraft/mods"));
        try{
            rejected(()->RepairLog.inventory(q));
            rejected(()->ModActions.apply(q,List.of(park("a.jar")),"test"));
            check(Files.exists(mods(q).resolve("a.jar")),"a linked mods folder is left alone");
        }finally{Files.delete(mods(q));}
    }
    /** Only Windows refuses to move a jar that is held open. */
    static void lockedRepair(Path root)throws Exception{
        if(File.separatorChar!='\\')return;
        byte[] one={1},two={2};
        var p=profile(root,"locked-update");
        put(mods(p),"0.jar",one);Path f=put(mods(p),"a.jar",one);
        var before=RepairLog.inventory(p);
        var trial=Compatibility.snapshot(p,root.resolve("locked-update-trial"));
        put(mods(trial),"0.jar",two);put(mods(trial),"a.jar",two);
        try(var held=new FileInputStream(f.toFile())){rejected(()->RepairLog.publish(p,trial,before));}
        check(before.equals(RepairLog.inventory(p))&&ModActions.history(p).isEmpty(),"a locked update rolls every step back");
        var changes=RepairLog.publish(p,trial,before);
        try(var held=new FileInputStream(f.toFile())){rejected(changes::undo);}
        check(ModActions.history(p).size()==1,"a locked Undo stays listed");
        changes.undo();
        check(before.equals(RepairLog.inventory(p))&&ModActions.history(p).isEmpty(),"and finishes on retry");

        var q=profile(root,"locked-replace");
        Path jar=put(mods(q),"a.jar",one);
        var initial=RepairLog.inventory(q);
        var fresh=Compatibility.snapshot(q,root.resolve("locked-replace-trial"));
        put(mods(fresh),"a.jar",two);
        // The replacement happens between a refused move and the next attempt (a virus scanner may cause extra refusals).
        var phases=new ArrayList<String>();
        try(var held=new FileInputStream(jar.toFile())){
            rejected(()->RepairLog.apply(q,fresh,initial,(phase,i)->{
                phases.add(phase);
                if(phase.equals("locked")){Files.write(jar,new byte[]{3});held.close();}
            }));
        }
        check(phases.contains("locked")&&!phases.contains("removed"),"the move was refused, then the replaced jar was noticed: "+phases);
        check(Files.exists(jar)&&Files.readAllBytes(jar)[0]==3,"a jar replaced while the repair waits for its lock stays in mods");
    }
    /** Undo only ever puts back bytes that match the digest recorded before the repair. */
    static void tamperedBackups(Path root)throws Exception{
        class Crash extends Error{}
        byte[] one={1},two={2},evil={66};
        for(String backup:List.of("previous","original"))for(String kind:List.of("removed","updated","interrupted")){
            String name="tampered-"+backup+"-"+kind;
            var p=profile(root,name);
            Path jar=put(mods(p),"a.jar",one);
            var initial=RepairLog.inventory(p);
            var trial=Compatibility.snapshot(p,root.resolve(name+"-trial"));
            if(kind.equals("removed"))Files.delete(mods(trial).resolve("a.jar"));
            else put(mods(trial),"a.jar",two);
            if(kind.equals("interrupted"))try{
                RepairLog.apply(p,trial,initial,(phase,i)->{if(phase.equals("removed"))throw new Crash();});
                throw new AssertionError("Expected crash");
            }catch(Crash simulated){}
            else RepairLog.publish(p,trial,initial);
            if(kind.equals("updated"))Files.delete(jar);
            check(Files.notExists(jar),name+": the live jar is absent");
            Path manifest=ModActions.history(p).getFirst().manifest();
            String id=manifest.getFileName().toString().replace(".properties","");
            Path copy=manifest.resolveSibling(id).resolve("0."+backup);
            check(Files.isRegularFile(copy),name+": backup exists");
            Files.write(copy,evil);
            var r=ModActions.undo(p,manifest);
            // An updated jar the player deleted since is left alone; otherwise only a verified original comes back.
            if(backup.equals("previous")&&!kind.equals("updated"))
                check(r.pending().isEmpty()&&Arrays.equals(Files.readAllBytes(jar),one),name+": the verified original is restored: "+r);
            else check(r.pending().size()==1&&Files.notExists(jar),name+": nothing is restored: "+r);
            check(Arrays.equals(Files.readAllBytes(copy),evil),name+": the unverified file stays out of mods");
        }
    }
    /** a.jar updated, b.jar removed (parked), c.jar added, one switch set: 5 steps that cover every kind of change. */
    static final int STEPS=5;
    static Engine.Profile trialFor(Path root,Engine.Profile p)throws Exception{
        put(mods(p),"a.jar",new byte[]{1});put(mods(p),"b.jar",new byte[]{2});put(mods(p),"same.jar",new byte[]{9});
        Files.writeString(Content.stateFile(p),"mods/x.jar=disabled\n");
        Files.writeString(p.dir().resolve("vesper.properties"),"name="+p.name()+"\nkind="+p.kind()+"\n"); // A launch needs both.
        var trial=Compatibility.snapshot(p,root.resolve(p.dir().getFileName()+"-trial"));
        put(mods(trial),"a.jar",new byte[]{11});Files.move(mods(trial).resolve("b.jar"),parked(trial).resolve("b.jar"));
        put(mods(trial),"c.jar",new byte[]{3});
        Files.writeString(Content.stateFile(trial),"mods/x.jar=disabled\nmods/a.jar=disabled\n");
        return trial;
    }
    static void killedRepair(Engine.Profile p,Engine.Profile trial,Map<String,String> before,String phase,int step)throws Exception{
        try{RepairLog.apply(p,trial,before,killAt(phase,step));}
        catch(Killed expected){return;}
        throw new AssertionError("Not interrupted at "+phase+" "+step);
    }
    static RepairLog.Blocked blocked(Engine.Profile p){
        try{RepairLog.recover(p);}catch(RepairLog.Blocked ex){return ex;}
        throw new AssertionError("Expected a blocked launch");
    }
    static void unfinishedRepair(Path root)throws Exception{
        var engine=new Engine(root.resolve("recover-engine"));
        // Killed at every point of every step: the next launch starts from the exact original files.
        int killed=0;
        for(String phase:List.of("recorded","removed","installed"))for(int step=0;step<STEPS;step++){
            String where=phase+"-"+step;
            var p=profile(root,"recover-"+where);
            var trial=trialFor(root,p);var before=RepairLog.inventory(p);
            boolean hit=false;
            try{RepairLog.apply(p,trial,before,killAt(phase,step));}catch(Killed ex){hit=true;}
            // Only steps that replace or remove a file have a "removed" point; the two added files do not.
            if(!hit){check(phase.equals("removed"),"interrupted at "+where);continue;}
            killed++;
            Path part=put(mods(p),".repair-123.part",new byte[]{0});
            Path own=put(mods(p),".repair-mine.part",new byte[]{0});
            var said=new ArrayList<String>();
            engine.prepare(p,said::add);
            check(before.equals(RepairLog.inventory(p)),"original mods and switches at "+where);
            check(said.stream().anyMatch(s->s.contains("interrupted Auto-Fix was undone")),"the player is told at "+where);
            check(Files.notExists(part)&&Files.exists(own),"only Vesper's own unfinished copies are removed at "+where);
            check(ModActions.history(p).isEmpty()&&!RepairLog.recover(p),"a second start has nothing to do at "+where);
        }
        check(killed==13,"5 recorded + 3 removed + 5 installed points, got "+killed);

        // The rollback itself is killed at every point, then the launcher starts again.
        killed=0;
        for(String phase:List.of("withdrawn","restored"))for(int step=0;step<STEPS;step++){
            String where="again-"+phase+"-"+step;
            var p=profile(root,where);
            var trial=trialFor(root,p);var before=RepairLog.inventory(p);
            killedRepair(p,trial,before,"installed",STEPS-1);
            boolean hit=false;
            try{RepairLog.recover(p,killAt(phase,step));}catch(Killed ex){hit=true;}
            check(hit,"rollback interrupted at "+where);killed++;
            check(RepairLog.recover(p)&&before.equals(RepairLog.inventory(p)),"the next start finishes the rollback at "+where);
            check(!RepairLog.recover(p),"and the one after leaves it alone at "+where);
        }
        check(killed==2*STEPS,"every rollback point was hit, got "+killed);

        // Killed before the first record: only private copies exist, the profile is untouched.
        var early=profile(root,"recover-early");put(mods(early),"a.jar",new byte[]{1});
        var untouched=RepairLog.inventory(early);
        put(ModActions.undoDir(early).resolve("repair-5"),"0.original",new byte[]{1});
        check(!RepairLog.recover(early)&&untouched.equals(RepairLog.inventory(early)),"nothing to roll back before the first step");

        // A finished repair stays, also when the launcher died while its summary was on screen.
        var done=profile(root,"recover-finished");
        var finished=trialFor(root,done);
        RepairLog.publish(done,finished,RepairLog.inventory(done));
        for(int start=0;start<2;start++){
            engine.prepare(done,s->{});
            check(RepairLog.inventory(finished).equals(RepairLog.inventory(done)),"a finished repair is never rolled back");
        }
        check(ModActions.history(done).size()==1,"and can still be undone by the player");
    }
    /** Launcher start with two broken profiles: each is handled by itself, and what cannot be undone blocks its launch. */
    static void blockedRecovery(Path root)throws Exception{
        var engine=new Engine(root.resolve("blocked-engine"));
        var good=profile(root,"two-good");var bad=profile(root,"two-bad");var fine=profile(root,"two-fine");
        var goodTrial=trialFor(root,good);var badTrial=trialFor(root,bad);trialFor(root,fine);
        var goodBefore=RepairLog.inventory(good);var badBefore=RepairLog.inventory(bad);var fineBefore=RepairLog.inventory(fine);
        killedRepair(good,goodTrial,goodBefore,"removed",0);
        killedRepair(bad,badTrial,badBefore,"installed",STEPS-1);
        put(mods(bad),"a.jar",new byte[]{77}); // The player's own file now.
        var start=RepairLog.recoverAll(List.of(bad,good,fine));
        check(start.restored().equals(List.of(good.name()))&&start.blocked().size()==1,"two profiles: "+start);
        check(goodBefore.equals(RepairLog.inventory(good))&&fineBefore.equals(RepairLog.inventory(fine)),"the good and the untouched profile are intact");
        check(Files.readAllBytes(mods(bad).resolve("a.jar"))[0]==77,"the player's file is not overwritten");
        String text=start.blocked().getFirst().getMessage();
        check(text.contains(bad.name())&&text.contains(".minecraft/mods/a.jar")&&text.contains("Minecraft will not start"),"clear message: "+text);
        check(start.blocked().getFirst().folder.equals(bad.dir()),"Open folder shows the profile");
        boolean stopped=false;
        try{engine.prepare(bad,s->{});}catch(RepairLog.Blocked ex){stopped=true;}
        check(stopped,"the launch is blocked too");
        check(Vesper.openFolder(blocked(bad),pane->{
            check(Arrays.equals(pane.getOptions(),new String[]{"Open folder","Close"}),"dialog choices");pane.setValue("Open folder");}),"Open folder chosen");
        check(!Vesper.openFolder(blocked(bad),pane->pane.setValue("Close")),"Close chosen");
        Files.delete(mods(bad).resolve("a.jar"));
        check(RepairLog.recover(bad)&&badBefore.equals(RepairLog.inventory(bad)),"unblocked once the changed file is out of the way");

        // A damaged original or record is never replaced by a guess.
        var spoiled=profile(root,"spoiled-original");
        var trial=trialFor(root,spoiled);
        killedRepair(spoiled,trial,RepairLog.inventory(spoiled),"installed",STEPS-1);
        Path manifest=ModActions.history(spoiled).getFirst().manifest();
        var book=Engine.read(manifest);int step=0;
        while(!".minecraft/mods/a.jar".equals(book.getProperty("step."+step+".path")))step++;
        Files.write(manifest.resolveSibling(manifest.getFileName().toString().replace(".properties","")).resolve(step+".original"),new byte[]{66});
        blocked(spoiled);
        check(Files.readAllBytes(mods(spoiled).resolve("a.jar"))[0]==11,"the damaged original is not installed");
        // Half-repaired mods with a damaged step list: nothing is touched, the record stays, and the launch stays blocked.
        for(String damage:List.of("steps=0","steps=-1","step.0.path","step.0.old","step.0.new")){
            var p=profile(root,"spoiled-steps-"+damage.replace('=','-'));
            var stage=trialFor(root,p);var original=RepairLog.inventory(p);
            killedRepair(p,stage,original,"installed",STEPS-1);
            var half=RepairLog.inventory(p);
            Path record=ModActions.history(p).getFirst().manifest();
            byte[] intact=Files.readAllBytes(record);
            var broken=Engine.read(record);
            if(damage.startsWith("steps="))broken.setProperty("steps",damage.substring(6));else broken.remove(damage);
            Engine.save(record,broken);
            byte[] kept=Files.readAllBytes(record);
            for(int again=0;again<2;again++){
                boolean refused=false;
                try{engine.prepare(p,s->{});}catch(RepairLog.Blocked ex){refused=true;}
                check(refused,"launch "+again+" is blocked with "+damage);
                rejected(()->ModActions.undo(p,record));
                check(half.equals(RepairLog.inventory(p)),"no mod is touched with "+damage);
                check(Arrays.equals(kept,Files.readAllBytes(record)),"the record is preserved with "+damage);
            }
            Files.write(record,intact);
            check(RepairLog.recover(p)&&original.equals(RepairLog.inventory(p)),"the originals were kept and still roll back after "+damage);
        }
        int n=0;
        for(String content:List.of("","repair=1\n","repair=1\nsteps=1\ntime=never\n","repair=1\nsteps=x\ntime=2026-12-24T00:00:00Z\n",
                "repair=1\nsteps=0\ntime=2026-12-24T00:00:00Z\n","repair=1\nsteps=-1\ntime=2026-12-24T00:00:00Z\n",
                "repair=1\nsteps=1\ntime=2026-12-24T00:00:00Z\n","repair=\\uZZZZ\n")){
            var p=profile(root,"spoiled-record-"+n++);
            put(mods(p),"a.jar",new byte[]{1});var before=RepairLog.inventory(p);
            put(ModActions.undoDir(p),"repair-1.properties",content.getBytes(StandardCharsets.UTF_8));
            blocked(p);
            check(before.equals(RepairLog.inventory(p)),"a damaged record changes nothing: "+content);
            check(Files.readString(ModActions.undoDir(p).resolve("repair-1.properties")).equals(content),"a damaged record is preserved: "+content);
            Files.move(ModActions.undoDir(p).resolve("repair-1.properties"),p.dir().resolve("kept.properties"));
            check(!RepairLog.recover(p),"moving the record away keeps the mods as they are");
        }

        // Only Windows refuses to move a jar that is held open.
        if(File.separatorChar!='\\')return;
        var locked=profile(root,"locked-rollback");
        var next=trialFor(root,locked);var before=RepairLog.inventory(locked);
        killedRepair(locked,next,before,"installed",STEPS-1);
        try(var held=new FileInputStream(mods(locked).resolve("a.jar").toFile())){
            for(int again=0;again<2;again++)check(blocked(locked).getMessage().contains("still using .minecraft/mods/a.jar"),"a locked file blocks the launch and names the file");
        }
        check(RepairLog.recover(locked)&&before.equals(RepairLog.inventory(locked)),"the next launch finishes the rollback");
    }
    /** A step count that is too low would skip changes and delete their originals: blocked, with and without a checksum. */
    static void lowStepCount(Path root)throws Exception{
        var engine=new Engine(root.resolve("low-steps-engine"));
        for(boolean old:List.of(false,true))for(boolean finished:List.of(false,true)){
            for(int low=1;low<=STEPS;low++){
                String where=(old?"old":"new")+(finished?"-finished-":"-killed-")+low;
                var p=profile(root,"low-steps-"+where);
                var stage=trialFor(root,p);var original=RepairLog.inventory(p);
                if(finished)RepairLog.publish(p,stage,original);else killedRepair(p,stage,original,"installed",STEPS-1);
                Path record=ModActions.history(p).getFirst().manifest();
                var book=Engine.read(record);
                check(book.getProperty("steps").equals(""+STEPS)&&book.containsKey("check"),"a new record has a checksum at "+where);
                if(old)book.remove("check"); // as written before the checksum existed
                Engine.save(record,book);byte[] valid=Files.readAllBytes(record);
                if(low<STEPS){
                    book.setProperty("steps",""+low);Engine.save(record,book);
                    var before=tree(p.dir());
                    rejected(()->ModActions.undo(p,record));
                    if(!finished){
                        blocked(p);boolean refused=false;
                        try{engine.prepare(p,s->{});}catch(RepairLog.Blocked ex){refused=true;}
                        check(refused,"the launch is blocked at "+where);
                    }
                    check(before.equals(tree(p.dir())),"no file is touched at "+where);
                    Files.write(record,valid);
                }
                var result=ModActions.undo(p,record);
                check(result.pending().isEmpty()&&original.equals(RepairLog.inventory(p)),"the valid record still rolls back at "+where+": "+result);
            }
        }
        // Old records stopped at any point have a count below the planned steps. That is valid.
        for(String phase:List.of("recorded","removed","installed"))for(int step=0;step<STEPS;step++){
            var p=profile(root,"old-record-"+phase+"-"+step);
            var stage=trialFor(root,p);var original=RepairLog.inventory(p);
            try{RepairLog.apply(p,stage,original,killAt(phase,step));if(phase.equals("removed"))continue;}catch(Killed expected){}
            Path record=ModActions.history(p).getFirst().manifest();
            var book=Engine.read(record);book.remove("check");Engine.save(record,book);
            check(RepairLog.recover(p)&&original.equals(RepairLog.inventory(p)),"an old record stopped at "+phase+" "+step+" rolls back");
        }
    }
    static Map<String,String> tree(Path dir)throws Exception{
        var out=new TreeMap<String,String>();
        try(var walk=Files.walk(dir)){for(Path f:walk.filter(Files::isRegularFile).toList())out.put(dir.relativize(f).toString(),ModScanner.sha512(f));}
        return out;
    }
    /** Scanner preferences survive staged repair and Undo. */
    static void stagedRepair(Path root)throws Exception{
        var engine=new Engine(root.resolve("repair-engine"));
        var p=profile(root,"staged-repair");
        byte[] old=mod("lib","1.0.0",""),fresh=mod("lib","2.0.0","");
        put(mods(p),"lib-1.jar",old);put(mods(p),"lib-2.jar",fresh);
        ModManager.keep(p,"lib","lib-1.jar");
        var staged=Compatibility.stageRepair(engine,p,root.resolve("repair-stage"),List.of());
        check(Files.isRegularFile(mods(staged).resolve("lib-1.jar"))&&Files.isRegularFile(parked(staged).resolve("lib-2.jar")),"staged repair respects the chosen older copy");
        check(Files.isRegularFile(mods(p).resolve("lib-1.jar"))&&Files.isRegularFile(mods(p).resolve("lib-2.jar"))&&Files.notExists(parked(p).resolve("lib-2.jar")),"staging never changes the real profile");
        var changes=RepairLog.publish(p,staged,RepairLog.inventory(p));
        check(Files.isRegularFile(parked(p).resolve("lib-2.jar"))&&Files.notExists(mods(p).resolve("lib-2.jar")),"confirmed staged changes are published");
        changes.undo();
        check(Arrays.equals(Files.readAllBytes(mods(p).resolve("lib-1.jar")),old)&&Arrays.equals(Files.readAllBytes(mods(p).resolve("lib-2.jar")),fresh),"Undo restores both original jar bytes");
        check(Files.notExists(parked(p).resolve("lib-2.jar"))&&"lib-1.jar".equals(Engine.read(ModManager.choicesFile(p)).getProperty("keep.lib")),"Undo keeps the original mod choice and removes the trial change");
        var explicit=Compatibility.stageRepair(engine,p,root.resolve("repair-explicit"),List.of(mods(p).resolve("lib-1.jar")));
        check(!Content.active(Engine.read(Content.stateFile(explicit)),"lib-1.jar")&&Files.isRegularFile(mods(explicit).resolve("lib-2.jar")),"explicit Keep/Disable choice does not trigger unrelated duplicate resolution");
        check(Content.active(Engine.read(Content.stateFile(p)),"lib-1.jar"),"explicit disable is also isolated");
    }

    static void overlapsAndEngine(Path root)throws Exception{
        var p=profile(root,"overlap");
        put(mods(p),"gnetum.jar",mod("gnetum","4.7.0+1.21.11-fabric",""));
        put(mods(p),"exordium.jar",mod("exordium","2.1.1",""));
        put(mods(p),"c2me.jar",mod("c2me","0.4.0",j("'conflicts':{'dynview':'*'}")));
        put(mods(p),"dynview.jar",mod("dynview","1.0",""));
        put(mods(p),"renderer-fork.jar",mod("rendererfork","1.0",j("'provides':['lithium']")));
        put(mods(p),"lithium.jar",mod("lithium","0.21.4+mc1.21.11",""));
        var c=ctx();
        c.engineModules.add(new ModScanner.EngineModule("hud_cache","HUD cache",Set.of("exordium"),false));
        var plan=analyze(p,c);
        var job=only(plan,"SAME_JOB");
        check(job.label()==ConflictResolver.Label.REDUNDANT&&job.actions().size()==1&&job.actions().getFirst().file().equals("exordium.jar"),"HUD caching: Gnetum preferred:"+dump(plan));
        check(only(plan,"CONFLICTS").label()==ConflictResolver.Label.SUSPECTED,"declared conflicts are suspected");
        var fork=only(plan,"DUPLICATE");
        check(fork.label()==ConflictResolver.Label.SUSPECTED&&fork.reason().contains("provides lithium"),"a fork providing an installed id:"+dump(plan));
        check(only(plan,"ENGINE_MODULE").label()==ConflictResolver.Label.REDUNDANT,"engine module steps aside");
        check(plan.safeActions().isEmpty(),"overlaps never change files by themselves");
        c.presetFiles.add("exordium.jar");
        plan=analyze(p,c);
        check(only(plan,"SAME_JOB").actions().getFirst().file().equals("gnetum.jar"),"the preset's pick wins the same-job group");
        c.presetFiles.clear();
        c.engineModules.set(0,new ModScanner.EngineModule("hud_cache","HUD cache",Set.of("exordium"),true));
        plan=analyze(p,c);
        var forced=only(plan,"ENGINE_MODULE");
        check(forced.label()==ConflictResolver.Label.CONFIRMED&&forced.actions().getFirst().type()==ConflictResolver.ActionType.ENGINE_AUTO,"forced module conflicts");
        // Dismissed suspected findings are hidden; confirmed ones never are.
        var dismissed=new Properties();
        for(var f:plan.findings())dismissed.setProperty("ignore."+f.key(),"1");
        var shown=ModManager.withoutIgnored(plan,dismissed);
        check(shown.findings().size()==1&&shown.findings().getFirst().kind()==ConflictResolver.Kind.ENGINE_MODULE,"only the confirmed finding stays:"+dump(shown));
    }
}
