package vesper.engine.mixin.regionscan;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import vesper.engine.RegionScan;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion$DeviceResources",remap=false)
abstract class ResourcesMixin {
    @Unique private long vesper$retainedAt;

    @WrapMethod(method="shouldDelete()Z",require=0,expect=0)
    private boolean vesper$check(Operation<Boolean> original) {
        if(RegionScan.reuse(vesper$retainedAt))return false;
        boolean delete=original.call();
        vesper$retainedAt=delete ? 0 : RegionScan.epoch();
        return delete;
    }
}
