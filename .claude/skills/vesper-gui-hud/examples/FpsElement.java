package demo;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** HUD text that is laid out only when the value changes, not every frame. Drawing runs on the render thread only. */
final class FpsElement implements HudElement {
    private int shown = -1, width;
    private FormattedCharSequence text;

    @Override public void render(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        if (!DemoClient.visible || mc.options.hideGui) return;
        int fps = mc.getFps();
        if (fps != shown || text == null) {
            shown = fps;
            text = Component.literal(fps + " FPS").getVisualOrderText();
            width = mc.font.width(text);
        }
        g.fill(4, 4, 10 + width, 16, 0x90000000);         // ARGB: the first two digits are opacity
        g.drawString(mc.font, text, 7, 6, 0xFFFFFFFF);    // 0xFFFFFF would be invisible
    }
    void clear() { shown = -1; text = null; }
}
