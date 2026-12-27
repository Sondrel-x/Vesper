package vesper.play;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.PlayLayout.Box;

/** A small Vesper page over the panorama, or over the world. Escape and Done go back to the screen it came from. */
abstract class VesperScreen extends class_437 {
    protected final class_437 parent;
    protected Box page;
    VesperScreen(String title,class_437 parent){super(class_2561.method_43470(title));this.parent=parent;}

    /** @return the page, centred and never larger than the window */
    protected Box page(int w,int h){
        w=Math.min(w,field_22789-8);h=Math.min(h,field_22790-8);
        return page=new Box((field_22789-w)/2,(field_22790-h)/2,w,h);
    }
    protected PlayButton button(int x,int y,int w,String text,Runnable action){return method_37063(new PlayButton(new Box(x,y,w,20),text,action));}
    protected void text(class_332 g,String s,int x,int y,int color){g.method_25303(field_22793,s,x,y,color);}
    protected List<String> wrap(String s,int w){
        var out=new ArrayList<String>();
        var line=new StringBuilder();
        for(String word:s.split(" ")){
            if(!line.isEmpty()&&field_22793.method_1727(line+" "+word)>w){out.add(line.toString());line.setLength(0);}
            if(!line.isEmpty())line.append(' ');
            line.append(word);
        }
        out.add(line.toString());
        return out;
    }
    @Override public void method_25394(class_332 g,int mx,int my,float delta){
        Paint.panel(g,page.x(),page.y(),page.w(),page.h());
        text(g,PlayButton.fit(method_25440().getString(),page.w()-20),page.x()+10,page.y()+9,0xfff5ecff);
        content(g);
        super.method_25394(g,mx,my,delta);
    }
    protected abstract void content(class_332 g);
    @Override public void method_25419(){class_310.method_1551().method_1507(parent);}
}
