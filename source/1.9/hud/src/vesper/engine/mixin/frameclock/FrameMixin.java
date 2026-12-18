package vesper.engine.mixin.frameclock;

import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.FrameClock;

/** MinecraftClient.render(boolean): frame start at HEAD, work end at TAIL. Observe only. */
@Mixin(class_310.class)
abstract class FrameMixin {
    @Inject(method="method_1523(Z)V",at=@At("HEAD"),require=0,expect=0)
    private void vesperFrameStart(boolean tick,CallbackInfo ci) {
        FrameClock.frameStart();
    }

    @Inject(method="method_1523(Z)V",at=@At("TAIL"),require=0,expect=0)
    private void vesperWorkEnd(boolean tick,CallbackInfo ci) {
        FrameClock.workEnd();
    }
}
