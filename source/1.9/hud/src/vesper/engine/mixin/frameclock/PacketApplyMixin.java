package vesper.engine.mixin.frameclock;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.FrameClock;

/** Time PacketApplyBatcher.apply (the work taskbudget governs). The integrated server's instance runs off-thread and is ignored. */
@Pseudo
@Mixin(targets="net.minecraft.class_11980")
abstract class PacketApplyMixin {
    @Inject(method="method_74449()V",at=@At("HEAD"),require=0,expect=0)
    private void vesperApplyStart(CallbackInfo ci) {
        FrameClock.begin(FrameClock.TASK);
    }

    @Inject(method="method_74449()V",at=@At("RETURN"),require=0,expect=0)
    private void vesperApplyEnd(CallbackInfo ci) {
        FrameClock.end(FrameClock.TASK);
    }
}
