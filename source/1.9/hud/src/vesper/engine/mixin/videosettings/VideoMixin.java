package vesper.engine.mixin.videosettings;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import vesper.engine.settings.*;

@Mixin(class_310.class)
abstract class VideoMixin {
    @ModifyVariable(method="method_1507",at=@At("HEAD"),argsOnly=true,ordinal=0,require=0)
    private class_437 vesperVideo(class_437 next){
        if(next==null)return null;
        class_437 previous=((class_310)(Object)this).field_1755;
        if(!(previous instanceof class_429))return next;
        try{
            if(VideoAccess.replace(next.getClass()==class_446.class||next.getClass().getName().equals("net.vulkanmod.config.gui.VOptionScreen"),
                    FabricLoader.getInstance().isModLoaded("sodium")&&VideoAccess.sodiumMenu()))return new VideoScreen(previous,next);
        }catch(RuntimeException|LinkageError e){VideoStats.failures++;}
        return next;
    }
}
