package vesper.engine.mixin.vesperhiz;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.class_11282;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VesperHiz;

/** DynamicUniforms.writeChunkSections: the section ModelView (transform check) and the sections still fading in. */
@Mixin(class_11282.class)
abstract class UniformsMixin {
    @Inject(method="method_76294", at=@At("RETURN"), require=0, expect=0)
    private void vesperhiz$capture(class_11282.class_12294[] values, CallbackInfoReturnable<GpuBufferSlice[]> cir) {
        VesperHiz.chunkSections(values);
    }
}
