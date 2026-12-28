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
    private float hover;
    private long frame;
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
        long now=System.nanoTime();
        hover+=((method_25367()||method_25370()?1f:0f)-hover)*(1f-(float)Math.exp(-16e-9*(now-frame)));frame=now;
        Scene.button(g,new Box(method_46426(),method_46427(),method_25368(),method_25364()),hover,primary&&field_22763,selected,method_25370(),method_75798());
    }
    int ink(boolean quiet){return Paint.fade(!field_22763?DIM:primary?0xffffffff:Scene.light()?0xff181427:quiet?SOFT:INK,method_75798());}
    @Override protected void method_75752(class_332 g,int mx,int my,float delta){
        base(g);
        String label=fit(text,method_25368()-6);
        g.method_25303(font(),label,method_46426()+(method_25368()-font().method_1727(label))/2,method_46427()+(method_25364()-8)/2,ink(!selected&&!primary&&!method_25367()));
    }

    /** One world or server. One click selects, only a double click or the Play button starts it. */
    static final class Row extends PlayButton {
        final PlayLists.Entry entry;
        private final Runnable open;
        private final ServerStatus status;
        private ServerStatus.Result result;
        Row(Box b,PlayLists.Entry entry,Runnable select,Runnable open,ServerStatus status){
            super(b,entry.name(),select);
            this.entry=entry;this.open=open;
            this.status=status;
            tip(entry.server()==null?entry.tip():null);
        }
        private void server(class_332 g,int x,int y,int room){
            String state=entry.blocked()!=null?"Invalid":status==null?"Open All servers":result==null?"Pending":result.state;
            boolean live=state.startsWith("Status "),bad=state.equals("Incompatible");
            var d=result==null?null:result.data;
            long ms=live?d.field_3758:-1;
            String count=live&&d.field_3753!=null?d.field_3753.getString():"";
            String label=live?count:bad?"! Version":state.equals("Pending")?"…":state.equals("Offline")?"X Offline":state;
            int tint=live?(ms<100?0xff52eaa2:ms<220?0xffffce61:0xffff716c):bad?0xffffce61:state.equals("Offline")?0xffff716c:ink(true);
            int right=x+room-(live?14:0);
            String mark=fit(label,Math.max(20,room/2-10));
            int start=right-font().method_1727(mark);
            g.method_25303(font(),fit(entry.name(),Math.max(0,start-x-4)),x,y,ink(false));
            g.method_25303(font(),mark,start,y,tint);
            if(live)for(int i=0;i<4;i++)
                g.method_25294(right+2+3*i,y+6-2*i,right+4+3*i,y+8,i<(ms<70?4:ms<100?3:ms<220?2:1)?tint:0x60808080);
            if(method_25367()||method_25370()){
                String version=d!=null&&(bad||live)&&d.field_3760!=null?d.field_3760.getString():"";
                g.method_25303(font(),fit((live?ms+" ms":state)+"  "+version,room),x,y+10,ink(true));
            }else if((live||bad)&&d.field_3757!=null){
                var lines=font().method_1728(d.field_3757,room);
                if(!lines.isEmpty())g.method_51430(font(),lines.getFirst(),x,y+10,ink(true),true);
            }else g.method_25303(font(),fit(state.equals("Pending")?"Pinging…":state,room),x,y+10,ink(true));
        }
        @Override String spoken(){return entry.name()+", "+entry.detail();}
        @Override public void method_25348(class_11909 click,boolean twice){
            super.method_25348(click,twice);
            if(twice)open.run();
        }
        @Override protected void method_75752(class_332 g,int mx,int my,float delta){
            g.method_44379(method_46426(),method_46427(),method_46426()+method_25368(),method_46427()+method_25364());
            try{
            base(g);
            int x=method_46426()+3,y=method_46427()+(method_25364()<24?1:2),size=method_25364()<24?18:20;
            if(status!=null&&entry.server()!=null&&entry.blocked()==null&&result==null)result=status.visible(entry.server());
            var icon=result!=null?result.icon():entry.icon();
            if(icon!=null){
                for(int band=0;band<3;band++){
                    int inset=band==1?0:2,top=band==0?0:band==1?2:size-2,bottom=band==0?2:band==1?size-2:size;
                    g.method_44379(x+inset,y+top,x+size-inset,y+bottom);
                    try{g.method_25290(class_10799.field_56883,icon,x,y,0f,0f,size,size,size,size);}
                    finally{g.method_44380();}
                }
            }
            else{
                g.method_25294(x,y,x+size,y+size,Paint.fade(Paint.mix(Paint.BASE,Paint.ACCENT,.35f),method_75798()));
                String letter=entry.name().isEmpty()?"?":entry.name().substring(0,entry.name().offsetByCodePoints(0,1));
                g.method_25303(font(),letter,x+(size-font().method_1727(letter))/2+1,y+6,ink(false));
            }
            int room=method_25368()-size-10;
            if(entry.server()!=null){server(g,x+size+4,y+1,room);return;}
            g.method_25303(font(),fit(entry.name(),room),x+size+4,y+1,ink(false));
            g.method_25303(font(),fit(entry.detail(),room),x+size+4,y+10,ink(true));
            }finally{g.method_44380();}
        }
    }
}
