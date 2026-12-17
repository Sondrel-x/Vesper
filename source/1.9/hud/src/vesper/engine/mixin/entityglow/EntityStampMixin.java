package vesper.engine.mixin.entityglow;

import net.minecraft.class_1297;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import vesper.engine.EntityGlow;

/** One long per entity: the pass epoch and the cached hasOutline answer. */
@Mixin(class_1297.class)
abstract class EntityStampMixin implements EntityGlow.Slot {
    @Unique private long vesper$glowStampValue;
    @Override public long vesper$glowStamp() { return vesper$glowStampValue; }
    @Override public void vesper$glowStamp(long stamp) { vesper$glowStampValue = stamp; }
}
