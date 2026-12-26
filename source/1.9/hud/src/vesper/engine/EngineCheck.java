package vesper.engine;
import java.util.*;
import com.google.gson.JsonParser;

public final class EngineCheck{
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static void checkVideoSettings(EngineMixinPlugin plugin) throws java.io.IOException {
        vesper.engine.settings.VideoSettingsCheck.main(new String[0]);
        Module video=Modules.module("videosettings").orElseThrow();
        String key="vesper.engine."+video.id(), prefix="vesper.engine.mixin.videosettings.";
        try{
            for(String mode:List.of("auto","off","on")){
                System.setProperty(key,mode);
                for(Set<String> mods:List.of(Set.<String>of(),Set.of("sodium"),Set.of("vulkanmod"),Set.of("sodium","vulkanmod"))){
                    var states=Map.of(video.id(),Modules.state(video,mods::contains));
                    var profiles=Modules.profiles(mods::contains,EngineConfig.current());
                    for(String hook:List.of("ReportMixin","VideoMixin","OptionsMixin"))
                        check(plugin.applies(prefix+hook,states,profiles)==!mode.equals("off"));
                }
            }
            // The live OptionsMixin gate requires Fabric. Test the disabled decision offline.
            check(!plugin.applies(prefix+"OptionsMixin",Map.of()));
        }finally{System.clearProperty(key);}
        checkDefaultProfile(plugin,video,prefix);
        // Settings screen: modules this backend cannot run are explained; the others stay switchable.
        java.util.function.Function<String,Optional<String>> none=id->Optional.empty();
        check(Modules.refusal(video,id->false,none)==null&&Modules.refusal(video,"vulkanmod"::equals,none)==null);
        Module hiz=Modules.module(VesperHizCull.ID).orElseThrow(), stack=Modules.module("renderstack").orElseThrow();
        check(Modules.refusal(hiz,id->false,none)==null);
        check(Modules.refusal(hiz,"vulkanmod"::equals,none).equals("conflicts with vulkanmod"));
        check(Modules.refusal(stack,id->false,none).equals("requires Sodium"));
        check(Modules.refusal(stack,"sodium"::equals,id->Optional.of("0.9.0")).equals("unsupported Sodium 0.9.0"));
        // Stored video choices share the file with the switches and are not reported as unknown keys.
        var shared=EngineConfig.parse(null,List.of("video.backend=vulkanmod","video.ao=off","videosettings=on"),List.of(video.id()));
        check(shared.ignored.isEmpty()&&shared.values.equals(Map.of(video.id(),"on")));
    }
    /**
     * An ordinary profile: no JVM flags, only the config file the engine writes itself. The replacement menu's hooks are
     * selected and choices follow a backend switch, from the first start on; "off" in the file still stops both.
     */
    private static void checkDefaultProfile(EngineMixinPlugin plugin,Module video,String prefix) throws java.io.IOException {
        var game=java.nio.file.Files.createTempDirectory("vesper-default-profile");
        try{
            var config=game.resolve("config");
            var file=config.resolve(EngineConfig.FILE);
            var options=java.nio.file.Files.writeString(game.resolve("options.txt"),"ao:false\n");
            check(System.getProperty("vesper.engine")==null&&System.getProperty("vesper.engine."+video.id())==null);
            // Start 1 creates the file; start 2 reads it back after the switch to VulkanMod.
            start(plugin,video,prefix,game,Set.of(),"created",true);
            check(java.nio.file.Files.readString(file).contains("video.backend=standalone"));
            var vulkan=java.nio.file.Files.writeString(config.resolve("vulkanmod_settings.json"),"{\"ambientOcclusion\":1}");
            start(plugin,video,prefix,game,Set.of("vulkanmod"),"file",true);
            check(JsonParser.parseString(java.nio.file.Files.readString(vulkan)).getAsJsonObject().get("ambientOcclusion").getAsInt()==0);
            check(java.nio.file.Files.readString(file).contains("video.backend=vulkanmod"));
            // Switched off by the person: no hooks, and no file is touched at the next switch.
            String off=java.nio.file.Files.readString(file).replace(video.id()+"=auto",video.id()+"=off");
            java.nio.file.Files.writeString(file,off);
            java.nio.file.Files.writeString(options,"ao:true\n");
            start(plugin,video,prefix,game,Set.of(),"file",false);
            check(java.nio.file.Files.readString(file).equals(off)&&java.nio.file.Files.readString(options).equals("ao:true\n"));
        }finally{
            try(var walk=java.nio.file.Files.walk(game)){
                for(var f:walk.sorted(Comparator.reverseOrder()).toList())java.nio.file.Files.deleteIfExists(f);
            }
        }
    }
    /** One game start as the plugin does it, with the profile folder and mod list given. */
    private static void start(EngineMixinPlugin plugin,Module video,String prefix,java.nio.file.Path game,Set<String> mods,
            String source,boolean on){
        var config=EngineConfig.load(game.resolve("config").resolve(EngineConfig.FILE),Modules.ALL);
        check(config.source.equals(source)&&config.ignored.isEmpty());
        var states=Modules.snapshot(Modules.ALL,m->Modules.state(m,mods::contains,config));
        var profiles=Modules.profiles(mods::contains,config);
        for(String hook:List.of("ReportMixin","VideoMixin","OptionsMixin"))
            check(plugin.applies(prefix+hook,states,profiles)==on);
        // The file the engine wrote itself says "auto" everywhere, so it follows the setup's defaults.
        for(Module m:Modules.ALL)
            check(states.get(m.id()).on()==(m==video?on:mods.contains("vulkanmod")&&EngineOnCheck.VULKANMOD.contains(m.id())));
        EngineMixinPlugin.startVideo(states,()->{
            try{vesper.engine.settings.VideoStore.startup(game,game.resolve("config"),mods::contains);}
            catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
        });
    }
    // These failure paths permanently close static sinks. Give each a fresh JVM.
    static void isolated(String type,String scenario) throws java.io.IOException {
        String exe=java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString();
        Process p=new ProcessBuilder(exe,"-ea","-Djava.awt.headless=true","-cp",System.getProperty("java.class.path"),type,scenario).inheritIO().start();
        try{
            if(p.waitFor()!=0)throw new AssertionError(type+" "+scenario);
        }catch(InterruptedException e){
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new java.io.IOException(e);
        }
    }
    public static void main(String[] args) throws java.io.IOException {
        for(String scenario:List.of("minimized","producer","atlas"))isolated(VkTerrainCheck.class.getName(),scenario);
        isolated(vesper.engine.bridge.SodiumBridgeCheck.class.getName(),"failure");
        isolated(EngineOnCheck.class.getName(),"all");
        Module m=new Module("particles","Particles",Set.of("particle_core"),true,Optional.empty());
        String master="vesper.engine",key=master+"."+m.id();
        Properties original=System.getProperties();
        System.setProperties((Properties)original.clone());
        try{
            EngineConfig.offlineCheck=true;
            System.clearProperty(master);
            System.clearProperty(key);
            // Resolve every registered module against fake loaders in its own check, even if the
            // launching shell has enabled an experiment via JAVA_TOOL_OPTIONS.
            for(Module module:Modules.ALL)System.clearProperty(master+"."+module.id());
            System.clearProperty(master+"."+BackendPlan.KEY);
            check(EngineConfig.current().path==null&&EngineConfig.current().error==null);
            var offlineVideo=EngineReport.json(Map.of("videosettings",new Modules.State(true,"on")))
                    .getAsJsonObject("modules").getAsJsonObject("videosettings");
            check(!offlineVideo.get("engaged").getAsBoolean()&&offlineVideo.get("state").getAsString().equals("off"));
            check(Modules.state(m,id->false).on());
            System.setProperty(key,"auto");
            var provided=Modules.state(m,"particle_core"::equals);
            check(provided.equals(new Modules.State(false,"provided by particle_core")));
            System.setProperty(key,"off");
            check(!Modules.state(m,id->false).on());
            System.setProperty(key,"on");
            var on=Modules.state(m,id->false);
            check(on.equals(new Modules.State(true,"explicit on")));
            check(Modules.state(m,id->!id.equals("vulkanmod")).equals(new Modules.State(false,"conflicts with particle_core")));
            check(Modules.state(m,id->true).equals(new Modules.State(false,AutoRules.BOTH)));
            System.setProperty(master,"off");
            check(!Modules.state(m,id->false).on());

            EngineMixinPlugin plugin=new EngineMixinPlugin();
            plugin.onLoad("vesper.engine.mixin");
            check(!plugin.shouldApplyMixin("Target","vesper.engine.mixin.unknown.Test"));
            check(!plugin.shouldApplyMixin("Target","vesper.engine.mixin.lightbudget.LightQueueMixin"));
            String mixin="vesper.engine.mixin.particles.sub.Test";
            check(plugin.applies(mixin,Map.of(m.id(),on)));
            check(!plugin.applies(mixin,Map.of(m.id(),provided)));
            check(EngineReport.json(Map.of(m.id(),provided)).equals(JsonParser.parseString("""
                {"modules":{"particles":{"state":"off","reason":"provided by particle_core"}}}
                """)));
            check(EngineReport.json(Map.of()).equals(JsonParser.parseString("{\"modules\":{}}")));

            System.clearProperty(master);
            // Without a supported setup (neither renderer mod, or both) only the settings screen is on. The two setups: EngineOnCheck.
            for(Module module:Modules.ALL){
                boolean video=module.id().equals("videosettings");
                check(Modules.state(module,id->true).on()==video&&Modules.state(module,id->false).on()==video);
            }
            Module task=Modules.ALL.stream().filter(module->module.id().equals("taskbudget")).findFirst().orElseThrow();
            String taskMixin="vesper.engine.mixin.taskbudget.PacketApplyBatcherMixin";
            // The plugin follows the decisions frozen at class load (before the properties above were cleared).
            check(plugin.shouldApplyMixin("net.minecraft.class_11980",taskMixin)==Modules.STARTUP.get("taskbudget").on());
            for(String mode:List.of("auto","off","on")){
                System.setProperty(master+".taskbudget",mode);
                var state=Modules.state(task,id->false);
                check(plugin.applies(taskMixin,Map.of(task.id(),state))==mode.equals("on"));
            }
            System.clearProperty(master+".taskbudget");
            // One check per module; every registered module must have one here.
            ThreadPlanCheck.main(args);
            var pending=EngineReport.json(Map.of(ThreadPlan.ID,on))
                    .getAsJsonObject("modules").getAsJsonObject(ThreadPlan.ID);
            check(!pending.get("engaged").getAsBoolean()&&pending.get("state").getAsString().equals("off"));
            AutoRulesCheck.run();
            checkVideoSettings(plugin);
            TaskBudgetCheck.run();
            CullReuseCheck.run(plugin);
            RegionScanCheck.main(args);
            LightBudgetCheck.run(plugin);
            LightScanCheck.run();
            FarBudgetCheck.run(plugin);
            EntityVisCheck.run();
            EntityGlowCheck.run(plugin);
            FrameClockCheck.run(plugin);
            UploadBudgetCheck.run(plugin);
            TerrainArenaCheck.run();
            LatencyProbeCheck.run();
            EngineConfigCheck.run();
            ProfileCheck.run(plugin);
            AdapterCheck.run();
            ParticleWriteCheck.main(args);
            check(new EngineMixinPlugin().getMixins().isEmpty());
            check(new EngineMixinPlugin(Map.of("particlewrite",on)).getMixins()
                    .equals(List.of("particlewrite.BillboardMixin")));
            Module writer=Modules.module("particlewrite").orElseThrow();
            System.setProperty("vesper.engine.particlewrite","on");
            try{
                check(Modules.state(writer,id->false).on());
                for(String conflict:Set.of("immediatelyfast","particle_core","particlecore","iris","sodium",
                        "vulkanmod","nvidium","optifabric","canvas"))
                    check(!Modules.state(writer,conflict::equals).on());
            }finally{System.clearProperty("vesper.engine.particlewrite");}
            for(String missing:List.of("frameclock","uploadbudget","farbudget","")){
                var pool=Modules.snapshot(Modules.ALL,candidate->candidate.id().equals(missing)?new Modules.State(false,"off"):on)
                        .get("framepool");
                check(pool.on()==missing.isEmpty());
                if(!pool.on())check(pool.reason().equals("requires "+missing));
            }
            VkVisibilityCheck.run(plugin);
            Module terrain=Modules.module("terrainbatch").orElseThrow();
            System.setProperty(master+".terrainbatch","on");
            check(Modules.state(terrain,id->false).on());
            for(String mod:List.of("sodium","vulkanmod","iris","nvidium"))
                check(Modules.state(terrain,mod::equals).equals(new Modules.State(false,"conflicts with "+mod)));
            System.setProperty(master,"off");
            check(!Modules.state(terrain,id->false).on());
            System.clearProperty(master);
            System.clearProperty(master+".terrainbatch");
            TerrainBatchCheck.run();
            VesperTerrainCheck.run(plugin);
            VesperTerrainMdiCheck.run();
            VesperHizCheck.run(plugin);
            // terraincontract: off by default, auto stays off, forced on only in standalone, refused with any renderer mod.
            Module contract=Modules.module(vesper.engine.bridge.TerrainBridge.ID).orElseThrow();
            check(!Modules.state(contract,id->false).on());
            System.setProperty(master+"."+contract.id(),"auto");
            check(!Modules.state(contract,id->false).on());
            System.setProperty(master+"."+contract.id(),"on");
            check(Modules.state(contract,id->false).on());
            for(String mod:VesperTerrainPlan.CONFLICTS)
                check(Modules.state(contract,mod::equals).equals(new Modules.State(false,"conflicts with "+mod)));
            System.clearProperty(master+"."+contract.id());
            for(String cm:List.of("vesper.engine.mixin.terraincontract.UploadMixin","vesper.engine.mixin.terraincontract.FrameMixin",
                    "vesper.engine.mixin.terraincontract.DrawMixin")){
                check(plugin.applies(cm,Map.of(contract.id(),new Modules.State(true,"explicit on"))));
                check(!plugin.applies(cm,Map.of(contract.id(),new Modules.State(false,"explicit off"))));
            }
            check(EngineReport.json(Map.of(contract.id(),new Modules.State(false,"explicit off")))
                    .getAsJsonObject("modules").getAsJsonObject(contract.id()).get("state").getAsString().equals("off"));
            vesper.engine.bridge.TerrainContractCheck.run();
            VkProbeCheck.run(plugin);
            VkDeviceCheck.run(plugin);
            VkTerrainCheck.run(plugin);
            VkGpuCheck.run(plugin);
            VkGameCheck.run(plugin);
            RecoveryCheck.run();
            BackendCheck.run(plugin);
            vesper.engine.bridge.SodiumBridgeCheck.run();
            EntityOcclusionCheck.run(plugin);
            check(Modules.ALL.stream().map(Module::id).toList().equals(List.of(
                    "videosettings","threadplan","regionscan","cullreuse","taskbudget","lightscan","lightbudget","farbudget",
                    "entityvis","renderstack","frameclock","uploadbudget","latencyprobe","entityglow","framepool","particlewrite","vkvisibilityprobe",
                    "terrainbatch","vesperterrain","vesperhiz","terraincontract","vkprobe","vkdevice","vkterrain","sodiumbridge","vkgpu","vkgame","environment","entityocclusion")));
            // Last because a successful start installs a process-wide plan.
            checkNoC2meMixin();
            checkThreadPlan(plugin);
        }finally{EngineConfig.offlineCheck=false;System.setProperties(original);}
        System.out.println("Vesper engine modules verified.");
    }
    /**
     * Mixin checks "target already loaded" while preparing the config, before shouldApplyMixin: a mixin on a class C2ME
     * loads early crashes the game whatever the module switch says, so none may be listed.
     */
    private static void checkNoC2meMixin() throws java.io.IOException {
        try(var in=EngineCheck.class.getResourceAsStream("/vesper-engine.mixins.json")){
            check(in!=null);
            String config=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            check(config.contains("threadplan.SodiumMixin")&&!config.contains("C2ME"));
        }
    }
    private static void checkThreadPlan(EngineMixinPlugin plugin){
        String prefix="vesper.engine.mixin.threadplan.";
        var enabled=Map.of(ThreadPlan.ID,new Modules.State(true,"on"));
        var disabled=Map.of(ThreadPlan.ID,new Modules.State(false,"off"));
        for(String hook:List.of("SodiumMixin","VoxyMixin")){
            check(plugin.applies(prefix+hook,enabled));
            check(!plugin.applies(prefix+hook,disabled));
            check(!plugin.shouldApplyMixin("Target",prefix+hook));
        }
        var pins=Map.of("sodium","0.8.12+mc1.21.11","c2me-base","0.4.0-alpha.0.28+1.21.11",
                "voxy","0.2.16-beta");
        for(String pool:pins.keySet())
            check(!ThreadPlan.start(id->id.equals(pool)?pins.get(id):pins.get(id)+"-other"));
        check(ThreadPlan.start(pins::get,()->6));
        check(ThreadPlan.supports(prefix+"SodiumMixin"));
        check(!ThreadPlan.supports(prefix+"C2MEMixin"));
        check(ThreadPlan.supports(prefix+"VoxyMixin"));
        check(!ThreadPlan.supports(prefix+"UnknownMixin"));
    }
}
