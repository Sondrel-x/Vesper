package dev.sondrel.vesperui;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Optional Simple Voice Chat integration. No hard dependency or Minecraft
 * names in reflective signatures except Screen (passed as a class literal). */
public final class MobileVoice {
    private static final String ROOT = "de.maxhenkel.voicechat.";
    private MobileVoice() {}
    public static boolean installed() {
        return FabricLoader.getInstance().isModLoaded("voicechat");
    }
    private static Object invokeStatic(String name, String method) throws ReflectiveOperationException {
        return Class.forName(ROOT + name).getMethod(method).invoke(null);
    }
    private static Object state() throws ReflectiveOperationException {
        return invokeStatic("voice.client.ClientManager", "getPlayerStateManager");
    }
    private static boolean flag(Object state, String method) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(state.getClass().getMethod(method).invoke(state));
    }
    private static boolean onboarding() throws ReflectiveOperationException {
        return Boolean.TRUE.equals(invokeStatic("gui.onboarding.OnboardingManager", "isOnboarding"));
    }
    private static boolean voiceActivation() throws ReflectiveOperationException {
        return Boolean.TRUE.equals(invokeStatic("gui.tooltips.MuteTooltipSupplier", "canMuteMic"));
    }
    public static String label() {
        try {
            if (onboarding()) return "Set up voice chat";
            if (!voiceActivation()) return "Mic: push to talk";
            Object s = state();
            if (flag(s,"isDisconnected")) return "Voice: disconnected";
            if (flag(s,"isDisabled")) return "Voice: disabled";
            return flag(s,"isMuted") ? "Unmute microphone" : "Mute microphone";
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return "Voice chat settings";
        }
    }
    public static void settings(Minecraft mc, Screen parent) {
        try {
            if (onboarding()) {
                Class.forName(ROOT+"gui.onboarding.OnboardingManager").getMethod("startOnboarding", Screen.class).invoke(null,parent);
            } else {
                mc.setScreen((Screen)Class.forName(ROOT+"gui.VoiceChatScreen").getConstructor().newInstance());
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            message(mc,"Voice chat controls unavailable with this mod version.");
        }
    }
    public static void toggle(Minecraft mc, Screen parent, Button button) {
        try {
            if (onboarding() || !voiceActivation()) {
                settings(mc,parent);
                return;
            }
            Object s = state();
            if (flag(s,"isDisconnected") || flag(s,"isDisabled")) {
                settings(mc,parent);
                return;
            }
            boolean muted = !flag(s,"isMuted");
            s.getClass().getMethod("setMuted",boolean.class).invoke(s,muted);
            if (button != null) button.setMessage(Component.literal(label()));
            message(mc,flag(s,"isMuted") ? "Microphone muted" : "Microphone unmuted");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            message(mc,"Could not change microphone state.");
        }
    }
    private static void message(Minecraft mc, String text) {
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text),true);
    }
}
