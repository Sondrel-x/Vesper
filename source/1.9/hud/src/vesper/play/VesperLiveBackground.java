package vesper.play;

import net.minecraft.class_310;
import net.minecraft.class_332;

/** Screen-local simulation. No timer, world listener, native context or render thread. */
final class VesperLiveBackground {
    final ParallaxController camera=new ParallaxController();
    final AmbientParticleLayer air=new AmbientParticleLayer();
    long last;
    double seconds,pressure;
    boolean still,slow,paused,failed;
    void frame(int mode,int w,int h,int x,int y){
        var mc=class_310.method_1551();
        long now=System.nanoTime();
        double dt=(now-last)*1e-9;
        boolean reset=last==0||dt>.25||dt<0;
        last=now;
        still=mode==6||Scene.get("reduced",0,1)!=0;
        boolean stop=mc.field_1687!=null||(!mc.method_1569()&&Scene.get("pause",1,1)==1);
        if(stop||paused||reset)dt=0;
        paused=stop;
        if(still){camera.reset();return;}
        int fps=Math.max(15,Scene.get("threshold",40,100));
        pressure=Math.clamp(pressure+(dt*fps>1?dt:-dt*.35),0.,2.);
        if(pressure>=1)slow=true;
        if(pressure<=.1)slow=false;
        dt=Math.min(dt,.05)*(slow?.25:1);
        seconds+=dt;
        camera.step(dt,x/(double)Math.max(1,w),y/(double)Math.max(1,h),
            Scene.get("strength",35,100)*.01,Scene.get("drift",1,1)==1,seconds);
    }
    void overlay(class_332 g,int w,int h,int mode){
        int tint=switch(Scene.get("tint",0,2)){case 1->0x30202366;case 2->0x23ff936b;default->0x138044bf;};
        int pulse=still?0:(int)(5*Math.sin(seconds*.42));
        g.method_25296(0,0,w,h,tint,(34+pulse)<<24|0x080619);
        if(still)return;
        if(mode==7&&!slow&&!failed){
            try{
                for(int i=0;i<24;i++){
                    int a=i*w/24,b=(i+1)*w/24;
                    int y=(int)(h*(.35+.09*Math.sin(seconds*.3+i*.24)+.04*Math.sin(i*.5-seconds*.23)));
                    g.method_25296(a,0,b,y,0x004ed8dc,0x225edfce);
                    g.method_25296(a,y,b,y+h/3,0x225edfce,0x009986ef);
                }
            }catch(RuntimeException ex){failed=true;}
        }
        air.draw(g,w,h,seconds,camera,Scene.get("particles",1,4),Scene.get("density",45,100),slow);
    }
}

final class ParallaxController {
    double x,y,stillTime,px=.5,py=.5;
    void reset(){x=y=stillTime=0;}
    void step(double dt,double u,double v,double strength,boolean drift,double time){
        if(dt==0)return;
        u=Math.clamp(u,0.,1.);v=Math.clamp(v,0.,1.);
        stillTime=Math.abs(u-px)+Math.abs(v-py)>.001?0:stillTime+dt;
        px=u;py=v;
        double idle=drift?Math.clamp((stillTime-2)*.5,0.,1.):0;
        double k=-Math.expm1(-5*dt);
        x+=k*((1-2*u+.35*idle*Math.sin(time*.23))*strength-x);
        y+=k*((1-2*v+.25*idle*Math.cos(time*.16))*strength-y);
    }
}

final class AmbientParticleLayer {
    private static double wrap(double n){return n-Math.floor(n);}
    void draw(class_332 g,int w,int h,double t,ParallaxController p,int mode,int density,boolean low){
        if(mode==0||density==0)return;
        int n=(low?6:32)*density/100;
        int rgb=switch(mode){case 2->0xd6c5ff;case 3->0xf3f7ff;case 4->0xff9963;default->0xffe79c;};
        for(int i=0;i<n;i++){
            double phase=i*7.123+t*(.4+.07*(i%4));
            int x=(int)(wrap(.617*i+.02*Math.sin(phase)+.019*p.x)*(w+8))-4;
            int y=(int)(wrap(.379*i+.023*p.y+t*(mode==3?.042:mode==2?-.008:-.019)*(1+i%3*.25))*(h+8))-4;
            int s=Math.max(1,h/540);
            int a=(int)(97+46*Math.cos(phase));
            if(!low&&(mode==1||mode==4))g.method_25294(x-s,y-s,x+2*s,y+2*s,(a/6)<<24|rgb);
            g.method_25294(x,y,x+s,y+s,a<<24|rgb);
        }
    }
}
