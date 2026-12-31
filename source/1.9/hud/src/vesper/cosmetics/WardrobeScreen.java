package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;
import vesper.hud.Paint;

/**
 * The in-game wardrobe (Right Shift → Wardrobe). Browse with search, slot and collection filters,
 * favourites and recents; the fitting room renders your real player with the real cosmetic models,
 * textures and animations. Pieces can be recoloured, resized, re-posed and hidden; outfits are saved
 * in twelve named slots. A Settings tab holds the cosmetic performance options and the benchmark.
 */
public final class WardrobeScreen extends class_437 {
    private static final int INK=0xfff5ecff, SOFT=0xffb9aec8, DIM=0xff8a8099;
    private static final int[] SWATCHES={0xf4efe6,0xd9d4e8,0x9aa3b5,0x4a4558,0x1d1a26,0x0e0c14,0xd6aa4a,0xffd97a,
        0xc23b4e,0x7a1f3a,0xff8a3d,0x7d3cff,0x4b2a8a,0x3d7bff,0x5fd4ff,0x3fae7a,0x9be27c,0xff9ec7};
    private static final String[] ANIM_NAMES={"Live","Idle","Walk","Run","Fly","Glide","Sneak"};
    private static final int[] ANIM_STATES={-1,Motion.IDLE,Motion.WALK,Motion.SPRINT,Motion.FLY,Motion.GLIDE,Motion.SNEAK};

    private record Hit(int x,int y,int w,int h,Runnable action){
        boolean contains(double px,double py){return px>=x&&px<x+w&&py>=y&&py<y+h;}
    }
    private final List<Hit> hits=new ArrayList<>();
    private final Paint.Hover hover=new Paint.Hover();
    private final long opened=System.nanoTime();
    private final Catalog catalog=Catalog.get();

    private String tab="Browse";          // Browse, Outfits, Settings
    private String filter="all";          // all, favourites, recent, slot:<id>, collection:<id>
    private String query="";
    private boolean typing;               // search (or outfit name) has focus
    private int naming=-1;                // outfit slot being named
    private String nameDraft="";
    private String selectedSlot;          // equipped piece being customised
    private String status="";
    private int mx,my;
    private float scroll,scrollTarget;int scrollMax;
    private long previewTime;             // the preview eases toward spin, back and zoom
    private float spin,angle,displayZoom=1f,zoom=1f;private boolean spinning,back;
    private int[] stage={0,0,0,0},grid={0,0,0,0};
    private int animMode;
    private final WardrobePreview portrait=new WardrobePreview();
    private java.util.function.Supplier<class_8685> profileSkin;

    private final class_437 parent;       // null: opened from the HUD menu
    public WardrobeScreen(){this(null);}
    public WardrobeScreen(class_437 parent){super(class_2561.method_43470("Vesper wardrobe"));this.parent=parent;}
    /** Showcase only: open on one slot with a customise section showing. */
    WardrobeScreen(class_437 parent,String slot,int section){this(parent);filter="slot:"+slot;selectedSlot=slot;this.section=section;}
    /** Turn and zoom the preview, for showcase shots. */
    WardrobeScreen facing(float degrees,float size){spin=angle=degrees;zoom=displayZoom=size;return this;}
    @Override public boolean method_25421(){return false;}
    @Override public void method_25419(){Cosmetics.previewState=-1;class_310.method_1551().method_1507(parent!=null?parent:new vesper.hud.Menu());}

    @Override public void method_25432(){endSlide();super.method_25432();}

    // ---------------------------------------------------------------- primitives
    private void text(class_332 g,String s,int x,int y,int color){g.method_25303(field_22793,s,x,y,color);}
    private int width(String s){return field_22793.method_1727(s);}
    private String fit(String s,int w){
        if(width(s)<=w)return s;
        while(s.length()>1&&width(s+"…")>w)s=s.substring(0,s.length()-1);
        return s+"…";
    }
    private float tile(class_332 g,int x,int y,int w,int h,boolean active,Runnable action){
        var hit=new Hit(x,y,w,h,action);hits.add(hit);
        float t=hover.value(x+","+y+","+w,hit.contains(mx,my));
        Paint.round(g,x,y,w,h,Paint.mix(active?Paint.ACTIVE:Paint.IDLE,Paint.HOVER,t*.8f));
        if(active)g.method_25294(x+1,y+2,x+3,y+h-2,Paint.ACCENT);
        return t;
    }
    private void button(class_332 g,int x,int y,int w,String s,boolean active,Runnable action){
        tile(g,x,y,w,15,active,action);
        String label=fit(s,w-6);
        text(g,label,x+(w-width(label))/2,y+4,active?INK:SOFT);
    }
    private void icon(class_332 g,String id,int x,int y,int size){
        g.method_52706(class_10799.field_56883,class_2960.method_60655("vesper","wardrobe/"+id),x,y,size,size);
    }
    private void swatch(class_332 g,int x,int y,int size,int rgb,boolean active,Runnable action){
        hits.add(new Hit(x,y,size,size,action));
        g.method_25294(x-1,y-1,x+size+1,y+size+1,active?0xffffffff:new Hit(x,y,size,size,null).contains(mx,my)?0xffb9aec8:0x40ffffff);
        g.method_25294(x,y,x+size,y+size,0xff000000|rgb);
    }

