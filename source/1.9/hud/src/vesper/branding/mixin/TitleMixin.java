package vesper.branding.mixin;

import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.branding.Branding;

@Mixin(class_310.class)
abstract class TitleMixin {
    // Shared by window construction and subsequent world/server changes.
    @Inject(method="method_24287()Ljava/lang/String;",at=@At("HEAD"),cancellable=true)
    private void vesper$title(CallbackInfoReturnable<String> result){
        if(Branding.TITLE!=null)result.setReturnValue(Branding.TITLE);
    }
}
