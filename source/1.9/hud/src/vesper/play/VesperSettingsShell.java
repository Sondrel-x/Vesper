package vesper.play;

import net.minecraft.*;
import java.util.*;
import java.util.function.*;

/** Keep Minecraft's active Screen and the navigation widgets stable while a provider owns the canvas. */
abstract class VesperSettingsShell extends HubPage {
    private final Deque<class_437> stack=new ArrayDeque<>();
    private SettingsCanvas area;
    private boolean dispatch,pressed;
    private class_437 next;
    private boolean requested;
    String warning="";
    VesperSettingsShell(class_437 parent){super(parent,"Settings");}
    abstract void refresh();
    final boolean embedded(){return !stack.isEmpty();}
    final void viewport(int x,int y,int w,int h){
        area=SettingsCanvas.fit(x,y,w,h);
        if(embedded())dispatch(()->stack.peek().method_25410(area.virtualWidth(),area.virtualHeight()));
    }
    // Intercept only synchronous navigation originating from this particular embedded provider.
    final boolean capture(class_437 page){
        if(!dispatch)return false;
        if(page!=null&&page!=this&&page!=home){
            var id=VesperScreenRouter.identify(page);
            if(id!=null&&VesperScreenRouter.vanilla(id)&&!stack.contains(page)){
                VesperBypassRender.mark(page,true);return false;
            }
        }
        requested=true;next=page;return true;
    }
    private void dispatch(Runnable event){
        if(dispatch){event.run();return;}
        dispatch=true;
        try{event.run();}
        catch(RuntimeException|LinkageError e){fail(e);}
        finally{dispatch=false;}
        if(requested){
            var p=next;next=null;requested=false;
            if(p==this||p==home||p==null||p instanceof class_429){closeCanvas();refresh();}
            else if(!VesperBypassRender.active(p)){
                var id=VesperScreenRouter.identify(p);
                // Preserve provider callbacks for pack/language screens and existing stack frames.
                if(id!=null&&!stack.contains(p)&&this instanceof SettingsHub hub
                        &&(id==VesperScreenId.KEY_BINDS||SettingsRoutes.resolve(id)!=null)){
                    VesperScreenRouter.open(id,hub);
                }else mount(p);
            }
        }
    }
    private void fail(Throwable e){
        System.err.println("Vesper settings provider failed "+e);
        warning="Unavailable here. Try Vanilla MC in Compatibility.";
        requested=false;next=null;closeCanvas();refresh();
    }
    final void provider(Runnable action){closeCanvas();warning="";dispatch(action);}
    final void mount(class_437 page){
        if(page==null||page==this)return;
        if(stack.peek()==page)return;
        if(stack.contains(page)){while(stack.peek()!=page)pop();}
        else {
            if(stack.size()>=12){fail(new IllegalStateException("Provider nesting limit"));return;}
            stack.push(page);
        }
        pressed=false;warning="";refresh();
        dispatch(()->{page.method_49589();page.method_25423(area.virtualWidth(),area.virtualHeight());});
    }
    private void pop(){
        var p=stack.pop();
        try{p.method_25432();}catch(RuntimeException|LinkageError e){System.err.println("Settings disposal "+e);}
    }
    final void closeCanvas(){pressed=false;while(embedded())pop();}
    final void backCanvas(){
        if(!embedded())return;
        var old=stack.peek();
        dispatch(old::method_25419);
        if(old==stack.peek()&&field_22787.field_1755==this){pop();refresh();}
    }
    private class_11909 local(class_11909 c){return new class_11909(area.localX(c.comp_4798()),area.localY(c.comp_4799()),c.comp_4800());}
    final boolean canvasScroll(double x,double y,double dx,double dy){
        if(!embedded()||!area.contains(x,y))return false;
        dispatch(()->stack.peek().method_25401(area.localX(x),area.localY(y),dx,dy));return true;
    }
    final boolean canvasKey(class_11908 k){
        if(!embedded()||method_25399() instanceof class_342)return false;
        dispatch(()->stack.peek().method_25404(k));return true;
    }
    @Override public boolean method_25402(class_11909 c,boolean twice){
        if(!embedded()||!area.contains(c.comp_4798(),c.comp_4799()))return super.method_25402(c,twice);
        method_25395(null);pressed=true;dispatch(()->stack.peek().method_25402(local(c),twice));return true;
    }
    @Override public boolean method_25403(class_11909 c,double dx,double dy){
        if(!pressed||!embedded())return super.method_25403(c,dx,dy);
        dispatch(()->stack.peek().method_25403(local(c),dx/area.scale(),dy/area.scale()));return true;
    }
    @Override public boolean method_25406(class_11909 c){
        if(!pressed||!embedded())return super.method_25406(c);
        pressed=false;dispatch(()->stack.peek().method_25406(local(c)));return true;
    }
    @Override public boolean method_25400(class_11905 c){
        if(!embedded()||method_25399() instanceof class_342)return super.method_25400(c);
        dispatch(()->stack.peek().method_25400(c));return true;
    }
    @Override public boolean method_16803(class_11908 c){
        if(!embedded())return super.method_16803(c);
        dispatch(()->stack.peek().method_16803(c));return true;
    }
    @Override public void method_29638(List<java.nio.file.Path> files){
        if(embedded())dispatch(()->stack.peek().method_29638(files));
    }
    @Override public void method_25393(){if(embedded())dispatch(()->stack.peek().method_25393());}
    @Override public void method_25432(){closeCanvas();super.method_25432();}
    @Override public void method_25394(class_332 g,int mx,int my,float delta){
        super.method_25394(g,mx,my,delta);
        if(!embedded())return;
        var a=area;var m=g.method_51448();
        g.method_44379(a.x(),a.y(),a.x()+a.width(),a.y()+a.height());
        m.pushMatrix();
        try{
            m.translate((float)a.x(),(float)a.y());m.scale(a.scale(),a.scale());
            dispatch(()->stack.peek().method_25394(g,(int)Math.floor(a.localX(mx)),(int)Math.floor(a.localY(my)),delta));
        }finally{m.popMatrix();g.method_44380();}
    }
}
