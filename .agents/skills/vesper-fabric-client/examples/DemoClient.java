package demo;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** A client-only entry point: a key, a HUD element, and state that is cleared when the player leaves. */
public class DemoClient implements ClientModInitializer {
    static boolean visible = true;

    @Override public void onInitializeClient() {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("demo", "main"));
        var toggle = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.demo.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) visible = !visible; // consumeClick: every press counts once, even two in a tick
        });
        var fps = new FpsElement();
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("demo", "fps"), fps);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> fps.clear());
    }
}
