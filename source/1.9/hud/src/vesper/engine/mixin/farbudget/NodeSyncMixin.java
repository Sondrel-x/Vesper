package vesper.engine.mixin.farbudget;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.FarBudgetHook;

/** Measure CPU time including driver waits. Never split or cancel a node update. */
@Pseudo
@Mixin(targets="me.cortex.voxy.client.core.rendering.hierachical.AsyncNodeManager",remap=false)
abstract class NodeSyncMixin {
    @Unique private long vesperSyncStart;

    @Inject(method="tick(Lme/cortex/voxy/client/core/gl/GlBuffer;Lme/cortex/voxy/client/core/rendering/hierachical/NodeCleaner;)V",
            at=@At("HEAD"),require=0,expect=0)
    private void vesperBeginSync(CallbackInfo ci) {
        vesperSyncStart=System.nanoTime();
    }

    @Inject(method="tick(Lme/cortex/voxy/client/core/gl/GlBuffer;Lme/cortex/voxy/client/core/rendering/hierachical/NodeCleaner;)V",
            at=@At("RETURN"),require=0,expect=0)
    private void vesperEndSync(CallbackInfo ci) {
        if(vesperSyncStart!=0)FarBudgetHook.nodeSync(System.nanoTime()-vesperSyncStart);
    }
}
