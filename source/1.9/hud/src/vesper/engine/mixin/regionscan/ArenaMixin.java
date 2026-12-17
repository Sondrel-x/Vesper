package vesper.engine.mixin.regionscan;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.RegionScan;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.gl.arena.GlBufferArena",remap=false)
abstract class ArenaMixin {
    @Inject(method="updateUsed(J)V",at=@At("HEAD"),require=0,expect=0)
    private void vesper$usage(long delta,CallbackInfo ci) {
        RegionScan.usageChanged(delta);
    }
}
