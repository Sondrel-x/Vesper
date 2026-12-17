package vesper.engine.mixin.threadplan;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.ThreadPlanHook;

/** Both GL and VulkanMod expose GpuDevice. GL's getRenderer requires the current context. */
@Mixin(value=RenderSystem.class,remap=false)
abstract class RendererMixin {
    @Inject(method="initRenderer(JIZLnet/minecraft/class_12289;Z)V",at=@At("RETURN"),require=0,expect=0)
    private static void vesperRenderer(CallbackInfo ci) {
        try {
            ThreadPlanHook.renderer(RenderSystem.getDevice().getRenderer());
        } catch(RuntimeException|LinkageError ignored) {
            // Without a device name the rendering pools retain their defaults.
        }
    }
}
