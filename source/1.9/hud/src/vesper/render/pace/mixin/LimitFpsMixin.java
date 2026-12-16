package vesper.render.pace.mixin;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** RenderSystem.limitDisplayFPS: precise cadence instead of the coarse wait (vesper.render.pace.FramePacer). */
@Mixin(value=RenderSystem.class,remap=false)
class LimitFpsMixin{
    @Inject(method="limitDisplayFPS",at=@At("HEAD"),cancellable=true)
    private static void vesperPace(int fps,CallbackInfo ci){
        if(vesper.render.pace.FramePacer.ON&&vesper.render.pace.PaceClock.paces(fps)){vesper.render.pace.FramePacer.limit(fps);ci.cancel();}
    }
}
