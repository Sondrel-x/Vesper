package vesper.render.gui.mixin;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.class_11228;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** GuiRenderer.render: the frame holds the finished world and no menu yet; save or restore it here. */
@Mixin(class_11228.class)
class GuiRendererReuseMixin{
    @Inject(method="method_70890",at=@At("HEAD"))
    private void vesperReuseGui(GpuBufferSlice fog,CallbackInfo ci){vesper.render.gui.WorldReuse.guiStart();}
}
