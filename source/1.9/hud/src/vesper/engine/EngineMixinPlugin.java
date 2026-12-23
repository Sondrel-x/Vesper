package vesper.engine;
import java.util.*;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.*;

public final class EngineMixinPlugin implements IMixinConfigPlugin{
    private static final String PREFIX="vesper.engine.mixin.";
    private Map<String,Modules.State> states=Map.of();
    private Environment.Profiles profiles=null;
    private final Set<String> warned=new HashSet<>();
    @Override public void onLoad(String pkg){
        states=Modules.STARTUP;
        profiles=Modules.ENVIRONMENT.profiles;
        // terraincontract: the single on-screen terrain submitter is claimed from the frozen decisions (pure Java).
        vesper.engine.bridge.TerrainBridge.startup(states);
    }
    // Skip injection entirely to avoid CallbackInfo allocation in disabled hot paths.
    @Override public boolean shouldApplyMixin(String target,String name){
        if(name.equals(PREFIX+"videosettings.OptionsMixin")&&!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium"))return false;
        if(name.startsWith(PREFIX+"threadplan.")&&!ThreadPlan.supports(name))return false;
        // vkvisibilityprobe: read VulkanMod's SectionGraph class file first; skip the hook if update is not one void instance method.
        if(name.equals(VkVisibilityProbe.GRAPH_MIXIN)&&applies(name,states,profiles)&&!VkVisibilityTarget.ready(target,name))return false;
        return applies(name,states,profiles);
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
    @Override public void postApply(String t,ClassNode c,String n,IMixinInfo i){
        // vesperterrain: the translucent path needs the (require=0) resort injection; verify it really landed.
        if(RESORT_MIXIN.equals(n)&&c!=null)VesperTerrainPlan.resortHookInstalled=resortHookIn(c);
        // vesperhiz: its guard hooks are require=0 too; without all of them it refuses to cull.
        if(c!=null&&n!=null&&n.startsWith(PREFIX+"vesperhiz.")){
            try{
                for(MethodNode m:c.methods){
                    if(m.instructions==null)continue;
                    List<String> owners=new ArrayList<>(), names=new ArrayList<>();
                    for(AbstractInsnNode insn:m.instructions){
                        if(insn instanceof MethodInsnNode call){owners.add(call.owner);names.add(call.name);}
                    }
                    VesperHizCull.recordHooks(c.name,m.name,owners,names,HIZ_HOOKS);
                }
            }
            catch(RuntimeException|LinkageError e){System.err.println("Vesper engine: vesperhiz hook check failed: "+e);}
        }
    }
    /** Compile-time constants: naming them here does not load VesperHiz. */
    static final List<String> HIZ_HOOKS=List.of(VesperHiz.CHANGE_HANDLER,VesperHiz.WORLD_HANDLER,VesperHiz.RELOAD_HANDLER,
            VesperHiz.UNLOAD_HANDLER,VesperHiz.CHUNK_DATA_HANDLER,VesperHiz.DISTANCE_HANDLER);
    static final String RESORT_MIXIN=PREFIX+"vesperterrain.UploadMixin";
    /** Reads only the transformed target's bytecode (no Minecraft class is loaded here). */
    private static boolean resortHookIn(ClassNode c){
        try{
            if(!VesperTerrainPlan.RESORT_OWNER.equals(c.name))return false;
            for(MethodNode m:c.methods){
                if(!VesperTerrainPlan.RESORT_METHOD.equals(m.name)||m.instructions==null)continue;
                List<String> owners=new ArrayList<>(), names=new ArrayList<>();
                for(AbstractInsnNode insn:m.instructions){
                    if(insn instanceof MethodInsnNode call){owners.add(call.owner);names.add(call.name);}
                }
                if(VesperTerrainPlan.callsResortHandler(owners,names))return true;
            }
        }catch(RuntimeException|LinkageError e){
            System.err.println("Vesper engine: vesperterrain resort hook check failed: "+e);
        }
        return false;
    }
}
