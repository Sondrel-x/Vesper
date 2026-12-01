package vesper.cosmetics.mixin;
import vesper.cosmetics.Wardrobe;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(class_355.class)
class TabMixin {
    @Inject(method="method_1918",at=@At("RETURN"),cancellable=true)
    private void vesperBadge(class_640 entry, CallbackInfoReturnable<class_2561> result) {
        String style = Wardrobe.styleFor(entry.method_2966().id());
        if (style != null) result.setReturnValue(class_2561.method_43473()
            .method_10852(Wardrobe.badge(style)).method_27693(" ").method_10852(result.getReturnValue()));
    }
}
