package vesper.engine.mixin.latencyprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.LatencyProbe;

@Mixin(targets="net.minecraft.class_309")
abstract class KeyMixin {
    @Inject(method="method_22676(JIIII)V",at=@At("HEAD"),require=0)
    private void vesperKey(CallbackInfo ci){LatencyProbe.event(true);}
}
