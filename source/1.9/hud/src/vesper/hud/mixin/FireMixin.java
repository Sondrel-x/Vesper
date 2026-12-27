package vesper.hud.mixin;
import net.minecraft.class_4603;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import vesper.hud.Setup;

@Mixin(class_4603.class)
class FireMixin {
    @ModifyArg(method="method_23070",at=@At(value="INVOKE",target="Lnet/minecraft/class_4587;method_46416(FFF)V"),index=1,require=0)
    private static float vesperHeight(float y){
        return y-(100-Setup.fireHeight())*.005f;
    }
    @ModifyConstant(method="method_23070",constant=@Constant(floatValue=.9f),require=0)
    private static float vesperFade(float alpha){
        return alpha*((100-Setup.fireFade())/100f);
    }
}
