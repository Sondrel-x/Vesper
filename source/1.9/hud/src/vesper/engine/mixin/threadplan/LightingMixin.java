package vesper.engine.mixin.threadplan;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.ThreadPlanHook;

/** The first max is the local auto branch only. Explicit settings bypass it. */
@Pseudo
@Mixin(targets="ca.spottedleaf.starlight.common.config.Config",remap=false)
abstract class LightingMixin {
    @ModifyExpressionValue(method="<clinit>",at=@At(value="INVOKE",target="Ljava/lang/Math;max(II)I",ordinal=0),
            require=0,expect=0)
    private static int vesperLighting(int stock) {
        return ThreadPlanHook.limit("scalablelux",stock);
    }
}
