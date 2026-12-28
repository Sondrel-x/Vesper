package vesper.hud.mixin;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** End of MinecraftClient.render(boolean): every frame, title screen included (the benchmark joins from the title screen).
 *  The HUD's own hook, so the HUD works with or without Vesper Engine installed. */
@Mixin(class_310.class)
class FrameMixin{
    @Inject(method="method_1574",at=@At("TAIL"),require=0)
    private void vesperSetup(CallbackInfo ci){vesper.hud.Setup.tick();}
    @Inject(method="method_1523",at=@At("TAIL"),require=0)
    private void vesperHudFrame(boolean tick,CallbackInfo ci){vesper.hud.BenchJoin.frame();}
}
