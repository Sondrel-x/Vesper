package vesper.engine.mixin.threadplan;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.ThreadPlanHook;

/** C2ME can persist numeric property overrides when flushing its TOML. Limit only the pool read. */
@Pseudo
@Mixin(targets="com.ishland.c2me.base.common.GlobalExecutors",remap=false)
abstract class ExecutorMixin {
    @ModifyExpressionValue(method="<clinit>",at=@At(value="FIELD",
            target="Lcom/ishland/c2me/base/ModuleEntryPoint;globalExecutorParallelism:J"),require=0,expect=0)
    private static long vesperParallelism(long stock) {
        return stock>0&&stock<=Integer.MAX_VALUE ? ThreadPlanHook.limit("c2me",(int)stock) : stock;
    }
}
