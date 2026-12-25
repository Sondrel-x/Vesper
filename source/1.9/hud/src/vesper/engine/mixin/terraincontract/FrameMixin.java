package vesper.engine.mixin.terraincontract;

import net.minecraft.class_11282;
import net.minecraft.class_11532;
import net.minecraft.class_761;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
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

    /** The game's per-section values (origin, fade-in) on their way into its uniform buffer: read, returned unchanged. */
    @ModifyArg(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At(value="INVOKE",
            target="Lnet/minecraft/class_11282;method_76294([Lnet/minecraft/class_11282$class_12294;)[Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"),
            require=0, expect=0)
    private class_11282.class_12294[] vesper$contractFades(class_11282.class_12294[] values) {
        TerrainContractHook.sections(values);
        return values;
    }

    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("RETURN"), require=0, expect=0)
    private void vesper$contractFrame(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        TerrainContractHook.frame(cir.getReturnValue());
    }
}
