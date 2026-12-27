package vesper.play;

import java.util.Map;
import net.minecraft.*;
import vesper.play.MenuChoices.*;

/** Vesper's or Minecraft's look for each menu of this profile. Changes apply at once and can be undone until the page closes. */
public final class MenuLookScreen extends VesperScreen {
    private final Map<Surface,Look> before=MenuLook.choices().snapshot();
    private String note="";
    public MenuLookScreen(class_437 parent){super("Menu look",parent);}

    @Override protected void method_25426(){
        var c=MenuLook.choices();
        var p=page(316,206);
        int half=(p.w()-24)/2,left=p.x()+10,right=left+half+4,y=p.y()+36;
        var all=Surface.values();
        for(int i=0;i<all.length;i++){
            var s=all[i];
            boolean on=c.vesper(s);
            var b=button(i%2==0?left:right,y+i/2*22,half,s.label+": "+(on?"Vesper":"Vanilla"),()->change(()->c.set(s,on?Look.VANILLA:Look.VESPER)));
            b.selected=on;
            b.tip(on?"Vesper's look. Click for Minecraft's own.":"Minecraft's own. Click for Vesper's look.");
        }
        y+=4*22+6;
        button(left,y,half,"Use Vesper for all",()->change(()->c.setAll(Look.VESPER)));
        button(right,y,half,"Use vanilla for all",()->change(()->c.setAll(Look.VANILLA)));
        y+=22;
        var undo=button(left,y,half,"Undo changes",()->change(()->c.restore(before)));
        undo.field_22763=!c.snapshot().equals(before);
        button(right,y,half,"Done",this::method_25419).primary=true;
    }
    private void change(Runnable r){
        r.run();
        note=MenuLook.save()?"":"Not saved, this lasts until the game closes. See the game log.";
        method_41843();
    }
    @Override protected void content(class_332 g){
        String line=MenuLook.broken?"Turned off after an error, until the next start. See the game log."
            :!note.isEmpty()?note:MenuLook.choices().saved()?"Saved for this profile only.":"For this session only.";
        text(g,PlayButton.fit(line,page.w()-20),page.x()+10,page.y()+22,0xffb9aec8);
    }
}
