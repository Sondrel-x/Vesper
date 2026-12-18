package vesper.engine;
import java.util.*;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;

public final class Modules{
    private Modules(){}
    // Every module is off by default: defaultOn=false, and "auto" goes through AutoRules, whose rows are all unverified.
    public static final List<Module> ALL=List.of(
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
        new Module("entityglow","Per-pass entity outline check",Set.of(),false,Optional.empty())
    );
    public record State(boolean on,String reason){
        String label(){return on?"on":"off";}
    }
    // Read config/vesper-engine.properties before the startup decisions below are frozen.
    static{EngineConfig.loadStartup(ALL);}
    // Freeze decisions once so the report matches the mixins selected at startup.
    static final Map<String,State> STARTUP=snapshot(ALL,Modules::state);
    static Map<String,State> snapshot(List<Module> modules,java.util.function.Function<Module,State> resolve){
        Map<String,State> states=new LinkedHashMap<>();
        for(Module m:modules)if(states.put(m.id(),resolve.apply(m))!=null)throw new IllegalArgumentException(m.id());
        return Collections.unmodifiableMap(states);
    }
    public static State state(Module m){
        State result=state(m,id->FabricLoader.getInstance().isModLoaded(id));
        if(result.on()&&m.id().equals("uploadbudget")){
            String v=FabricLoader.getInstance().getModContainer("sodium")
                    .map(mod->mod.getMetadata().getVersion().getFriendlyString()).orElse("");
            if(!v.equals("0.8.12")&&!v.startsWith("0.8.12+"))return new State(false,"unsupported Sodium "+v);
        }
        if(result.on()&&m.id().equals("farbudget")){
            String version=FabricLoader.getInstance().getModContainer("voxy")
                    .map(mod->mod.getMetadata().getVersion().getFriendlyString()).orElse("");
            if(!version.equals("0.2.16-beta"))return new State(false,"unsupported Voxy "+version);
        }
        if(result.on()&&m.id().equals("renderstack")){
            String v=FabricLoader.getInstance().getModContainer("sodium")
                    .map(mod->mod.getMetadata().getVersion().getFriendlyString()).orElse("");
            if(!v.startsWith("0.8."))return new State(false,"unsupported Sodium "+v);
        }
        return result;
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
        }
        if(m.id().equals("renderstack")&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        if(m.id().equals("lightbudget")&&!loaded.test("scalablelux"))
            return new State(false,"requires ScalableLux");
        if(m.id().equals("uploadbudget")&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        boolean sodiumGated=m.id().equals("cullreuse")||m.id().equals("regionscan");
        if(sodiumGated&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        for(String id:m.providedBy())if(loaded.test(id))
            return new State(false,(force?"conflicts with ":"provided by ")+id);
        if(sodiumGated){
            State version=CullReuse.version(FabricLoader.getInstance().getModContainer("sodium")
                    .map(mod->mod.getMetadata().getVersion().getFriendlyString()).orElse(""));
            if(!version.on())return version;
        }
        return decision;
    }
}
