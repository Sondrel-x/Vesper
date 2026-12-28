package vesper.play.mixin;
import net.minecraft.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vesper.play.*;
import java.util.ArrayList;

/** A native button only. Never change styling or the bypass flag while displaying it. */
@Mixin(value={class_442.class,class_433.class},priority=900)
abstract class ReturnLookMixin extends class_437 implements VesperScreenRouter.ReturnHost {
    protected ReturnLookMixin(class_2561 title){super(title);}
    @Unique private class_4185 vesper$returnButton;
    @Unique private final ArrayList<PlayLayout.Box> vesper$blocks=new ArrayList<>();

    @Inject(method="method_25426",at=@At("TAIL"),require=1)
    private void vesper$initReturn(CallbackInfo ci){vesper$syncButton();}
    @Unique private void vesper$syncButton(){
        if(vesper$returnButton!=null)method_37066(vesper$returnButton);
        vesper$returnButton=null;
        var id=VesperScreenRouter.returnId(this);
        if(id==null)return;
        vesper$returnButton=class_4185.method_46430(class_2561.method_43470("Vesper Look"),
            ignored->VesperScreenRouter.returnToSleek(this,id))
            .method_46434(8,8,ReturnBounds.WIDTH,ReturnBounds.HEIGHT).method_46431();
        vesper$positionReturn();
        method_37063(vesper$returnButton);
    }
    @Unique private void vesper$positionReturn(){
        vesper$blocks.clear();
        // Reserve the centered heading and the title logo, which are not ordinary widgets.
        int w=field_22789;
        if((Object)this instanceof class_442)vesper$blocks.add(new PlayLayout.Box(w/2-140,32,280,64));
        else vesper$blocks.add(new PlayLayout.Box(w/2-46,36,92,12));
        for(var child:method_25396())if(child!=vesper$returnButton&&child instanceof class_339 b&&b.field_22764)
            vesper$blocks.add(new PlayLayout.Box(b.method_46426(),b.method_46427(),b.method_25368(),b.method_25364()));
        var slot=ReturnBounds.place(w,field_22790,vesper$blocks);
        vesper$returnButton.field_22764=slot!=null;
        if(slot!=null){
            vesper$returnButton.method_46421(slot.x());
            vesper$returnButton.method_46419(slot.y());
        }
    }
    @Override public void vesperRecheckReturn(){
        boolean needed=VesperScreenRouter.returnId(this)!=null;
        if(needed!=(vesper$returnButton!=null))vesper$syncButton();
        else if(needed)vesper$positionReturn();
    }
}
