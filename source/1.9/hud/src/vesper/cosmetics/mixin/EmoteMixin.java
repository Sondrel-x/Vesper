package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.cosmetics.Emotes;

/** BipedEntityModel.setAngles: overlay a playing emote on the vanilla player pose. */
@Mixin(class_572.class)
abstract class EmoteMixin {
    @Inject(method="method_2819(Lnet/minecraft/class_10034;)V",at=@At("TAIL"),require=0)
    private void vesperEmote(class_10034 state, CallbackInfo ci) {
        Emotes.pose((class_572<?>)(Object)this,state);
    }
}
