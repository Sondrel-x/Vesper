package vesper.play;

import net.minecraft.*;
import vesper.play.PlayLayout.Box;
import java.util.*;

abstract class HubPage extends class_437 {
    final class_437 home;
    private final String current;
    private Box bar;
    HubPage(class_437 home,String title){
        super(class_2561.method_43470("Vesper "+title));
        this.home=home;this.current=title;
    }
    void leave(){}
    void navigate(String name){VesperScreenRouter.navigate(name,home);}
    PlayButton action(int x,int y,int w,int h,String label,Runnable r){
        return method_37063(new PlayButton(new Box(x,y,w,h),label,r));
    }
    void label(class_332 g,String text,int x,int y,int width){
        if(width>8)g.method_25303(field_22793,PlayButton.fit(text,width),x,y,Scene.light()?0xff1e1930:0xfff0ecff);
    }
    void surface(class_332 g,int x,int y,int w,int h){
        if(w>4&&h>4)Scene.surface(g,new Box(x,y,w,h),1);
    }
    void nav(){
        var buttons=PlayLayout.of(Math.max(280,field_22789),Math.max(170,field_22790),PlayStage.titles.stream().mapToInt(field_22793::method_1727).toArray(),2,Scene.compact()).nav();
        for(int i=0;i<buttons.size();i++){
            var b=buttons.get(i);
            String name=PlayStage.titles.get(i);
            var widget=action(b.x(),b.y(),b.w(),b.h(),name,()->{
                if(!current.equals(name)){leave();navigate(name);}
            });
            widget.selected=current.equals(name);widget.field_22763=!widget.selected;
        }
        int x=buttons.getFirst().x()-3;
        bar=new Box(x,3,buttons.getLast().right()+3-x,buttons.getFirst().h()+6);
        int left=bar.right()+8;
        if(field_22789-left>70)action(left,6,Math.min(110,field_22789-left-6),buttons.getFirst().h(),class_310.method_1551().method_1548().method_1676(),()->{leave();navigate("Wardrobe");}).tip("Wardrobe");
    }
    @Override protected void method_48640(){method_41843();}
    @Override public void method_25419(){leave();field_22787.method_1507(home);}
    @Override public void method_25420(class_332 g,int x,int y,float dt){
        if(field_22787.field_1687!=null||!Scene.draw(g,field_22789,field_22790,x,y))method_57728(g,dt);
        if(bar!=null){
            Scene.surface(g,bar,1);
            if(bar.x()>=65)label(g,"VESPER",9,11,bar.x()-12);
        }
    }
    @Override public void method_25432(){Scene.close();}
}
