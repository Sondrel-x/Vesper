package vesper.engine.mixin.vkprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VkProbe;

/** vkprobe: WindowProvider.createWindow HEAD, i.e. just before the game window (and its GL context) exists. */
@Mixin(targets="net.minecraft.class_3682")
abstract class WindowMixin {
    @Inject(method="method_16038(Lnet/minecraft/class_543;Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/class_1041;",
            at=@At("HEAD"),require=0)
    private void vesperBeforeWindow(CallbackInfoReturnable<net.minecraft.class_1041> cir){VkProbe.beforeWindow();}
}
