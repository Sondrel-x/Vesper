package vesper.engine.mixin.videosettings;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.settings.*;

// Fabric metadata is required to register a Sodium ConfigEntryPoint.
// Provide access from vanilla Options without modifying Sodium.
@Mixin(class_429.class)
abstract class OptionsMixin extends class_437 {
    protected OptionsMixin(class_2561 title){super(title);}

    @Inject(method="method_25426",at=@At("TAIL"),require=0)
    private void vesperOptions(CallbackInfo ci){
        try{
            method_37063(class_4185.method_46430(class_2561.method_43470("Vesper Engine"),
                    b->class_310.method_1551().method_1507(new VideoScreen(this,null)))
                    .method_46434(4,4,96,20).method_46431());
        }catch(RuntimeException|LinkageError e){VideoStats.failures++;}
    }
}
