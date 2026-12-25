package vesper.engine;

import java.io.IOException;
import java.util.*;

/**
 * What the hooks of the default-on modules (and of taskbudget) need in the game's and Sodium's class files. Read before any engine mixin is
 * selected; no class is loaded. A module whose target class, method, field or call is gone is off for the session, so
 * its mixins are never offered to Mixin at all. Calls are looked up in the whole class, not per method: if only the call
 * site moved, the (optional) injection does not land and the module reports that its hook never ran.
 */
final class HookTargets{
    private HookTargets(){}

    /** method "" means the class only. desc null means any. calls: names that must occur in the class (owner, name, desc). */
    record Need(String owner,String method,String desc,boolean isStatic,Map<String,String> fields,List<String> calls){}
    private static Need method(String owner,String method,String desc,String... calls){
        return new Need(owner,method,desc,false,Map.of(),List.of(calls));
    }
    interface Reader{byte[] read(String owner) throws IOException;}

    private static final String MC="net.minecraft.", SODIUM="net.caffeinemc.mods.sodium.client.";
    /** Every module that AutoRules switches on needs a row here (EngineOnCheck). */
    static final Map<String,List<Need>> NEEDS=Map.of(
        "videosettings",List.of(
            method(MC+"class_310","method_1507","(Lnet/minecraft/class_437;)V"),
            method(MC+"class_429","method_48640","()V")),
        "taskbudget",List.of(
            method(MC+"class_11980","method_74449","()V","java/util/Queue","isEmpty","()Z")),
        "lightscan",List.of(
            method(MC+"class_634","method_2870","(IILnet/minecraft/class_3568;Lnet/minecraft/class_1944;Ljava/util/BitSet;Ljava/util/BitSet;Ljava/util/Iterator;Z)V")),
        "entityvis",List.of(
            new Need(MC+"class_898","method_3953","(Lnet/minecraft/class_1297;)Lnet/minecraft/class_897;",false,
                    Map.of("field_4696","Ljava/util/Map;"),List.of()),
            method(MC+"class_1297","",null)),
        "entityglow",List.of(
            method(MC+"class_310","method_27022","(Lnet/minecraft/class_1297;)Z"),
            method(MC+"class_310","method_1523","(Z)V"),
            method(MC+"class_757","method_3188","(Lnet/minecraft/class_9779;)V"),
            method(MC+"class_1297","",null)),
        "regionscan",List.of(
            method(SODIUM+"world.cloned.ClonedChunkSectionCache","cleanup","()V",
                    "it/unimi/dsi/fastutil/objects/ReferenceCollection","removeIf","(Ljava/util/function/Predicate;)Z")),
        "renderstack",List.of(
            new Need(SODIUM+"render.immediate.model.EntityRenderer","renderCuboid",null,true,Map.of(),
                    List.of("org/lwjgl/system/MemoryStack","stackPush","()Lorg/lwjgl/system/MemoryStack;"))));

    /** Why the module's hooks do not fit, or null when they do (or when the module has no row). Never throws. */
    static String problem(String id,Reader reader){
        for(Need need:NEEDS.getOrDefault(id,List.of())){
            try{
                byte[] bytes=reader.read(need.owner());
                if(bytes==null)return need.owner()+" not found";
                String problem=problem(need,VkVisibilityTarget.parse(bytes),VkVisibilityTarget.constants(bytes));
                if(problem!=null)return need.owner()+" "+problem;
            }catch(IOException|RuntimeException|LinkageError e){
                return need.owner()+" unreadable: "+e;
            }
        }
        return null;
    }

    private static String problem(Need need,VkVisibilityTarget.Shape shape,Set<String> constants){
        if(!need.method().isEmpty()&&shape.methods().stream().noneMatch(m->m.name().equals(need.method())
                &&(need.desc()==null||need.desc().equals(m.desc()))&&m.isStatic()==need.isStatic()))
            return "has no matching method "+need.method()+(need.desc()==null?"":need.desc());
        for(var field:need.fields().entrySet())
            if(shape.fields().stream().noneMatch(f->f.name().equals(field.getKey())&&f.desc().equals(field.getValue())&&!f.isStatic()))
                return "has no matching field "+field.getKey();
        for(String call:need.calls())if(!constants.contains(call))return "no longer uses "+call;
        return null;
    }

    /** Startup decisions minus the modules whose hooks do not fit this game. */
    static Map<String,Modules.State> ready(Map<String,Modules.State> decisions,Reader reader){
        decisions.forEach((id,state)->{
            if(!state.on())return;
            String problem=problem(id,reader);
            if(problem!=null)ModuleGuard.fail(id,"hook target changed: "+problem);
        });
        return ModuleGuard.apply(decisions);
    }
}
