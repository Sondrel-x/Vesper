package vesper.engine.mixin.videosettings;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.engine.settings.*;

// Fabric metadata is required to register a Sodium ConfigEntryPoint.
// Provide access from vanilla Options without modifying Sodium.
@Mixin(class_429.class)
abstract class OptionsMixin extends class_437 {
    protected OptionsMixin(class_2561 title){super(title);}

    @org.spongepowered.asm.mixin.Unique private class_4185 vesperButton;

    // Vanilla calls this after initial layout and again on resize.
    @Inject(method="method_48640",at=@At("TAIL"),require=0)
    private void vesperOptions(CallbackInfo ci){
        if(VideoStats.broken){
            if(vesperButton!=null)vesperButton.field_22764=false;
            return;
        }
        try{
            // EngineMixinPlugin already gates this hook on the Sodium mod id.
            var occupied=new java.util.ArrayList<VideoAccess.Box>();
            int titleWidth=field_22793.method_27525(field_22785);
            occupied.add(new VideoAccess.Box((field_22789-titleWidth)/2,0,titleWidth,32));
            for(var child:method_25396()){
                if(child instanceof class_339 w&&w!=vesperButton&&w.field_22764)
                    occupied.add(new VideoAccess.Box(w.method_46426(),w.method_46427(),w.method_25368(),w.method_25364()));
            }
            var box=VideoAccess.placement(field_22789,field_22790,occupied);
            if(vesperButton==null||!method_25396().contains(vesperButton)){
                vesperButton=method_37063(class_4185.method_46430(class_2561.method_43470(VideoAccess.LABEL),
                        b->class_310.method_1551().method_1507(new VideoScreen(this,null)))
                        .method_46434(0,0,VideoAccess.WIDTH,VideoAccess.HEIGHT).method_46431());
            }
            vesperButton.field_22764=box!=null;
            if(box!=null){
                vesperButton.method_46421(box.x());
                vesperButton.method_46419(box.y());
            }
        }catch(RuntimeException|LinkageError e){VideoStats.broke(e);}
    }
}
