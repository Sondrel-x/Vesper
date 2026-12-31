package vesper.cosmetics;

/**
 * Small shaded colour tiles, one per material. Across is how much a surface faces the viewer, down is
 * how much it faces up, so a mesh looks like cloth, metal or pearl with no extra lights or shaders.
 * Must match shade() in art/cosmetics/smooth.py so the thumbnails and the game agree.
 */
public final class ShadeMap {
    public static final int TILE=64;
    public static final int CLOTH=0, MATTE=1, SATIN=2, METAL=3, PEARL=4, GLOW=5, GLASS=6, INK=7;
    /** Player finish 1-4 to material finish. */
    private static final int[] CHOSEN={-1,MATTE,SATIN,METAL,PEARL};
    private static final double[] BRIGHT={.55,.82,1,1.15}, WHITEN={0,.12,.28,.55};
    private ShadeMap(){}

    /** ARGB texels of a TILE x TILE tile per material, side by side. */
    public static int[] atlas(VcmModel m,int[] colors,int finish,int glow){
        int n=m.channel.length,w=n*TILE;
        int[] out=new int[w*TILE];
        double[] c=new double[3];
        for(int i=0;i<n;i++){
            int rgb=m.channel[i]==4?0xf4f4f8:colors[m.channel[i]];
            int fin=finish>0&&m.finish[i]<GLOW?CHOSEN[finish]:m.finish[i];
            for(int y=0;y<TILE;y++)for(int x=0;x<TILE;x++){
                shade(rgb,fin,m.tone[i]/100.0,glow,(x+.5)/TILE,(y+.5)/TILE,c);
                out[y*w+i*TILE+x]=m.alpha[i]<<24|b(c[0])<<16|b(c[1])<<8|b(c[2]);
            }
        }
        return out;
    }
    private static int b(double v){return (int)Math.round(Math.clamp(v,0,1)*255);}
    private static double bump(double f,double fc,double fw,double h,double hc,double hw){
        return Math.exp(-((f-fc)*(f-fc)/fw+(h-hc)*(h-hc)/hw));
    }

    static void shade(int rgb,int finish,double tone,int glow,double f,double h,double[] out){
        double r=Math.min(1,(rgb>>16&255)/255.0*tone),g=Math.min(1,(rgb>>8&255)/255.0*tone),bl=Math.min(1,(rgb&255)/255.0*tone);
        double lum=r*.3+g*.59+bl*.11,e=1-f;
        for(int k=0;k<3;k++){
            double c=k==0?r:k==1?g:bl,base=c*(.70+.34*h);
            out[k]=switch(finish){
                case INK -> (k==0?.045:k==1?.035:.06)+.10*e*e*e;
                case GLOW -> {double w=WHITEN[glow]*f*f;yield (c*(1-w)+w)*BRIGHT[glow]*(.86+.14*h);}
                case MATTE -> base;
                case CLOTH -> base*(.94+.06*f)+(.16+.3*c)*e*e*e*.55;
                case SATIN -> base*(.90+.1*f)+.34*bump(f,.80,.030,h,.84,.022)+(.12+.35*c)*e*e*e*e*.7;
                case METAL -> {
                    double band=.5+.5*Math.sin((h*2-1)*4.2+f*2.2-.4);
                    yield c*(.42+.72*band*(.55+.45*h))+(.35+.5*c)*bump(f,.74,.016,h,.80,.012)*.8+c*e*e*e*.45;
                }
                case PEARL -> base+.10*Math.cos(Math.PI*2*(f*.9+h*.35)-2.1*k)*(.4+.6*lum)+(.18+.3*c)*e*e*.6+.28*bump(f,.82,.05,h,.82,.04);
                default -> c*(.62+.30*h)+.55*bump(f,.72,.010,h,.82,.010)+(.25+.55*c)*e*e*.8;
            };
        }
    }
}
