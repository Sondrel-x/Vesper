package vesper.engine.mixin.threadplan;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.ThreadPlanHook;

/** Only called for chunk_builder_threads=0. Never dirty Sodium's saveable options. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder",remap=false)
abstract class BuilderMixin {
    @ModifyReturnValue(method="getOptimalThreadCount()I",at=@At("RETURN"),require=0,expect=0)
    private static int vesperBuilders(int stock) {
        return ThreadPlanHook.limit("sodium",stock);
    }
}
