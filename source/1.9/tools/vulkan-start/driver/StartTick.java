package vesper.gatedriver.start;

import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(class_310.class)
abstract class StartTick {
    @Inject(method="method_1574", at=@At("TAIL"))
    private void vesperStart$tick(CallbackInfo ci) {
        vesper.gatedriver.StartDriver.tick((class_310)(Object)this);
    }
}
