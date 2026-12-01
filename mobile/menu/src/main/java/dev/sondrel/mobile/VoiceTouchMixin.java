package dev.sondrel.mobile;

import dev.sondrel.vesperui.MobileVoice;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class VoiceTouchMixin {
    @Unique private boolean vesperMicDown;

    @Inject(method = "tick", at = @At("TAIL"))
    private void vesperMicTick(CallbackInfo ci) {
        Minecraft mc = (Minecraft)(Object)this;
        boolean down = InputConstants.isKeyDown(mc.getWindow(), 314);
        if (down && !vesperMicDown && mc.player != null && mc.screen == null && MobileVoice.installed()) {
            MobileVoice.toggle(mc, null, null);
        }
        vesperMicDown = down;
    }
}
