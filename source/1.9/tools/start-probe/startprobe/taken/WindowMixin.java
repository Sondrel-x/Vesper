package startprobe.taken;

import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** For the start "hook": another mod that makes the game's window itself. With the usual priority it gets the call, not vkgame. */
@Mixin(targets="net.minecraft.class_1041")
abstract class WindowMixin{
    @Redirect(method="<init>(Lnet/minecraft/class_3678;Lnet/minecraft/class_323;Lnet/minecraft/class_543;Ljava/lang/String;Ljava/lang/String;)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",remap=false))
    private long otherWindow(int width,int height,CharSequence title,long monitor,long share){
        return GLFW.glfwCreateWindow(width,height,title,monitor,share);
    }
}
