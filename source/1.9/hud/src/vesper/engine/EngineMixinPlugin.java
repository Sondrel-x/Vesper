package vesper.engine;
import java.util.*;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

public final class EngineMixinPlugin implements IMixinConfigPlugin{
    private static final String PREFIX="vesper.engine.mixin.";
    private Map<String,Modules.State> states=Map.of();
    private Environment.Profiles profiles=null;
    private final Set<String> warned=new HashSet<>();
    @Override public void onLoad(String pkg){
        states=Modules.STARTUP;
        profiles=Modules.ENVIRONMENT.profiles;
    }
    // Skip injection entirely to avoid CallbackInfo allocation in disabled hot paths.
    @Override public boolean shouldApplyMixin(String target,String name){
        return select(target,name,states,profiles,VulkanFix.STARTUP);
    }
    static boolean sodiumTarget(String target,Environment.Profiles profiles){
        return target.startsWith("net.caffeinemc.mods.sodium.") &&
                (profiles==null || profiles.failure()!=null || profiles.detected()!=Environment.Profile.SODIUM
                        || profiles.any(Environment.NOT_SODIUM_RENDER));
    }
    boolean select(String target,String name,Map<String,Modules.State> decisions,
                   Environment.Profiles environment,VulkanFix audit){
        // Gate by actual target before package rules, including future optional Sodium hooks.
        if(sodiumTarget(target,environment)){
            var state=decisions.get("vulkanfix");
            if(state!=null&&state.on())audit.skipped(name);
            return false;
        }
        return applies(name,decisions,environment);
    }
    /** Module decision only (no per-mixin environment exclusions). */
    boolean applies(String name,Map<String,Modules.State> decisions){
        return applies(name,decisions,null);
    }
    /** Module decision, then the environment's per-mixin exclusions (e.g. frameclock's Sodium upload hook under VulkanMod). */
    boolean applies(String name,Map<String,Modules.State> decisions,Environment.Profiles environment){
        if(!module(name,decisions))return false;
        if(environment!=null&&Environment.excludesMixin(name,environment)){
            if(warned.add(name))System.out.println("Vesper engine: skipping "+name+" ("
                    +environment.why(Environment.MIXIN_EXCLUSIONS.get(name),"hook")+")");
            return false;
        }
        return true;
    }
    private boolean module(String name,Map<String,Modules.State> decisions){
        int end=name.indexOf('.',PREFIX.length());
        if(name.startsWith(PREFIX)&&end>PREFIX.length()&&end<name.length()-1){
            // uploadbudget reads the shared frame stamp, so it needs frameclock's frame hook even with frameclock off.
            if(name.equals(PREFIX+"frameclock.FrameMixin")&&decisions.containsKey("uploadbudget")
                    &&decisions.get("uploadbudget").on())return true;
            Modules.State state=decisions.get(name.substring(PREFIX.length(),end));
            if(state!=null)return state.on();
        }
        String pkg=name.substring(0,Math.max(0,name.lastIndexOf('.')));
        if(warned.add(pkg))System.err.println("Vesper engine: skipping unknown mixin package "+pkg);
        return false;
    }
    @Override public String getRefMapperConfig(){return null;}
    @Override public void acceptTargets(Set<String> mine,Set<String> others){}
    @Override public List<String> getMixins(){return null;}
    @Override public void preApply(String t,ClassNode c,String n,IMixinInfo i){}
    @Override public void postApply(String t,ClassNode c,String n,IMixinInfo i){}
}
