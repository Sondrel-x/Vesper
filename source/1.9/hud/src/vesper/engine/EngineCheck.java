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
                        check(plugin.applies(prefix+hook,states,profiles)==mode.equals("on"));
                }
            }
            // The live OptionsMixin gate requires Fabric. Test the disabled decision offline.
            check(!plugin.applies(prefix+"OptionsMixin",Map.of()));
        }finally{System.clearProperty(key);}
    }
    public static void main(String[] args) throws java.io.IOException {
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
            check(Modules.state(m,id->true).equals(new Modules.State(false,"conflicts with particle_core")));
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
            // Integration build: every registered module is off by default, under "auto" and with no property set.
            for(Module module:Modules.ALL){
                check(!module.defaultOn());
                check(!Modules.state(module,id->true).on()&&!Modules.state(module,id->false).on());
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
            EntityOcclusionCheck.run(plugin);
            check(Modules.ALL.stream().map(Module::id).toList().equals(List.of(
                    "videosettings","threadplan","regionscan","cullreuse","taskbudget","lightscan","lightbudget","farbudget",
                    "entityvis","renderstack","frameclock","uploadbudget","latencyprobe","entityglow","framepool","particlewrite","vkvisibilityprobe",
                    "terrainbatch","vesperterrain","vesperhiz","terraincontract","vkprobe","environment","entityocclusion")));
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