    // ---------------------------------------------------------------- layout
    @Override public void method_25394(class_332 g,int mouseX,int mouseY,float delta){
        hits.clear();mx=mouseX;my=mouseY;hover.frame();
        float open=Paint.opening(opened);
        scroll+=(scrollTarget-scroll)*Math.min(1f,delta*.6f+.25f);
        int w=Math.min(540,field_22789-8),h=Math.min(300,field_22790-8);
        int x=(field_22789-w)/2,y=(field_22790-h)/2+Math.round((1-open)*8);
        g.method_25294(0,0,field_22789,field_22790,Paint.fade(0x880b0710,open));
        Paint.panel(g,x,y,w,h);
        // Header: title, tabs, search.
        text(g,"VESPER",x+8,y+8,Paint.ACCENT);text(g,"WARDROBE",x+8+width("VESPER "),y+8,SOFT);
        int tx=x+w-8;
        for(String t:new String[]{"Settings","Outfits","Browse"}){
            int bw=width(t)+14;tx-=bw+3;final String name=t;
            button(g,tx,y+5,bw,t,tab.equals(t),()->{tab=name;typing=false;naming=-1;});
        }
        int preview=Math.max(120,Math.min(170,w/3));
        int px=x+w-preview-6, top=y+25, bottom=y+h-6;
        drawPreview(g,px,top,preview,bottom-top);
        int left=x+6, right=px-6;
        switch(tab){
            case "Outfits" -> drawOutfits(g,left,top,right-left,bottom-top);
            case "Settings" -> drawSettings(g,left,top,right-left,bottom-top);
            default -> drawBrowse(g,left,top,right-left,bottom-top);
        }
    }

    // ---------------------------------------------------------------- browse
    private List<Catalog.Item> visible(){
        var out=new ArrayList<Catalog.Item>();
        var fav=Wardrobe.favourites();
        var acct=Wardrobe.account();
        if(filter.equals("recent")){
            for(String id:Wardrobe.recents()){var it=catalog.byId.get(id);if(it!=null&&it.matches(query))out.add(it);}
            return out;
        }
        for(var it:catalog.items){
            if(!it.owner().isEmpty()&&!CapeAccess.allows(it.id(),acct))continue;
            if(!it.matches(query))continue;
            if(filter.equals("favourites")&&!fav.contains(it.id()))continue;
            if(filter.startsWith("slot:")&&!it.slot().equals(filter.substring(5)))continue;
            if(filter.startsWith("collection:")&&!it.collection().equals(filter.substring(11)))continue;
            out.add(it);
        }
        return out;
    }

