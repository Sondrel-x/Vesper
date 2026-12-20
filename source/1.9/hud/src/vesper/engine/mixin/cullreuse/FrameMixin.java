package vesper.engine.mixin.cullreuse;

import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.CullReuseHook;

/** MinecraftClient.render(boolean) HEAD: the adaptive occlusion window samples rendered frames. Observe only. */
@Mixin(class_310.class)
abstract class FrameMixin {
    @Inject(method="method_1523(Z)V",at=@At("HEAD"),require=0,expect=0)
    private void vesper$cullFrame(boolean tick,CallbackInfo ci) {
        CullReuseHook.renderedFrame();
    }
}
