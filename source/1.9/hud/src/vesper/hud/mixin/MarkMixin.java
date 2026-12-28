package vesper.hud.mixin;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.hud.Setup;

@Mixin(class_437.class)
class MarkMixin {
    @Inject(method="method_47413",at=@At("TAIL"),require=0)
    private void vesperMark(class_332 g,int x,int y,float delta,CallbackInfo ci){
        Object screen=this;
        if(vesper.play.VesperBypassRender.active(screen))return;
        if(screen instanceof class_490 || screen instanceof class_429)Setup.mark(g);
    }
}
