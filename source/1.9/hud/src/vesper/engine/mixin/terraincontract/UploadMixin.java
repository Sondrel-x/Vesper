package vesper.engine.mixin.terraincontract;

import net.minecraft.class_11515;
import net.minecraft.class_9799;
import net.minecraft.class_9801;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.bridge.TerrainContractHook;

/**
 * ChunkRenderData.upload(layer, builtBuffer, sectionPos): HEAD publishes the section mesh (and copies it into the
 * replay while the built buffer is valid); RETURN ties it to vanilla's vertex buffer. uploadIndexBuffer HEAD: a
 * translucent re-sort, mirrored into the replay. Read only. Handler names must not end in "$vesper$resort" (the
 * vesperterrain resort check matches that suffix).
 */
@Mixin(targets="net.minecraft.class_11516")
abstract class UploadMixin {
    @Inject(method="method_72031", at=@At("HEAD"), require=0, expect=0)
    private void vesper$contractUpload(class_11515 layer, class_9801 built, long sectionPos, CallbackInfo ci) {
        TerrainContractHook.beforeUpload(layer, built, sectionPos);
    }

    @Inject(method="method_72031", at=@At("RETURN"), require=0, expect=0)
    private void vesper$contractKey(class_11515 layer, class_9801 built, long sectionPos, CallbackInfo ci) {
        TerrainContractHook.afterUpload(this, layer);
    }

    @Inject(method="method_72030", at=@At("HEAD"), require=0, expect=0)
    private void vesper$contractSort(class_11515 layer, class_9799.class_9800 buffer, long sectionPos, CallbackInfo ci) {
        TerrainContractHook.beforeIndexUpload(this, layer, buffer, sectionPos);
    }
}
