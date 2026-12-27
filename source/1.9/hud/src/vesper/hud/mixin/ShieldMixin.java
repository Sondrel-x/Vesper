package vesper.hud.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.hud.Setup;

@Mixin(class_759.class)
class ShieldMixin {
    // First-person renderer pops this hand's matrix immediately after submission.
    @Inject(method="method_3233",at=@At("HEAD"),require=0)
    private void vesperShield(class_1309 entity,class_1799 item,class_811 mode,class_4587 pose,
                              class_11659 queue,int light,CallbackInfo ci){
        if(item.method_7909()==class_1802.field_8255)
            pose.method_46416(0,(Setup.shieldHeight()-100)*.003f,0);
    }
}