    private void drawBrowse(class_332 g,int x,int y,int w,int h){
        int rail=86;
        // Search box.
        int sw=w-rail-4;
        var searchHit=new Hit(x+rail+4,y,sw,15,()->{typing=true;naming=-1;});hits.add(searchHit);
        Paint.round(g,x+rail+4,y,sw,15,typing&&naming<0?Paint.ACTIVE:0x40000000);
        String shown=query.isEmpty()&&!(typing&&naming<0)?"Search cosmetics…":query+(typing&&naming<0&&(System.nanoTime()/500_000_000L)%2==0?"_":"");
        text(g,fit(shown,sw-10),x+rail+9,y+4,query.isEmpty()?DIM:INK);
        // Filter rail: lists, slots, collections.
        int ry=y;
        ry=railItem(g,x,ry,rail,"All","all");
        ry=railItem(g,x,ry,rail,"★ Favourites","favourites");
        ry=railItem(g,x,ry,rail,"Recent","recent");
        ry+=3;
        for(var s:catalog.slots)ry=railItem(g,x,ry,rail,s.name(),"slot:"+s.id());
        ry+=3;
        if(ry+12<y+h){text(g,"Collections",x+3,ry+2,DIM);ry+=12;}
        for(var c:catalog.collections){if(ry+13>y+h)break;ry=railItem(g,x,ry,rail,c.name(),"collection:"+c.id());}

        int gx=x+rail+4,gy=y+19,gw=w-rail-4,gh=h-19;
        var piece=selectedSlot==null?null:Wardrobe.selected().in(selectedSlot);
        if(piece!=null){int ch=Math.min(118,gh/2+20);drawCustomise(g,gx,gy+gh-ch,gw,ch,piece);gh-=ch+4;}
        grid=new int[]{gx,gy,gw,gh};
        var items=visible();
        int cols=Math.max(2,gw/62),cw=(gw-(cols-1)*3)/cols,ch=50;
        int rows=(items.size()+cols-1)/cols;
        scrollMax=Math.max(0,rows*(ch+3)-gh);
        scrollTarget=Math.clamp(scrollTarget,0,scrollMax);scroll=Math.clamp(scroll,0,scrollMax);
        if(items.isEmpty()){text(g,filter.equals("favourites")?"Star cosmetics to keep them here.":"Nothing matches.",gx+4,gy+6,DIM);return;}
        g.method_44379(gx,gy,gx+gw,gy+gh);
        var look=Wardrobe.selected();
        int first=(int)(scroll/(ch+3))*cols;
        for(int i=Math.max(0,first);i<items.size();i++){
            var it=items.get(i);
            int cx=gx+(i%cols)*(cw+3),cy=gy+(i/cols)*(ch+3)-Math.round(scroll);
            if(cy>gy+gh)break;
            if(cy+ch<gy)continue;
            boolean worn=look.wears(it.id());
            boolean inGrid=my>=gy&&my<gy+gh;
            float t=tile(g,cx,cy,cw,ch,worn,inGrid?()->{Wardrobe.equip(it);selectedSlot=Wardrobe.selected().in(it.slot())!=null?it.slot():null;}:()->{});
            int size=30+Math.round(t*2);
            icon(g,it.id(),cx+(cw-size)/2,cy+3-Math.round(t),size);
            text(g,fit(it.name(),cw-6),cx+Math.max(3,(cw-width(fit(it.name(),cw-6)))/2),cy+ch-11,worn?INK:SOFT);
            boolean fav=Wardrobe.favourite(it.id());
            if(fav||t>.3f){
                text(g,"★",cx+cw-9,cy+3,fav?0xffffd97a:DIM);
                if(inGrid)hits.add(0,new Hit(cx+cw-11,cy+1,10,10,()->Wardrobe.toggleFavourite(it.id())));
            }
            if(t>.5f)status=it.name()+(it.blurb().isEmpty()?"":" — "+it.blurb());
        }
        g.method_44380();
        if(scrollMax>0){
            int bar=Math.max(12,gh*gh/(gh+scrollMax));int by=gy+Math.round((gh-bar)*scroll/scrollMax);
            g.method_25294(gx+gw-2,by,gx+gw,by+bar,0x60ffffff);
        }
    }
    private int railItem(class_332 g,int x,int y,int w,String label,String key){
        boolean active=filter.equals(key);
        var hit=new Hit(x,y,w,12,()->{filter=key;scrollTarget=0;});hits.add(hit);
        float t=hover.value("rail"+key,hit.contains(mx,my));
        if(active||t>.05f)Paint.round(g,x,y,w,12,Paint.fade(active?Paint.ACTIVE:Paint.HOVER,active?1:t*.6f));
        if(active)g.method_25294(x+1,y+2,x+2,y+10,Paint.ACCENT);
        text(g,fit(label,w-8),x+5,y+2,active?INK:SOFT);
        return y+12;
    }

    // ---------------------------------------------------------------- customise
    private static final String[] SECTIONS={"Colour","Material","Fit"},CHANNEL={"Main","Trim","Accent","Glow"},PET_CHANNEL={"Fur","Collar"},
        FINISH={"As designed","Matte","Satin","Metal","Pearl"},GLOW={"Off","Soft","Normal","Bright"},
        STYLE={"Calm","Natural","Lively"},HSV={"Hue","Saturation","Brightness"};
    private int section,page,channel,drag=-1,track,span,lastRgb=-1;
    private double clickX;
    private final float[] hsv=new float[3];
    private String hexDraft,hexLabel;
    private Look.Piece sampled;
    private Catalog.Item editing;

