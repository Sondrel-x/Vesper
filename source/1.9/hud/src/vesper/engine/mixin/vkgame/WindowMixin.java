package vesper.engine.mixin.vkgame;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import vesper.engine.VkGameHost;

/**
 * vkgame: the game's window. Low priority: where another mod wants the same call, it gets it, VkGame notices that a hook
 * is missing, and the game uses OpenGL.
 */
@Mixin(targets="net.minecraft.class_1041",priority=500)
abstract class WindowMixin {
    @Redirect(method="<init>(Lnet/minecraft/class_3678;Lnet/minecraft/class_323;Lnet/minecraft/class_543;Ljava/lang/String;Ljava/lang/String;)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",remap=false),require=0)
    private long vesperWindow(int width,int height,CharSequence title,long monitor,long share){
        return VkGameHost.window(width,height,title,monitor,share);
    }
    @Redirect(method="method_4497(Z)V",at=@At(value="INVOKE",target="Lorg/lwjgl/glfw/GLFW;glfwSwapInterval(I)V",remap=false),require=0)
    private void vesperVsync(int interval){VkGameHost.vsync(interval);}
}
