package vesper.engine.mixin.vesperterrain;

import net.minecraft.class_11515;
import net.minecraft.class_9799;
import net.minecraft.class_9801;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VesperTerrain;

/**
 * ChunkRenderData.upload(layer, builtBuffer, sectionPos): vanilla's meshing result reaching the GPU. HEAD copies the
 * vertices (and, for translucent, the sorted quad indices) into the arena while the built buffer is still valid;
 * RETURN keys the copy by vanilla's vertex buffer.
 * ChunkRenderData.uploadIndexBuffer(layer, buffer, sectionPos): vanilla's translucent re-sort result; HEAD mirrors it.
 * It is require=0 like the others (fail-open), so EngineMixinPlugin.postApply checks the transformed method really
 * calls vesper$resort; translucent is never taken over without that (VesperTerrainPlan.resortHookInstalled).
 * Keep the handler name: the check matches it.
 */
@Mixin(targets="net.minecraft.class_11516")
abstract class UploadMixin {
    @Inject(method="method_72031", at=@At("HEAD"), require=0, expect=0)
    private void vesper$mirror(class_11515 layer, class_9801 built, long sectionPos, CallbackInfo ci) {
        VesperTerrain.beforeUpload(layer, built, sectionPos);
    }

    @Inject(method="method_72031", at=@At("RETURN"), require=0, expect=0)
    private void vesper$key(class_11515 layer, class_9801 built, long sectionPos, CallbackInfo ci) {
        VesperTerrain.afterUpload(this, layer);
    }

    @Inject(method="method_72030", at=@At("HEAD"), require=0, expect=0)
    private void vesper$resort(class_11515 layer, class_9799.class_9800 buffer, long sectionPos, CallbackInfo ci) {
        VesperTerrain.beforeIndexUpload(this, layer, buffer, sectionPos);
    }
}
