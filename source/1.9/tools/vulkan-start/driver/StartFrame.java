package vesper.gatedriver.start;

import net.minecraft.class_757;
import net.minecraft.class_9779;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(class_757.class)
abstract class StartFrame {
    // World and interface of this frame are drawn and it is not shown yet, as in the functional gate's GateFrame.
    @Inject(method="method_3192", at=@At("TAIL"))
    private void vesperStart$frame(class_9779 counter, boolean world, CallbackInfo ci) {
        if (world) vesper.gatedriver.StartDriver.frame();
    }
}
