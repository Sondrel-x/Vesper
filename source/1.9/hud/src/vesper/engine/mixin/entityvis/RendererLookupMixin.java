package vesper.engine.mixin.entityvis;

import java.util.Map;
import net.minecraft.class_11903;
import net.minecraft.class_1297;
import net.minecraft.class_742;
import net.minecraft.class_898;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.EntityVis;

/**
 * EntityRenderDispatcher.getRenderer: answer from the per-entity cache when the dispatcher still holds the table the
 * answer came from; otherwise run vanilla and remember its result. Players/mannequins always run vanilla.
 */
@Mixin(class_898.class)
abstract class RendererLookupMixin {
    @Shadow private Map<?,?> field_4696;

    @Inject(method = "method_3953", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void vesperCached(class_1297 entity, CallbackInfoReturnable<Object> cir) {
        if (entity instanceof class_742 || entity instanceof class_11903) return;
        Object r = EntityVis.lookup(entity, field_4696);
        if (r != null) cir.setReturnValue(r);
    }

    @Inject(method = "method_3953", at = @At("RETURN"), require = 0, expect = 0)
    private void vesperRemember(class_1297 entity, CallbackInfoReturnable<Object> cir) {
        if (entity instanceof class_742 || entity instanceof class_11903) return;
        EntityVis.store(entity, field_4696, cir.getReturnValue());
    }
}
