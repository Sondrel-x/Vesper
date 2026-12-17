package vesper.engine.mixin.taskbudget;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.TaskBudgetHook;

/** End this invocation at vanilla's loop guard. Leave poll, Entry.apply and close semantics intact. */
@Pseudo
@Mixin(targets="net.minecraft.class_11980")
abstract class PacketApplyBatcherMixin {
    @ModifyExpressionValue(method="method_74449()V",at=@At(value="INVOKE",target="Ljava/util/Queue;isEmpty()Z"),
            require=0,expect=0)
    private boolean vesperTaskBudget(boolean empty, @Share("started") LocalBooleanRef started) {
        boolean first=!started.get();
        if(first)started.set(true);
        return TaskBudgetHook.stop(this,first,empty);
    }
}
