package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.cosmetics.Wearables;

@Mixin(class_1007.class)
abstract class CapeSkinMixin {
    @Inject(method="method_62604",at=@At("TAIL"))
    private void vesperCape(class_11890 avatar, class_10055 state, float delta, CallbackInfo ci) {
        if (!state.field_53333 && state.field_53532 && !avatar.method_7325())
            Wearables.applyCape(avatar.method_5667(),state);
    }
}
