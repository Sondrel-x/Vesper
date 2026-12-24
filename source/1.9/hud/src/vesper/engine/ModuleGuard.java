package vesper.engine;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Modules that failed in this session. A failed module stays off until the next start, its reason goes to the log, to
 * vesper-engine.json and to the settings screen, and the game keeps its normal path. Other modules are not touched,
 * except the ones that need the failed module (REQUIRES). Never writes the person's own choices.
 */
public final class ModuleGuard{
    private ModuleGuard(){}
    /** module -> modules it cannot run without. */
    static final Map<String,List<String>> REQUIRES=Map.of(
        "framepool",List.of("frameclock","uploadbudget","farbudget"),
        "vesperhiz",List.of("vesperterrain"),
        "sodiumbridge",List.of("vkterrain"));
    private static final Map<String,String> FAILED=new ConcurrentHashMap<>();

    public static void fail(String id,String what,Throwable error){fail(id,what+": "+error);}

    /** The first reason is kept: later faults are usually its consequences. Never throws. */
    public static void fail(String id,String reason){
        if(FAILED.putIfAbsent(id,"failed, off for this session: "+reason)!=null)return;
        System.err.println("Vesper engine: "+id+" "+FAILED.get(id));
        stop(id);
    }

    /** Hooks that are already in place fall through to the game's own code from the next call on. */
    private static void stop(String id){
        try{
            switch(id){
                case "regionscan" -> RegionScan.stop();
                case "lightscan" -> LightScan.stop();
                case "entityvis" -> EntityVis.stop();
                case "entityglow" -> EntityGlow.stop();
                case "renderstack" -> RenderStack.stop();
                // taskbudget keeps its own latches (TaskBudget.failure, tripped): its hook class must not load before the game.
                default -> {}
            }
        }catch(RuntimeException|LinkageError e){
            System.err.println("Vesper engine: "+id+" could not be stopped: "+e);
        }
    }

    static boolean failed(String id){return FAILED.containsKey(id);}

    /** Why this module cannot run any more: its own failure, or one of a module it needs. Null if neither. */
    static String reason(String id){
        String own=FAILED.get(id);
        if(own!=null)return own;
        for(String needed:REQUIRES.getOrDefault(id,List.of()))
            if(reason(needed)!=null)return "requires "+needed+", which failed";
        return null;
    }

    static Modules.State apply(String id,Modules.State state){
        if(!state.on())return state;
        String reason=reason(id);
        return reason==null?state:new Modules.State(false,reason);
    }

    /** For the report: a module that was switched on and failed says so, also when its counters gave another reason to be off. */
    static Modules.State apply(String id,Modules.State requested,Modules.State reported){
        String reason=requested.on()?reason(id):null;
        return reason==null?reported:new Modules.State(false,reason);
    }

    static Map<String,Modules.State> apply(Map<String,Modules.State> states){
        Map<String,Modules.State> out=new LinkedHashMap<>();
        states.forEach((id,state)->out.put(id,apply(id,state)));
        return out;
    }

    static void resetForCheck(){FAILED.clear();}
}
