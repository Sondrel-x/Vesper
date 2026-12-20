package vesper.engine.mixin.vesperterrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collection;
import net.minecraft.class_11532;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.VesperTerrain;

/**
 * SectionRenderState.renderSection(group, sampler): each layer list goes through one drawMultipleIndexed call. Vanilla's
 * call always runs; for the planned SOLID list the region draws follow on the same pass (or vanilla draws the taken
 * sections if anything fails).
 */
@Mixin(class_11532.class)
abstract class DrawMixin {
    @WrapOperation(method="method_72170", require=0, expect=0, at=@At(value="INVOKE",
            target="Lcom/mojang/blaze3d/systems/RenderPass;drawMultipleIndexed(Ljava/util/Collection;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/vertex/VertexFormat$class_5595;Ljava/util/Collection;Ljava/lang/Object;)V"))
    private void vesper$draw(RenderPass pass, Collection<?> objects, GpuBuffer indices, VertexFormat.class_5595 type,
                             Collection<?> names, Object data, Operation<Void> original) {
        VesperTerrain.draw((class_11532)(Object)this, pass, objects, indices, type,
                list -> original.call(pass, list, indices, type, names, data));
    }
}
