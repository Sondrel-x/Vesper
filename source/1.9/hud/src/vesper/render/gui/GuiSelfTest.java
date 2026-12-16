package vesper.render.gui;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import java.nio.file.*;
import java.util.*;

/**
 * Unattended in-game check of {@link WorldReuse}, for the local real-GPU runner:
 *   -Dvesper.render=on -Dvesper.render.gui.selftest=20 [-Dvesper.render.gui.selftest.quit=true]
 * Waits the given seconds in a singleplayer world, opens the pause menu, saves one screenshot of
 * a normally drawn paused frame and one of a reused frame, compares them pixel by pixel, then
 * alternates 4 s with reuse off and 4 s on (3 rounds each) and records the menu frame rate.
 * Writes vesper-render-gui.json in the game folder. Measurement only: it never edits the world.
 * -Dvesper.render.gui.selftest.screen=inventory opens the player inventory instead (a screen that does not
 * pause, so only the opt-in "menus" mode reuses frames there). The world keeps moving behind an inventory, so
 * no pixel comparison is made for it: the reused frames are up to 1/menuHz s old by design.
 */
public final class GuiSelfTest{
    private GuiSelfTest(){}
    private static final int DELAY=Integer.getInteger("vesper.render.gui.selftest",-1);
    private static final long S=1_000_000_000L,PHASE=4*S;
    private static int step=DELAY>=0&&WorldReuse.ON?0:-1;
    private static long t0,frames,skipMark;private static int phase;
    private static final List<Double> off=new ArrayList<>(),on=new ArrayList<>();
    private static String shot="";
    private static final boolean INVENTORY="inventory".equals(System.getProperty("vesper.render.gui.selftest.screen"));

    public static void frame(){
        if(step<0)return;
        try{run();}catch(Throwable t){step=-1;WorldReuse.forceDraw=false;System.err.println("Vesper Render GUI self-test failed: "+t);}
    }
    private static void run(){
        var mc=class_310.method_1551();long now=System.nanoTime();
        if(mc.field_1724==null){t0=0;return;}
        switch(step){
            case 0 -> {if(t0==0)t0=now;if(now-t0>=DELAY*S){mc.method_1507(INVENTORY?new class_490(mc.field_1724):new class_433(true));t0=now;step=1;}}
            case 1 -> {if(now-t0>=3*S){
                if(INVENTORY){shot="\"not compared: inventory does not pause\"";phase=0;frames=0;t0=now;WorldReuse.forceDraw=true;step=5;return;}
                if(!mc.method_1493()){finish("the game did not pause (is the world open to LAN?)");return;}WorldReuse.forceDraw=true;step=2;}}
            case 2 -> {save(mc,"vesper-gui-drawn.png");WorldReuse.forceDraw=false;skipMark=WorldReuse.lastSkipped;step=3;}
            case 3 -> {if(WorldReuse.lastSkipped>skipMark){save(mc,"vesper-gui-reused.png");t0=now;step=4;}else if(++frames>30){finish("no frame was reused");}}
            case 4 -> {if(now-t0>=2*S){shot=compare(mc);phase=0;frames=0;t0=now;WorldReuse.forceDraw=true;step=5;}}
            case 5 -> {
                frames++;
                if(now-t0>=PHASE){
                    double fps=frames*(double)S/(now-t0);
                    (phase%2==0?off:on).add(fps);phase++;frames=0;t0=now;WorldReuse.forceDraw=phase%2==0;
                    if(phase==6)finish("");
                }
            }
            default -> {}
        }
    }
    private static void save(class_310 mc,String name){
        class_318.method_22690(mc.field_1697,name,mc.method_1522(),1,msg->{});
    }
    /** Pixel comparison of the two screenshots (saved asynchronously into screenshots/). */
    private static String compare(class_310 mc){
        try{
            var dir=mc.field_1697.toPath().resolve("screenshots");
            var a=javax.imageio.ImageIO.read(dir.resolve("vesper-gui-drawn.png").toFile());
            var b=javax.imageio.ImageIO.read(dir.resolve("vesper-gui-reused.png").toFile());
            if(a==null||b==null)return "\"screenshots missing\"";
            if(a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight())return "\"size differs\"";
            long diff=0;int max=0;
            for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++){
                int p=a.getRGB(x,y),q=b.getRGB(x,y);if(p==q)continue;diff++;
                for(int s=0;s<24;s+=8)max=Math.max(max,Math.abs(((p>>s)&255)-((q>>s)&255)));
            }
            return "{\"pixels\":"+(long)a.getWidth()*a.getHeight()+",\"differing\":"+diff+",\"maxChannelDiff\":"+max+"}";
        }catch(Exception e){return "\""+e.toString().replace("\"","'")+"\"";}
    }
    private static double median(List<Double> v){var s=new ArrayList<>(v);Collections.sort(s);return s.isEmpty()?0:s.get(s.size()/2);}
    private static void finish(String error){
        step=-1;WorldReuse.forceDraw=false;
        double a=median(off),b=median(on);
        String json=String.format(Locale.ROOT,"{\"error\":\"%s\",\"screen\":\"%s\",\"mode\":\"%s\",\"screenshotDiff\":%s,\"fpsDrawn\":%s,\"fpsReused\":%s,\"medianDrawn\":%.1f,\"medianReused\":%.1f,\"gainPercent\":%.1f,\"stats\":\"%s\"}",
            error,INVENTORY?"inventory":"pause",WorldReuse.MODE,shot.isEmpty()?"null":shot,off,on,a,b,a>0?(b/a-1)*100:0,WorldReuse.stats());
        System.out.println("Vesper Render GUI self-test: "+json);
        try{Files.writeString(FabricLoader.getInstance().getGameDir().resolve("vesper-render-gui.json"),json);}catch(Exception ignored){}
        if(Boolean.getBoolean("vesper.render.gui.selftest.quit"))class_310.method_1551().method_1592();
    }
}
