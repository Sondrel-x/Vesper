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

    @Shadow private class_2561 method_44692(){throw new AssertionError();}

    @Override public void vesperAdd(class_339 widget){method_37063(widget);}
    @Override public void vesperRemove(class_339 widget){method_37066(widget);}
    @Override public void vesperRebuild(){method_41843();}
    @Override public class_2561 vesperNoMultiplayer(){return method_44692();}

    @Inject(method="method_25426",at=@At("TAIL"))
    private void vesperInit(CallbackInfo ci){
        if(MenuLook.nativeEssential()||!MenuLook.choices().vesper(MenuChoices.Surface.MAIN))
            new PlayMenu(this,(class_442)(Object)this,this).wayBack();
    }
    @Inject(method="method_25393",at=@At("TAIL"))
    private void vesperTick(CallbackInfo ci){
        var mc=class_310.method_1551();
        if(mc.field_1755!=this||mc.method_18506()!=null||mc.method_1530()||MenuLook.nativeEssential()||MenuLook.failed()
            ||!MenuLook.choices().vesper(MenuChoices.Surface.MAIN)||!PlayLayout.fits(field_22789,field_22790))return;
        vesper.hud.Setup.tick();
        if(mc.field_1755==this)mc.method_1507(new PlayStage((class_442)(Object)this,this));
    }
}
