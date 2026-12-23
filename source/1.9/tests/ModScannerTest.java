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
    static Engine.Profile profile(Path root,String name){return new Engine.Profile(root.resolve(name),"Fixture "+name,"Custom",Engine.MC,"Fabric");}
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
            lithiumAndFabricApi(root);
            sodiumAndVulkan(root);
            missingDependencies(root);
            wrongLoader(root);
            nestedLibraries(root);
            disabledPresetMods(root);
            updatedDependencies(root);
            overlapsAndEngine(root);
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
        ModActions.undo(q,r.manifest());
        check(!Engine.read(Content.stateFile(q)).containsKey("mods/"+PINNED),"undo switches it back on");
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
        check(ModManager.carryPresetOffs(controls,choices,chosen),"a renamed preset file inherits the player's off switch");
        check("disabled".equals(controls.getProperty("mods/sodium-new.jar")),"Sodium stays off after the preset update");
        check(!controls.containsKey("mods/voxy-new.jar"),"Vesper's own preset-off is not carried (the preset decides again)");
        check(!controls.containsKey("mods/lithium-new.jar")&&"lithium-new.jar".equals(choices.getProperty("presetFile.gvQqBUqZ")),"first sighting is only recorded");
        check(!ModManager.carryPresetOffs(controls,choices,chosen),"running again changes nothing");
        controls.remove("mods/sodium-new.jar");
        check(!ModManager.carryPresetOffs(controls,choices,chosen)&&!controls.containsKey("mods/sodium-new.jar"),"turning it back on sticks");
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
