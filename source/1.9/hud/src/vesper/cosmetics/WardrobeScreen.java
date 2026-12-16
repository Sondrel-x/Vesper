package vesper.cosmetics;

import net.minecraft.*;
import java.util.ArrayList;
import java.util.List;

/** Right Alt opens the wardrobe over the current world. */
public final class WardrobeScreen extends class_437 {
    private static final int INK=0xfff5ecff, SOFT=0xffb9aec8, ACCENT=0xffccadff;
    private static final List<String> tabs=List.of("Capes","Wings","Headwear","Trails","Halos","Companions","Outfits");
    private record Hit(int x,int y,int w,int h,Runnable action){
        boolean contains(double px,double py){return px>=x && px<x+w && py>=y && py<y+h;}
    }
    private final List<Hit> hits=new ArrayList<>();
    private String category="Capes";
    private int mx,my;
    private int view, page;
    private float spin, zoom=1f;private int[] stage=new int[4];private boolean spinning;
    private String piece="twilight";
    private final vesper.hud.Paint.Hover hover=new vesper.hud.Paint.Hover();private final long opened=System.nanoTime();
    public WardrobeScreen(){super(class_2561.method_43470("Vesper wardrobe"));}
    @Override public boolean method_25421(){return false;}
    @Override public void method_25419(){class_310.method_1551().method_1507(new vesper.hud.Menu());}
    private void text(class_332 g,String s,int x,int y,int color){g.method_25303(field_22793,s,x,y,color);}
    private void tile(class_332 g,int x,int y,int w,int h,boolean active,Runnable action){
        var hit=new Hit(x,y,w,h,action); hits.add(hit);
        float t=hover.value(x+","+y,hit.contains(mx,my));
        vesper.hud.Paint.round(g,x,y,w,h,vesper.hud.Paint.mix(active?vesper.hud.Paint.ACTIVE:vesper.hud.Paint.IDLE,vesper.hud.Paint.HOVER,t*.8f));
        if(active)g.method_25294(x+1,y+2,x+3,y+h-2,ACCENT);
    }
    private void button(class_332 g,int x,int y,int w,String s,boolean active,Runnable action){
        tile(g,x,y,w,17,active,action);text(g,s,x+5,y+4,INK);
    }
    private void icon(class_332 g,String id,int x,int y,int size){
        g.method_52706(class_10799.field_56883,class_2960.method_60655("vesper","wardrobe/"+id),x,y,size,size);
    }
    @Override public void method_25394(class_332 g,int mouseX,int mouseY,float delta){
        hits.clear(); mx=mouseX;my=mouseY;hover.frame();float open=vesper.hud.Paint.opening(opened);
        int w=Math.min(480,field_22789-6),h=Math.min(219,field_22790-6);
        int x=(field_22789-w)/2,y=(field_22790-h)/2+Math.round((1-open)*8);
        int rail=w>=370?74:67, preview=w>=370?108:75;
        int body=x+rail+8, right=x+w-preview, grid=right-body-5;
        g.method_25294(0,0,field_22789,field_22790,vesper.hud.Paint.fade(0x660b0710,open));
        vesper.hud.Paint.panel(g,x,y,w,h);
        vesper.hud.Paint.round(g,x+2,y+3,rail-2,h-5,0x40000000);
        text(g,"VESPER",x+6,y+10,ACCENT);
        for(int i=0;i<tabs.size();i++){
            String tab=tabs.get(i);button(g,x+3,y+26+i*Math.min(20,Math.max(17,(h-28)/7)),rail-6,tab,category.equals(tab),()->{category=tab;page=0;});
        }
        text(g,category,body,y+10,INK);
        int rowY=y+28,available=h-66;
        if(category.equals("Outfits")){
            for(int i=0;i<3;i++){
                final int slot=i;int line=y+30+i*36;String saved=Wardrobe.saved(i);
                text(g,"Look "+(i+1)+(saved.isEmpty()?"  ·  Empty":""),body,line,SOFT);
                int half=(grid-3)/2;
                button(g,body,line+11,half,"Save",false,()->Wardrobe.set("look"+slot,Wardrobe.selected()));
                if(Closet.valid(saved))button(g,body+half+3,line+11,half,"Wear",false,()->Wardrobe.set("style",saved));
            }
        }else{
            var items=Closet.items.stream().filter(i->i.group().equals(category) && CapeAccess.allows(i.id(),Wardrobe.account())).toList();
            int cols=2,cw=(grid-3)/cols,ch=Math.min(49,(available-6)/3);
            int pages=(items.size()+5)/6;
            if(pages>1){
                int left=body+grid-64;
                button(g,left,y+5,18,"<",false,()->page=(page+pages-1)%pages);
                text(g,(page+1)+"/"+pages,left+21,y+9,SOFT);
                button(g,left+46,y+5,18,">",false,()->page=(page+1)%pages);
            }
            for(int i=0;i<Math.min(6,items.size()-page*6);i++){
                var item=items.get(page*6+i);int cx=body+(i%cols)*(cw+3),cy=rowY+(i/cols)*(ch+3);
                boolean worn=Closet.slot(Wardrobe.selected(),category).equals(item.id());
                tile(g,cx,cy,cw,ch,worn,()->{piece=item.id();Wardrobe.set("style",Closet.toggle(Wardrobe.selected(),item));});
                int size=Math.max(10,Math.min(29,ch-13));
                icon(g,item.id(),cx+(cw-size)/2,cy+2,size);
                text(g,item.name(),cx+Math.max(2,(cw-field_22793.method_1727(item.name()))/2),cy+ch-10,worn?INK:SOFT);
            }
        }
        var player=class_310.method_1551().field_1724;
        g.method_25294(right,y+25,x+w-4,y+h-34,0xff24202f);
        text(g,"Fitting room",right+5,y+10,SOFT);
        if(view==2){
            int size=Math.min(preview-12,h-91);
            icon(g,piece,right+(preview-size)/2,y+32,size);
        }else if(player!=null){
            int bottom=y+h-68;
            String outfit=Wardrobe.selected();
            int extra=!Closet.slot(outfit,"Companions").isEmpty()?20:
                (!Closet.slot(outfit,"Halos").isEmpty() || !Closet.slot(outfit,"Headwear").isEmpty()?10:0);
            int scale=Math.max(12,Math.min((bottom-y-32)*16/(32+extra),
                (preview-8)*16/(Closet.slot(outfit,"Wings").isEmpty()?20:66)));
            // Drag to turn the model, scroll to zoom. Both views share the same turn.
            stage=new int[]{right,y+25,preview-4,bottom-y-25};
            int zoomed=Math.round(scale*zoom);
            var state=class_310.method_1551().method_1561().method_3953(player).method_62425(player,1f);
            state.field_61820=0xf000f0; state.field_61823.clear(); state.field_61821=0;
            if(state instanceof class_10042 living){living.field_53446=(view==1?16:196)+spin;living.field_53447=0;living.field_53448=0;}
            g.method_70856(state,zoomed,new org.joml.Vector3f(0,state.field_53330/2+.0625f,0),new org.joml.Quaternionf().rotateZ((float)Math.PI),new org.joml.Quaternionf(),right,y+27+extra*scale/16,x+w-4,bottom);
        }
        if(view!=2 && Wardrobe.enabled() && player!=null){
            var trail=Closet.byId.get(Closet.slot(Wardrobe.selected(),"Trails"));
            if(trail!=null){
                double time=(System.nanoTime()%2400000000L)/2400000000.0;
                for(int i=0;i<5;i++){
                    double t=(time+i*.2)%1;
                    int px=right+6+(int)(t*(preview-24));
                    int py=y+h-68+(int)(6*Math.sin(t*Math.PI*2));
                    icon(g,trail.id(),px,py,8);
                }
            }
        }
        hits.add(new Hit(right,y+h-68,preview-4,11,()->view=(view+1)%3));
        if(view==2)hits.add(new Hit(right,y+25,preview-4,h-95,()->view=0));
        text(g,new String[]{"View back  ›","View item  ›","View front  ›"}[view]+(view==2?"":"   drag · scroll"),right+5,y+h-66,SOFT);
        int ix=right+3, iconSize=Math.min(16,(preview-8)/Closet.groups.size()-1);
        for(String group:Closet.groups){
            String id=Closet.slot(Wardrobe.selected(),group);if(!id.isEmpty()){icon(g,id,ix,y+h-52,iconSize);ix+=iconSize+1;}
        }
        button(g,body,y+h-27,grid,"Cosmetics: "+(Wardrobe.enabled()?"On":"Off"),Wardrobe.enabled(),
            ()->Wardrobe.set("cosmeticsEnabled",Boolean.toString(!Wardrobe.enabled())));
        button(g,right,y+h-27,preview-4,"Back",false,this::method_25419);
        String sync=Wardrobe.status;
        while(!sync.isEmpty() && field_22793.method_1727(sync)>grid)sync=sync.substring(0,sync.length()-1);
        text(g,sync,body,y+h-10,SOFT);
        hits.add(new Hit(body,y+h-11,grid,11,Wardrobe::retry));
    }
    private boolean onStage(double mx,double my){return view!=2&&mx>=stage[0]&&mx<stage[0]+stage[2]&&my>=stage[1]&&my<stage[1]+stage[3];}
    @Override public boolean method_25402(class_11909 click,boolean twice){
        if(click.method_74245()!=0)return false;
        for(var hit:hits)if(hit.contains(click.comp_4798(),click.comp_4799())){hit.action.run();return true;}
        if(onStage(click.comp_4798(),click.comp_4799())){spinning=true;if(twice){spin=0;zoom=1f;}return true;}
        return false;
    }
    @Override public boolean method_25403(class_11909 click,double dx,double dy){if(!spinning)return false;spin=(float)((spin+dx*2)%360);return true;}
    @Override public boolean method_25406(class_11909 click){boolean was=spinning;spinning=false;return was;}
    @Override public boolean method_25401(double mx,double my,double horizontal,double vertical){
        if(vertical==0||!onStage(mx,my))return false;zoom=Math.clamp(zoom*(vertical>0?1.12f:1/1.12f),.6f,2.2f);return true;}
}
