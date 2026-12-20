package vesper.engine.mixin.terrainbatch;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collection;
import java.util.List;
import net.minecraft.class_11515;
import net.minecraft.class_11532;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vesper.engine.TerrainBatchProbe;

@Mixin(class_11532.class)
abstract class SolidMixin {
    @ModifyArg(method="method_72170", require=0, index=0, at=@At(value="INVOKE",
            target="Lcom/mojang/blaze3d/systems/RenderPass;drawMultipleIndexed(Ljava/util/Collection;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/vertex/VertexFormat$class_5595;Ljava/util/Collection;Ljava/lang/Object;)V"))
    private Collection<?> vesper$observe(Collection<?> commands, GpuBuffer indices,
            VertexFormat.class_5595 format, Collection<?> names, Object uniforms) {
        if (commands instanceof List<?> list &&
                list == ((class_11532)(Object)this).comp_4402().get(class_11515.field_60923))
            TerrainBatchProbe.observe(list, indices, format);
        return commands;
    }
}
