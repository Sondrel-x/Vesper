package vesper.engine.mixin.terraincontract;

import net.minecraft.class_11532;
import net.minecraft.class_761;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.bridge.TerrainContractHook;

/**
 * WorldRenderer.renderBlockLayers returns the frame's SectionRenderState: publish its per-layer visibility lists.
 * Priority 900 applies this mixin before vesperterrain's PlanMixin (default 1000), so this RETURN handler is placed
 * (and runs) before the M16 planner takes sections out of the SOLID/CUTOUT lists. Read only.
 */
@Mixin(value=class_761.class, priority=900)
abstract class FrameMixin {
    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("RETURN"), require=0, expect=0)
    private void vesper$contractFrame(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        TerrainContractHook.frame(cir.getReturnValue());
    }
}
