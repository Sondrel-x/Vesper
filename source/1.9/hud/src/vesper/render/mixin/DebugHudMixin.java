package vesper.render.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** DebugHud.render: refresh the F3 text 4 times a second (vesper.render.DebugThrottle). */
@Mixin(class_340.class)
class DebugHudMixin{
    @Inject(method="method_1846",at=@At("HEAD"),require=1)
    private void vesperF3Frame(class_332 context,CallbackInfo ci){vesper.render.DebugThrottle.beginFrame();}
    @WrapOperation(method="method_1846",at=@At(value="INVOKE",target="Lnet/minecraft/class_11632;method_72751(Lnet/minecraft/class_11630;Lnet/minecraft/class_1937;Lnet/minecraft/class_2818;Lnet/minecraft/class_2818;)V"),require=1)
    private void vesperF3Entry(class_11632 entry,class_11630 lines,class_1937 world,class_2818 clientChunk,class_2818 chunk,Operation<Void> original){
        vesper.render.DebugThrottle.render(entry,lines,world,clientChunk,chunk,original);
    }
}
