package vesper.engine;
import java.util.*;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;

public final class Modules{
    private Modules(){}
    public static final List<Module> ALL=List.of(
        new Module("cullreuse","Sodium rotation culling cache",Set.of("iris","nvidium","vulkanmod"),false,Optional.empty()),
        new Module("taskbudget","Terrain packet budget",Set.of(),false,Optional.empty()),
        new Module("lightbudget","ScalableLux client light budget",Set.of(),false,Optional.empty()),
        new Module("farbudget","Voxy LOD request budget",Set.of("vulkanmod"),false,Optional.empty()),
        new Module("entityvis","Entity renderer cache",Set.of(),false,Optional.empty()),
        new Module("renderstack","Sodium model MemoryStack fast path",Set.of(),false,Optional.empty())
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
        if(m.id().equals("farbudget")){
            if(!force)return new State(false,"default");
            if(Integer.getInteger("vesper.adaptiveTerrain",0)<=0)return new State(false,"requires distant terrain tuning");
            if(!loaded.test("voxy")||!loaded.test("sodium"))return new State(false,"requires Voxy and Sodium");
        }
        if(force&&m.id().equals("renderstack")&&!loaded.test("sodium"))return new State(false,"requires Sodium");
        if(force&&m.id().equals("lightbudget")&&!loaded.test("scalablelux"))
            return new State(false,"requires ScalableLux");
        if(m.id().equals("cullreuse")){
            if(!force)return new State(false,"default");
            if(!loaded.test("sodium"))return new State(false,"requires Sodium");
        }
        for(String id:m.providedBy())if(loaded.test(id))
            return new State(false,(force?"conflicts with ":"provided by ")+id);
        if(m.id().equals("cullreuse"))return CullReuse.version(FabricLoader.getInstance().getModContainer("sodium")
                .map(mod->mod.getMetadata().getVersion().getFriendlyString()).orElse(""));
        return force?new State(true,how+" on"):new State(m.defaultOn(),"default");
    }
}
