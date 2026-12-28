package vesper.play.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.play.MenuLook;

/** One place for every screen: after its own background, before its controls. */
@Mixin(class_437.class)
abstract class BackgroundMixin {
    @Inject(method="method_47413",at=@At(value="INVOKE",target="Lnet/minecraft/class_437;method_25420(Lnet/minecraft/class_332;IIF)V",shift=At.Shift.AFTER))
    private void vesperShade(class_332 g,int mx,int my,float delta,CallbackInfo ci){MenuLook.background((class_437)(Object)this,g);}
}
