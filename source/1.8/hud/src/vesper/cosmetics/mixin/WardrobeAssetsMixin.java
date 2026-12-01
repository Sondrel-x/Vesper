package vesper.cosmetics.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(class_1065.class)
abstract class WardrobeAssetsMixin {
    // Support plain Fabric Loader profiles as well as profiles with Fabric API's resource loader.
    @ModifyExpressionValue(method="method_45857", at=@At(value="INVOKE",
            target="Lnet/minecraft/class_7665;method_45206([Ljava/lang/String;)Lnet/minecraft/class_7665;"))
    private static class_7665 vesperAssets(class_7665 builder) {
        FabricLoader.getInstance().getModContainer("sonderhud").flatMap(mod->mod.findPath("assets"))
                .ifPresent(path->builder.method_45206("vesper").method_45201(class_3264.field_14188,path));
        return builder;
    }
}
