package vesper.engine.mixin.latencyprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.LatencyProbe;

@Mixin(targets="net.minecraft.class_312")
abstract class MouseMixin {
    @Inject(method={"method_22684(JIII)V","method_22685(JDD)V","method_22688(JDD)V"},at=@At("HEAD"),require=0,expect=3)
    private void vesperMouse(CallbackInfo ci){LatencyProbe.event(false);}
}
