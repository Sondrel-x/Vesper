package vesper.engine.mixin.vkgame;

import java.io.File;
import net.minecraft.class_128;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkGameHost;

/** vkgame: how the game ended. Properly, or with a crash; the game itself tries to save the world in both cases. */
@Mixin(targets="net.minecraft.class_310",priority=500)
abstract class ClientMixin {
    @Inject(method="close()V",at=@At("RETURN"),require=0)
    private void vesperClosed(CallbackInfo ci){VkGameHost.closed();}
    @Inject(method="method_54580(Lnet/minecraft/class_128;)V",at=@At("HEAD"),require=0)
    private void vesperCrash(class_128 report,CallbackInfo ci){VkGameHost.crash((class_310)(Object)this);}
    @Inject(method="method_1565(Lnet/minecraft/class_310;Ljava/io/File;Lnet/minecraft/class_128;)V",at=@At("HEAD"),require=0)
    private static void vesperCrashed(class_310 game,File dir,class_128 report,CallbackInfo ci){VkGameHost.crashed(game,report);}
}
