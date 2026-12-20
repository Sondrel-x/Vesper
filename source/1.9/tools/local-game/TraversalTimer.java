package vesper.benchtimer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.hud.Benchmark;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller", remap=false)
abstract class TraversalTimer {
    @Unique private long vesperBench$start;

    @Inject(method="findVisible", at=@At("HEAD"), require=0)
    private void vesperBench$begin(CallbackInfo ci) {
        vesperBench$start = System.nanoTime();
    }

    @Inject(method="findVisible", at=@At("RETURN"), require=0)
    private void vesperBench$end(CallbackInfo ci) {
        if (vesperBench$start != 0) Benchmark.traversal(System.nanoTime() - vesperBench$start);
        vesperBench$start = 0;
    }
}
