package vesper.engine.mixin.frameclock;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.FrameClock;

/**
 * ScalableLux client propagation (the work lightbudget governs). The caller polls removeFirstTask until it
 * yields nothing, so the drain spans the first non-empty poll to the empty one. Reads the final return value,
 * after lightbudget's own cut, and never changes it.
 */
@Pseudo
@Mixin(targets="ca.spottedleaf.starlight.common.light.StarLightInterface$LightQueue",remap=false)
abstract class LightDrainMixin {
    @Inject(method="removeFirstTask()Lca/spottedleaf/starlight/common/light/StarLightInterface$LightQueue$ChunkTasks;",
            at=@At("RETURN"),require=0,expect=0)
    private void vesperLightPoll(CallbackInfoReturnable<Object> cir) {
        FrameClock.poll(FrameClock.LIGHT,cir.getReturnValue()==null);
    }
}
