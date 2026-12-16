package vesper.cosmetics.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.cosmetics.WorldTrails;
import vesper.cosmetics.Cosmetics;
import vesper.cosmetics.Bench;

@Mixin(class_761.class)
abstract class WorldTrailMixin {
    @Inject(method="method_72916",at=@At("TAIL"))
    private void vesperTrails(class_4587 matrices,class_11658 world,class_11659 queue,CallbackInfo ci){
        WorldTrails.draw(matrices,world,queue);
        Bench.draw(matrices,world,queue);
        Cosmetics.endFrame();
    }
}
