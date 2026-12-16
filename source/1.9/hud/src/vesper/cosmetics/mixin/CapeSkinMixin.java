package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.cosmetics.Cosmetics;

/** PlayerEntityRenderer.updateRenderState: attach the outfit and movement signals to the render state. */
@Mixin(class_1007.class)
abstract class CapeSkinMixin {
    @Inject(method="method_62604",at=@At("TAIL"))
    private void vesperCape(class_11890 avatar, class_10055 state, float delta, CallbackInfo ci) {
        if (!avatar.method_7325()) {Cosmetics.extract(avatar,state);vesper.cosmetics.Emotes.extract(avatar,state);}
    }
}
