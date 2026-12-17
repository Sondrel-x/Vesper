package vesper.render.mixin;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** End of MinecraftClient.render(boolean): every frame, title screen included. */
@Mixin(class_310.class)
class FrameMixin{
    @Inject(method="method_1523",at=@At("TAIL"),require=0)
    private void vesperRenderFrame(boolean tick,CallbackInfo ci){vesper.engine.AdaptiveTerrain.frame();vesper.render.VesperRender.frame();}
}
