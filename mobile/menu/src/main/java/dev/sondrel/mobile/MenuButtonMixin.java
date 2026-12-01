package dev.sondrel.mobile;

import dev.sondrel.vesperui.MobileMenu;
import dev.sondrel.vesperui.MobileVoice;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({TitleScreen.class, PauseScreen.class})
abstract class MenuButtonMixin extends Screen {
    protected MenuButtonMixin(Component title) { super(title); }

    @Inject(method = "init", at = @At("TAIL"))
    private void vesperMobileButton(CallbackInfo ci) {
        addRenderableWidget(Button.builder(Component.literal("Vesper"), b ->
            minecraft.setScreen(new MobileMenu(this))).bounds(6, 6, 70, 20).build());
        if (minecraft.player != null && MobileVoice.installed()) {
            addRenderableWidget(Button.builder(Component.literal(MobileVoice.label()), b ->
                MobileVoice.toggle(minecraft, this, b)).bounds(width - 146, 6, 140, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Voice chat"), b ->
                MobileVoice.settings(minecraft, this)).bounds(width - 146, 28, 140, 20).build());
        }
    }
}
