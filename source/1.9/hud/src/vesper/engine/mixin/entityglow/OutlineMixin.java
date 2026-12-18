package vesper.engine.mixin.entityglow;

import net.minecraft.class_1297;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.EntityGlow;

/**
 * MinecraftClient.hasOutline: answer from this pass's per-entity memo, otherwise run vanilla and remember its result.
 * MinecraftClient.render HEAD closes the memo window so it can never span a tick or packet processing.
 */
@Mixin(class_310.class)
abstract class OutlineMixin {
    @Inject(method = "method_27022", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void vesperGlowCached(class_1297 entity, CallbackInfoReturnable<Boolean> cir) {
        int cached = EntityGlow.lookup(entity);
        if (cached != EntityGlow.MISS) cir.setReturnValue(cached == 1);
    }

    @Inject(method = "method_27022", at = @At("RETURN"), require = 0, expect = 0)
    private void vesperGlowRemember(class_1297 entity, CallbackInfoReturnable<Boolean> cir) {
        EntityGlow.store(entity, cir.getReturnValueZ());
    }

    @Inject(method = "method_1523", at = @At("HEAD"), require = 0, expect = 0)
    private void vesperGlowFrame(boolean tick, CallbackInfo ci) {
        EntityGlow.close();
    }
}
