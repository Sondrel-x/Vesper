import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;

// HEADLESS=false bash tools/test-launcher.sh UiPreview
class UiPreview {
    public static void main(String[] args)throws Exception {
        Path home=Files.createTempDirectory("vesper-ui");
        System.setProperty("user.home",home.toString());
        Path base=Files.createDirectories(home.resolve(".vesper-client"));
        Files.writeString(base.resolve("launcher.properties"),"welcomed=1\n");
        SwingUtilities.invokeAndWait(()->{
            try {
                com.formdev.flatlaf.FlatDarkLaf.setup();
                var app=new Vesper(new Engine(base));
                app.addNotify();
                try {
                    for(int width:new int[]{870,1400,1920}){
                        app.setSize(width,width==870?680:width==1400?820:1080);
                        for(String page:new String[]{"Play","Profiles","Add-ons","Performance","Wardrobe","Settings"}){
                            app.studio.page=page;
                            app.refresh();
                            app.studio.shown=0;
                            app.validate();
                            var c=app.getContentPane();
                            var img=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_RGB);
                            var g=img.createGraphics();
                            c.printAll(g);
                            g.dispose();
                            Path out=home.resolve(page+width+".png");
                            ImageIO.write(img,"png",out.toFile());
                            System.out.println(out);
                        }
                    }
                } finally {app.dispose();}
            } catch(Exception e){throw new RuntimeException(e);}
        });
        System.exit(0);
    }
}
