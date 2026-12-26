package vesper.engine.mixin.vkgame;

import org.spongepowered.asm.mixin.Mixin;

/** vkgame next to Sodium: empty. It brings the class to VkSodiumHooks (Place.DEVICE), which makes the change. */
@Mixin(targets="net.caffeinemc.mods.sodium.client.gl.device.RenderDevice",priority=500,remap=false)
interface SodiumDeviceMixin{}
