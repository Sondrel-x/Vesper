import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/** Copies resource packs and shader packs from the official .minecraft folder into a profile. */
final class MinecraftFolder{
    private MinecraftFolder(){}
    static Path dir(){
        String os=System.getProperty("os.name","");
        if(Mac.active)return Mac.minecraft;
        if(os.startsWith("Windows")&&System.getenv("APPDATA")!=null)return Path.of(System.getenv("APPDATA"),".minecraft");
        return Path.of(System.getProperty("user.home"),".minecraft");
    }
    record Pack(String folder,Path path){public String toString(){return path.getFileName()+(folder.equals("shaderpacks")?"  ·  Shader":"");}}
    static List<Pack> available(Engine.Profile p){
        var out=new ArrayList<Pack>();
        for(String folder:List.of("resourcepacks","shaderpacks")){Path src=dir().resolve(folder);if(!Files.isDirectory(src))continue;
            try(var s=Files.list(src)){for(var f:s.sorted().toList()){String n=f.getFileName().toString();
                if(n.startsWith(".")||Files.exists(p.game().resolve(folder).resolve(n)))continue;
                if(Files.isDirectory(f)||n.toLowerCase(Locale.ROOT).endsWith(".zip"))out.add(new Pack(folder,f));}}catch(Exception skip){}}
        return out;
    }
    static void copy(Path src,Path dst)throws Exception{
        if(Files.isDirectory(src)){try(var walk=Files.walk(src)){for(var f:walk.toList()){if(Files.isSymbolicLink(f))continue;Path t=dst.resolve(src.relativize(f).toString());
            if(Files.isDirectory(f))Files.createDirectories(t);else Files.copy(f,t,StandardCopyOption.REPLACE_EXISTING);}}}
        else{Files.createDirectories(dst.getParent());Files.copy(src,dst,StandardCopyOption.REPLACE_EXISTING);}
    }
    /** Lets the user pick packs to copy. Returns how many were copied. */
    static int choose(Vesper app,Engine.Profile p)throws Exception{
        var packs=available(p);
        if(packs.isEmpty()){JOptionPane.showMessageDialog(app,"No new resource packs or shaders were found in "+dir()+".","Import from Minecraft",JOptionPane.INFORMATION_MESSAGE);return 0;}
        var rows=new Rows();var boxes=new LinkedHashMap<Pack,JCheckBox>();rows.add(new JLabel("Found in "+dir()));
        for(var pack:packs){var b=new JCheckBox(pack.toString(),true);boxes.put(pack,b);rows.option(b,null);}
        var scroll=Look.scroll(rows);scroll.setPreferredSize(new java.awt.Dimension(520,Math.min(360,60+packs.size()*34)));
        if(JOptionPane.showConfirmDialog(app,scroll,"Import packs and shaders from Minecraft",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=0)return 0;
        Engine.checkSettings(p);
        int n=0;for(var e:boxes.entrySet())if(e.getValue().isSelected()){var pack=e.getKey();copy(pack.path(),p.game().resolve(pack.folder()).resolve(pack.path().getFileName().toString()));n++;}
        return n;
    }
}
