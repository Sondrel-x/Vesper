package vesper.engine.mixin.vesperterrain;

import net.minecraft.class_11532;
import net.minecraft.class_4184;
import net.minecraft.class_4604;
import net.minecraft.class_761;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VesperTerrain;

/** WorldRenderer.renderBlockLayers builds the frame's SectionRenderState; plan the region draws once it returns. */
@Mixin(class_761.class)
abstract class PlanMixin {
    /** WorldRenderer.updateCamera(camera, frustum, spectator): the frustum this frame's section list is culled with. */
    @Inject(method="method_74752(Lnet/minecraft/class_4184;Lnet/minecraft/class_4604;Z)V", at=@At("HEAD"), require=0, expect=0)
    private void vesper$frustum(class_4184 camera, class_4604 frustum, boolean spectator, CallbackInfo ci) {
        VesperTerrain.frustum(frustum);
    }

    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("HEAD"), require=0, expect=0)
    private void vesper$begin(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        VesperTerrain.beginBlockLayers(x, y, z);
    }

    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("RETURN"), require=0, expect=0)
    private void vesper$plan(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        VesperTerrain.plan(cir.getReturnValue());
    }
}
