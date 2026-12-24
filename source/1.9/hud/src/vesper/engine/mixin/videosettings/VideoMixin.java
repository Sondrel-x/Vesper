package vesper.engine.mixin.videosettings;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import vesper.engine.settings.*;

@Mixin(class_310.class)
abstract class VideoMixin {
    // Exercise the injected Sodium entry once in the isolated smoke world, before sampling.
    @org.spongepowered.asm.mixin.Unique private boolean vesperSmoke=Boolean.getBoolean("vesper.bench.videoSmoke");

    @Inject(method="method_1574",at=@At("TAIL"),require=0)
    private void vesperSmokeVideo(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(!vesperSmoke)return;
        class_310 client=(class_310)(Object)this;
        if(client.field_1724==null||client.field_1755!=null)return;
        vesperSmoke=false;
        var options=new class_429(null,client.field_1690);
        try{
            client.method_1507(options);
            for(var child:options.method_25396()){
                if(child instanceof class_4185 button && button.field_22764 && button.field_22763
                        && VideoAccess.LABEL.equals(button.method_25369().getString())){
                    button.method_25306(null);
                    break;
                }
            }
            if(!(client.field_1755 instanceof VideoScreen))VideoStats.broke(new IllegalStateException("the settings screen did not open"));
        }catch(RuntimeException|LinkageError e){VideoStats.broke(e);}
        finally{
            if(client.field_1755==options||client.field_1755 instanceof VideoScreen)client.method_1507(null);
        }
    }

    @ModifyVariable(method="method_1507",at=@At("HEAD"),argsOnly=true,ordinal=0,require=0)
    private class_437 vesperVideo(class_437 next){
        if(next==null)return null;
        class_437 previous=((class_310)(Object)this).field_1755;
        if(!(previous instanceof class_429)||VideoStats.broken)return next;
        try{
            if(VideoAccess.replace(next.getClass()==class_446.class||next.getClass().getName().equals("net.vulkanmod.config.gui.VOptionScreen"),
                    FabricLoader.getInstance().isModLoaded("sodium"))){
                var screen=new VideoScreen(previous,next);
                if(!VideoStats.broken)return screen; // It could not read its settings: the game's own screen, now and later.
            }
        }catch(RuntimeException|LinkageError e){VideoStats.broke(e);}
        return next;
    }
}
