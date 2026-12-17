package vesper.engine.mixin.threadplan;

import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.EngineReport;
import vesper.engine.ThreadPlanHook;

/** Attach to both the initial report and any final report requested by another module. */
@Mixin(value=EngineReport.class,remap=false)
abstract class ReportMixin {
    @ModifyExpressionValue(method="write",at=@At(value="INVOKE",
            target="Lvesper/engine/EngineReport;json(Ljava/util/Map;Lvesper/engine/TaskBudget;Lvesper/engine/LightBudget;)Lcom/google/gson/JsonObject;"),
            require=0,expect=0)
    private static JsonObject vesperThreadReport(JsonObject root,@Local(argsOnly=true) Path path) {
        ThreadPlanHook.report(root,path);
        return root;
    }
}
