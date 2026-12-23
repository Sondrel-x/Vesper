package vesper.engine.mixin.vesperhiz;

import net.minecraft.class_757;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vesper.engine.VesperHiz;

/** GameRenderer.renderWorld: the world projection (with view bobbing) handed to RawProjectionMatrix.set. Unchanged. */
@Mixin(class_757.class)
abstract class ProjectionMixin {
    @ModifyArg(method="method_3188", require=0, expect=0, index=0, at=@At(value="INVOKE",
            target="Lnet/minecraft/class_11286;method_71123(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private Matrix4f vesperhiz$projection(Matrix4f projection) {
        VesperHiz.projection(projection);
        return projection;
    }
}
