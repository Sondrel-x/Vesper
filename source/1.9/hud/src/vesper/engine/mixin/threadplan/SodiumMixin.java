package vesper.engine.mixin.threadplan;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import vesper.engine.ThreadPlan;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder",remap=false)
abstract class SodiumMixin {
    @ModifyReturnValue(method="getThreadCount()I",at=@At("RETURN"),require=0)
    private static int vesper$limit(int count){
        return ThreadPlan.limit("sodium",count);
    }
}
