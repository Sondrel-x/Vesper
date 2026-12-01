package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.cosmetics.Wearables;

@Mixin(class_976.class)
abstract class WearableLayerMixin {
    @Inject(method="method_17159", at=@At("HEAD"))
    private void vesperWearables(class_4587 matrices, class_11659 queue, int light,
            class_10042 state, float yaw, float pitch, CallbackInfo ci) {
        if (state instanceof class_10055 player &&
                ((class_3887<?, ?>)(Object)this).method_17165() instanceof class_591 model)
            Wearables.draw(matrices, queue, light, player, model);
    }
}
