package vesper.engine.mixin.vesperhiz;

import net.minecraft.class_11532;
import net.minecraft.class_1922;
import net.minecraft.class_2338;
import net.minecraft.class_2680;
import net.minecraft.class_638;
import net.minecraft.class_761;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VesperHiz;

/**
 * WorldRenderer: renderBlockLayers carries the frame's view rotation and camera (HEAD, before vesperterrain plans at
 * RETURN); updateBlock reports every client block change (a guard: the depth may still show the old geometry);
 * setWorld and reload invalidate all cached depth.
 */
@Mixin(class_761.class)
abstract class FrameMixin {
    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$begin(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        VesperHiz.beginBlockLayers(matrix, x, y, z);
    }

    @Inject(method="method_72157(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;", at=@At("RETURN"), require=0, expect=0)
    private void vesperhiz$end(Matrix4fc matrix, double x, double y, double z, CallbackInfoReturnable<class_11532> cir) {
        VesperHiz.endBlockLayers();
    }

    /** The handler name carries VesperHiz.CHANGE_HANDLER: VesperHiz refuses to cull unless this hook was merged. */
    @Inject(method="method_8570(Lnet/minecraft/class_1922;Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;Lnet/minecraft/class_2680;I)V",
            at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$changed(class_1922 world, class_2338 pos, class_2680 oldState, class_2680 newState, int flags,
                                   CallbackInfo ci) {
        VesperHiz.blockChanged(pos.method_10263(), pos.method_10264(), pos.method_10260());
    }

    /** setWorld: a different (or no) world; every cached depth and pending readback is from the old one. */
    @Inject(method="method_3244(Lnet/minecraft/class_638;)V", at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$world(class_638 world, CallbackInfo ci) {
        VesperHiz.worldChanged();
    }

    /** reload: every section is rebuilt from scratch. */
    @Inject(method="method_3279()V", at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$reload(CallbackInfo ci) {
        VesperHiz.worldChanged();
    }
}
