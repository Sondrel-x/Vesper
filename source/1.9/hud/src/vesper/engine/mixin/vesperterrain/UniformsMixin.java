package vesper.engine.mixin.vesperterrain;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.class_11282;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VesperTerrain;

/** DynamicUniforms.writeChunkSections: the per-section values vanilla wrote this frame, index-aligned with the slices. */
@Mixin(class_11282.class)
abstract class UniformsMixin {
    @Inject(method="method_76294", at=@At("RETURN"), require=0, expect=0)
    private void vesper$capture(class_11282.class_12294[] values, CallbackInfoReturnable<GpuBufferSlice[]> cir) {
        VesperTerrain.chunkSections(values, cir.getReturnValue());
    }
}
