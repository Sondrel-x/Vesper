package vesper.engine.mixin.uploadbudget;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import vesper.engine.UploadBudget;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",remap=false)
abstract class UploadMixin {
    @Unique private final UploadBudget.Drain vesperDrain=new UploadBudget.Drain();

    // Sodium 0.8.12 reads the awaited collector count in either the
    // immediate branch (ordinal 0) or the normal branch (ordinal 1).
    @ModifyExpressionValue(method="updateChunks(Z)V",require=0,expect=0,remap=false,at={
            @At(value="INVOKE",ordinal=0,target="Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/executor/ChunkJobCollector;getSubmittedTaskCount()I"),
            @At(value="INVOKE",ordinal=1,target="Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/executor/ChunkJobCollector;getSubmittedTaskCount()I")})
    private int vesperBlocking(int count) {
        vesperDrain.blocking(count);
        return count;
    }

    // Empty meshes can bypass the collector entirely.
    @Inject(method="submitSectionTask",require=0,expect=0,
            at=@At(value="INVOKE",target="Ljava/util/concurrent/ConcurrentLinkedDeque;add(Ljava/lang/Object;)Z"))
    private void vesperDirect(CallbackInfo ci) {
        vesperDrain.directResult();
    }

    @WrapMethod(method="uploadChunks()V",require=0,expect=0,remap=false)
    private void vesperUpload(Operation<Void> original) {
        vesperDrain.upload(() -> original.call());
    }

    @Redirect(method="collectChunkBuildResults()Ljava/util/ArrayList;",require=0,expect=0,
            at=@At(value="INVOKE",target="Ljava/util/concurrent/ConcurrentLinkedDeque;poll()Ljava/lang/Object;"))
    private Object vesperPoll(ConcurrentLinkedDeque<?> results) {
        return vesperDrain.poll(results);
    }
}
