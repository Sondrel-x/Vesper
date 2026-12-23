package vesper.engine.mixin.threadplan;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import vesper.engine.ThreadPlan;

@Pseudo
@Mixin(targets="com.ishland.c2me.base.common.GlobalExecutors",remap=false)
abstract class C2MEMixin {
    @ModifyExpressionValue(method="<clinit>",at=@At(value="FIELD",
        target="Lcom/ishland/c2me/base/ModuleEntryPoint;globalExecutorParallelism:J"),require=0)
    private static long vesper$limit(long count){
        return count>Integer.MAX_VALUE||count<=0?count:ThreadPlan.limit("c2me-base",(int)count);
    }

    // Sodium and Voxy already use Java priority 3 for their workers.
    @Inject(method="lambda$static$0(Ljava/lang/Thread;)V",at=@At("RETURN"),require=0)
    private static void vesper$priority(Thread worker,CallbackInfo ci){
        try{
            if(worker.getPriority()>3)worker.setPriority(3);
        }catch(SecurityException ignored){}
    }
}
