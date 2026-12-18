package vesper.engine.mixin.lightscan;

import java.util.BitSet;
import java.util.Iterator;
import net.minecraft.class_1944;
import net.minecraft.class_3568;
import net.minecraft.class_634;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vesper.engine.LightScan;

@Mixin(class_634.class)
abstract class LightScanMixin {
    // 1.21.11: first load of slot 9 is the loop guard. Keep vanilla's body,
    // including data precedence, byte-array cloning and render invalidation.
    @ModifyVariable(method="method_2870(IILnet/minecraft/class_3568;Lnet/minecraft/class_1944;Ljava/util/BitSet;Ljava/util/BitSet;Ljava/util/Iterator;Z)V",
            at=@At(value="LOAD",ordinal=0),index=9,require=0,expect=0)
    private int vesperNextSection(int from,int x,int z,class_3568 lighting,class_1944 layer,
            BitSet data,BitSet empty,Iterator<byte[]> arrays,boolean invalidate){
        return LightScan.advance(from,lighting.method_31928(),data,empty,layer==class_1944.field_9284);
    }
}
