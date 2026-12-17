package vesper.engine.mixin.lightscan;

import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.EngineReport;
import vesper.engine.LightScan;

// Selected only when lightscan is enabled. Reuse EngineReport's single writer.
@Mixin(value=EngineReport.class,remap=false)
abstract class LightScanReportMixin {
    @Inject(method="json(Ljava/util/Map;Lvesper/engine/TaskBudget;Lvesper/engine/LightBudget;Lvesper/engine/FarBudget;)Lcom/google/gson/JsonObject;",
            at=@At("RETURN"),require=0)
    private static void vesperLightTotals(CallbackInfoReturnable<JsonObject> result){
        JsonObject entry=result.getReturnValue().getAsJsonObject("modules").getAsJsonObject("lightscan");
        if(entry!=null)LightScan.report(entry);
    }

    // After the initial write, the remaining state tests gate the shutdown hook.
    @ModifyExpressionValue(method="onInitializeClient",
            slice=@Slice(from=@At(value="INVOKE",target="Lvesper/engine/EngineReport;write(Ljava/nio/file/Path;Ljava/util/Map;Lvesper/engine/TaskBudget;Lvesper/engine/LightBudget;)V")),
            at=@At(value="INVOKE",target="Lvesper/engine/Modules$State;on()Z",ordinal=0),require=0)
    private boolean vesperIncludeLightScan(boolean enabled){return true;}
}
