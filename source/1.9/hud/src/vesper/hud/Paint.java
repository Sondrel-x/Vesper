package vesper.hud;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.class_332;

/** Small drawing helpers shared by the in-game Vesper screens. */
public final class Paint {
    // The launcher passes its theme colours so in-game menus match it.
    static int prop(String key,int fallback){try{String v=System.getProperty(key);return v==null?fallback:0xff000000|Integer.parseInt(v,16);}catch(RuntimeException e){return fallback;}}
    public static final int ACCENT=prop("vesper.accent",0xffa78bfa), BASE=prop("vesper.base",0xff100e18);
    public static final int PANEL=0xf0000000|(mix(BASE,0xffffffff,.03f)&0xffffff), EDGE=0x26ffffff,
        IDLE=mix(mix(BASE,0xffffffff,.07f),ACCENT,.10f), ACTIVE=mix(mix(BASE,0xffffffff,.10f),ACCENT,.28f), HOVER=mix(mix(BASE,0xffffffff,.14f),ACCENT,.45f);
    private Paint(){}
    /** A filled rectangle with its corner pixels cut, which reads as rounded at GUI scale. */
    public static void round(class_332 g,int x,int y,int w,int h,int color){
        if(w<3||h<3){g.method_25294(x,y,x+w,y+h,color);return;}
        g.method_25294(x+1,y,x+w-1,y+h,color);
        g.method_25294(x,y+1,x+1,y+h-1,color);
        g.method_25294(x+w-1,y+1,x+w,y+h-1,color);
    }
    /** Panel with a faint outline and an accent line along the top. */
    public static void panel(class_332 g,int x,int y,int w,int h){
        round(g,x-1,y-1,w+2,h+2,EDGE);
        round(g,x,y,w,h,PANEL);
        g.method_25294(x+2,y,x+w-2,y+1,0x22ffffff);
        g.method_25294(x+8,y,x+Math.min(w-8,64),y+2,ACCENT);
    }
    public static int mix(int a,int b,float t){
        t=Math.clamp(t,0f,1f);
        int r=0;
        for(int shift=0;shift<32;shift+=8){
            int ca=a>>>shift&0xff,cb=b>>>shift&0xff;
            r|=Math.round(ca+(cb-ca)*t)<<shift;
        }
        return r;
    }
    public static int fade(int color,float alpha){
        int a=Math.round((color>>>24)*Math.clamp(alpha,0f,1f));
        return a<<24|color&0xffffff;
    }
    /** Eases each named control toward its hover state, independent of frame rate. */
    public static final class Hover {
        private final Map<String,Float> values=new HashMap<>();
        private long last=System.nanoTime();
        private float step;
        public void frame(){long now=System.nanoTime();step=Math.min(1f,(now-last)/1e9f*14f);last=now;}
        public float value(String key,boolean hovered){
            float v=values.getOrDefault(key,0f);
            v+=((hovered?1f:0f)-v)*step;
            values.put(key,v);return v;
        }
    }
    /** 0 to 1 over the first quarter second after a screen opens. */
    public static float opening(long openedNanos){
        float t=Math.min(1f,(System.nanoTime()-openedNanos)/250e6f);
        return 1-(1-t)*(1-t);
    }
}
