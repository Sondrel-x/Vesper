package vesper.engine.mixin.vkterrain;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VkTerrain;

/** vkterrain: WindowProvider.createWindow RETURN, i.e. GLFW is initialised and the game window exists (main thread). */
@Mixin(targets="net.minecraft.class_3682")
abstract class WindowMixin {
    @Inject(method="method_16038(Lnet/minecraft/class_543;Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/class_1041;",
            at=@At("RETURN"),require=0)
    private void vesperTerrainAfterWindow(CallbackInfoReturnable<net.minecraft.class_1041> cir){VkTerrain.afterWindow();}
}
