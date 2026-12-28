package vesper.hud.mixin;

import net.minecraft.class_765;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import vesper.hud.Setup;

@Mixin(class_765.class)
class LightMixin {
    // 1.21.11 lightmap uniform for night vision, after vanilla effect selection.
    @ModifyVariable(method="method_3313",at=@At("LOAD"),index=13,require=0)
    private float vesperBrightness(float vanilla){return Setup.light(vanilla);}
}
