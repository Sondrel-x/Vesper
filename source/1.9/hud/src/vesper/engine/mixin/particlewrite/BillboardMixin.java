package vesper.engine.mixin.particlewrite;

import net.minecraft.class_11944;
import net.minecraft.class_287;
import net.minecraft.class_4588;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.ParticleWrite;

@Mixin(class_11944.class)
abstract class BillboardMixin {
    @Unique private static final ParticleWrite.Sink<class_4588> vesper$vertex =
            (out,x,y,z,u,v,color,light) -> out.method_22912(x,y,z).method_22913(u,v)
                    .method_39415(color).method_60803(light);

    // The BufferBuilder lambda method_74753 delegates here once per quad.
    @Inject(method="method_74321(Lnet/minecraft/class_4588;FFFFFFFFFFFFII)V",
            at=@At("HEAD"), cancellable=true, require=0, expect=0)
    private void vesper$quad(class_4588 out, float x, float y, float z,
            float a, float b, float c, float d, float size, float u0, float u1,
            float v0, float v1, int color, int light, CallbackInfo ci) {
        if (!ParticleWrite.exclusiveTarget()) return;
        boolean vanilla=((Object)this).getClass()==class_11944.class && out!=null && out.getClass()==class_287.class;
        if (ParticleWrite.write(vanilla,out,vesper$vertex,x,y,z,a,b,c,d,size,u0,u1,v0,v1,color,light))
            ci.cancel();
    }
}
