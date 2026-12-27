package vesper.branding.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.branding.*;

@Mixin(class_425.class)
abstract class SplashMixin {
    @Shadow private float field_17770;
    @Unique private boolean vesper$failed;

    // Only paint over an active overlay. Never cancel reload, error or removal logic.
    @Inject(method="method_25394(Lnet/minecraft/class_332;IIF)V",at=@At("RETURN"))
    private void vesper$paint(class_332 g,int x,int y,float delta,CallbackInfo ci){
        if(vesper$failed||!Branding.LOADING)return;
        try{
            if(class_310.method_1551().method_18506()==(Object)this)Splash.draw(g,field_17770);
        }catch(RuntimeException|LinkageError failure){
            vesper$failed=true;
        }
    }
}
