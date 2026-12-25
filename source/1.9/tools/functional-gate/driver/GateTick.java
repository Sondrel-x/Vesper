package vesper.gatedriver.mixin;

import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(class_310.class)
abstract class GateTick {
    // Between frames, like the vanilla screenshot key: the framebuffer holds the last complete frame.
    @Inject(method="method_1574", at=@At("TAIL"))
    private void vesperGate$tick(CallbackInfo ci) {
        vesper.gatedriver.GateDriver.tick((class_310)(Object)this);
    }
}
