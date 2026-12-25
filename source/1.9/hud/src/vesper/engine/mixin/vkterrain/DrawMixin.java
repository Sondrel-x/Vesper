package vesper.engine.mixin.vkterrain;

import net.minecraft.class_11531;
import net.minecraft.class_11532;
import net.minecraft.class_12137;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkTerrain;

/**
 * SectionRenderState.renderSection(group, sampler), vanilla's draw of one group of terrain layers: skipped only when the
 * Vulkan picture of the same layers is already in this frame (TerrainHandover). Does nothing without
 * -Dvesper.vkterrain.replace=true. If this hook does not apply, the game draws its terrain as always.
 */
@Mixin(class_11532.class)
abstract class DrawMixin {
    @Inject(method="method_72170(Lnet/minecraft/class_11531;Lnet/minecraft/class_12137;)V", at=@At("HEAD"), cancellable=true,
            require=0, expect=0)
    private void vesperTerrain$replaced(class_11531 group, class_12137 sampler, CallbackInfo ci) {
        if (VkTerrain.vanillaDrawTaken(group)) ci.cancel();
    }
}
