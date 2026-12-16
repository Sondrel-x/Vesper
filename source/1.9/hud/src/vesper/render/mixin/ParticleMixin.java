package vesper.render.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.class_11940;
import net.minecraft.class_4604;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
/** BillboardParticleRenderer.render: skip particles in sections Sodium culled (vesper.render.ParticleCull). Wraps, so other particle mods can hook the same call. */
@Mixin(class_11940.class)
class ParticleMixin{
    @WrapOperation(method="method_74276",at=@At(value="INVOKE",target="Lnet/minecraft/class_4604;method_74404(DDD)Z"),require=1)
    private boolean vesperParticleVisible(class_4604 frustum,double x,double y,double z,Operation<Boolean> original){
        return vesper.render.ParticleCull.visible(original.call(frustum,x,y,z),x,y,z);
    }
}
