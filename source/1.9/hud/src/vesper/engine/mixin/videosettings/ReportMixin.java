package vesper.engine.mixin.videosettings;

import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.EngineReport;
import vesper.engine.settings.VideoStats;

@Mixin(value=EngineReport.class,remap=false)
abstract class ReportMixin {
    // This mixin is selected only when videosettings is enabled. Include it in
    // the existing shutdown write even when no other module collects counters.
    @ModifyExpressionValue(method="onInitializeClient",require=0,
            slice=@Slice(from=@At(value="INVOKE",target="Lvesper/engine/EngineReport;write(Ljava/nio/file/Path;Ljava/util/Map;Lvesper/engine/TaskBudget;Lvesper/engine/LightBudget;)V")),
            at=@At(value="INVOKE",target="Lvesper/engine/Modules$State;on()Z"))
    private boolean vesperCountVideo(boolean counting){return true;}

    @Inject(method="json(Ljava/util/Map;Lvesper/engine/TaskBudget;Lvesper/engine/LightBudget;Lvesper/engine/FarBudget;)Lcom/google/gson/JsonObject;",
            at=@At("RETURN"),require=0)
    private static void vesperReport(CallbackInfoReturnable<JsonObject> ci){
        VideoStats.report(ci.getReturnValue());
    }
}
