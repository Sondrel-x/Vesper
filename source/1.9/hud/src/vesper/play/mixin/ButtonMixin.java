package vesper.play.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.play.MenuLook;

/** Only the button's background. Its text, icon, tooltip and narration are drawn as always. */
@Mixin(class_4264.class)
abstract class ButtonMixin {
    @Inject(method="method_75794",at=@At("HEAD"),cancellable=true)
    private void vesperButton(class_332 g,CallbackInfo ci){if(MenuLook.button(g,(class_339)(Object)this))ci.cancel();}
}
