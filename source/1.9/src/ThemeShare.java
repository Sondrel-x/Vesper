import java.awt.Color;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** Share custom themes as .vespertheme files (a zip with settings and wallpaper). */
final class ThemeShare {
    static final String EXTENSION="vespertheme";
    static void export(CustomTheme t,Path target)throws IOException{
        var p=new Properties();
        for(int i=0;i<t.colors.length;i++)p.setProperty("custom.color."+i,CustomTheme.hex(t.colors[i]));
        p.setProperty("custom.font",t.font);p.setProperty("custom.dim",""+t.dim);p.setProperty("custom.opacity",""+t.opacity);
        p.setProperty("custom.mode",""+t.mode);p.setProperty("custom.radius",""+t.radius);
        try(var out=new ZipOutputStream(Files.newOutputStream(target))){
            out.putNextEntry(new ZipEntry("theme.properties"));
            var text=new StringWriter();p.store(text,"Vesper theme");out.write(text.toString().getBytes(StandardCharsets.ISO_8859_1));out.closeEntry();
            if(t.image!=null){out.putNextEntry(new ZipEntry("wallpaper.png"));ImageIO.write(t.image,"png",out);out.closeEntry();}
        }
    }
    static CustomTheme read(Path file)throws IOException{
        if(Files.size(file)>64L*1024*1024)throw new IOException("This theme file is too large.");
        Properties p=null;java.awt.image.BufferedImage image=null;
        try(var in=new ZipInputStream(Files.newInputStream(file))){
            for(ZipEntry e;(e=in.getNextEntry())!=null;){
                if(e.getName().equals("theme.properties")){p=new Properties();p.load(new InputStreamReader(new ByteArrayInputStream(in.readNBytes(65536)),StandardCharsets.ISO_8859_1));}
                else if(e.getName().equals("wallpaper.png")){
                    Path tmp=Files.createTempFile("theme",".png");
                    try{Files.write(tmp,in.readNBytes(48*1024*1024));image=CustomTheme.decode(tmp);}finally{Files.deleteIfExists(tmp);}
                }
            }
        }
        if(p==null)throw new IOException("This is not a Vesper theme file.");
        p.remove("custom.wallpaper");
        var t=new CustomTheme(p);t.image=image;return t;
    }
    /** A custom theme seeded from a built-in theme, to edit from there. */
    static CustomTheme from(Color base,Color accent){
        var p=new Properties();
        Color[] c={base,Look.mix(base,accent,.06f,8),Look.mix(base,accent,.12f,14),Look.mix(base,accent,.28f,12),accent,
            Look.mix(accent,Color.WHITE,.35f,0),new Color(0xFAF8FF),new Color(0xCBC5DD),Look.mix(base,accent,.14f,22),new Color(0xF5F2FF),
            accent,Look.mix(base,Color.BLACK,.3f,0),Look.mix(base,accent,.3f,30),Look.mix(base,accent,.3f,40)};
        for(int i=0;i<c.length;i++)p.setProperty("custom.color."+i,CustomTheme.hex(c[i]));
        return new CustomTheme(p);
    }
}
