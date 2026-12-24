package vesper.engine;
import java.util.*;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;
import vesper.engine.bridge.TerrainBridge;

public final class Modules{
    private Modules(){}
    // Every module is off by default: defaultOn=false, and "auto" goes through AutoRules, whose rows are all unverified.
    public static final List<Module> ALL=List.of(
        new Module("videosettings","Video settings",Set.of(),false,Optional.empty()),
        new Module(ThreadPlan.ID,"Shared terrain worker limits",Set.of(),false,Optional.empty()),
        new Module("regionscan","Sodium region and section cache checks",Set.of(),false,Optional.empty()),
        new Module("cullreuse","Sodium rotation culling cache",Set.of("iris","nvidium","vulkanmod"),false,Optional.empty()),
        new Module("taskbudget","Terrain packet budget",Set.of(),false,Optional.empty()),
        new Module("lightscan","Sparse light section scan",Set.of(),false,Optional.empty()),
        new Module("lightbudget","ScalableLux client light budget",Set.of(),false,Optional.empty()),
        new Module("farbudget","Voxy LOD request budget",Set.of("vulkanmod"),false,Optional.empty()),
        new Module("entityvis","Entity renderer cache",Set.of(),false,Optional.empty()),
        new Module("renderstack","Sodium model MemoryStack fast path",Set.of(),false,Optional.empty()),
        new Module("frameclock","Shared frame clock (observe only)",Set.of(),false,Optional.empty()),
        new Module("uploadbudget","Sodium completed upload budget",Set.of("vulkanmod","nvidium"),false,Optional.empty()),
        new Module("latencyprobe","Input and packet latency (observe only)",Set.of(),false,Optional.empty()),
        new Module("entityglow","Per-pass entity outline check",Set.of(),false,Optional.empty()),
        new Module("framepool","Shared terrain work budget",Set.of("vulkanmod","nvidium"),false,Optional.empty()),
        new Module("particlewrite","Vanilla billboard vertex writes",Set.of("immediatelyfast","particle_core","particlecore","iris","sodium","vulkanmod","nvidium","optifabric","canvas"),false,Optional.empty()),
        new Module(VkVisibilityProbe.ID,"VulkanMod section visibility (observe only)",Set.of(),false,Optional.empty()),
        new Module("terrainbatch","Solid terrain buffer runs (observe only)",Set.of("sodium","vulkanmod","iris","nvidium"),false,Optional.empty()),
        new Module(VesperTerrainPlan.ID,"Vesper solid terrain draw path (standalone)",VesperTerrainPlan.CONFLICTS,false,Optional.empty()),
        new Module(VesperHizCull.ID,"Hierarchical-Z region occlusion on the Vesper terrain path (standalone)",VesperHizCull.CONFLICTS,false,Optional.empty()),
        new Module(TerrainBridge.ID,"Terrain contract and offscreen Vulkan mesh replay (standalone)",VesperTerrainPlan.CONFLICTS,false,Optional.empty()),
        new Module(VkProbe.ID,"Vulkan GPU probe before window creation (observe only)",Set.of(),false,Optional.empty()),
        new Module(Environment.ID,"Environment profile overrides (startup record)",Set.of(),false,Optional.empty()),
        EntityOcclusion.MODULE
    );
    public record State(boolean on,String reason){
        String label(){return on?"on":"off";}
    }
    // Read config/vesper-engine.properties before the startup decisions below are frozen.
    static{EngineConfig.loadStartup(ALL);}
    // Startup environment record (profile, FPS Boost overlay, adapters); before STARTUP so both agree.
    static final Environment ENVIRONMENT=EngineConfig.offlineCheck?Environment.failed("offline check"):
            Environment.startup(environmentOn(Modules::state));
    // Freeze decisions once so the report matches the mixins selected at startup.
    static final Map<String,State> STARTUP=snapshot(ALL,EngineConfig.offlineCheck?
            m->state(m,id->false):Modules::state);
    static Map<String,State> snapshot(List<Module> modules,java.util.function.Function<Module,State> resolve){
        Map<String,State> states=new LinkedHashMap<>();
        for(Module m:modules)if(states.put(m.id(),resolve.apply(m))!=null)throw new IllegalArgumentException(m.id());
        if(states.containsKey("framepool")&&states.get("framepool").on()){
            for(String id:List.of("frameclock","uploadbudget","farbudget")){
                State dependency=states.get(id);
                if(dependency==null||!dependency.on()){
                    states.put("framepool",new State(false,"requires "+id));
                    break;
                }
            }
        }
        return Collections.unmodifiableMap(states);
    }
    static Optional<Module> module(String id){return ALL.stream().filter(m->m.id().equals(id)).findFirst();}
    private static boolean environmentOn(java.util.function.Function<Module,State> resolve){
        try{
            return module(Environment.ID).map(resolve).map(State::on).orElse(false);
        }catch(RuntimeException|LinkageError e){
            return false;
        }
    }
    /** The game's decision: rules below, then each module's version adapters (before any mixin is selected). */
    public static State state(Module m){
        State result=state(m,id->FabricLoader.getInstance().isModLoaded(id));
        if(result.on()&&m.id().equals(ThreadPlan.ID)
                &&!ThreadPlan.start(id->Environment.installedVersion(id).orElse("")))
            return new State(false,"requires two supported terrain worker pools");
        if(result.on()&&(m.id().equals("terrainbatch")||m.id().equals("particlewrite"))&&!Environment.installedVersion("minecraft").orElse("").equals("1.21.11"))
            return new State(false,"requires Minecraft 1.21.11");
        if(result.on()&&m.id().equals(VesperTerrainPlan.ID)&&!Environment.installedVersion("minecraft").orElse("").equals("1.21.11"))
            return new State(false,"requires Minecraft 1.21.11");
        if(result.on()&&m.id().equals(VesperHizCull.ID)&&!Environment.installedVersion("minecraft").orElse("").equals("1.21.11"))
            return new State(false,"requires Minecraft 1.21.11");
        if(result.on()&&m.id().equals(TerrainBridge.ID)&&!Environment.installedVersion("minecraft").orElse("").equals("1.21.11"))
            return new State(false,"requires Minecraft 1.21.11");
        // entityocclusion's EntityRenderer @Shadow members are 1.21.11 intermediary names: a mismatch would fail mixin apply.
        if(result.on()&&m.id().equals(EntityOcclusion.ID)&&!Environment.installedVersion("minecraft").orElse("").equals("1.21.11"))
            return new State(false,"requires Minecraft 1.21.11");
        if(result.on()&&m.id().equals("uploadbudget")){
            // Hooks target Sodium 0.8.12's RenderSectionManager; any other build stays off.
            String v=Environment.installedVersion("sodium").orElse("");
            if(!v.equals("0.8.12")&&!v.startsWith("0.8.12+"))return new State(false,"unsupported Sodium "+v);
        }
        return Environment.adapt(m.id(),result,Environment::installedVersion);
    }
    static State state(Module m,Predicate<String> loaded){return state(m,loaded,EngineConfig.current());}
    static State state(Module m,Predicate<String> loaded,EngineConfig config){
        var master=config.choice(EngineConfig.MASTER);
        if(master.value().equals("off"))return new State(false,master.fromFile()?"engine disabled in config":"engine disabled");
        var choice=config.choice(m.id());
        String mode=choice.value(),how=choice.fromFile()?"config":"explicit";
        if(mode.equals("off"))return new State(false,how+" off");
        boolean force=mode.equals("on");
        State decision=force?new State(true,how+" on"):AutoRules.decide(m,loaded);
        if(!decision.on())return decision;
        if(m.id().equals("farbudget")){
            if(Integer.getInteger("vesper.adaptiveTerrain",0)<=0)return new State(false,"requires distant terrain tuning");
            if(!loaded.test("voxy")||!loaded.test("sodium"))return new State(false,"requires Voxy and Sodium");
            // Voxy's request budget does not describe what is drawn when Distant Horizons also draws far terrain.
            if(ProviderPolicy.multipleLods(loaded))return new State(false,"multiple LOD providers (voxy and distanthorizons)");
        }
        if(m.id().equals("renderstack")&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        if(m.id().equals("lightbudget")&&!loaded.test("scalablelux"))
            return new State(false,"requires ScalableLux");
        if(m.id().equals("uploadbudget")&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        boolean sodiumGated=m.id().equals("cullreuse")||m.id().equals("regionscan");
        if(sodiumGated&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        for(String id:m.providedBy())if(loaded.test(id))
            return new State(false,(force?"conflicts with ":"provided by ")+id);
        if(m.id().equals("terrainbatch")&&!profiles(loaded,config).effective().equals(Set.of(Environment.Profile.STANDALONE)))
            return new State(false,"requires standalone terrain");
        // vesperterrain replaces vanilla's solid section submission: plain vanilla renderer only.
        if(m.id().equals(VesperTerrainPlan.ID)&&!profiles(loaded,config).effective().equals(Set.of(Environment.Profile.STANDALONE)))
            return new State(false,"requires standalone terrain");
        // vesperhiz culls through vesperterrain's region visibility callback: standalone, and only with vesperterrain on.
        if(m.id().equals(VesperHizCull.ID)&&!profiles(loaded,config).effective().equals(Set.of(Environment.Profile.STANDALONE)))
            return new State(false,"requires standalone terrain");
        if(m.id().equals(VesperHizCull.ID)&&!state(module(VesperTerrainPlan.ID).orElseThrow(),loaded,config).on())
            return new State(false,"requires vesperterrain");
        // terraincontract publishes the M16 path's meshes: same profile as vesperterrain.
        if(m.id().equals(TerrainBridge.ID)&&!profiles(loaded,config).effective().equals(Set.of(Environment.Profile.STANDALONE)))
            return new State(false,"requires standalone terrain");
        // vkvisibilityprobe observes VulkanMod's own renderer: plain VulkanMod profile only, refused under Sodium.
        if(Environment.VULKANMOD_ONLY.contains(m.id())){
            State only=Environment.vulkanModOnly(m.id(),loaded,profiles(loaded,config));
            if(only!=null)return only;
        }
        // Sodium render-path hooks are off when VulkanMod draws (VulkanMod, Both, Bridge profiles), even if forced on.
        if(Environment.MODULE_EXCLUSIONS.containsKey(m.id())){
            State excluded=Environment.exclusion(m.id(),profiles(loaded,config));
            if(excluded!=null)return excluded;
        }
        if(sodiumGated){
            State version=CullReuse.version(FabricLoader.getInstance().getModContainer("sodium")
                    .map(mod->mod.getMetadata().getVersion().getFriendlyString()).orElse(""));
            if(!version.on())return version;
        }
        return decision;
    }
    /** Detected profile, plus the user's environment.profile override only while the environment module is on. */
    static Environment.Profiles profiles(Predicate<String> loaded,EngineConfig config){
        // The environment module has no exclusions of its own, so this never recurses.
        return Environment.profiles(loaded,config,environmentOn(m->state(m,loaded,config)));
    }
}
