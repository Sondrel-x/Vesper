package vesper.play.mixin;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.play.VesperScreenRouter;
@Mixin(class_310.class)
abstract class ScreenRouteMixin {
 @Inject(method="method_1507",at=@At("HEAD"),cancellable=true,require=1)
 private void vesperRoute(class_437 next,CallbackInfo ci){
    if(VesperScreenRouter.capture(((class_310)(Object)this).field_1755,next)){ci.cancel();return;}
    VesperScreenRouter.transition(((class_310)(Object)this).field_1755,next);
 }
 @Inject(method="method_1574",at=@At("HEAD"),require=1)
 private void vesperPause(CallbackInfo ci){VesperScreenRouter.tick((class_310)(Object)this);}
}