    // Page whole rows on small windows. Keep the section selector and piece actions fixed.
    private final class Panel {
        final class_332 g;
        final int x,y,w,rows,cols,cw;
        int count;
        Panel(class_332 g,int x,int y,int w,int h){
            this.g=g;this.x=x;this.y=y;this.w=w;
            rows=Math.max(1,h/16);cols=w>=178?2:1;cw=(w+2)/cols-2;
        }
        int row(int index){return y+(index-page*rows)*16;}
        boolean visible(int index){return index>=page*rows&&index<(page+1)*rows;}
        void choice(String label,boolean active,Runnable action){
            int i=count++;
            if(visible(i/cols))button(g,x+i%cols*(cw+2),row(i/cols),cw,label,active,action);
        }
        void step(String label,int value,int amount,java.util.function.IntConsumer change){
            int i=count++;
            if(!visible(i/cols))return;
            int tx=x+i%cols*(cw+2),ty=row(i/cols);
            text(g,fit(label+" "+value,cw-31),tx,ty+4,SOFT);
            button(g,tx+cw-30,ty,14,"-",false,()->change.accept(value-amount));
            button(g,tx+cw-14,ty,14,"+",false,()->change.accept(value+amount));
        }
    }
    private void drawCustomise(class_332 g,int x,int y,int w,int h,Look.Piece p){
        Paint.round(g,x,y,w,h,0x50000000);
        var it=p.item();
        if(editing!=it){editing=it;page=channel=0;lastRgb=-1;hexDraft=null;}
        x+=2;y+=2;w-=4;
        int remove=Math.min(46,w/2),hide=Math.min(34,w-remove-2);
        if(mx>=x&&mx<x+w-remove-hide-2&&my>=y&&my<y+15){
            var col=catalog.collection(it.collection());
            status=(col==null?"":col.name()+" / ")+catalog.slot(it.slot()).name();
        }
        if(w>=106){
            icon(g,it.id(),x,y,15);
            text(g,fit(it.name(),w-remove-hide-22),x+17,y+4,INK);
        }
        button(g,x+w-remove,y,remove,"Remove",false,()->{Wardrobe.wear(Wardrobe.selected().without(it.slot()));selectedSlot=null;});
        button(g,x+w-remove-hide-2,y,hide,p.hidden()?"Show":"Hide",p.hidden(),()->update(p.with(p.variant(),p.custom(),p.scale(),p.offset(),p.pose(),p.anim(),!p.hidden())));
        var panel=new Panel(g,x,y+32,w,h-35);
        var f=p.fit();
        switch(section){
            case 0 -> colours(panel,p);
            case 1 -> {
                if(it.kind().equals("mesh"))panel.choice("Finish "+FINISH[f.finish()],f.finish()!=0,
                    ()->update(p.with(new Look.Fit((f.finish()+1)%FINISH.length,f.glow(),f.x(),f.z(),f.tilt(),f.parts()))));
                if(it.channels()[3])panel.choice("Glow "+GLOW[f.glow()],f.glow()!=2,
                    ()->update(p.with(new Look.Fit(f.finish(),(f.glow()+1)%4,f.x(),f.z(),f.tilt(),f.parts()))));
                for(int i=0;i<it.parts().size();i++){
                    int bit=1<<i;
                    panel.choice(it.parts().get(i),(f.parts()&bit)==0,
                        ()->update(p.with(new Look.Fit(f.finish(),f.glow(),f.x(),f.z(),f.tilt(),f.parts()^bit))));
                }
            }
            case 2 -> {
                if(it.maxScale()>it.minScale())panel.step("Size",p.scale(),5,v->update(p.with(p.variant(),p.custom(),Math.clamp(v,it.minScale(),it.maxScale()),p.offset(),p.pose(),p.anim(),p.hidden())));
                if(it.offset()>0)panel.step("Height",p.offset(),1,v->update(p.with(p.variant(),p.custom(),p.scale(),Math.clamp(v,-it.offset(),it.offset()),p.pose(),p.anim(),p.hidden())));
                if(it.shift()>0){
                    panel.step("Side",f.x(),1,v->update(p.with(new Look.Fit(f.finish(),f.glow(),v,f.z(),f.tilt(),f.parts()))));
                    panel.step("Depth",f.z(),1,v->update(p.with(new Look.Fit(f.finish(),f.glow(),f.x(),v,f.tilt(),f.parts()))));
                }
                if(it.tilt()>0)panel.step("Tilt",f.tilt(),Look.Fit.TILT_STEP,v->update(p.with(new Look.Fit(f.finish(),f.glow(),f.x(),f.z(),v,f.parts()))));
                if(!it.poses().isEmpty())panel.choice("Pose "+it.poses().get(p.pose()),false,()->update(p.with(p.variant(),p.custom(),p.scale(),p.offset(),(p.pose()+1)%it.poses().size(),p.anim(),p.hidden())));
                if(!it.anim().isEmpty())panel.choice("Motion "+STYLE[p.anim()],false,()->update(p.with(p.variant(),p.custom(),p.scale(),p.offset(),p.pose(),(p.anim()+1)%3,p.hidden())));
                panel.choice("Reset fit",false,()->update(p.with(p.variant(),p.custom(),100,0,0,1,p.hidden()).with(new Look.Fit(f.finish(),f.glow(),0,0,0,f.parts()))));
            }
        }
        if(panel.count==0)text(g,fit("No options",w),x,y+36,DIM);
        int pages=Math.max(1,Math.ceilDiv(panel.count,panel.cols*panel.rows));
        if(page>=pages)page=0;
        if(pages>1){
            button(g,x+w-31,y+16,15,"<",false,()->page=(page+pages-1)%pages);
            button(g,x+w-15,y+16,15,">",false,()->page=(page+1)%pages);
            w-=33;
        }
        if(w<130)button(g,x,y+16,w,SECTIONS[section]+(w>=65?" >":""),true,()->{section=(section+1)%3;page=0;});
        else for(int i=0;i<3;i++){
            int n=i;
            button(g,x+i*(w/3),y+16,w/3-2,SECTIONS[i],section==i,()->{section=n;page=0;});
        }
    }
    private void colours(Panel a,Look.Piece p){
        var it=p.item();
        if(!it.variants().isEmpty()){
            int next=(p.variant()+2)%(it.variants().size()+1)-1;
            boolean pet=it.kind().equals("pet"); // A coat change keeps the collar you picked.
            a.choice((pet?"Coat ":"Style ")+(p.variant()<0?pet?"Silver":"Default":it.variants().get(p.variant()).name()),false,
                ()->update(p.with(next,pet?p.custom():new int[]{-1,-1,-1,-1},p.scale(),p.offset(),p.pose(),p.anim(),p.hidden())));
        }
        if(!it.recolourable())return;
        while(!it.channels()[channel])channel=(channel+1)%4;
        if(sampled!=p||lastRgb<0){
            sampled=p;
            int color=p.colors()[channel];
            if(lastRgb!=color){Tint.hsv(color,hsv);lastRgb=color;}
            hexLabel=Tint.hex(color);
        }
        int rgb=lastRgb;
        int i=a.count++;
        if(a.visible(i/a.cols)){
            int x=a.x+i%a.cols*(a.cw+2),y=a.row(i/a.cols);
            a.g.method_25294(x,y+2,x+11,y+13,0xff000000|rgb);
            button(a.g,x+13,y,a.cw-13,(it.kind().equals("pet")?PET_CHANNEL:CHANNEL)[channel]+" >",true,()->{channel=(channel+1)%4;lastRgb=-1;});
        }
        if(a.cols==2)a.count=2;
        int left=a.cols==2?a.w-78:a.w;
        int row=a.count/a.cols;
        if(a.visible(row)){
            int across=left<144?9:18,size=across==9?5:Math.min(9,left/across-2);
            for(int j=0;j<SWATCHES.length;j++){
                int color=SWATCHES[j];
                swatch(a.g,a.x+1+(j%across)*left/across,a.row(row)+(across==9?1+7*(j/across):7-size/2),size,color,rgb==color,()->update(tinted(p,color)));
            }
        }
        for(int j=0;j<3;j++)if(a.visible(row+1+j))slider(a.g,a.x,a.row(row+1+j),left,j);
        int firstAction=a.cols==2?row:row+4;
        // Actions share rows with the palette and tracks on wider panels.
        String[] actions={hexDraft==null?hexLabel:"#"+hexDraft+"_","Reset","Match outfit","Surprise me"};
        for(int j=0;j<4;j++){
            int action=j,r=firstAction+j;
            if(a.visible(r))button(a.g,a.x+(a.cols==2?left+2:0),a.row(r),a.cols==2?76:a.w,actions[j],j==0&&hexDraft!=null,()->{
                switch(action){
                    case 0 -> {typing=false;naming=-1;hexDraft="";}
                    case 1 -> update(tinted(p,-1));
                    case 2 -> match(p,p.colors(),true);
                    case 3 -> match(p,Tint.palette((float)Math.random()),false);
                }
            });
        }
        a.count=(firstAction+4)*a.cols;
    }
    private Look.Piece tinted(Look.Piece p,int rgb){
        int[] custom=p.custom().clone();custom[channel]=rgb;
        return p.with(p.variant(),custom,p.scale(),p.offset(),p.pose(),p.anim(),p.hidden());
    }
    private void match(Look.Piece source,int[] colors,boolean others){
        var look=Wardrobe.selected();
        for(var p:look.pieces){
            boolean same=p.item()==source.item();
            if((others?same:!same)||!p.item().recolourable())continue;
            int[] custom=p.custom().clone();
            // Matching colours goes to an animal's collar, not its fur.
            for(int i=p.item().kind().equals("pet")?1:0;i<4;i++)if(source.item().channels()[i]&&p.item().channels()[i])custom[i]=colors[i];
            look=look.replace(p.with(p.variant(),custom,p.scale(),p.offset(),p.pose(),p.anim(),p.hidden()));
        }
        Wardrobe.wear(look);
    }
    private void slider(class_332 g,int x,int y,int w,int index){
        int label=w>=140?58:10;
        text(g,label==10?HSV[index].substring(0,1):HSV[index],x,y+4,SOFT);
        int start=x+label,len=w-label-2;
        for(int i=0;i<32;i++){
            float v=i/31f;
            int rgb=switch(index){
                case 0 -> Tint.rgb(v,1,1);
                case 1 -> Tint.rgb(hsv[0],v,hsv[2]);
                default -> Tint.rgb(hsv[0],hsv[1],v);
            };
            g.method_25294(start+i*len/32,y+3,start+(i+1)*len/32,y+12,0xff000000|rgb);
        }
        int thumb=start+Math.round(hsv[index]*(len-1));
        g.method_25294(thumb-2,y+1,thumb+3,y+14,0xff171223);
        g.method_25294(thumb-1,y+2,thumb+2,y+13,INK);
        hits.add(new Hit(start,y,len,15,()->{drag=index;track=start;span=len-1;slide(clickX);}));
    }
    private void slide(double x){
        hsv[drag]=Math.clamp((float)(x-track)/span,0,1);
        int rgb=Tint.rgb(hsv[0],hsv[1],hsv[2]);
        if(rgb==lastRgb)return;
        lastRgb=rgb;
        var look=Wardrobe.selected();
        Wardrobe.preview=look.replace(tinted(look.in(selectedSlot),rgb));
    }
    private void endSlide(){
        drag=-1;
        var preview=Wardrobe.preview;Wardrobe.preview=null;
        if(preview!=null&&!preview.equals(Wardrobe.selected()))Wardrobe.wear(preview);
    }
    private void enterHex(String s){
        int rgb=Tint.parse(s);
        if(rgb<0){status="Use #rrggbb";return;}
        update(tinted(Wardrobe.selected().in(selectedSlot),rgb));
        hexDraft=null;
    }
    private void update(Look.Piece p){Wardrobe.wear(Wardrobe.selected().replace(p));}

