package vesper.engine.mixin.sodiumbridge;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.bridge.SodiumBridge;

/** Sodium 0.8.12: sections leaving the renderer, and each frame's visible sections. Observe only. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",remap=false)
abstract class SectionMixin {
    @Inject(method="onSectionRemoved(III)V",at=@At("HEAD"),require=0,expect=0,remap=false)
    private void vesperBridge$removed(int x, int y, int z, CallbackInfo ci) {
        SodiumBridge.removed(x,y,z);
    }

    @Inject(method="destroy()V",at=@At("HEAD"),require=0,expect=0,remap=false)
    private void vesperBridge$destroyed(CallbackInfo ci) {
        SodiumBridge.destroyed();
    }

    @Inject(method="renderLayer",at=@At("HEAD"),require=0,expect=0,remap=false)
    private void vesperBridge$rendering(CallbackInfo ci) {
        SodiumBridge.rendering(this);
    }
}
