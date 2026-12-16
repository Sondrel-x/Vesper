package vesper.render.gui.mixin;
import net.minecraft.class_757;
import net.minecraft.class_9779;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** GameRenderer.render / renderWorld: skip the world pass while a saved paused image is valid (vesper.render.gui.WorldReuse). */
@Mixin(class_757.class)
class GameRendererReuseMixin{
    @Inject(method="method_3192",at=@At("HEAD"))
    private void vesperReuseFrame(class_9779 tick,boolean render,CallbackInfo ci){vesper.render.gui.WorldReuse.frameStart();}
    @Inject(method="method_3188",at=@At("HEAD"),cancellable=true)
    private void vesperReuseSkip(class_9779 tick,CallbackInfo ci){if(vesper.render.gui.WorldReuse.skipWorld())ci.cancel();}
    @Inject(method="method_3188",at=@At("TAIL"))
    private void vesperReuseDrawn(class_9779 tick,CallbackInfo ci){vesper.render.gui.WorldReuse.worldDrawn();}
}