    // ---------------------------------------------------------------- outfits
    private void drawOutfits(class_332 g,int x,int y,int w,int h){
        text(g,"Saved outfits",x+2,y+3,INK);
        button(g,x+w-76,y,76,"Reset outfit",false,()->{Wardrobe.wear(Look.EMPTY);selectedSlot=null;});
        int rowH=21,cy=y+18;
        var current=Wardrobe.selected();
        for(int i=0;i<Wardrobe.OUTFITS&&cy+rowH<=y+h;i++){
            final int slot=i;
            var look=Wardrobe.outfit(i);
            String name=Wardrobe.outfitName(i);
            if(name.isEmpty())name=look==null?"Empty slot":"Outfit "+(i+1);
            boolean wearing=look!=null&&look.equals(current);
            Paint.round(g,x,cy,w,rowH-2,wearing?Paint.ACTIVE:0x40000000);
            if(naming==i){
                Paint.round(g,x+3,cy+2,110,rowH-6,Paint.HOVER);
                text(g,fit(nameDraft+((System.nanoTime()/500_000_000L)%2==0?"_":""),104),x+6,cy+5,INK);
            }else text(g,fit(name,110),x+6,cy+5,look==null?DIM:INK);
            int ix=x+120;
            if(look!=null)for(var p:look.pieces){if(ix+14>x+w-150)break;icon(g,p.item().id(),ix,cy+2,14);ix+=15;}
            int bx=x+w-3;
            if(look!=null){bx-=40;button(g,bx,cy+2,38,"Delete",false,()->Wardrobe.deleteOutfit(slot));}
            bx-=40;button(g,bx,cy+2,38,look==null?"Save":"Update",false,()->{
                String n=Wardrobe.outfitName(slot);Wardrobe.saveOutfit(slot,n.isEmpty()?"Outfit "+(slot+1):n,Wardrobe.selected());status="Saved";});
            if(look!=null){bx-=36;button(g,bx,cy+2,34,"Wear",wearing,()->{Wardrobe.wear(look);selectedSlot=null;});}
            if(look!=null){bx-=40;button(g,bx,cy+2,38,"Rename",naming==slot,()->{naming=slot;typing=true;nameDraft=Wardrobe.outfitName(slot);});}
            cy+=rowH;
        }
    }

