package vesper.play;

import java.util.*;
import java.nio.file.*;
import net.minecraft.*;
import vesper.play.MenuChoices.*;
import vesper.play.PlayLayout.Box;

public final class MenuLookScreen extends VesperScreen {
    private final Properties before=MenuLook.choices().routingSnapshot();
    private final MenuChoices c=MenuLook.choices();
    private int tab;
    private volatile String note="";
    private String drag;
    public MenuLookScreen(class_437 parent){super("Menu look",parent);Scene.scan();}
    private void save(){
        note=MenuLook.save()?"":"Save failed. Settings will last this session.";
    }
    private void cycle(int x,int y,int w,String k,String label,int def,String... options){
        int v=c.value(k,def,options.length-1);
        button(x,y,w,label+options[v],()->{c.update(k,(v+1)%options.length);save();method_41843();});
    }
    @Override protected void method_25426(){
        int width=Math.min(field_22789-12,320),height=Math.min(field_22790-8,212);
        page=new Box(6,(field_22790-height)/2,width,height);
        int x=page.x()+8,y=page.y()+23,w=width-16,half=(w-4)/2,rx=x+half+4;
        int third=(w-16)/5;
        for(int i=0;i<5;i++){
            int n=i;
            button(x+i*(third+4),y,third,List.of("Screens","Background","Style","Motion","Scene").get(i),()->{tab=n;note="";method_41843();}).selected=n==tab;
        }
        y+=24;
        int step=height<190?19:23;
        if(tab==0){
            for(int i=0;i<Surface.values().length;i++){
                Surface s=Surface.values()[i];
                boolean on=c.vesper(s);
                var b=new PlayButton(new Box(i%2==0?x:rx,y+i/2*step,half,step-2),s.label+" · "+(on?"Vesper":"Vanilla"),()->{c.set(s,on?Look.VANILLA:Look.VESPER);save();method_41843();});
                method_37063(b);b.selected=on;
            }
            y+=step*4;
            button(x,y,half,"All Vesper",()->{c.setAll(Look.VESPER);if(MenuLook.nativeEssential())c.update("essential",0);MenuLook.resetRouting();save();method_41843();});
            button(rx,y,half,"All vanilla",()->{c.setAll(Look.VANILLA);save();method_41843();});
        }else if(tab==1){
            cycle(x,y,half,"source","",0,Scene.sources);
            button(rx,y,half,"Next image",()->{
                int count=Scene.images.size();
                if(count==0){Scene.scan();note="Drop PNG or JPG files here";return;}
                c.update("image",(c.value("image",0,255)+1)%count);
                if(Scene.get("source",0,7)!=3)c.update("source",1);
                save();method_41843();
            });
            cycle(x,y+79,half,"drift","Idle drift · ",1,"Off","On");
            cycle(rx,y+79,half,"tint","Tint · ",0,"Dusk","Midnight","Dawn");
        }else if(tab==4){
            cycle(x,y,w,"atmosphere","",0,"Sonder Dusk","Midnight Aurora","Rainy Twilight","Golden Dawn");
            cycle(x,y+23,w,"syncTime","Local time · ",0,"Off","On");
            cycle(x,y+46,w,"essential","Essential buttons · ",0,"Auto-Dock","Vanilla Position","Hide");
            cycle(x,y+69,w,"showCosmetics","Show Cosmetics · ",1,"Off","On");
        }else if(tab==3){
            cycle(x,y,half,"particles","",Scene.get("atmosphere",0,3)==3?2:Scene.get("atmosphere",0,3)==0?4:Scene.get("atmosphere",0,3)==2?0:1,"Particles off","Fireflies","Dust motes","Snow","Embers");
            cycle(rx,y,half,"pause","Pause unfocused · ",1,"Off","On");
            cycle(x,y+22,w,"reduced","Reduced motion · ",0,"Off","On");
        }else{
            cycle(x,y,half,"style","",0,"Frosted","Transparent","Classic");
            cycle(rx,y,half,"light","",0,"Dark","Light");
            cycle(x,y+23,half,"skin","Skin · ",1,"Hide","Show");
            cycle(rx,y+23,half,"position","",1,"Left","Center");
            cycle(rx,y+74,half,"compact","",1,"Comfortable","Compact");
            int cell=w/6;
            for(int i=0;i<6;i++){
                int n=i;
                button(x+i*cell,y+47,cell-2,Scene.names[i],()->{c.update("accent",n);save();method_41843();}).selected=Scene.get("accent",0,5)==n;
            }
        }
        int bottom=page.bottom()-23;
        button(x,bottom,half,tab==0?"Undo screens":"Screens",()->{if(tab==0){c.undoRouting(before);save();}else tab=0;method_41843();});
        button(rx,bottom,half,"Done",this::method_25419).primary=true;
    }
    private int top(String k){return page.y()+switch(k){case "strength"->92;case "density"->105;case "threshold"->118;case "intensity"->131;case "zoom"->70;case "blur"->84;case "dim"->98;default->124;};}
    private void slider(class_332 g,String k,String label,int fallback){
        int max=k.equals("zoom")?130:100,min=k.equals("zoom")?100:k.equals("scale")?50:k.equals("threshold")?15:0,v=Math.max(min,Scene.get(k,fallback,max)),x=page.x()+89,y=top(k),span=(tab==2?page.w()/2:page.w())-106;
        int pos=x+(v-min)*span/(max-min);
        text(g,label+" "+v+(k.equals("threshold")?"":"%"),page.x()+10,y,0xfff2effc);
        g.method_25294(x,y+3,x+span,y+6,0x556c7280);
        g.method_25294(x,y+3,pos,y+6,Scene.accent());
        g.method_25294(pos-2,y,pos+3,y+9,0xffffffff);
    }
    private void adjust(double x){
        int max=drag.equals("zoom")?130:100,min=drag.equals("zoom")?100:drag.equals("scale")?50:drag.equals("threshold")?15:0;
        int step=drag.equals("zoom")?1:5;
        c.update(drag,min+step*Math.clamp((int)Math.round((x-page.x()-89)*(max-min)/step/((tab==2?page.w()/2:page.w())-106)),0,(max-min)/step));
    }
    @Override public boolean method_25402(class_11909 click,boolean twice){
        if(click.method_74245()==0&&tab>0&&tab<4&&click.comp_4798()>=page.x()+85&&click.comp_4798()<=page.right()-9)
            for(String k:tab==1?List.of("zoom","blur","dim"):tab==3?List.of("strength","density","threshold","intensity"):List.of("scale")){
                if((tab!=2||click.comp_4798()<page.x()+page.w()/2)&&Math.abs(click.comp_4799()-top(k)-4)<=6){drag=k;adjust(click.comp_4798());return true;}
            }
        return super.method_25402(click,twice);
    }
    @Override public boolean method_25403(class_11909 click,double dx,double dy){
        if(drag==null)return super.method_25403(click,dx,dy);
        adjust(click.comp_4798());return true;
    }
    @Override public boolean method_25406(class_11909 click){
        if(drag!=null){drag=null;save();return true;}
        return super.method_25406(click);
    }
    @Override public void method_29638(List<Path> paths){
        if(tab!=1)return;
        var batch=List.copyOf(paths);
        Thread.ofVirtual().start(()->{
            try{
                Files.createDirectories(Scene.folder());
                for(var p:batch){
                    if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||!p.toString().matches("(?i).+\\.(png|jpe?g)")||Files.size(p)>32L*1024*1024)continue;
                    var dst=Scene.folder().resolve(p.getFileName());
                    if(Files.notExists(dst))Files.copy(p,dst);
                }
                Scene.scan();note="Select Next image or Slideshow";
            }catch(java.io.IOException e){note="Image import failed";}
        });
    }
    @Override public void method_25420(class_332 g,int mx,int my,float dt){
        if(!Scene.draw(g,field_22789,field_22790,mx,my))method_57728(g,dt);
        if(field_22789-page.right()>124){
            var box=new Box(page.right()+12,page.y()+36,Math.min(176,field_22789-page.right()-20),72);
            Scene.surface(g,box,1);
            text(g,"Vesper Play",box.x()+8,box.y()+9,Scene.light()?0xff181427:0xfffaf7ff);
            Scene.button(g,new Box(box.x()+8,box.y()+30,box.w()-16,25),0,true,false,false,1);
            text(g,"Play selected",box.x()+14,box.y()+38,0xffffffff);
        }
    }
    @Override public void method_25419(){
        if(parent instanceof class_442||parent instanceof PlayStage){
            VesperScreenRouter.open(VesperScreenId.MAIN_MENU,null);return;
        }
        if(parent instanceof class_433||parent instanceof PauseStage){
            VesperScreenRouter.open(VesperScreenId.PAUSE_MENU,null);return;
        }
        super.method_25419();
    }
    @Override public void method_25432(){if(drag!=null)save();Scene.close();}
    @Override protected void content(class_332 g){
        if(tab==1){
            slider(g,"zoom","Zoom",105);slider(g,"blur","Panel blur",20);slider(g,"dim","Panel dim",58);
            text(g,"Drop PNG or JPG files here · 32 MB max",page.x()+10,page.y()+112,0xffe6e1ff);
            if(page.h()>200)text(g,"config/vesper-backgrounds",page.x()+10,page.y()+151,0xffcbc7e8);
        }
        if(tab==3){slider(g,"strength","Parallax",35);slider(g,"density","Density",65);slider(g,"intensity","Intensity",75);slider(g,"threshold","Slow FPS",40);}
        if(tab==2)slider(g,"scale","Skin",95);
        if(page.h()>204)text(g,PlayButton.fit(!note.isEmpty()?note:tab==1?Scene.note:"Settings apply to this profile",page.w()-20),page.x()+10,page.bottom()-36,0xffe2dcff);
    }
}
