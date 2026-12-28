package vesper.branding.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.branding.*;

@Mixin(class_425.class)
abstract class SplashMixin {
    @Shadow private float field_17770;
    @Shadow @Final private boolean field_18219;
    @Shadow private long field_17771;
    @Unique private boolean vesper$failed;

    // Only paint over an active overlay. Never cancel reload, error or removal logic.
    @Inject(method="method_25394(Lnet/minecraft/class_332;IIF)V",at=@At("RETURN"))
    private void vesper$paint(class_332 g,int x,int y,float delta,CallbackInfo ci){
        if(field_18219||vesper$failed||!Branding.LOADING)return;
        try{
            if(class_310.method_1551().method_18506()!=(Object)this)return;
            // Startup stays solid for the first second after completion, then fades for one second.
            if(!vesper.play.MenuLook.splash())return;
            float opacity=field_17771<0?1f:Math.clamp(2f-(class_156.method_658()-field_17771)/1000f,0f,1f);
            if(opacity>0)Splash.draw(g,field_17770,opacity);
        }catch(RuntimeException|LinkageError failure){
            vesper$failed=true;
            System.getLogger("vesper.branding").log(System.Logger.Level.WARNING,"Vesper splash disabled",failure);
        }
    }
}