    // ---------------------------------------------------------------- settings
    private void drawSettings(class_332 g,int x,int y,int w,int h){
        var q=Cosmetics.quality;
        int cy=y+2,col=x+110,bw=Math.max(60,(w-112)/4-2);
        text(g,"Cosmetics",x+2,cy+4,SOFT);
        button(g,col,cy,bw,q.enabled?"On":"Off",q.enabled,()->{q.enabled=!q.enabled;Wardrobe.saveQuality();});cy+=18;
        text(g,"Quality",x+2,cy+4,SOFT);
        int qx=col;
        for(var p:Quality.Preset.values()){
            String label=switch(p){case AUTO->"Automatic";case PERFORMANCE->"Performance";case BALANCED->"Balanced";case QUALITY->"Quality";};
            button(g,qx,cy,bw,label,q.preset==p,()->{q.preset=p;Wardrobe.saveQuality();});qx+=bw+2;
        }
        cy+=18;
        text(g,"Show",x+2,cy+4,SOFT);
        button(g,col,cy,bw,"My cosmetics",q.own,()->{q.own=!q.own;Wardrobe.saveQuality();});
        button(g,col+bw+2,cy,bw,"Other players",q.others,()->{q.others=!q.others;Wardrobe.saveQuality();});
        button(g,col+2*(bw+2),cy,bw,"Glow effects",q.emissive,()->{q.emissive=!q.emissive;Wardrobe.saveQuality();});cy+=18;
        text(g,"Draw distance",x+2,cy+4,SOFT);
        button(g,col,cy,14,"-",false,()->{q.distance=Math.max(16,q.distance-8);Wardrobe.saveQuality();});
        text(g,q.distance+" blocks",col+20,cy+4,INK);
        button(g,col+70,cy,14,"+",false,()->{q.distance=Math.min(128,q.distance+8);Wardrobe.saveQuality();});cy+=18;
        text(g,"Animation",x+2,cy+4,SOFT);
        String[] an={"Reduced","Standard","Smooth"};
        for(int i=0;i<3;i++){final int v=i;button(g,col+i*(bw+2),cy,bw,an[i],q.animation==i,()->{q.animation=v;Wardrobe.saveQuality();});}cy+=18;
        text(g,"Particles",x+2,cy+4,SOFT);
        String[] pn={"Off","Reduced","Full"};
        for(int i=0;i<3;i++){final int v=i;button(g,col+i*(bw+2),cy,bw,pn[i],q.particles==i,()->{q.particles=v;Wardrobe.saveQuality();});}cy+=22;
        var b=q.bands();
        text(g,String.format(Locale.ROOT,"Full detail to %.0f, simplified to %.0f, hidden past %.0f blocks",b.full(),b.simple(),b.cull()),x+2,cy,DIM);cy+=11;
        text(g,String.format(Locale.ROOT,"CPU submit %.0f µs/frame · %d players · %d textures%s",Cosmetics.costMicros(),
            Cosmetics.visibleAvatars(),Skins.count(),q.preset==Quality.Preset.AUTO?String.format(Locale.ROOT," · auto %.0f%%",q.autoScale*100):""),x+2,cy,DIM);cy+=16;
        button(g,x+2,cy,120,Bench.running()?"Stop benchmark":"Run benchmark",Bench.running(),()->{if(Bench.running())Bench.stop("Benchmark stopped");else{Bench.start();class_310.method_1551().method_1507(null);}});
        cy+=18;
        text(g,fit(Bench.status.isEmpty()?"Draws 0-50 copies of your outfit for 10 s each; results save to vesper-benchmarks.":Bench.status,w-4),x+2,cy,DIM);
        cy+=11;
        text(g,fit("Cosmetics are visual only and never change hitboxes or movement.",w-4),x+2,cy,DIM);
    }

