package vesper.engine.mixin.farbudget;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.FarBudgetHook;

/** Voxy 0.2.16-beta. Change only the final soft request allowance, before GPU submission. */
@Pseudo
@Mixin(targets="me.cortex.voxy.client.core.rendering.hierachical.HierarchicalOcclusionTraverser",remap=false)
abstract class TraversalMixin {
    @ModifyExpressionValue(method="uploadUniform(Lme/cortex/voxy/client/core/rendering/Viewport;)V",
            at=@At(value="INVOKE",target="Ljava/lang/Math;max(II)I"),require=0,expect=0)
    private int vesperRequestBudget(int stock) {
        return FarBudgetHook.limit(this,stock);
    }

    // Observe the existing read. Never touch native memory or alter a completed request.
    @ModifyExpressionValue(method="forwardDownloadResult(JJ)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/system/MemoryUtil;memGetInt(J)I"),require=0,expect=0)
    private int vesperRequestCount(int count) {
        return FarBudgetHook.observe(this,count);
    }
}
