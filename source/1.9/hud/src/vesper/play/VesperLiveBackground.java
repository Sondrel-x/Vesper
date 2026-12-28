package vesper.play;

import net.minecraft.class_310;
import net.minecraft.class_332;

/** Screen-local simulation. No timer, world listener, native context or render thread. */
final class VesperLiveBackground {
    final ParallaxController camera=new ParallaxController();
    final AmbientParticleLayer air=new AmbientParticleLayer();
    long last,nextTime;
    int preset,hour;
    static final int[] ZENITH={0xff16113e,0xff051632,0xff151d36,0xff523769,0xff316394};
    static final int[] HORIZON={0xffbd779e,0xff48989e,0xff707b9b,0xffffb56f,0xffc2def3};
    void sky(class_332 g,int w,int h){
        double t=still?0:seconds;
        int horizon=h*2/5;
        g.method_25296(0,0,w,horizon,ZENITH[preset],HORIZON[preset]);
        if(preset!=2&&preset!=4){
            for(int i=1;i<=(slow?10:46);i++){
                int x=Math.floorMod((int)(w*(i*.618+t*.001+camera.x*.006)),w);
                int y=(int)(h*(.015+.215*((i*.387)%1)));
                int a=(int)(150+66*Math.sin(i+t*1.7));
                g.method_25294(x,y,x+1,y+1,(a<<24)|0xffe7cf);
            }
        }
        if(slow)return;
        for(int i=0;i<8;i++){
            int span=w/(4+i%4),x=Math.floorMod((int)(w*(i*.39+t*.011+camera.x*.012)),w+span)-span;
            int y=(int)(h*(.08+.14*((i*.359)%1)+.013*Math.cos(i+t*.3)));
            g.method_25296(x,y,x+span,y+h/25,0x00cec7ff,0x13d8dcff);
            g.method_25296(x,y+h/25,x+span,y+h/13,0x13d8dcff,0x00cec7ff);
        }
        double k=t%12-3;
        if(!still&&k>0&&k<1.25&&(preset==0||preset==1)){
            for(int j=0;j<12;j++){
                double f=k-j*.021;
                int x=(int)(w*(.74-.24*f)),y=(int)(h*(.018+.13*f));
                int a=(int)((200-15*j)*Math.sin(k*Math.PI/1.25));
                if(y>=0)g.method_25294(x,y,x+Math.max(1,w/180),y+1,(a<<24)|0xe6e6ff);
            }
        }
    }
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
        if(!stop&&now>=nextTime){hour=java.time.LocalTime.now().getHour();nextTime=now+30_000_000_000L;}
        if(stop)return;
        preset=mode==7?1:Scene.get("atmosphere",0,3);
        if(Scene.get("syncTime",0,1)==1&&!stop&&!still)preset=hour<6||hour>=21?1:hour<9?3:hour<17?4:0;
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
        int pulse=still?0:(int)(15*Math.sin(seconds*.65));
        if(preset==3)tint=0x33ffb261;
        if(preset==1)tint=0x253579dc;
        if(preset==2)tint=0x264c6994;
        if(preset==4)tint=0x1ad6f5ff;
        g.method_25296(0,0,w,h/2,tint,tint&0xffffff);
        g.method_25296(0,h*2/3,w,h,0x00061229,(52+pulse)<<24|0x0d0923);
        if(still)return;
        if(preset==2&&!slow){
            for(int i=0;i<40;i++){
                int x=Math.floorMod((int)((i*.618-seconds*.11)*w),w);
                int y=Math.floorMod((int)((i*.371+seconds*(.49+.06*(i%4)))*h),h);
                g.method_25296(x,y,x+1,y+Math.max(3,h/35),0x00baeaff,0x66baeaff);
            }
        }
        if((preset==1||preset==0)&&!slow&&!failed){
            try{
                int bands=Math.min(88,Math.max(32,w/11));
                for(int i=0;i<bands;i++){
                    int a=i*w/bands,b=(i+1)*w/bands;
                    double u=i*6.28/bands,phase=u-seconds*.48+camera.x*.1;
                    int y=(int)(h*(.14+.06*Math.sin(phase)+.032*Math.sin(2*u+seconds*.41)+.015*Math.cos(4*phase)));
                    int glow=(int)((preset==1?124:64)*intensity*(.78+.22*Math.cos(phase*2)));
                    int edge=glow<<24|0x76ddff;
                    g.method_25296(a,0,b,y,0x005d65d0,edge);
                    g.method_25296(a,y,b,y+h/4,edge,0x009986ef);
                }
            }catch(RuntimeException ex){failed=true;}
        }
        air.draw(g,w,h,seconds,camera,Scene.get("particles",preset==3?2:preset==0?4:preset==2?0:1,4),Scene.get("density",65,100),slow);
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
            int x=(int)(wrap(.617*i+depth*(.032*Math.sin(phase)+.071*p.x+.009*Math.cos(t*.21+i)))*(w+16))-8;
            int y=(int)(wrap(.379*i+depth*(.064*p.y+.014*Math.cos(phase*.75)+t*(mode==3?.07:mode==2?-.013:-.027)))*(h+16))-8;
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