    // ---------------------------------------------------------------- fitting room
    private void drawPreview(class_332 g,int x,int y,int w,int h){
        Paint.round(g,x,y,w,h,0x55000000);
        int footer=58;
        stage[0]=x;stage[1]=y;stage[2]=w;stage[3]=h-footer;
        long now=System.nanoTime();
        float blend=1f-(float)Math.exp(-18e-9*(now-previewTime));
        previewTime=now;
        angle+=(float)Math.IEEEremainder(spin+(back?180:0)-angle,360)*blend;
        displayZoom+=(zoom-displayZoom)*blend;
        Paint.round(g,x+2,y+2,w-4,h-footer-2,0x30152540);
        var player=class_310.method_1551().field_1724;
        if(player!=null){
            // Leave room for what is worn and visible: hats by their own height, a halo above them, wings to the sides.
            var look=Wardrobe.selected();
            var head=look.in("head");
            var halo=look.in("halo");
            int extra=head!=null&&!head.hidden()?Math.max(10,head.item().height()):0;
            if(halo!=null&&!halo.hidden())extra=extra==0?10:extra+6;
            var wing=look.in("wings");
            boolean wings=wing!=null&&!wing.hidden();
            int scale=Math.max(14,Math.min((h-footer-14)*16/(34+extra),(w-10)*16/(wings?60:22)));
            int zoomed=Math.round(scale*displayZoom);
            var state=class_310.method_1551().method_1561().method_3953(player).method_62425(player,1f);
            state.field_61820=0xf000f0;state.field_61823.clear();state.field_61821=0;
            if(state instanceof class_10042 living){living.field_53446=196+angle;living.field_53447=0;living.field_53448=0;}
            g.method_70856(state,zoomed,new org.joml.Vector3f(0,state.field_53330/2+.0625f+extra/32f,0),new org.joml.Quaternionf().rotateZ((float)Math.PI),
                new org.joml.Quaternionf().rotateX(.12f),x+2,y+4,x+w-2,y+h-footer);
        }else {
            if(profileSkin==null)profileSkin=vesper.play.PlayMenu.skin();
            portrait.pose(angle+16,displayZoom,ANIM_STATES[animMode]);
            portrait.draw(g,profileSkin.get(),x+2,y+4,w-4,h-footer-4,true,false);
        }
        text(g,"Drag · Zoom",x+w-width("Drag · Zoom")-4,y+4,DIM);
        // Animation preview.
        int ay=y+h-footer+2,ax=x+3,abw=(w-6)/4;
        for(int i=0;i<ANIM_NAMES.length;i++){
            final int m=i;int row=i<4?0:1,colI=i<4?i:i-4;
            button(g,ax+colI*abw,ay+row*16,abw-2,ANIM_NAMES[i],animMode==i,()->{animMode=m;Cosmetics.previewState=ANIM_STATES[m];});
        }
        button(g,ax+3*abw,ay+16,abw-2,back?"Front":"Back",false,()->back=!back);
        // Equipped pieces: click to customise.
        int ey=y+h-24,ex=x+3;
        var look=Wardrobe.selected();
        if(look.isEmpty())text(g,"Nothing equipped",ex+2,ey+6,DIM);
        for(var p:look.pieces){
            if(ex+20>x+w)break;
            final String slot=p.item().slot();
            boolean sel=slot.equals(selectedSlot);
            tile(g,ex,ey,20,20,sel,()->{selectedSlot=sel?null:slot;tab="Browse";});
            icon(g,p.item().id(),ex+2,ey+2,16);
            if(p.hidden())g.method_25294(ex+2,ey+9,ex+18,ey+11,0xccff6b6b);
            ex+=22;
        }
        String line=!status.isEmpty()?status:Wardrobe.status;
        text(g,fit(line,w-6),x+3,y+h-footer-10,DIM);
        status="";
    }

