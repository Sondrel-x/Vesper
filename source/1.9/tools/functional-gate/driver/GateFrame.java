package vesper.gatedriver.mixin;

import net.minecraft.class_310;
import net.minecraft.class_757;
import net.minecraft.class_9779;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(class_757.class)
abstract class GateFrame {
    // World and interface of this frame are drawn and it is not presented yet. Captured in the client tick instead,
    // VulkanMod gave one flat sky colour for every scene (run 20261225-175343).
    @Inject(method="method_3192", at=@At("TAIL"))
    private void vesperGate$frame(class_9779 counter, boolean world, CallbackInfo ci) {
        if (world) vesper.gatedriver.GateDriver.frame(class_310.method_1551());
    }
}
