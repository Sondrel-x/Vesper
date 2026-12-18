package vesper.engine.mixin.frameclock;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.FrameClock;

/** Voxy 0.2.16 render-thread node sync (the cost farbudget paces). Same target farbudget already measures. */
@Pseudo
@Mixin(targets="me.cortex.voxy.client.core.rendering.hierachical.AsyncNodeManager",remap=false)
abstract class NodeSyncMixin {
    @Inject(method="tick(Lme/cortex/voxy/client/core/gl/GlBuffer;Lme/cortex/voxy/client/core/rendering/hierachical/NodeCleaner;)V",
            at=@At("HEAD"),require=0,expect=0)
    private void vesperFarStart(CallbackInfo ci) {
        FrameClock.begin(FrameClock.FAR);
    }

    @Inject(method="tick(Lme/cortex/voxy/client/core/gl/GlBuffer;Lme/cortex/voxy/client/core/rendering/hierachical/NodeCleaner;)V",
            at=@At("RETURN"),require=0,expect=0)
    private void vesperFarEnd(CallbackInfo ci) {
        FrameClock.end(FrameClock.FAR);
    }
}
