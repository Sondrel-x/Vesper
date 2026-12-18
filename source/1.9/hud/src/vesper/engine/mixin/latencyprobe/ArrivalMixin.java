package vesper.engine.mixin.latencyprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.PacketDelayProbe;

@Mixin(targets="net.minecraft.class_2535")
abstract class ArrivalMixin {
    @Inject(method="method_10770",at=@At("HEAD"),require=0)
    private void vesperArrival(@Coerce Object context,net.minecraft.class_2596<?> packet,CallbackInfo ci){
        PacketDelayProbe.arrive(packet);
    }

    @Inject(method="method_10770",at=@At("RETURN"),require=0)
    private void vesperEnd(CallbackInfo ci){PacketDelayProbe.end();}
}
