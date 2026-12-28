package vesper.play.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.play.MenuLook;

/** The bar while a world loads. */
@Mixin(class_3928.class)
abstract class LoadingMixin {
    @Inject(method="method_72799",at=@At("HEAD"),cancellable=true)
    private void vesperBar(class_332 g,int x,int y,int w,int h,float done,CallbackInfo ci){
        if(MenuLook.progress(g,(class_437)(Object)this,x,y,w,h,done))ci.cancel();
    }
}
