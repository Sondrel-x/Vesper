package vesper.play;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.PlayLayout.Box;

final class Scene {
    static final String[] sources={"Sonder SMP Live","Custom Image","Slideshow","Panorama","Vanilla","Solid","Static","Aurora"};
    static final VesperLiveBackground live=new VesperLiveBackground();
    static final int[] colors={0xff9a82ff,0xff59c5b6,0xff6ba6ff,0xffdf79b2,0xffffab60,0xff88c95d};
    static final String[] names={"Violet","Mint","Sky","Rose","Apricot","Leaf"};
    static int get(String k,int d,int m){return MenuLook.choices().value(k,d,m);}
    static boolean compact(){return get("compact",1,1)==1;}
    static boolean light(){return get("light",0,1)==1;}
    static int accent(){return colors[get("accent",0,colors.length-1)];}
    static int style(){return get("style",0,2);}
    static Path folder(){return FabricLoader.getInstance().getConfigDir().resolve("vesper-backgrounds");}
    static String note="";
    static volatile List<Path> images=List.of();
    static void scan(){
        Thread.ofVirtual().start(()->{
            try{
                Files.createDirectories(folder());
                try(var s=Files.list(folder())){
                    images=s.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&f.toString().matches("(?i).+\\.(png|jpe?g)")).sorted().limit(256).toList();
                }
            }catch(IOException ex){images=List.of();}
        });
    }
    record Capture(byte[] clear,byte[] soft,int width,int height){}
    static Capture load(Path file,int blur)throws IOException{
        if(file!=null&&(Files.size(file)>32L*1024*1024||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)))throw new IOException();
        try(var in=file==null?Scene.class.getResourceAsStream("/vesper-dusk.png"):Files.newInputStream(file)){
            if(in==null)throw new IOException();
            try(var stream=ImageIO.createImageInputStream(in)){
                var readers=ImageIO.getImageReaders(stream);
                if(!readers.hasNext())throw new IOException();
                var reader=readers.next();
                try{
                    reader.setInput(stream);
                    int w=reader.getWidth(0),h=reader.getHeight(0);
                    if(w<=0||h<=0||w>16384||h>16384||(long)w*h>36000000L||w>12*h||h>12*w)throw new IOException();
                    var params=reader.getDefaultReadParam();
                    int step=Math.max(1,(Math.max(w,h)+2559)/2560);
                    params.setSourceSubsampling(step,step,0,0);
                    var image=reader.read(0,params);
                    // Feather only the bundled vista into the moving horizon. Never alter user files.
                    if(file==null){
                        int sw=image.getWidth(),sh=image.getHeight();
                        var layer=new BufferedImage(sw,sh,BufferedImage.TYPE_INT_ARGB);
                        for(int row=0;row<sh;row++)for(int col=0;col<sw;col++){
                            double v=row/(double)sh;
                            double a=Math.clamp((v-.06-.027*Math.sin(col*10./sw)-.019*Math.cos(col*27./sw))/.28,0.,1.);
                            layer.setRGB(col,row,(image.getRGB(col,row)&0xffffff)|((int)(255*a*a*(3-2*a))<<24));
                        }
                        image=layer;
                    }
                    return new Capture(encode(image,1),blur==0?null:encode(image,1+blur/4),image.getWidth(),image.getHeight());
                }finally{reader.dispose();}
            }
        }
    }
    static byte[] encode(BufferedImage image,int by)throws IOException{
        int w=Math.max(1,image.getWidth()/by),h=Math.max(1,image.getHeight()/by);
        var rgb=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        var g=rgb.createGraphics();
        try{g.drawImage(by==1?image:image.getScaledInstance(w,h,java.awt.Image.SCALE_AREA_AVERAGING),0,0,w,h,null);}finally{g.dispose();}
        var out=new ByteArrayOutputStream();ImageIO.write(rgb,"png",out);return out.toByteArray();
    }
    static final class_2960 normal=class_2960.method_60655("vesper","play/dusk");
    static final class_2960 soft=class_2960.method_60655("vesper","play/dusk_soft");
    static void upload(class_2960 id,byte[] png)throws IOException{
        var texture=new class_1043(()->"Vesper scene",class_1011.method_49277(png));
        class_310.method_1551().method_1531().method_4616(id,texture);
    }
    static CompletableFuture<Capture> pending;
    static int iw,ih,x,y,w,h;
    static boolean blurred,drawn;
    static String key="";
    static long retry;
    static void close(){
        if(pending!=null)pending.cancel(false);
        pending=null;key="";drawn=false;note="";retry=0;
        var manager=class_310.method_1551().method_1531();
        if(iw>0)manager.method_4615(normal);
        if(blurred)manager.method_4615(soft);
        iw=0;blurred=false;
    }
    static void paint(class_332 g,class_2960 id){
        g.method_25290(class_10799.field_56883,id,x,y,0f,0f,w,h,w,h);
    }
    static boolean draw(class_332 g,int width,int height,int mx,int my){
        drawn=false;
        int mode=get("source",0,7),blur=get("blur",20,100);
        live.frame(mode,width,height,mx,my);
        if(mode==4&&!live.still&&!live.paused)return false;
        g.method_25294(0,0,width,height,0xff151327);
        if(mode==5)return true;
        var list=images;
        int index=mode==2?(int)(live.seconds/15):get("image",0,255);
        Path file=mode==0||mode>=4||list.isEmpty()?null:list.get(index%list.size());
        String wanted=mode+"-"+file+"-"+blur;
        if(!wanted.equals(key)&&pending==null&&System.nanoTime()>=retry){
            key=wanted;
            pending=CompletableFuture.supplyAsync(()->{
                try{return load(file,blur);}catch(IOException e){throw new CompletionException(e);}
            });
        }
        if(pending!=null&&pending.isDone()){
            try{
                var c=pending.join();
                if(key.equals(wanted)){
                    upload(normal,c.clear);iw=c.width;ih=c.height;
                    if(blurred)class_310.method_1551().method_1531().method_4615(soft);
                    blurred=false;
                    if(c.soft!=null){upload(soft,c.soft);blurred=true;}
                    note=file==null?(mode==0||mode>=4?"":"Add a PNG or JPG to config/vesper-backgrounds"):file.getFileName().toString();
                }
            }catch(IOException|RuntimeException e){note="Cannot read this image";key="";retry=System.nanoTime()+5000000000L;}
            pending=null;
        }
        live.sky(g,width,height);
        if(iw==0)return true;
        var f=SceneFrame.fit(width,height,iw,ih,Math.max(100,get("zoom",105,130)),
            live.camera.x,live.camera.y,mode==3&&!live.still?Math.sin(live.seconds*.055):0,
            get("zoom",105,130)<=100||live.still||get("drift",1,1)==0?0:live.intensity*(1-Math.cos(live.seconds*.44))*.003);
        x=f.x();y=f.y();w=f.w();h=f.h();
        paint(g,normal);live.overlay(g,width,height,mode);drawn=true;return true;
    }
    static void surface(class_332 g,Box b,float alpha){
        if(drawn&&blurred&&style()==0){
            g.method_44379(b.x()+1,b.y()+1,b.right()-1,b.bottom()-1);
            try{paint(g,soft);}finally{g.method_44380();}
        }
        int rgb=light()?0xf0eef9:0x111126;
        int opacity=style()==2?255:Math.min(248,(style()==1?60:100)+get("dim",58,100)*14/10);
        int fill=Paint.fade(opacity<<24|rgb,alpha);
        if(style()==2)g.method_25294(b.x(),b.y(),b.right(),b.bottom(),fill);
        else Paint.round(g,b.x(),b.y(),b.w(),b.h(),fill);
        g.method_25296(b.x()+2,b.y()+2,b.right()-2,b.bottom()-2,0x09ffffff,0x17000000);
    }
    static void button(class_332 g,Box b,float hover,boolean primary,boolean selected,boolean focus,float a){
        int bg=light()?0xbce9e6f5:0x981c1b32;
        int tint=primary?Paint.mix(0xff170c40,accent(),.6f):Paint.mix(bg,accent(),(selected?.32f:.01f)+.23f*hover);
        if(focus)Paint.round(g,b.x()-1,b.y()-1,b.w()+2,b.h()+2,Paint.fade(accent(),a));
        if(style()==2)g.method_25294(b.x(),b.y(),b.right(),b.bottom(),Paint.fade(tint|0xff000000,a));
        else Paint.round(g,b.x(),b.y(),b.w(),b.h(),Paint.fade(tint,a));
        if(selected||hover>.01f){
            int mid=b.x()+b.w()/2,r=Math.round((b.w()/2-3)*(selected?1:hover));
            g.method_25294(mid-r,b.bottom()-(compact()?1:2),mid+r,b.bottom(),Paint.fade(accent(),a));
        }
    }
}
