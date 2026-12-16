import java.nio.file.*;
import java.util.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import javax.imageio.ImageIO;

class ThemeTest{
    static void layout(Container c){
        c.doLayout();for(var child:c.getComponents())if(child instanceof Container sub)layout(sub);
    }
    static BufferedImage render(JComponent c,int w,int h){
        c.setSize(w,h);layout(c);
        var result=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=result.createGraphics();c.paint(g);g.dispose();return result;
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("vesper-theme"),prefs=root.resolve("launcher.properties");
        Files.writeString(prefs,"lastProfile=Horizon\n");
        var t=new CustomTheme(new Properties());
        var picture=new BufferedImage(80,40,BufferedImage.TYPE_INT_RGB);
        var g=picture.createGraphics();g.setColor(Color.RED);g.fillRect(0,0,80,40);g.dispose();
        var source=root.resolve("input.png");ImageIO.write(picture,"png",source.toFile());
        t.image=CustomTheme.decode(source);t.dim=0;t.radius=21;t.opacity=57;t.font="Dialog";t.colors[4]=Color.ORANGE;
        t.save(root);Files.delete(source);var data=Engine.read(prefs);
        assert data.getProperty("lastProfile").equals("Horizon");
        var saved=CustomTheme.load(root,data,null);
        assert saved.image!=null&&saved.colors[4].equals(Color.ORANGE)&&saved.radius==21&&saved.opacity==57;
        assert saved.font.equals("Dialog");
        SwingUtilities.invokeAndWait(()->{
            var studio=new Studio(null);studio.custom=saved;
            for(String name:studio.titles){
                studio.theme=Arrays.asList(studio.titles).indexOf(name);
                CustomTheme.active=studio.theme==3?saved:null;
                var bg=new CustomTheme.Background();bg.add(studio.themes());
                CustomTheme.style(bg);render(bg,820,476);
            }
            CustomTheme.active=saved;
            var bg=new CustomTheme.Background();var b=Look.button("Launch",true);var orig=b.getBackground();
            b.putClientProperty("launch",true);bg.add(b);CustomTheme.style(bg);
            assert b.getBackground().equals(saved.colors[10]);
            CustomTheme.active=null;CustomTheme.style(bg);assert b.getBackground().equals(orig);
            bg.removeAll();CustomTheme.active=saved;
            for(int i=0;i<4;i++){
                saved.mode=i;var image=render(bg,300,300);
                assert image.getRGB(150,150)==Color.RED.getRGB();
                assert (image.getRGB(1,1)==Color.RED.getRGB())==(i!=1);
            }
        });
        Path copy=root.resolve("themes").resolve(saved.file);assert Files.exists(copy);
        saved.image=null;saved.save(root);assert !Files.exists(copy);
        assert CustomTheme.load(root,Engine.read(prefs),null).image==null;
        try{CustomTheme.decode(prefs);throw new AssertionError();}catch(java.io.IOException expected){}
        System.out.println("PASS theme gallery, wallpaper modes, custom palette, persistence, removal, invalid input and switching");
    }
}
