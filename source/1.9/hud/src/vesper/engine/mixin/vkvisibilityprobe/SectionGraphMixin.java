package vesper.engine.mixin.vkvisibilityprobe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkVisibilityProbe;

/**
 * VulkanMod's section visibility pass (SectionGraph.update, called once per frame from its WorldRenderer). Observe
 * only: timestamps at HEAD and RETURN, never cancels, never touches arguments. Selected only after
 * VkVisibilityTarget confirmed exactly one void instance update method in the installed build, so the
 * descriptor-free selector and bare CallbackInfo are valid; otherwise the plugin skips this mixin and the report
 * says the hook is unavailable.
 */
@Pseudo
@Mixin(targets={VkVisibilityProbe.TARGET,VkVisibilityProbe.LEGACY_TARGET},remap=false)
abstract class SectionGraphMixin {
    @Inject(method="update",at=@At("HEAD"),require=0,expect=0,remap=false)
    private void vesperVisibilityStart(CallbackInfo ci) {
        VkVisibilityProbe.updateStart();
    }

    @Inject(method="update",at=@At("RETURN"),require=0,expect=0,remap=false)
    private void vesperVisibilityEnd(CallbackInfo ci) {
        VkVisibilityProbe.updateEnd(this);
    }
}
