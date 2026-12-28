package vesper.play;

import java.util.*;

/**
 * Where everything in the Vesper main menu goes, in GUI pixels. Pure arithmetic, so every window size and GUI scale can be
 * checked offline. Minecraft keeps the scaled window at 320x240 or more, except for very small windows at scale 1.
 */
public record PlayLayout(int width,int height,List<Box> nav,Box panel,List<Box> tabs,List<Box> rows,Box play,Box all,Box realms,
                         Box figure,Box name,Box language,Box accessibility,Box quit,Box looks) {
    public record Box(int x,int y,int w,int h){
        public int right(){return x+w;}
        public int bottom(){return y+h;}
        public boolean hits(Box o){return x<o.right()&&o.x<right()&&y<o.bottom()&&o.y<bottom();}
        public boolean inside(int width,int height){return x>=0&&y>=0&&right()<=width&&bottom()<=height;}
    }
    public static final int MIN_WIDTH=280, MIN_HEIGHT=170, MAX_ROWS=5, ROW=25;
    private static final int EDGE=8, TOP=30, FOOT=24, GAP=2;

    /** Smaller than this, the vanilla menu is shown. */
    public static boolean fits(int width,int height){return width>=MIN_WIDTH&&height>=MIN_HEIGHT;}

    /** @param navText width of each label in the top bar, @param tabCount two or three tabs in the Play panel */
    public static PlayLayout of(int width,int height,int[] navText,int tabCount){
        return of(width,height,navText,tabCount,false);
    }
    public static PlayLayout of(int width,int height,int[] navText,int tabCount,boolean compact){
        int padding=compact?10:16,navH=compact?16:18,step=compact?23:ROW,extras=compact?71:81;
        // Top bar, centred. Long labels share the width there is.
        int count=navText.length,total=(count-1)*GAP;
        for(int t:navText)total+=t+padding;
        boolean tight=total>width-2*EDGE;
        int each=(width-2*EDGE-(count-1)*GAP)/count,x=tight?EDGE:(width-total)/2;
        var nav=new ArrayList<Box>();
        for(int t:navText){int w=tight?each:t+padding;nav.add(new Box(x,6,w,navH));x+=w+GAP;}

        // Play panel, bottom right, above Minecraft's copyright line.
        int bottom=height-FOOT,pw=Math.min(compact?Math.clamp(width*35/100,156,202):Math.clamp(width*2/5,168,230),width-EDGE-118); // 118: beside the small controls
        int count2=Math.clamp((bottom-TOP-extras)/step,1,MAX_ROWS),ph=extras+count2*step;
        var panel=new Box(width-EDGE-pw,bottom-ph,pw,ph);
        int ix=panel.x+6,iw=pw-12,y=panel.y+(compact?5:7);
        var tabs=new ArrayList<Box>();
        int tw=(iw-(tabCount-1)*GAP)/tabCount;
        for(int i=0;i<tabCount;i++)tabs.add(new Box(ix+i*(tw+GAP),y,i==tabCount-1?iw-i*(tw+GAP):tw,compact?15:17));
        y+=compact?23:25;
        var rows=new ArrayList<Box>();
        for(int i=0;i<count2;i++)rows.add(new Box(ix,y+i*step,iw,step-1));
        y+=count2*step+3;
        int half=(iw-GAP)/2;
        var play=new Box(ix,y,half,compact?17:20);
        var all=new Box(ix+half+GAP,y,iw-half-GAP,compact?17:20);
        var realms=new Box(ix,y+(compact?19:22),iw,compact?16:18);

        // Small controls, bottom left, above the version line.
        int bh=compact?18:20,cy=bottom-bh;
        var language=new Box(EDGE,cy,bh,bh);
        var accessibility=new Box(EDGE+22,cy,bh,bh);
        var quit=new Box(EDGE+44,cy,58,bh);
        var looks=new Box(EDGE,cy-(compact?24:26),102,compact?16:18);

        int right=panel.x-8;
        int top=TOP+4,base=looks.y-22;
        int fh=Math.min(Math.min(190,base-top),(right-EDGE)*20/11);
        int fw=fh*11/20;
        Box figure=null,name=null;
        if(fh>=40){
            int cx=(right+EDGE)/2;
            figure=new Box(cx-fw/2,top+(base-top-fh)/2,fw,fh);
            name=new Box(EDGE,figure.bottom()+3,right-EDGE,10);
        }
        return new PlayLayout(width,height,List.copyOf(nav),panel,List.copyOf(tabs),List.copyOf(rows),play,all,realms,figure,name,language,accessibility,quit,looks);
    }

    /** Everything that must stay free of other mods' buttons. The player may make room for them. */
    public Box viewport(){
        Box first=rows.getFirst(),last=rows.getLast();
        return new Box(first.x,first.y,first.w,last.bottom()-first.y);
    }
    public Box model(boolean center,int scale){
        if(figure==null)return null;
        int h=figure.h*Math.clamp(scale,50,100)/100,w=h*11/20;
        int x=center?figure.x+(figure.w-w)/2:Math.max(EDGE,(panel.x-EDGE-w)/4);
        return new Box(x,figure.bottom()-h,w,h);
    }
    public List<Box> taken(){
        var out=new ArrayList<>(nav);
        out.addAll(List.of(panel,language,accessibility,quit,looks));
        return out;
    }
    /**
     * Places for other mods' buttons that would lie under the menu: a column on the left, small ones side by side.
     * Returns null when they do not all fit.
     */
    public List<Box> extras(List<Box> sizes,List<Box> alsoTaken){
        int room=Math.min(150,panel.x-8-EDGE),x=EDGE,y=TOP,line=0;
        var taken=new ArrayList<>(taken());
        taken.addAll(alsoTaken);
        var out=new ArrayList<Box>();
        for(var s:sizes){
            int w=Math.min(s.w,room);
            Box b;
            while(true){
                if(x>EDGE&&x+w>EDGE+room){x=EDGE;y+=line+GAP;line=0;}
                b=new Box(x,y,w,s.h);
                if(b.bottom()>height-FOOT)return null;
                boolean clear=true;
                for(var t:taken)clear&=!b.hits(t);
                if(clear)break;
                x=EDGE;y+=4;line=0;
            }
            out.add(b);
            x+=w+GAP;line=Math.max(line,s.h);
        }
        return out;
    }
}
