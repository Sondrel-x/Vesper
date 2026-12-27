package vesper.engine.mixin.latencyprobe;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import net.minecraft.class_2596;
import net.minecraft.class_2670;
import net.minecraft.class_2827;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.LatencyProbe;

/** Watches the game answer a keepalive. The game answers on the network thread, without the packet queue. */
@Mixin(targets="net.minecraft.class_8673")
abstract class KeepAliveMixin {
    @Inject(method="method_52782(Lnet/minecraft/class_2670;)V",at=@At("HEAD"),require=0)
    private void vesperKeepAlive(class_2670 packet,CallbackInfo ci){LatencyProbe.keepAlive(packet.method_11517());}

    @Inject(method="method_52779(Lnet/minecraft/class_2596;Ljava/util/function/BooleanSupplier;Ljava/time/Duration;)V",
            at=@At(value="INVOKE",target="Ljava/util/List;add(Ljava/lang/Object;)Z"),require=0)
    private void vesperPostponed(class_2596<?> packet,BooleanSupplier when,Duration expiry,CallbackInfo ci){
        if(packet instanceof class_2827 reply)LatencyProbe.postponed(reply.method_12267());
    }

    @Inject(method="method_52787(Lnet/minecraft/class_2596;)V",at=@At("HEAD"),require=0)
    private void vesperReply(class_2596<?> packet,CallbackInfo ci){
        if(packet instanceof class_2827 reply)LatencyProbe.replied(reply.method_12267());
    }
}
