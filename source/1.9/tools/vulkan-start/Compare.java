import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Compares the pictures of two starts. Run by start.py:  java Compare <OpenGL folder> <Vulkan folder> <output folder> <name>...
 * One line for each name, separated by tabs: name, "ok" or what is wrong, pixels that differ, pixels in all.
 * Also writes <name>.png with OpenGL, Vulkan and the difference (white = differs) next to each other.
 */
public final class Compare{
    private Compare(){}
    /** Of 255 in a colour channel. Less is not visible side by side, and rounding differs between the two APIs. */
    static final int NEAR=8;
    private static final int WIDE=640;

    public static void main(String[] args) throws Exception{
        System.setProperty("java.awt.headless","true");
        for(int i=3;i<args.length;i++){
            String name=args[i], problem;
            long differ=0, all=0;
            BufferedImage a=read(new File(args[0],name+".png")), b=read(new File(args[1],name+".png"));
            if(a==null)problem="no OpenGL picture";
            else if(b==null)problem="no Vulkan picture";
            else if(a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight())
                problem="size "+a.getWidth()+"x"+a.getHeight()+" on OpenGL, "+b.getWidth()+"x"+b.getHeight()+" on Vulkan";
            else{
                BufferedImage d=new BufferedImage(a.getWidth(),a.getHeight(),BufferedImage.TYPE_INT_RGB);
                all=(long)a.getWidth()*a.getHeight();
                differ=differences(a,b,d);
                side(a,b,d,new File(args[2],name+".png"));
                problem=flat(b)?"one single colour on Vulkan":flat(a)?"one single colour on OpenGL":"ok";
            }
            System.out.println(name+"\t"+problem+"\t"+differ+"\t"+all);
        }
    }
    /** Null when it is missing or no picture. */
    private static BufferedImage read(File f){
        try{return f.isFile()?ImageIO.read(f):null;}
        catch(java.io.IOException|RuntimeException e){return null;}
    }
    private static long differences(BufferedImage a,BufferedImage b,BufferedImage mark){
        long n=0;
        for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++){
            int p=a.getRGB(x,y), q=b.getRGB(x,y), most=0;
            for(int s=0;s<24;s+=8)most=Math.max(most,Math.abs((p>>s&255)-(q>>s&255)));
            if(most>NEAR){n++;mark.setRGB(x,y,0xFFFFFF);}
        }
        return n;
    }
    private static boolean flat(BufferedImage i){
        int first=i.getRGB(0,0)&0xFFFFFF;
        for(int y=0;y<i.getHeight();y++)for(int x=0;x<i.getWidth();x++)if((i.getRGB(x,y)&0xFFFFFF)!=first)return false;
        return true;
    }
    private static void side(BufferedImage a,BufferedImage b,BufferedImage d,File out) throws Exception{
        int high=Math.max(1,(int)((long)WIDE*a.getHeight()/a.getWidth()));
        BufferedImage all=new BufferedImage(3*WIDE,high,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=all.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        BufferedImage[] of={a,b,d};
        for(int i=0;i<3;i++)g.drawImage(of[i],i*WIDE,0,WIDE,high,null);
        g.dispose();
        ImageIO.write(all,"png",out);
    }
}
