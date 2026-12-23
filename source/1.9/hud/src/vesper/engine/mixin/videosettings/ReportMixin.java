package vesper.engine.mixin.videosettings;

import com.google.gson.JsonObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.EngineReport;
import vesper.engine.settings.VideoStats;

@Mixin(value=EngineReport.class,remap=false)
abstract class ReportMixin {
    // This mixin is selected only when videosettings is enabled. Include it in
    // the existing shutdown write even when no other module collects counters.
    @ModifyVariable(method="onInitializeClient",at=@At("STORE"),ordinal=0,require=0)
    private boolean vesperCountVideo(boolean counting){return true;}

    @Inject(method="json(Ljava/util/Map;Lvesper/engine/TaskBudget;Lvesper/engine/LightBudget;Lvesper/engine/FarBudget;)Lcom/google/gson/JsonObject;",
            at=@At("RETURN"),require=0)
    private static void vesperReport(CallbackInfoReturnable<JsonObject> ci){
        JsonObject entry=ci.getReturnValue().getAsJsonObject("modules").getAsJsonObject("videosettings");
        if(entry==null)return;
        entry.addProperty("screenBuilds",VideoStats.opens);
        entry.addProperty("failures",VideoStats.failures);
        if(VideoStats.opens==0||VideoStats.failures!=0){
            entry.addProperty("state","off");
            entry.addProperty("reason",VideoStats.failures!=0?"settings failed":"no settings screen built");
        }
    }
}
