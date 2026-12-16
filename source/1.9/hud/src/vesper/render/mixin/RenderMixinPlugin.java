package vesper.render.mixin;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
/**
 * Applies Vesper Render's wrapping mixins only when they are switched on. A MixinExtras @WrapOperation allocates an
 * Operation object on every wrapped call, so an always-applied particle wrap cost every player ~3% of all allocation
 * (JFR, 2026-12-16) even with Vesper Render off. System properties are already set when mixins are chosen.
 */
public final class RenderMixinPlugin implements IMixinConfigPlugin{
    static boolean on(String key){return "on".equals(System.getProperty(key));}
    @Override public boolean shouldApplyMixin(String target,String mixin){
        boolean render=on("vesper.render");
        if(mixin.endsWith(".ParticleMixin"))return render&&on("vesper.render.particles");
        if(mixin.endsWith(".DebugHudMixin"))return render&&!"off".equals(System.getProperty("vesper.render.f3"));
        return true; // FrameMixin: one call per frame (GPU check, benchmark join)
    }
    @Override public void onLoad(String pkg){}
    @Override public String getRefMapperConfig(){return null;}
    @Override public void acceptTargets(Set<String> mine,Set<String> others){}
    @Override public List<String> getMixins(){return null;}
    @Override public void preApply(String target,ClassNode node,String mixin,IMixinInfo info){}
    @Override public void postApply(String target,ClassNode node,String mixin,IMixinInfo info){}
}
