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
 * HEAD arms the capture; at RETURN this handler and vesperterrain's planner (which calls the same hook on its first
 * line, before it edits a list) race in whatever order Mixin placed them, and the first one captures. No mixin
 * priority is relied on. Read only.
 */
@Mixin(class_761.class)
abstract class FrameMixin {
    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("HEAD"), require=0, expect=0)
    private void vesper$contractArm(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        TerrainContractHook.beginFrame();
    }

    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("RETURN"), require=0, expect=0)
    private void vesper$contractFrame(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        TerrainContractHook.frame(cir.getReturnValue());
    }
}
