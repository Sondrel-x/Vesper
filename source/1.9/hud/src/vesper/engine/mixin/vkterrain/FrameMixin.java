package vesper.engine.mixin.vkterrain;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkTerrain;

/**
 * vkterrain on Window (class_1041), main/render thread with the GL context current: swapBuffers HEAD forwards the test
 * window's size and close button to the presenter and checks the block atlas; close HEAD stops the presenter and
 * destroys the test window before glfwTerminate.
 */
@Mixin(targets="net.minecraft.class_1041")
abstract class FrameMixin {
    @Inject(method="method_15998(Lnet/minecraft/class_10219;)V",at=@At("HEAD"),require=0)
    private void vesperTerrainFrame(CallbackInfo ci){VkTerrain.frame();}

    @Inject(method="close()V",at=@At("HEAD"),require=0)
    private void vesperTerrainClose(CallbackInfo ci){VkTerrain.close();}
}
