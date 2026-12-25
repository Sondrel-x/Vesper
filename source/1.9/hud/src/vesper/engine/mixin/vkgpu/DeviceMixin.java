package vesper.engine.mixin.vkgpu;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkGpu;

/** vkgpu: the end of RenderSystem.initRenderer, when the game's OpenGL device exists and nothing has been drawn with it. */
@Mixin(targets="com.mojang.blaze3d.systems.RenderSystem")
abstract class DeviceMixin {
    @Inject(method="initRenderer(JIZLnet/minecraft/class_12289;Z)V",at=@At("RETURN"),require=0)
    private static void vesperAfterDevice(CallbackInfo ci){VkGpu.afterDevice();}
}
