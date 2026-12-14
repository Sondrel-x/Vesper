import javax.swing.*;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class CustomTheme {
    static final String[] labels={"Background","Navigation","Panel start","Panel end","Accent","Secondary accent","Headings","Secondary text","Buttons","Button text","Launch button","Launch text","Borders","Hover"};
    static final String[] defaults={"100F1B","1C192D","292342","463460","C7ACFF","82E3DA","FAF8FF","CBC5DD","37304F","F5F2FF","BEA0FF","1D1231","62547E","564578"};
    static final String[] modes={"Fill","Fit","Stretch","Tile"};
    final Color[] colors=new Color[defaults.length];
    int dim=32,opacity=84,radius=12,mode=0;
    String font="SansSerif",file="";
    BufferedImage image;
    static CustomTheme active;
    static int value(Properties p,String key,int fallback,int max){
        try{return Math.clamp(Integer.parseInt(p.getProperty("custom."+key)),0,max);}
        catch(NumberFormatException ex){return fallback;}
    }
    CustomTheme(Properties p){
        for(int i=0;i<colors.length;i++){
            String hex=p.getProperty("custom.color."+i,"");
            colors[i]=new Color(Integer.parseInt(hex.matches("[a-fA-F0-9]{6}")?hex:defaults[i],16));
        }
        dim=value(p,"dim",dim,100);opacity=value(p,"opacity",opacity,100);
        radius=value(p,"radius",radius,32);mode=value(p,"mode",mode,3);
        font=p.getProperty("custom.font",font);
        String name=p.getProperty("custom.wallpaper","");
        if(name.matches("wallpaper-[0-9a-f-]{36}[.]png"))file=name;
    }
    static CustomTheme load(Path root,Properties p,CustomTheme cache){
        var t=new CustomTheme(p);
        if(!t.file.isEmpty()){
            if(cache!=null&&cache.file.equals(t.file)&&cache.image!=null)t.image=cache.image;
            else try{t.image=decode(root.resolve("themes").resolve(t.file));}
            catch(Exception missing){t.file="";}
        }
        return t;
    }
    static BufferedImage decode(Path path)throws IOException{
        if(!Files.isRegularFile(path)||Files.size(path)>48L*1024*1024)throw new IOException("Choose an image up to 48 MB.");
        try(var in=ImageIO.createImageInputStream(path.toFile())){
            if(in==null)throw new IOException("Cannot open this picture.");
            var readers=ImageIO.getImageReaders(in);
            if(!readers.hasNext())throw new IOException("Choose a PNG or JPEG image.");
            var reader=readers.next();
            try{
                reader.setInput(in,true,true);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<=0||h<=0||(long)w*h>80000000L)throw new IOException("Choose a picture under 80 megapixels.");
                var params=reader.getDefaultReadParam();
                int sample=Math.max(1,(Math.max(w,h)+4095)/4096);
                params.setSourceSubsampling(sample,sample,0,0);
                return reader.read(0,params);
            }finally{reader.dispose();}
        }
    }
    void save(Path root)throws IOException{
        Path settings=root.resolve("launcher.properties"),dir=root.resolve("themes");
        var p=Engine.read(settings);String old=new CustomTheme(p).file;
        String next=image==null?"":file;
        if(image!=null&&next.isEmpty()){
            Files.createDirectories(dir);next="wallpaper-"+UUID.randomUUID()+".png";
            try(var out=Files.newOutputStream(dir.resolve(next),StandardOpenOption.CREATE_NEW)){
                if(!ImageIO.write(image,"png",out))throw new IOException("Could not save background.");
            }
        }
        for(int i=0;i<colors.length;i++)p.setProperty("custom.color."+i,hex(colors[i]));
        p.setProperty("custom.wallpaper",next);p.setProperty("custom.font",font);
        p.setProperty("custom.dim",""+dim);p.setProperty("custom.opacity",""+opacity);
        p.setProperty("custom.mode",""+mode);p.setProperty("custom.radius",""+radius);
        p.setProperty("studioTheme","Custom");Engine.save(settings,p);file=next;
        if(!old.isEmpty()&&!old.equals(next))try{Files.deleteIfExists(dir.resolve(old));}catch(IOException ignored){}
    }
    static String hex(Color c){return String.format("%06X",c.getRGB()&0xffffff);}
    static Color alpha(Color c,int amount){return new Color(c.getRed(),c.getGreen(),c.getBlue(),amount*255/100);}
    void wallpaper(Graphics2D g,int w,int h){
        g.setColor(colors[0]);g.fillRect(0,0,w,h);
        if(image==null||w<1||h<1)return;
        int iw=image.getWidth(),ih=image.getHeight();
        switch(mode){
            case 1 -> {double s=Math.min(w/(double)iw,h/(double)ih);int a=(int)(s*iw),b=(int)(s*ih);g.drawImage(image,(w-a)/2,(h-b)/2,a,b,null);}
            case 2 -> g.drawImage(image,0,0,w,h,null);
            case 3 -> {g.setPaint(new TexturePaint(image,new Rectangle(0,0,iw,ih)));g.fillRect(0,0,w,h);}
            default -> Look.crop(g,image,w,h);
        }
        g.setColor(alpha(colors[0],dim));g.fillRect(0,0,w,h);
    }
    void panel(Graphics2D g,int w,int h){
        g.setPaint(new GradientPaint(0,h,alpha(colors[2],opacity),Math.max(1,w),0,alpha(colors[3],opacity)));
        g.fillRoundRect(0,0,w,h,radius*2,radius*2);
        g.setColor(colors[12]);g.drawRoundRect(0,0,w-1,h-1,radius*2,radius*2);
    }
    static class Background extends JPanel{
        Background(){super(new BorderLayout());}
        protected void paintComponent(Graphics raw){
            if(active==null){super.paintComponent(raw);return;}
            var g=Look.brush(raw);active.wallpaper(g,getWidth(),getHeight());g.dispose();
        }
    }
    // Save presentation values on persistent Swing controls so switching themes is reversible.
    record Original(Color fg,Color bg,Font font){}
    static void style(Component component){
        if(!(component instanceof JComponent c))return;
        var old=(Original)c.getClientProperty("vesper.original");
        if(old!=null){
            c.setForeground(old.fg());c.setBackground(old.bg());c.setFont(old.font());
            c.putClientProperty("vesper.original",null);
            if(c instanceof javax.swing.text.JTextComponent text&&c.getClientProperty("vesper.caret") instanceof Color color){
                text.setCaretColor(color);c.putClientProperty("vesper.caret",null);
            }
        }
        if(active!=null&&!Boolean.TRUE.equals(c.getClientProperty("themeSample"))){
            var a=active.colors;Font f=c.getFont();
            c.putClientProperty("vesper.original",new Original(c.getForeground(),c.getBackground(),f));
            if(f!=null)c.setFont(new Font(active.font,f.getStyle(),f.getSize()));
            if(c instanceof JLabel){
                if(Sonder.MUTED.equals(c.getForeground()))c.setForeground(a[7]);
                else if(Sonder.INK.equals(c.getForeground()))c.setForeground(a[6]);
            }else if(c instanceof JButton){
                boolean nav=Boolean.TRUE.equals(c.getClientProperty("navigation"));
                boolean selected=Boolean.TRUE.equals(c.getClientProperty("selected"));
                boolean launch=Boolean.TRUE.equals(c.getClientProperty("launch"));
                c.setForeground(nav?(selected?a[4]:a[7]):launch?a[11]:a[9]);
                c.setBackground(nav?a[2]:launch?a[10]:a[8]);
            }else if(c instanceof JCheckBox||c instanceof JRadioButton||c instanceof JTabbedPane){
                c.setForeground(a[6]);c.setBackground(a[2]);
            }else if(c instanceof JComboBox||c instanceof javax.swing.text.JTextComponent||c instanceof JList){
                c.setBackground(a[8]);c.setForeground(a[9]);
                if(c instanceof javax.swing.text.JTextComponent text){
                    c.putClientProperty("vesper.caret",text.getCaretColor());text.setCaretColor(a[9]);
                }
            }else if(Boolean.TRUE.equals(c.getClientProperty("mast")))c.setBackground(a[1]);
            else if(c instanceof JPanel && c.isOpaque()&&!(c instanceof Background))c.setBackground(a[2]);
        }
        if(Boolean.TRUE.equals(c.getClientProperty("themeSample")))return;
        for(Component child:c.getComponents())style(child);
    }
}
