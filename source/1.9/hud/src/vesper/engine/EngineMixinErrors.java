package vesper.engine;

import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * An engine mixin that Mixin refuses switches its module off instead of stopping the game. Other mods' mixin errors
 * keep the action Mixin chose. This is the second line: HookTargets already skips modules whose target changed, because
 * Mixin does not undo what it had merged into a class before the error.
 */
public final class EngineMixinErrors implements IMixinErrorHandler{
    private static final String PREFIX="vesper.engine.mixin.";

    @Override public ErrorAction onPrepareError(IMixinConfig config,Throwable error,IMixinInfo mixin,ErrorAction action){
        return handle(mixin==null?null:mixin.getClassName(),"mixin rejected",error)?ErrorAction.WARN:action;
    }
    @Override public ErrorAction onApplyError(String target,Throwable error,IMixinInfo mixin,ErrorAction action){
        return handle(mixin==null?null:mixin.getClassName(),"mixin not applied to "+target,error)?ErrorAction.WARN:action;
    }

    /** True when the mixin is the engine's own: its module is then off for this session. */
    static boolean handle(String mixin,String what,Throwable error){
        String id=module(mixin);
        if(id==null)return false;
        ModuleGuard.fail(id,what,error);
        return true;
    }

    /** The module a mixin belongs to, or null for a class outside the engine's mixin packages. */
    static String module(String mixin){
        if(mixin==null||!mixin.startsWith(PREFIX))return null;
        int end=mixin.indexOf('.',PREFIX.length());
        return end<0?null:mixin.substring(PREFIX.length(),end);
    }
}
