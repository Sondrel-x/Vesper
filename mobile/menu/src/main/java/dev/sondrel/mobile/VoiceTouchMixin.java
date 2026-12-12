package dev.sondrel.mobile;

import dev.sondrel.vesperui.MobileVoice;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class VoiceTouchMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void vesperMicPress(long window, int action, KeyEvent key, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (key.key() != 314 || window != mc.getWindow().handle()) return;
        if (mc.player == null || mc.screen != null) return;
        if (action == 1 && MobileVoice.installed()) MobileVoice.toggle(mc, null, null);
        ci.cancel();
    }
}
