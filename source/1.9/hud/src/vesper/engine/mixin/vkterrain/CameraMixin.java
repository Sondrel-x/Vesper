package vesper.engine.mixin.vkterrain;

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
import vesper.engine.VkTerrain;

/**
 * vkterrain's camera: WorldRenderer.updateCamera(camera, frustum, spectator) HEAD gives this frame's culling frustum,
 * renderBlockLayers(matrix, x, y, z) HEAD the camera position the section draws are relative to. Observe only.
 */
@Mixin(class_761.class)
abstract class CameraMixin {
    @Inject(method="method_14491(Lnet/minecraft/class_3300;)V", at=@At("RETURN"), require=1)
    private void vesperTerrain$reload(CallbackInfo ci) {
        VkTerrain.atlasReloaded();
    }

    @Inject(method="method_74752(Lnet/minecraft/class_4184;Lnet/minecraft/class_4604;Z)V", at=@At("HEAD"), require=0, expect=0)
    private void vesperTerrain$frustum(class_4184 camera, class_4604 frustum, boolean spectator, CallbackInfo ci) {
        VkTerrain.frustum(frustum);
    }

    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("HEAD"), require=0, expect=0)
    private void vesperTerrain$camera(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        VkTerrain.camera(x, y, z);
    }
}
