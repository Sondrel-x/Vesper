package vesper.render;
import java.util.*;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

/**
 * Loads a mixin config only when its feature is switched on. An @Inject still costs a CallbackInfo object per call
 * even when the handler returns at once, so mixins on calls made many times a frame (GL state calls) must not be
 * applied at all for players who did not ask for them. Reads system properties only: no game classes are loaded.
 *   vesper.render.gl.mixin   -> -Dvesper.render.glstats=on
 *   vesper.render.pace.mixin -> -Dvesper.render=on and -Dvesper.render.pace=on
 */
public final class OptInMixinPlugin implements IMixinConfigPlugin{
    private boolean on;
    static boolean enabled(String pkg){
        if(pkg.startsWith("vesper.render.gl."))return "on".equals(System.getProperty("vesper.render.glstats"));
        if(pkg.startsWith("vesper.render.pace."))return "on".equals(System.getProperty("vesper.render"))&&"on".equals(System.getProperty("vesper.render.pace"));
        return true;
    }
    @Override public void onLoad(String mixinPackage){on=enabled(mixinPackage);}
    @Override public String getRefMapperConfig(){return null;}
    @Override public boolean shouldApplyMixin(String targetClassName,String mixinClassName){return on;}
    @Override public void acceptTargets(Set<String> myTargets,Set<String> otherTargets){}
    @Override public List<String> getMixins(){return null;}
    @Override public void preApply(String targetClassName,ClassNode targetClass,String mixinClassName,IMixinInfo mixinInfo){}
    @Override public void postApply(String targetClassName,ClassNode targetClass,String mixinClassName,IMixinInfo mixinInfo){}
}
