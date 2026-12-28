package vesper.play;

import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.PlayLayout.Box;

/** A flat button that is a real Minecraft button: keyboard, narrator, click sound and tooltips work as usual. */
class PlayButton extends class_4185 {
    private static final int INK=0xfff5ecff, SOFT=0xffc9bfd6, DIM=0xff9a90a8;
    boolean selected;
    /** The main action of the panel, drawn in the accent colour. */
    boolean primary;
    private final String text;
    private String tip;

    PlayButton(Box b,String text,Runnable action){
        super(b.x(),b.y(),b.w(),b.h(),class_2561.method_43470(text),ignored->action.run(),field_40754);
        this.text=text;
        // A shortened label is one hover away.
        if(font().method_1727(text)>b.w()-6)tip(text);
    }
    static class_327 font(){return class_310.method_1551().field_1772;}
    static String fit(String s,int w){
        if(font().method_1727(s)<=w)return s;
        return font().method_27523(s,Math.max(0,w-font().method_1727("…")))+"…";
    }
    PlayButton tip(String s){
        tip=s;
        method_47400(s==null?null:class_7919.method_47407(class_2561.method_43470(s)));
        return this;
    }
    String tip(){return tip;}
    void place(Box b){method_46421(b.x());method_46419(b.y());method_25358(b.w());method_53533(b.h());}

    @Override protected class_5250 method_25360(){return method_32602(class_2561.method_43470(spoken()+(selected?", selected":"")));}
    String spoken(){return text;}

    void base(class_332 g){
        MenuLook.control(g,method_46426(),method_46427(),method_25368(),method_25364(),field_22763,method_25367(),method_25370(),selected,method_75798());
        if(primary&&field_22763&&!method_25367())Paint.round(g,method_46426()+1,method_46427()+1,method_25368()-2,method_25364()-2,Paint.fade(Paint.mix(Paint.BASE,Paint.ACCENT,.62f),method_75798()));
    }
    int ink(boolean quiet){return Paint.fade(!field_22763?DIM:quiet?SOFT:INK,method_75798());}
    @Override protected void method_75752(class_332 g,int mx,int my,float delta){
        base(g);
        String label=fit(text,method_25368()-6);
        g.method_25303(font(),label,method_46426()+(method_25368()-font().method_1727(label))/2,method_46427()+(method_25364()-8)/2,ink(!selected&&!primary&&!method_25367()));
    }

    /** One world or server. One click selects, only a double click or the Play button starts it. */
    static final class Row extends PlayButton {
        final PlayLists.Entry entry;
        private final Runnable open;
        Row(Box b,PlayLists.Entry entry,Runnable select,Runnable open){
            super(b,entry.name(),select);
            this.entry=entry;this.open=open;
            tip(entry.tip());
        }
        @Override String spoken(){return entry.name()+", "+entry.detail();}
        @Override public void method_25348(class_11909 click,boolean twice){
            super.method_25348(click,twice);
            if(twice)open.run();
        }
        @Override protected void method_75752(class_332 g,int mx,int my,float delta){
            base(g);
            int x=method_46426()+3,y=method_46427()+2,size=20;
            var icon=entry.icon();
            if(icon!=null)g.method_25290(class_10799.field_56883,icon,x,y,0f,0f,size,size,size,size);
            else{
                g.method_25294(x,y,x+size,y+size,Paint.fade(Paint.mix(Paint.BASE,Paint.ACCENT,.35f),method_75798()));
                String letter=entry.name().substring(0,entry.name().offsetByCodePoints(0,1));
                g.method_25303(font(),letter,x+(size-font().method_1727(letter))/2+1,y+6,ink(false));
            }
            int room=method_25368()-size-10;
            g.method_25303(font(),fit(entry.name(),room),x+size+4,y+1,ink(false));
            g.method_25303(font(),fit(entry.detail(),room),x+size+4,y+11,Paint.fade(DIM,method_75798()));
        }
    }
}
