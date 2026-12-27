package vesper.play.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.play.*;

/** Vesper's main menu on Minecraft's title screen. In the vanilla look each hook does nothing. */
@Mixin(class_442.class)
abstract class TitleMixin extends class_437 implements TitleHost {
    protected TitleMixin(class_2561 title){super(title);}
    @Unique private PlayMenu vesperMenu;
    @Shadow private class_2561 method_44692(){throw new AssertionError();}

    @Override public void vesperAdd(class_339 widget){method_37063(widget);}
    @Override public void vesperRemove(class_339 widget){method_37066(widget);}
    @Override public void vesperRebuild(){method_41843();}
    @Override public class_2561 vesperNoMultiplayer(){return method_44692();}

    @Inject(method="method_25426",at=@At("TAIL"))
    private void vesperInit(CallbackInfo ci){
        if(vesperMenu==null)vesperMenu=new PlayMenu((class_442)(Object)this,this);
        vesperMenu.init();
    }
    @Inject(method="method_25393",at=@At("HEAD"))
    private void vesperTick(CallbackInfo ci){if(vesperMenu!=null)vesperMenu.tick();}
    @Inject(method="method_25432",at=@At("HEAD"))
    private void vesperClose(CallbackInfo ci){if(vesperMenu!=null)vesperMenu.close();}

    /** After the panorama, before the buttons. */
    @Inject(method="method_25394",at=@At(value="INVOKE",target="Lnet/minecraft/class_437;method_25394(Lnet/minecraft/class_332;IIF)V"))
    private void vesperBackground(class_332 g,int mx,int my,float delta,CallbackInfo ci){if(vesperMenu!=null)vesperMenu.background(g);}
    /** The large logo would lie under the top bar and the player. */
    @WrapOperation(method="method_25394",at=@At(value="INVOKE",target="Lnet/minecraft/class_8020;method_48209(Lnet/minecraft/class_332;IF)V"))
    private void vesperLogo(class_8020 logo,class_332 g,int width,float alpha,Operation<Void> original){
        if(vesperMenu==null||!vesperMenu.showing())original.call(logo,g,width,alpha);
    }
    @WrapOperation(method="method_25394",at=@At(value="INVOKE",target="Lnet/minecraft/class_8519;method_51453(Lnet/minecraft/class_332;ILnet/minecraft/class_327;F)V"))
    private void vesperSplash(class_8519 splash,class_332 g,int width,class_327 font,float alpha,Operation<Void> original){
        if(vesperMenu==null||!vesperMenu.showing())original.call(splash,g,width,font,alpha);
    }
    @WrapOperation(method="method_25394",at=@At(value="INVOKE",target="Lnet/minecraft/class_4399;method_25394(Lnet/minecraft/class_332;IIF)V"))
    private void vesperRealms(class_4399 notices,class_332 g,int mx,int my,float delta,Operation<Void> original){
        if(vesperMenu==null)original.call(notices,g,mx,my,delta);
        else vesperMenu.realmsNotices(g,()->original.call(notices,g,mx,my,delta));
    }
}
