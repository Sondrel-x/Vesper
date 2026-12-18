package vesper.engine.mixin.uploadbudget;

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
