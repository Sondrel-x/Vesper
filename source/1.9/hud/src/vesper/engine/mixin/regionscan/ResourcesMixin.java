package vesper.engine.mixin.regionscan;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

// Still registered in vesper-engine.mixins.json. No injection or instance state.
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion$DeviceResources",remap=false)
abstract class ResourcesMixin {}
