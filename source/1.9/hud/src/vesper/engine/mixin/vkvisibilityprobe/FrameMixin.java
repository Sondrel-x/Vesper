package vesper.engine.mixin.vkvisibilityprobe;

import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkVisibilityProbe;

/** MinecraftClient.render(boolean) HEAD: the probe's frame boundary (same point as frameclock). Observe only. */
@Mixin(class_310.class)
abstract class FrameMixin {
    @Inject(method="method_1523(Z)V",at=@At("HEAD"),require=0,expect=0)
    private void vesperVisibilityFrame(boolean tick,CallbackInfo ci) {
        VkVisibilityProbe.frame();
    }
}
