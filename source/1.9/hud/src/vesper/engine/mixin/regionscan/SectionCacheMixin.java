package vesper.engine.mixin.regionscan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.ReferenceCollection;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.RegionScan;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache",remap=false)
abstract class SectionCacheMixin {
    @WrapOperation(method="cleanup()V",at=@At(value="INVOKE",
            target="Lit/unimi/dsi/fastutil/objects/ReferenceCollection;removeIf(Ljava/util/function/Predicate;)Z"),
            require=0,expect=0)
    private boolean vesper$expire(ReferenceCollection<?> entries,Predicate<Object> expired,Operation<Boolean> original) {
        assert com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread();
        return !RegionScan.skipCleanup(entries,expired) && original.call(entries,expired);
    }
}
