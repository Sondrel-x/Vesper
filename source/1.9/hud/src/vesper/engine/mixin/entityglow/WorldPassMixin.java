package vesper.engine.mixin.entityglow;

import net.minecraft.class_757;
import net.minecraft.class_9779;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.EntityGlow;

/** GameRenderer.renderWorld: the memo window is exactly one world-render pass. */
@Mixin(class_757.class)
abstract class WorldPassMixin {
    @Inject(method = "method_3188", at = @At("HEAD"), require = 0, expect = 0)
    private void vesperGlowOpen(class_9779 tick, CallbackInfo ci) {
        EntityGlow.open();
    }

    @Inject(method = "method_3188", at = @At("RETURN"), require = 0, expect = 0)
    private void vesperGlowClose(class_9779 tick, CallbackInfo ci) {
        EntityGlow.close();
    }
}
