package vesper.engine.mixin.latencyprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.LatencyProbe;
import vesper.engine.PacketDelayProbe;

@Mixin(targets="net.minecraft.class_11980$class_11981")
abstract class EntryMixin {
    @Unique private long vesperArrival;
    @Unique private long vesperQueued;

    @Inject(method="<init>(Lnet/minecraft/class_2547;Lnet/minecraft/class_2596;)V",at=@At("RETURN"),require=0)
    private void vesperQueue(net.minecraft.class_2547 listener,net.minecraft.class_2596<?> packet,CallbackInfo ci){
        vesperArrival=PacketDelayProbe.take(packet);
        vesperQueued=System.nanoTime();
    }

    @Inject(method="method_74450()V",at=@At(value="INVOKE",
            target="Lnet/minecraft/class_2596;method_65081(Lnet/minecraft/class_2547;)V"),require=0)
    private void vesperHandle(CallbackInfo ci){LatencyProbe.apply(vesperArrival,vesperQueued);}
}
