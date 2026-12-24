package vesper.engine.mixin.vkdevice;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkDevice;

/**
 * vkdevice on Window (class_1041), main thread: swapBuffers HEAD forwards the test window's size and close button to
 * the presenter once per game frame; close HEAD stops the presenter and destroys the test window before glfwTerminate.
 */
@Mixin(targets="net.minecraft.class_1041")
abstract class FrameMixin {
    @Inject(method="method_15998(Lnet/minecraft/class_10219;)V",at=@At("HEAD"),require=0)
    private void vesperFrame(CallbackInfo ci){VkDevice.frame();}

    @Inject(method="close()V",at=@At("HEAD"),require=0)
    private void vesperClose(CallbackInfo ci){VkDevice.close();}
}