    // ---------------------------------------------------------------- input
    private boolean onStage(double px,double py){return px>=stage[0]&&px<stage[0]+stage[2]&&py>=stage[1]&&py<stage[1]+stage[3];}
    @Override public boolean method_25402(class_11909 click,boolean twice){
        if(click.method_74245()!=0)return false;
        double cx=click.comp_4798(),cy=click.comp_4799();
        clickX=cx;hexDraft=null;
        for(var hit:List.copyOf(hits))if(hit.contains(cx,cy)){
            boolean wasTyping=typing;
            if(naming>=0&&!wasTyping)naming=-1;
            hit.action.run();
            return true;
        }
        if(naming>=0)commitName();
        typing=false;
        if(onStage(cx,cy)){spinning=true;if(twice){spin=0;back=false;zoom=1f;}return true;}
        return false;
    }
    @Override public boolean method_25403(class_11909 click,double dx,double dy){
        if(drag>=0){slide(click.comp_4798());return true;}
        if(!spinning)return false;spin=(float)((spin+dx*2)%360);return true;}
    @Override public boolean method_25406(class_11909 click){
        if(drag>=0&&click.method_74245()==0){slide(click.comp_4798());endSlide();return true;}
        boolean was=spinning;spinning=false;return was;}
    @Override public boolean method_25401(double px,double py,double horizontal,double vertical){
        if(vertical==0)return false;
        if(onStage(px,py)){zoom=Math.clamp(zoom*(vertical>0?1.12f:1/1.12f),.6f,2.4f);return true;}
        if(tab.equals("Browse")&&px>=grid[0]&&px<grid[0]+grid[2]&&py>=grid[1]&&py<grid[1]+grid[3]){
            scrollTarget=Math.clamp(scrollTarget-(float)vertical*26,0,scrollMax);return true;}
        return false;
    }
    @Override public boolean method_25400(class_11905 input){
        if(!input.method_74227())return false;
        String s=input.method_74226();
        if(hexDraft!=null){
            if(s.matches("[a-fA-F0-9]")&&hexDraft.length()<6)hexDraft+=s;
            if(hexDraft.length()==6)enterHex(hexDraft);
            return true;
        }
        if(naming>=0){if(nameDraft.length()<24)nameDraft+=s;return true;}
        if(tab.equals("Browse")&&(typing||!s.isBlank())){
            typing=true;if(query.length()<32){query+=s;scrollTarget=0;}return true;
        }
        return false;
    }
    @Override public boolean method_25404(class_11908 input){
        int key=input.method_74228();
        if(hexDraft!=null){
            if(input.method_74243())enterHex(class_310.method_1551().field_1774.method_1460().strip());
            else if(key==259&&!hexDraft.isEmpty())hexDraft=hexDraft.substring(0,hexDraft.length()-1);
            else if(input.method_74231())hexDraft=null;
            else if(input.method_74230())enterHex(hexDraft);
            return true;
        }
        if(naming>=0){
            if(key==259&&!nameDraft.isEmpty()){nameDraft=nameDraft.substring(0,nameDraft.length()-1);return true;}
            if(input.method_74230()){commitName();return true;}
            if(input.method_74231()){naming=-1;typing=false;return true;}
            return true;
        }
        if(typing&&tab.equals("Browse")){
            if(key==259){if(!query.isEmpty())query=query.substring(0,query.length()-1);return true;}
            if(input.method_74231()){if(query.isEmpty())typing=false;else query="";return true;}
            if(input.method_74230()){typing=false;return true;}
            return true;
        }
        return super.method_25404(input);
    }
    private void commitName(){
        if(naming>=0){var look=Wardrobe.outfit(naming);if(look!=null)Wardrobe.saveOutfit(naming,nameDraft.isBlank()?"Outfit "+(naming+1):nameDraft.strip(),look);}
        naming=-1;typing=false;
    }
}
