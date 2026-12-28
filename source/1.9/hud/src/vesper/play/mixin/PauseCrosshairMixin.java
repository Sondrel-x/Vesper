package vesper.play.mixin;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(class_329.class)
abstract class PauseCrosshairMixin {
 @Inject(method="method_1736",at=@At("HEAD"),cancellable=true)
 private void vesperPauseOnly(class_332 graphics,class_9779 ticks,CallbackInfo ci){
    if(vesper.play.VesperScreenRouter.customPause())ci.cancel();
 }
}
