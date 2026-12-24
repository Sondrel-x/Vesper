package vesper.engine.mixin.sodiumbridge;

import java.util.Collection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.bridge.SodiumBridge;

/** Sodium 0.8.12: section results on their way to the GPU, before their native buffers are freed. Observe only. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager",remap=false)
abstract class UploadMixin {
    @Inject(method="uploadResults(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Ljava/util/Collection;)V",
            at=@At("HEAD"),require=0,expect=0,remap=false)
    private void vesperBridge$uploading(@Coerce Object commandList, Collection<?> results, CallbackInfo ci) {
        SodiumBridge.uploading(results);
    }
}
