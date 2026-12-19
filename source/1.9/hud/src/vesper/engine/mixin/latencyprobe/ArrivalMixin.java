package vesper.engine.mixin.latencyprobe;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import vesper.engine.PacketDelayProbe;

@Mixin(targets="net.minecraft.class_2535")
abstract class ArrivalMixin {
    // Scope the timestamp to decoded dispatch, including exceptional exits.
    @WrapMethod(method="method_10759(Lnet/minecraft/class_2596;Lnet/minecraft/class_2547;)V",require=0)
    private static void vesperDispatch(net.minecraft.class_2596<?> packet,net.minecraft.class_2547 listener,
                                       Operation<Void> original){
        PacketDelayProbe.dispatch(packet,listener,original);
    }
}
