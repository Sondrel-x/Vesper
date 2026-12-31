package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GameOptions.load: add the emote key before saved keys are read, so Controls lists it and its choice stays. */
@Mixin(class_315.class)
abstract class OptionsKeyMixin {
    @Shadow @Final @Mutable public class_304[] field_1839;

    @Inject(method="method_1636",at=@At("HEAD"))
    private void vesperKeys(CallbackInfo ci) {
        field_1839=vesper.cosmetics.EmoteWheel.register(field_1839);
    }
}
