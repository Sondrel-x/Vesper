package vesper.engine.mixin.cullreuse;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.CullReuseHook;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.RenderSection",remap=false)
abstract class RenderSectionMixin {
    @Inject(method="setAdjacentNode(ILnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;)V",
            at=@At("HEAD"),require=0,expect=0)
    private void vesper$links(CallbackInfo ci) { CullReuseHook.linksChanged(); }

    @Inject(method="delete()V",at=@At("HEAD"),require=0,expect=0)
    private void vesper$delete(CallbackInfo ci) { CullReuseHook.linksChanged(); }

    @ModifyReturnValue(method="setInfo(Lnet/caffeinemc/mods/sodium/client/render/chunk/data/BuiltSectionInfo;)Z",
            at=@At("RETURN"),require=0,expect=0)
    private boolean vesper$info(boolean changed) {
        if(changed)CullReuseHook.infoChanged();
        return changed;
    }
}
