package vesper.engine.mixin.entityocclusion;

import net.minecraft.class_761;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.EntityOcclusion;
import vesper.engine.EntityOcclusionHook;

/**
 * WorldRenderer: frame ordering (updateCamera, which runs applyFrustum, before the entity pass), list changes
 * (applyFrustum, reload, setWorld) and the entity render-state pass window (fillEntityRenderStates).
 * Every injection is optional: a missing one leaves the module reporting itself as not engaged.
 */
@Mixin(class_761.class)
abstract class WorldRendererMixin {
    /** updateCamera(camera, frustum, spectator). */
    @Inject(method = "method_74752", at = @At("HEAD"), require = 0, expect = 0)
    private void vesper$occlusionCameraHead(CallbackInfo ci) {
        EntityOcclusion.cameraStarting();
    }

    @Inject(method = "method_74752", at = @At("RETURN"), require = 0, expect = 0)
    private void vesper$occlusionCameraReturn(CallbackInfo ci) {
        EntityOcclusion.cameraUpdated();
    }

    /** applyFrustum(frustum): builtChunks refilled from the section graph. */
    @Inject(method = "method_38551", at = @At("RETURN"), require = 0, expect = 0)
    private void vesper$occlusionListChanged(CallbackInfo ci) {
        EntityOcclusion.listChanged(true);
    }

    /** reload() / setWorld(world): section storage replaced. */
    @Inject(method = {"method_3279", "method_3244"}, at = @At("RETURN"), require = 0, expect = 0)
    private void vesper$occlusionReset(CallbackInfo ci) {
        EntityOcclusion.listChanged(false);
    }

    /** fillEntityRenderStates(camera, frustum, tickCounter, state): the window in which entities may be culled. */
    @Inject(method = "method_72917", at = @At("HEAD"), require = 0, expect = 0)
    private void vesper$occlusionPassBegin(CallbackInfo ci) {
        EntityOcclusionHook.beginPass((class_761) (Object) this);
    }

    @Inject(method = "method_72917", at = @At("RETURN"), require = 0, expect = 0)
    private void vesper$occlusionPassEnd(CallbackInfo ci) {
        EntityOcclusion.end();
    }
}
