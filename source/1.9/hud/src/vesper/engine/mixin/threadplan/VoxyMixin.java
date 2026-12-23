package vesper.engine.mixin.threadplan;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import vesper.engine.ThreadPlan;

@Pseudo
@Mixin(targets="me.cortex.voxy.common.thread.UnifiedServiceThreadPool",remap=false)
abstract class VoxyMixin {
    @ModifyVariable(method="setNumThreads(I)Z",at=@At("HEAD"),argsOnly=true,index=1,require=0)
    private int vesper$limit(int count){
        return ThreadPlan.limit("voxy",count);
    }
}
