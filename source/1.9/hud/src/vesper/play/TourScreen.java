package vesper.play;

import net.minecraft.*;
import vesper.play.MenuChoices.Look;

/** Three short pages the first time the Vesper main menu opens. Skip, Escape and the last page all end it for good. */
public final class TourScreen extends VesperScreen {
    private static final String[][] PAGES={
        {"Play","Your last played worlds and saved servers are at the bottom right. Click one, then Play selected. All worlds and All servers open Minecraft's full lists."},
        {"Top bar","Play shows or hides that panel. Wardrobe, Mods and Settings open their own pages, and Escape always brings you back."},
        {"Your choice","Menu look at the bottom left switches each menu between Vesper and vanilla, at any time and for this profile only."}};
    private int step;
    public TourScreen(class_437 parent){super("Welcome to the Vesper menu",parent);}

    @Override protected void method_25426(){
        var p=page(300,136);
        int y=p.bottom()-28,w=(p.w()-28)/3,x=p.x()+10;
        boolean last=step==PAGES.length-1;
        button(x,y,w,"Use vanilla",()->{MenuLook.choices().setAll(Look.VANILLA);method_25419();}).tip("Go back to Minecraft's own menus. \"Vesper menus\" at the top right brings these back.");
        var skip=button(x+w+4,y,w,step==0?"Skip":"Back",()->{if(step==0)method_25419();else go(step-1);});
        skip.tip(step==0?"Do not show this again":null);
        button(x+2*(w+4),y,w,last?"Done":"Next",()->{if(last)method_25419();else go(step+1);}).primary=true;
    }
    private void go(int to){step=to;method_41843();}
    /** Read by the narrator when the page opens. */
    @Override public class_2561 method_25435(){return class_2561.method_43470(method_25440().getString()+". "+PAGES[step][0]+". "+PAGES[step][1]);}
    @Override protected void content(class_332 g){
        String at=(step+1)+" / "+PAGES.length;
        text(g,at,page.right()-10-field_22793.method_1727(at),page.y()+9,0xffb9aec8);
        text(g,PAGES[step][0],page.x()+10,page.y()+28,vesper.hud.Paint.ACCENT);
        int y=page.y()+42;
        for(String line:wrap(PAGES[step][1],page.w()-20)){text(g,line,page.x()+10,y,0xffd8cde6);y+=11;}
    }
    @Override public void method_25419(){
        MenuLook.choices().tourSeen(true);
        MenuLook.save();
        super.method_25419();
    }
}
