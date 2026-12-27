package vesper.engine.mixin.latencyprobe;

import net.minecraft.class_310;
import net.minecraft.class_640;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.LatencyProbe;

/** Reads the server's latency figure for this player when it arrives. Other players are ignored. */
@Mixin(targets="net.minecraft.class_640")
abstract class TabLatencyMixin {
    @Inject(method="method_2970(I)V",at=@At("HEAD"),require=0)
    private void vesperListed(int ms,CallbackInfo ci){
        var player=class_310.method_1551().field_1724;
        if(player!=null&&player.method_5667().equals(((class_640)(Object)this).method_2966().id()))LatencyProbe.listed(ms);
    }
}
