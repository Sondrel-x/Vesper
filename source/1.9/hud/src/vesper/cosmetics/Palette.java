package vesper.cosmetics;

/**
 * Pixel-art shade ramps for recolourable cosmetics. Must match art/cosmetics/vcm.py so the wardrobe
 * thumbnails and the game agree: shade 3 is the chosen colour, shadows drift cool, highlights warm.
 */
public final class Palette {
    private static final double[] LIGHT={0.30,0.52,0.76,1.0,1.24};
    private static final double[] HUE={-0.045,-0.028,-0.012,0.0,0.018};
    private static final double[] SAT={1.12,1.08,1.03,1.0,0.78};
    private Palette(){}

    /** Five RGB shades (no alpha), darkest first. */
    public static int[] ramp(int rgb){
        double r=(rgb>>16&255)/255.0,g=(rgb>>8&255)/255.0,b=(rgb&255)/255.0;
        double max=Math.max(r,Math.max(g,b)),min=Math.min(r,Math.min(g,b));
        double l=(min+max)/2,h=0,s=0;
        if(max!=min){
            s=l<=0.5?(max-min)/(max+min):(max-min)/(2.0-max-min);
            double rc=(max-r)/(max-min),gc=(max-g)/(max-min),bc=(max-b)/(max-min);
            if(r==max)h=bc-gc;else if(g==max)h=2.0+rc-bc;else h=4.0+gc-rc;
            h=((h/6.0)%1.0+1.0)%1.0;
        }
        int[] out=new int[5];
        for(int i=0;i<5;i++){
            double hh=((h+HUE[i])%1.0+1.0)%1.0;
            double ll=i<4?l*LIGHT[i]:l+(1-l)*(LIGHT[i]-1)*1.6;
            ll=Math.min(0.97,Math.max(0.04,ll));
            double ss=Math.min(1,s*SAT[i]);
            out[i]=hls(hh,ll,ss);
        }
        return out;
    }

    private static int hls(double h,double l,double s){
        double r,g,b;
        if(s==0){r=g=b=l;}
        else{
            double m2=l<=0.5?l*(1.0+s):l+s-l*s,m1=2.0*l-m2;
            r=v(m1,m2,h+1.0/3);g=v(m1,m2,h);b=v(m1,m2,h-1.0/3);
        }
        return (int)Math.round(r*255)<<16|(int)Math.round(g*255)<<8|(int)Math.round(b*255);
    }
    private static double v(double m1,double m2,double hue){
        hue=((hue%1.0)+1.0)%1.0;
        if(hue<1.0/6)return m1+(m2-m1)*hue*6.0;
        if(hue<0.5)return m2;
        if(hue<2.0/3)return m1+(m2-m1)*(2.0/3-hue)*6.0;
        return m1;
    }
}
