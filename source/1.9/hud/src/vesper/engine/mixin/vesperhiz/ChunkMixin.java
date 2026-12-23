package vesper.engine.mixin.vesperhiz;

import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.class_1923;
import net.minecraft.class_2540;
import net.minecraft.class_2818;
import net.minecraft.class_631;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.VesperHiz;

/**
 * ClientChunkManager chunk lifecycle: unload drops a chunk, loadChunkFromPacket may replace an already loaded one, and
 * updateLoadDistance rebuilds the chunk map dropping chunks out of range - blocks vanish without per-block
 * notifications, so cached depth from before is discarded. Handler names carry VesperHiz.UNLOAD_HANDLER /
 * CHUNK_DATA_HANDLER / DISTANCE_HANDLER: VesperHiz refuses to cull unless they were merged.
 */
@Mixin(class_631.class)
abstract class ChunkMixin {
    @Inject(method="method_2859(Lnet/minecraft/class_1923;)V", at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$unloaded(class_1923 pos, CallbackInfo ci) {
        VesperHiz.chunkUnloaded(pos.field_9181, pos.field_9180);
    }

    @Inject(method="method_16020(IILnet/minecraft/class_2540;Ljava/util/Map;Ljava/util/function/Consumer;)Lnet/minecraft/class_2818;",
            at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$chunkdata(int x, int z, class_2540 buf, Map<?, ?> heightmaps, Consumer<?> consumer,
                                     CallbackInfoReturnable<class_2818> cir) {
        VesperHiz.chunkUnloaded(x, z); // the previous contents of this column (if any) are replaced wholesale
    }

    @Inject(method="method_20180(I)V", at=@At("HEAD"), require=0, expect=0)
    private void vesperhiz$distance(int loadDistance, CallbackInfo ci) {
        VesperHiz.worldChanged();
    }
}
