package vesper.engine.mixin.lightbudget;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.LightBudgetHook;

/** Yield before removal. The caller exits its normal loop and releases both propagation engines. */
@Pseudo
@Mixin(targets="ca.spottedleaf.starlight.common.light.StarLightInterface$LightQueue",remap=false)
abstract class LightQueueMixin {
    @ModifyExpressionValue(method="removeFirstTask()Lca/spottedleaf/starlight/common/light/StarLightInterface$LightQueue$ChunkTasks;",
            at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/Long2ObjectLinkedOpenHashMap;isEmpty()Z"),
            require=0,expect=0)
    private boolean vesperLightBudget(boolean empty) {
        return LightBudgetHook.stop(this,empty);
    }
}
