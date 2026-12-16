package vesper.render.startup.mixin;

import java.util.concurrent.CompletableFuture;
import net.minecraft.class_310;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import vesper.render.startup.StartupTimer;

@Mixin(class_310.class)
public abstract class StartupMixin{
    @Unique private long vesper$reloadStart;

    @Inject(method="<init>(Lnet/minecraft/class_542;)V",at=@At("RETURN"),require=0)
    private void vesper$init(CallbackInfo ci){StartupTimer.init();}

    @Inject(method="method_53465(Lnet/minecraft/class_310$class_8764;)V",at=@At("HEAD"),require=0)
    private void vesper$loaded(CallbackInfo ci){StartupTimer.loaded();}

    @Inject(method="method_1481(Lnet/minecraft/class_638;)V",at=@At("HEAD"),require=0)
    private void vesper$join(CallbackInfo ci){StartupTimer.join();}

    @Inject(method="method_1523(Z)V",at=@At("RETURN"),require=0)
    private void vesper$frame(CallbackInfo ci){StartupTimer.frame((class_310)(Object)this);}

    @Inject(method="method_36561(ZLnet/minecraft/class_310$class_8764;)Ljava/util/concurrent/CompletableFuture;",at=@At("HEAD"),require=0)
    private void vesper$start(CallbackInfoReturnable<CompletableFuture<?>> cir){
        vesper$reloadStart=StartupTimer.reloadStart();
    }

    @Inject(method="method_36561(ZLnet/minecraft/class_310$class_8764;)Ljava/util/concurrent/CompletableFuture;",at=@At("RETURN"),require=0)
    private void vesper$observe(CallbackInfoReturnable<CompletableFuture<?>> cir){
        StartupTimer.observe(vesper$reloadStart,cir.getReturnValue());
    }
}
