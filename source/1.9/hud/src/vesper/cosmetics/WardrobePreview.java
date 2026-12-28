package vesper.cosmetics;

import net.minecraft.*;
import org.joml.*;
import java.lang.Math;

/** Isolated GUI avatar. Never modify the world player or reuse its extracted render state. */
public final class WardrobePreview {
    static final int ID=Integer.MIN_VALUE;
    static final Cosmetics.Avatar avatar=new Cosmetics.Avatar(ID);
    private static Look unavailable;
    private float angle;
    private float zoom=1;
    private int animation=-1;
    void pose(float angle,float zoom,int animation){this.angle=angle;this.zoom=zoom;this.animation=animation;}
    private boolean spinning;
    public boolean start(class_11909 click,int x,int y,int w,int h){
        double a=click.comp_4798(),b=click.comp_4799();
        return spinning=w>0&&h>0&&click.method_74245()==0&&a>=x&&a<x+w&&b>=y&&b<y+h;
    }
    public boolean drag(double dx){if(spinning)angle=(float)((angle+dx*2)%360);return spinning;}
    public boolean stop(){boolean was=spinning;spinning=false;return was;}
    static void failed(Throwable e){
        if(unavailable!=avatar.look)System.err.println("Wardrobe preview skipped "+e);
        unavailable=avatar.look;avatar.look=Look.EMPTY;
    }
    public void draw(class_332 g,class_8685 skin,int x,int y,int w,int h,boolean show,boolean still){
        if(skin==null||w<4||h<4)return;
        long now=System.nanoTime();
        float drift=still?0:(float)Math.sin(now*1.6e-9);
        var state=new class_10055();
        state.field_58171=class_1299.field_6097;
        state.field_53520=skin;state.field_53528=ID;
        state.field_53543=state.field_53544=state.field_53545=state.field_53546=state.field_53530=state.field_53531=true;
        state.field_61820=0xf000f0;state.field_53330=1.8f;
        state.field_53446=180+angle+drift*2;
        int extra=0;boolean wide=false;
        try{
            var look=show?Wardrobe.selected():Look.EMPTY;
            if(show&&look!=null&&look!=unavailable)unavailable=null;
            if(look==null||look==unavailable)look=Look.EMPTY;
            if(look!=avatar.look){avatar.look=look;avatar.inst=new Cosmetics.Inst[look.pieces.size()];}
            avatar.local=true;avatar.motion.forced=animation;
            avatar.motion.update(0,0,0,state.field_53446,true,false,false,false,false,now,1f);
            var head=look.in("head");
            if(head!=null&&!head.hidden())extra=Math.max(10,head.item().height());
            if(look.in("halo")!=null)extra+=9;
            wide=look.in("wings")!=null;
        }catch(RuntimeException|LinkageError e){failed(e);}
        int size=Math.max(1,Math.min((h-4)*16/(34+extra),w*16/(wide?60:24)));
        g.method_70856(state,Math.max(1,Math.round(size*zoom)),new Vector3f(0,.96f+extra/32f+drift*.009f,0),
            new Quaternionf().rotateZ((float)Math.PI),new Quaternionf().rotateX(.08f),x,y,x+w,y+h);
    }
}
