package vesper.engine;
import java.util.*;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

public final class EngineMixinPlugin implements IMixinConfigPlugin{
    private static final String PREFIX="vesper.engine.mixin.";
    private Map<String,Modules.State> states=Map.of();
    private final Set<String> warned=new HashSet<>();
    @Override public void onLoad(String pkg){states=Modules.STARTUP;}
    // Skip injection entirely to avoid CallbackInfo allocation in disabled hot paths.
    @Override public boolean shouldApplyMixin(String target,String name){
        return applies(name,states);
    }
    boolean applies(String name,Map<String,Modules.State> decisions){
        int end=name.indexOf('.',PREFIX.length());
        if(name.startsWith(PREFIX)&&end>PREFIX.length()&&end<name.length()-1){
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
