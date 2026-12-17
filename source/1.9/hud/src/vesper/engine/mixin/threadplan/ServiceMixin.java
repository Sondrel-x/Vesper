package vesper.engine.mixin.threadplan;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.ThreadPlanHook;

/** Leave Sodium sharing and worker retirement to Voxy. No config mutation or extra resize calls. */
@Pseudo
@Mixin(targets="me.cortex.voxy.client.VoxyClientInstance",remap=false)
abstract class ServiceMixin {
    @ModifyExpressionValue(method="updateDedicatedThreads()V",at=@At(value="FIELD",
            target="Lme/cortex/voxy/client/config/VoxyConfig;serviceThreads:I"),require=0,expect=0)
    private int vesperServices(int stock) {
        return ThreadPlanHook.limit("voxyService",stock);
    }
}
