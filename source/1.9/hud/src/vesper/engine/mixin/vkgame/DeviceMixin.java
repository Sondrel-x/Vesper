package vesper.engine.mixin.vkgame;

import com.mojang.blaze3d.systems.GpuDevice;
import net.minecraft.class_1041;
import net.minecraft.class_11282;
import net.minecraft.class_12136;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.VkGameHost;

/** vkgame: the game's device, and the frame on its way to the screen. Priority as in WindowMixin. */
@Mixin(targets="com.mojang.blaze3d.systems.RenderSystem",priority=500)
abstract class DeviceMixin {
    @Shadow(remap=false) private static GpuDevice DEVICE;
    @Shadow(remap=false) private static String apiDescription;
    @Shadow(remap=false) private static class_11282 dynamicUniforms;
    @Shadow(remap=false) private static class_12136 samplerCache;

    /** The same four steps as the game's, with another device. */
    @Inject(method="initRenderer(JIZLnet/minecraft/class_12289;Z)V",at=@At("HEAD"),cancellable=true,require=0)
    private static void vesperDevice(long window,int verbosity,boolean sync,net.minecraft.class_12289 shaders,boolean labels,CallbackInfo ci){
        GpuDevice device=VkGameHost.device(window);
        if(device==null)return;
        DEVICE=device;
        apiDescription=device.getImplementationInformation();
        dynamicUniforms=new class_11282();
        samplerCache.method_75292();
        ci.cancel();
    }
    @Inject(method="flipFrame(Lnet/minecraft/class_1041;Lnet/minecraft/class_10219;)V",at=@At("HEAD"),require=0)
    private static void vesperFlip(class_1041 window,net.minecraft.class_10219 capture,CallbackInfo ci){VkGameHost.flip(window.method_4490());}
    @Redirect(method="flipFrame(Lnet/minecraft/class_1041;Lnet/minecraft/class_10219;)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V",remap=false),require=0)
    private static void vesperSwap(long window){VkGameHost.swap(window);}
}
