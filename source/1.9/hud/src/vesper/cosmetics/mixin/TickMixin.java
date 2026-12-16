package vesper.cosmetics.mixin;
import vesper.cosmetics.Wardrobe;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(class_310.class)
class TickMixin {
    @Inject(method="method_1574",at=@At("TAIL"))
    private void vesperTick(CallbackInfo info) { Wardrobe.tick(class_310.method_1551()); vesper.cosmetics.Showcase.tick(class_310.method_1551()); vesper.party.ServerStatus.tick(class_310.method_1551()); }
}
