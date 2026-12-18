package vesper.engine.mixin.latencyprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.LatencyProbe;

@Mixin(targets="net.minecraft.class_310")
abstract class FrameMixin {
    @Inject(method="method_1523(Z)V",at=@At(value="INVOKE",
            target="Lnet/minecraft/class_757;method_3192(Lnet/minecraft/class_9779;Z)V"),require=0)
    private void vesperRender(CallbackInfo ci){LatencyProbe.render();}

    @Inject(method="method_1523(Z)V",at=@At(value="INVOKE",
            target="Lnet/minecraft/class_1041;method_15998(Lnet/minecraft/class_10219;)V"),require=0)
    private void vesperSubmit(CallbackInfo ci){LatencyProbe.submit();}
}
