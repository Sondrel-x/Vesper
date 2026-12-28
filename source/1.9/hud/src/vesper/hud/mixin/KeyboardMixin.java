package vesper.hud.mixin;
import vesper.hud.Hud;
import vesper.hud.Menu;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(class_309.class)
class KeyboardMixin {
    @Inject(method="method_1466",at=@At("HEAD"),cancellable=true)
    private void vesperMenu(long window,int action,class_11908 key,CallbackInfo ci){
        var mc=Hud.game();if(action!=1||window!=mc.method_22683().method_4490())return;
        if(mc.field_1724==null){
            if(key.comp_4795()==344&&mc.field_1755 instanceof class_442&&mc.method_18506()==null
                &&vesper.hud.Setup.reopen(mc.field_1755))ci.cancel();
            return;
        }
        if(key.comp_4795()==296&&mc.field_1755==null)vesper.hud.Setup.toggleBrightness();
        if(key.comp_4795()!=344)return;
        if(mc.field_1755==null){mc.method_1507(Menu.shortcut());ci.cancel();}
        else if(mc.field_1755 instanceof Menu){mc.method_1507(null);ci.cancel();}
    }
}
