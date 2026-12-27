package vesper.branding;

import net.minecraft.class_332;
import vesper.hud.Paint;

/** Early reloads have no reliable font or texture atlas. Draw the two-tone
 * launcher V and a small geometric alphabet directly in GUI coordinates. */
public final class Splash {
    private static final int[][] LETTERS={
        {17,17,17,17,10,10,4}, {31,16,16,30,16,16,31},
        {15,16,16,14,1,1,30}, {30,17,17,30,16,16,16},
        {31,16,16,30,16,16,31}, {30,17,17,30,20,18,17}
    };
    public static void draw(class_332 g,float progress,float opacity){
        int w=g.method_51421(),h=g.method_51443();
        if(w<48||h<42||!Float.isFinite(progress))return;
        int s=Math.min(4,Math.min(w/48,h/42)),cx=w/2,top=h/2-16*s;
        int base=Paint.mix(Paint.BASE,0xff000000,.35f),accent=Paint.ACCENT;
        int light=Paint.mix(accent,0xffffffff,.65f);
        int alpha=Math.round(255*opacity)<<24;
        int track=Paint.mix(base,0xffffffff,.16f);
        base=alpha|(base&0xffffff);
        light=alpha|(light&0xffffff);
        accent=alpha|(accent&0xffffff);
        g.method_71048();
        g.method_25294(0,0,w,h,base);
        for(int i=0;i<12*s;i++){
            int left=cx-9*s+i/2,right=cx+9*s-i/2;
            g.method_25294(left,top+i,left+5*s,top+i+1,light);
            g.method_25294(right-5*s,top+i,right,top+i+1,accent);
        }
        for(int k=0;k<LETTERS.length;k++)for(int row=0;row<7;row++){
            int bits=LETTERS[k][row],y=top+(16+row)*s;
            for(int col=0;col<5;col++)if((bits&(16>>col))!=0){
                int x=cx-20*s+(7*k+col)*s;
                g.method_25294(x,y,x+s,y+s,alpha|0xfaf9ff);
            }
        }
        int x=cx-22*s,y=top+30*s,width=44*s;
        g.method_25294(x,y,x+width,y+s,alpha|(track&0xffffff));
        int filled=Math.round(width*Math.clamp(progress,0f,1f));
        if(filled>0)g.method_25294(x,y,x+filled,y+s,accent);
    }
}
