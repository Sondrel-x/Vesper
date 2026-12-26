package vesper.engine.mixin.vkgame;

import org.spongepowered.asm.mixin.Mixin;

/** vkgame next to Sodium: empty. It brings the class to VkSodiumHooks (Place.CHUNKS), which makes the change. */
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",priority=500,remap=false)
abstract class SodiumChunksMixin{}
