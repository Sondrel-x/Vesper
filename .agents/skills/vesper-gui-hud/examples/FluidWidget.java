package demo;

import java.util.function.Supplier;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRendering;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;

/** Add it in Screen.init() with addRenderableOnly(...). */
public record FluidWidget(SingleFluidStorage tank, int x, int y, int width, int height, Supplier<BlockPos> pos) implements Renderable {
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        FluidVariant fluid = tank.variant;
        long amount = tank.amount, capacity = tank.getCapacity();
        if (fluid.isBlank() || amount <= 0 || capacity <= 0) return;
        TextureAtlasSprite sprite = FluidVariantRendering.getSprite(fluid);
        if (sprite == null) return;

        Minecraft mc = Minecraft.getInstance();
        int color = ARGB.opaque(FluidVariantRendering.getColor(fluid, mc.level, pos.get()));
        int filled = Math.clamp(Math.round(height * (double) amount / capacity), 1, height);
        int bottom = y + height, size = 16;

        // Whole tiles from the bottom up; the scissor cuts the partial ones.
        g.enableScissor(x, bottom - filled, x + width, bottom);
        for (int ty = bottom - size; ty > bottom - filled - size; ty -= size)
            for (int tx = x; tx < x + width; tx += size)
                g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, tx, ty, size, size, color);
        g.disableScissor();

        if (mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < bottom)
            g.setTooltipForNextFrame(mc.font, Component.literal(
                    amount * 1000 / FluidConstants.BUCKET + " / " + capacity * 1000 / FluidConstants.BUCKET + " mB"), mouseX, mouseY);
    }
}
