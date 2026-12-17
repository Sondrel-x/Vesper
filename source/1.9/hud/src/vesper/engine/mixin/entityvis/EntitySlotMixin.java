package vesper.engine.mixin.entityvis;

import net.minecraft.class_1297;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import vesper.engine.EntityVis;

/** One reference per entity: the cached (renderer table, renderer) pair. */
@Mixin(class_1297.class)
abstract class EntitySlotMixin implements EntityVis.Slot {
    @Unique private volatile EntityVis.Entry vesper$rendererEntry;
    @Override public EntityVis.Entry vesper$renderer() { return vesper$rendererEntry; }
    @Override public void vesper$renderer(EntityVis.Entry entry) { vesper$rendererEntry = entry; }
}
