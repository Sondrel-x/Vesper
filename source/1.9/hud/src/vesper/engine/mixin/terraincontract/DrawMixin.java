package vesper.engine.mixin.terraincontract;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collection;
import net.minecraft.class_11532;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vesper.engine.bridge.TerrainContractHook;

/**
 * SectionRenderState.renderSection: every drawMultipleIndexed call is observed (never changed) so the contract learns
 * the direction vanilla really draws the translucent list in (the list or a reversed view). Chains with vesperterrain's
 * DrawMixin in either order: outside it, this sees vanilla's whole list; inside it, the segments it hands to vanilla,
 * which walk the list in the same direction. The original call always runs with the same arguments.
 */
@Mixin(class_11532.class)
abstract class DrawMixin {
    @WrapOperation(method="method_72170", require=0, expect=0, at=@At(value="INVOKE",
            target="Lcom/mojang/blaze3d/systems/RenderPass;drawMultipleIndexed(Ljava/util/Collection;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/vertex/VertexFormat$class_5595;Ljava/util/Collection;Ljava/lang/Object;)V"))
    private void vesper$contractDraw(RenderPass pass, Collection<?> objects, GpuBuffer indices, VertexFormat.class_5595 type,
                                     Collection<?> names, Object data, Operation<Void> original) {
        TerrainContractHook.draw(objects);
        original.call(pass, objects, indices, type, names, data);
    }
}
