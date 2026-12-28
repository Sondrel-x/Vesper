package vesper.play.mixin;
import net.minecraft.class_7172;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(class_7172.class)
public interface OptionDefault {
    @Accessor("field_37866") Object vesperDefault();
}
