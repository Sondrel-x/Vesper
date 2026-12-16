package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.cosmetics.Emotes;

/** PlayerEntityModel.setAngles (in case it overrides the biped pose after super): overlay a playing emote on the vanilla player pose. */
@Mixin(class_591.class)
abstract class PlayerEmoteMixin {
    @Inject(method="method_2819(Lnet/minecraft/class_10055;)V",at=@At("TAIL"),require=0)
    private void vesperEmote(class_10055 state, CallbackInfo ci) {
        Emotes.pose((class_572<?>)(Object)this,state);
    }
}
