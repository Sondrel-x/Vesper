package vesper.engine.mixin.vesperhiz;

import net.minecraft.class_11531;
import net.minecraft.class_11532;
import net.minecraft.class_12137;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VesperHiz;

/** SectionRenderState.renderSection(group, sampler) RETURN: the OPAQUE group's pass is closed, its depth is complete. */
@Mixin(class_11532.class)
abstract class DepthMixin {
    @Inject(method="method_72170(Lnet/minecraft/class_11531;Lnet/minecraft/class_12137;)V", at=@At("RETURN"), require=0, expect=0)
    private void vesperhiz$afterGroup(class_11531 group, class_12137 sampler, CallbackInfo ci) {
        VesperHiz.afterGroup(group);
    }
}
