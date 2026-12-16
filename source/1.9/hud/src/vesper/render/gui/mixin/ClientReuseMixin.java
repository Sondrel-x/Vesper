package vesper.render.gui.mixin;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** End of MinecraftClient.render: check skipped frames were restored; drive the self-test. */
@Mixin(class_310.class)
class ClientReuseMixin{
    @Inject(method="method_1523",at=@At("TAIL"))
    private void vesperReuseEnd(boolean tick,CallbackInfo ci){vesper.render.gui.WorldReuse.frameEnd();vesper.render.gui.GuiSelfTest.frame();if(vesper.render.gl.GlStats.ON)vesper.render.gl.GlStats.frame();vesper.render.pace.FramePacer.frame();}
}
