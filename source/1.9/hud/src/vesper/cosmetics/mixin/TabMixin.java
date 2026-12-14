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
        var line = class_2561.method_43473();
        if (style != null) line.method_10852(Wardrobe.badge(style)).method_27693(" ");
        line.method_10852(result.getReturnValue());
        // Include latency in the measured name width so scores and bars keep their space.
        int ping = entry.method_2959();
        int color = ping < 0 ? 0x999999 : ping < 80 ? 0x78dc95 : ping < 160 ? 0xffcd69 : 0xff8181;
        line.method_10852(class_2561.method_43470(ping < 0 ? "  —" : "  "+ping+" ms").method_54663(color));
        result.setReturnValue(line);
    }
}
