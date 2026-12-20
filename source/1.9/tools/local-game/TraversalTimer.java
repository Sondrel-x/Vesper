package vesper.benchtimer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.hud.Benchmark;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller", remap=false)
abstract class TraversalTimer {
    @Inject(method="findVisible", at=@At("HEAD"), require=0)
    private void vesperBench$begin(CallbackInfo ci) {
        Benchmark.beginTraversal();
    }

    @Inject(method="findVisible", at=@At("RETURN"), require=0)
    private void vesperBench$end(CallbackInfo ci) {
        Benchmark.endTraversal();
    }
}
