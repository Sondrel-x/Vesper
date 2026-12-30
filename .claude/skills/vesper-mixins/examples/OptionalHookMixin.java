package demo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import demo.HookReport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An optional hook. require = 0: if another version moved the call, the game still starts without the feature.
 * The counter makes that visible, because a hook that silently never lands looks like a hook that does nothing.
 * WrapOperation stacks with other mods. A Redirect on the same call would not.
 */
@Mixin(Minecraft.class)
abstract class OptionalHookMixin {
    @WrapOperation(method = "setScreen", require = 0, expect = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;added()V"))
    private void demo$timeOpen(Screen screen, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(screen); // always, exactly once
        HookReport.ran("screen-open", System.nanoTime() - start);
    }
}
