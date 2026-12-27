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
    private static final int EDGE=8, TOP=30, FOOT=16, GAP=2;

    /** Smaller than this, the vanilla menu is shown. */
    public static boolean fits(int width,int height){return width>=MIN_WIDTH&&height>=MIN_HEIGHT;}

    /** @param navText width of each label in the top bar, @param tabCount two or three tabs in the Play panel */
    public static PlayLayout of(int width,int height,int[] navText,int tabCount){
        // Top bar, centred. Long labels share the width there is.
        int count=navText.length,total=(count-1)*GAP;
        for(int t:navText)total+=t+16;
        boolean tight=total>width-2*EDGE;
        int each=(width-2*EDGE-(count-1)*GAP)/count,x=tight?EDGE:(width-total)/2;
        var nav=new ArrayList<Box>();
        for(int t:navText){int w=tight?each:t+16;nav.add(new Box(x,6,w,18));x+=w+GAP;}

        // Play panel, bottom right, above Minecraft's copyright line.
        int bottom=height-FOOT,pw=Math.min(Math.clamp(width*2/5,168,230),width-EDGE-118); // 118: beside the small controls
        int count2=Math.clamp((bottom-TOP-77)/ROW,1,MAX_ROWS),ph=77+count2*ROW;
        var panel=new Box(width-EDGE-pw,bottom-ph,pw,ph);
        int ix=panel.x+6,iw=pw-12,y=panel.y+7;
        var tabs=new ArrayList<Box>();
        int tw=(iw-(tabCount-1)*GAP)/tabCount;
        for(int i=0;i<tabCount;i++)tabs.add(new Box(ix+i*(tw+GAP),y,i==tabCount-1?iw-i*(tw+GAP):tw,17));
        y+=21;
        var rows=new ArrayList<Box>();
        for(int i=0;i<count2;i++)rows.add(new Box(ix,y+i*ROW,iw,ROW-1));
        y+=count2*ROW+3;
        int half=(iw-GAP)/2;
        var play=new Box(ix,y,half,20);
        var all=new Box(ix+half+GAP,y,iw-half-GAP,20);
        var realms=new Box(ix,y+22,iw,18);

        // Small controls, bottom left, above the version line.
        int cy=bottom-20;
        var language=new Box(EDGE,cy,20,20);
        var accessibility=new Box(EDGE+22,cy,20,20);
        var quit=new Box(EDGE+44,cy,58,20);
        var looks=new Box(EDGE,cy-20,102,18);

        // The player: centred when there is room beside the panel, otherwise above the small controls, otherwise not at all.
        Box figure=null;
        int right=panel.x-8,left=looks.right()+8;
        int fh=Math.min(170,bottom-14-TOP-4),fw=fh*11/20;
        if(width/2-fw/2>=left&&width/2+fw/2<=right)figure=new Box(width/2-fw/2,bottom-14-fh,fw,fh);
        else{
            fh=Math.min(170,looks.y-4-14-TOP-4);fw=fh*11/20;
            if(fw>right-EDGE){fw=right-EDGE;fh=fw*20/11;}
            if(fh>=60)figure=new Box((EDGE+right-fw)/2,looks.y-4-14-fh,fw,fh);
        }
        Box name=null;
        if(figure!=null){
            int centre=figure.x+figure.w/2,limit=figure.bottom()>looks.y-14?left:EDGE,reach=Math.min(centre-limit,right-centre);
            name=new Box(centre-reach,figure.bottom()+2,2*reach,10);
        }
        return new PlayLayout(width,height,List.copyOf(nav),panel,List.copyOf(tabs),List.copyOf(rows),play,all,realms,figure,name,language,accessibility,quit,looks);
    }

    /** Everything that must stay free of other mods' buttons. The player may make room for them. */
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
