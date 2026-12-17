package vesper.engine.mixin.renderstack;

import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import vesper.engine.RenderStack;

/** Sodium 0.8.x EntityRenderer.renderCuboid: same MemoryStack, without the per-cuboid ThreadLocal lookup. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.immediate.model.EntityRenderer", remap = false)
abstract class CuboidStackMixin {
    @Redirect(method = "renderCuboid", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/system/MemoryStack;stackPush()Lorg/lwjgl/system/MemoryStack;"), require = 0, expect = 0)
    private static MemoryStack vesperPush() { return RenderStack.push(); }
}
