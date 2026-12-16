package vesper.render.gl.mixin;
import com.mojang.blaze3d.opengl.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.render.gl.GlStats;
/** Counts GL calls made through GlStateManager when -Dvesper.render.glstats=on (vesper.render.gl.GlStats). */
@Mixin(value=GlStateManager.class,remap=false)
class GlStateStatsMixin{
    @Inject(method="_glBindFramebuffer",at=@At("HEAD"))
    private static void vesperFb(int target,int fb,CallbackInfo ci){if(GlStats.ON)GlStats.bindFramebuffer(target,fb);}
    @Inject(method="_glFenceSync",at=@At("HEAD"))
    private static void vesperFence(int c,int f,CallbackInfoReturnable<Long> ci){if(GlStats.ON)GlStats.add(2);}
    @Inject(method="_glDeleteSync",at=@At("HEAD"))
    private static void vesperDelSync(long s,CallbackInfo ci){if(GlStats.ON)GlStats.add(3);}
    @Inject(method="_clear",at=@At("HEAD"))
    private static void vesperClear(int m,CallbackInfo ci){if(GlStats.ON)GlStats.add(4);}
    @Inject(method="_glUseProgram",at=@At("HEAD"))
    private static void vesperProgram(int p,CallbackInfo ci){if(GlStats.ON)GlStats.useProgram(p);}
    @Inject(method="_glBindVertexArray",at=@At("HEAD"))
    private static void vesperVao(int v,CallbackInfo ci){if(GlStats.ON)GlStats.bindVao(v);}
    @Inject(method="_drawElements",at=@At("HEAD"))
    private static void vesperDrawE(int a,int b,int c,long d,CallbackInfo ci){if(GlStats.ON)GlStats.add(9);}
    @Inject(method="_drawArrays",at=@At("HEAD"))
    private static void vesperDrawA(int a,int b,int c,CallbackInfo ci){if(GlStats.ON)GlStats.add(9);}
}
