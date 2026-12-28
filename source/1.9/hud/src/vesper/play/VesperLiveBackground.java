package vesper.play;

import net.minecraft.class_310;
import net.minecraft.class_332;

/** Screen-local simulation. No timer, world listener, native context or render thread. */
final class VesperLiveBackground {
    final ParallaxController camera=new ParallaxController();
    final AmbientParticleLayer air=new AmbientParticleLayer();
    long last;
    double seconds,pressure,intensity;
    boolean still,slow,paused,failed;
    void frame(int mode,int w,int h,int x,int y){
        var mc=class_310.method_1551();
        long now=System.nanoTime();
        double dt=(now-last)*1e-9;
        boolean reset=last==0||dt>.25||dt<0;
        last=now;
        intensity=Scene.get("intensity",75,100)*.01;
        still=intensity==0||mode==6||Scene.get("reduced",0,1)!=0;
        boolean stop=mc.field_1687!=null||(!mc.method_1569()&&Scene.get("pause",1,1)==1);
        if(stop||paused||reset)dt=0;
        paused=stop;
        if(still){camera.reset();return;}
        int fps=Math.max(15,Scene.get("threshold",40,100));
        pressure=Math.clamp(pressure+(dt*fps>1?dt:-dt*.35),0.,2.);
        if(pressure>=1)slow=true;
        if(pressure<=.1)slow=false;
        dt=Math.min(dt,.05)*(slow?.25:1);
        seconds+=dt*(.4+intensity);
        camera.step(dt,x/(double)Math.max(1,w),y/(double)Math.max(1,h),
            Scene.get("strength",35,100)*.01*intensity/.75,Scene.get("drift",1,1)==1,seconds);
    }
    void overlay(class_332 g,int w,int h,int mode){
        int tint=switch(Scene.get("tint",0,2)){case 1->0x30202366;case 2->0x23ff936b;default->0x138044bf;};
        int pulse=still?0:(int)(5*Math.sin(seconds*.42));
        g.method_25296(0,0,w,h,tint,(34+pulse)<<24|0x080619);
        if(still)return;
        if((mode==7||mode==0)&&!slow&&!failed){
            try{
                int bands=Math.min(88,Math.max(32,w/11));
                for(int i=0;i<bands;i++){
                    int a=i*w/bands,b=(i+1)*w/bands;
                    double u=i*6.28/bands,phase=u-seconds*.34;
                    int y=(int)(h*(.24+.06*Math.sin(phase)+.032*Math.sin(2*u+seconds*.41)+.015*Math.cos(4*phase)));
                    int glow=(int)((mode==7?67:41)*intensity*(.78+.22*Math.cos(phase*2)));
                    int edge=glow<<24|0x76ddff;
                    g.method_25296(a,0,b,y,0x005d65d0,edge);
                    g.method_25296(a,y,b,y+h/4,edge,0x009986ef);
                }
            }catch(RuntimeException ex){failed=true;}
        }
        air.draw(g,w,h,seconds,camera,Scene.get("particles",1,4),Scene.get("density",65,100),slow);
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
        x+=k*((1-2*u+.58*idle*Math.sin(time*.34))*strength-x);
        y+=k*((1-2*v+.38*idle*Math.cos(time*.27))*strength-y);
    }
}

final class AmbientParticleLayer {
    private static double wrap(double n){return n-Math.floor(n);}
    void draw(class_332 g,int w,int h,double t,ParallaxController p,int mode,int density,boolean low){
        if(mode==0||density==0)return;
        int n=(low?6:32)*density/100;
        int rgb=switch(mode){case 2->0xd6c5ff;case 3->0xf3f7ff;case 4->0xff9963;default->0xffe79c;};
        for(int i=0;i<n;i++){
            double depth=.55+.35*(i%3),phase=i*7.123+t*(.6+.13*(i%4));
            int x=(int)(wrap(.617*i+depth*(.032*Math.sin(phase)+.041*p.x+.009*Math.cos(t*.21+i)))*(w+16))-8;
            int y=(int)(wrap(.379*i+depth*(.038*p.y+.014*Math.cos(phase*.75)+t*(mode==3?.07:mode==2?-.013:-.027)))*(h+16))-8;
            int s=Math.max(1,(int)Math.round(depth*h/285.));
            int a=(int)(153+73*Math.cos(phase));
            if(!low){
                int r=s*2;
                g.method_25294(x-r,y-r,x+s+r,y+s+r,(a/11)<<24|rgb);
                g.method_25294(x-s,y-s,x+2*s,y+2*s,(a/4)<<24|rgb);
            }
            g.method_25294(x,y,x+s,y+s,a<<24|rgb);
        }
    }
}

record SceneFrame(int x,int y,int w,int h){
    static SceneFrame fit(int width,int height,int iw,int ih,int zoom,double x,double y,double pan,double breath){
        double factor=Math.max(width/(double)iw,height/(double)ih)*Math.min(1.30,zoom*.01+breath);
        int w=(int)Math.ceil(iw*factor),h=(int)Math.ceil(ih*factor);
        int dx=w-width,dy=h-height;
        // Movement spends existing crop only. Never multiply the zoom by a second overscan.
        int left=(int)Math.round(-dx*.5+width*.034*x+Math.max(0,dx-width*.1)*.45*pan);
        int top=(int)Math.round(-dy*.5+height*.037*y);
        return new SceneFrame(Math.clamp(left,-dx,0),Math.clamp(top,-dy,0),w,h);
    }
}
