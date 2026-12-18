package vesper.engine.mixin.frameclock;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.FrameClock;

/**
 * Sodium's render-thread chunk mesh upload, void uploadChunks(). Not verified against the shipped Sodium 0.8 jar
 * on the desktop: the exact descriptor means a renamed or retyped method is a clean miss (require=0 skips it) and consumers.upload.calls stays 0 in vesper-engine.json instead of failing the config.
 * The report's frameclock.uploadHookSeen is false until this hook fires at least once; until a real run shows it true,
 * upload spend (and therefore budgetedSumMs) must be read as "not measured", not as zero cost.
 */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",remap=false)
abstract class UploadMixin {
    @Inject(method="uploadChunks()V",at=@At("HEAD"),require=0,expect=0)
    private void vesperUploadStart(CallbackInfo ci) {
        FrameClock.begin(FrameClock.UPLOAD);
    }

    @Inject(method="uploadChunks()V",at=@At("RETURN"),require=0,expect=0)
    private void vesperUploadEnd(CallbackInfo ci) {
        FrameClock.end(FrameClock.UPLOAD);
    }
}
