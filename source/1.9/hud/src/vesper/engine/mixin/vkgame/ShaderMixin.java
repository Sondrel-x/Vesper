package vesper.engine.mixin.vkgame;

import java.util.Set;
import net.minecraft.class_279;
import net.minecraft.class_2960;
import net.minecraft.class_3300;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VkGameHost;

/** vkgame: shaders Vulkan has no version of, from packs switched on later and in post effects. */
@Mixin(targets="net.minecraft.class_10151",priority=500)
abstract class ShaderMixin {
    @Inject(method="method_62942(Lnet/minecraft/class_3300;Lnet/minecraft/class_3695;)Lnet/minecraft/class_10151$class_10153;",at=@At("HEAD"),require=0)
    private void vesperPacks(class_3300 resources,net.minecraft.class_3695 profiler,CallbackInfoReturnable<?> cir){VkGameHost.packs(resources);}

    @Inject(method="method_62941(Lnet/minecraft/class_2960;Ljava/util/Set;)Lnet/minecraft/class_279;",at=@At("RETURN"),cancellable=true,require=0)
    private void vesperEffect(class_2960 id,Set<class_2960> targets,CallbackInfoReturnable<class_279> cir){
        if(VkGameHost.leaveOut(id,cir.getReturnValue()))cir.setReturnValue(null);
    }
}
