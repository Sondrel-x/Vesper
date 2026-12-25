package vesper.engine.mixin.vkterrain;

import net.minecraft.class_1059;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkTerrain;

/** SpriteAtlasTexture.uploadAnimations RETURN: the game has drawn new animation frames into this atlas. Observe only. */
@Mixin(class_1059.class)
abstract class AnimationMixin {
    @Inject(method="method_76669()V", at=@At("RETURN"), require=0, expect=0)
    private void vesperTerrain$animated(CallbackInfo ci) {
        VkTerrain.atlasAnimated(this);
    }
}
