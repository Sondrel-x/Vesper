package vesper.render.gui.mixin;
import net.minecraft.class_7172;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** SimpleOption.setValue: any option change (FOV, brightness, distance ...) redraws the world. */
@Mixin(class_7172.class)
class OptionReuseMixin{
    @Inject(method="method_41748",at=@At("TAIL"))
    private void vesperReuseOption(Object value,CallbackInfo ci){vesper.render.gui.WorldReuse.optionChanged();}
}
