import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

final class LauncherWardrobe {
    static JPanel page(Sonder app,Engine.Profile profile)throws Exception{
        var body=app.studio.sheet();
        if(!profile.hud()||!Content.active(Engine.read(Content.stateFile(profile)),profile.hudName())){
            body.add(Sonder.label("Choose a Fabric 1.21.11 profile with Vesper HUD enabled.",16,false),BorderLayout.NORTH);
            return body;
        }
        Path file=profile.game().resolve("config/vesper-cosmetics.properties");
        var settings=Engine.read(file);
        var equipped=new LinkedHashSet<>(Arrays.asList(settings.getProperty("style","badge").split(",")));
        var categories=new LinkedHashMap<String,JPanel>();
        var byId=new HashMap<String,String>();
        var tabs=new JTabbedPane();
        try(var input=LauncherWardrobe.class.getResourceAsStream("/wardrobe.tsv");
            var reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            for(String line:reader.lines().toList()){
                var parts=line.split("\t");String id=parts[0],name=parts[1],group=parts[2];
                if(!CapeAccess.allows(id,app.accounts.profile().getProperty("uuid","")))continue;
                byId.put(id,group);
                JPanel items=categories.computeIfAbsent(group,key->{
                    var grid=new JPanel(new GridLayout(0,2,7,7));grid.setOpaque(false);
                    var wrap=app.studio.sheet();wrap.add(grid,BorderLayout.NORTH);var scroll=new JScrollPane(wrap);scroll.getVerticalScrollBar().setUnitIncrement(18);tabs.addTab(key,scroll);return grid;
                });
                var button=Sonder.action((equipped.contains(id)?"✓  ":"")+name,()->{
                    if(!app.editable(profile))return;
                    var live=Engine.read(file);
                    live.remove("customPixels");
                    var ids=new LinkedHashSet<>(Arrays.asList(CapeAccess.outfit(live.getProperty("style","badge"),app.accounts.profile().getProperty("uuid","")).split(",")));
                    boolean remove=ids.contains(id);ids.remove("badge");ids.removeIf(i->group.equals(byId.get(i)));
                    if(!remove)ids.add(id);
                    live.setProperty("style",ids.isEmpty()?"badge":String.join(",",ids));
                    Files.createDirectories(file.getParent());Engine.save(file,live);
                    for(var component:items.getComponents())if(component instanceof JButton b){
                        String item=(String)b.getClientProperty("id");
                        b.setText((ids.contains(item)?"✓  ":"")+b.getClientProperty("label"));
                    }
                },app);
                button.putClientProperty("id",id);button.putClientProperty("label",name);
                var image=LauncherWardrobe.class.getResource("/wardrobe-icons/"+id+".png");
                if(image!=null)button.setIcon(new ImageIcon(new ImageIcon(image).getImage().getScaledInstance(42,42,Image.SCALE_REPLICATE)));
                items.add(button);
            }
        }
        var toolbar=new JPanel(new FlowLayout(FlowLayout.LEFT));toolbar.setOpaque(false);
        var master=new JCheckBox("Cosmetics",Boolean.parseBoolean(settings.getProperty("cosmeticsEnabled",settings.getProperty("sharing","true"))));
        master.setToolTipText("Show cosmetics and share your outfit with other Vesper players in multiplayer");
        master.addActionListener(event->{
            try{if(app.editable(profile)){
                var live=Engine.read(file);live.remove("sharing");
                live.setProperty("cosmeticsEnabled",Boolean.toString(master.isSelected()));
                Files.createDirectories(file.getParent());Engine.save(file,live);return;
            }}catch(Exception ex){JOptionPane.showMessageDialog(body,ex.getMessage(),"Vesper",JOptionPane.ERROR_MESSAGE);}
            master.setSelected(!master.isSelected());
        });
        toolbar.add(master);body.add(toolbar,BorderLayout.NORTH);
        body.add(tabs);body.add(Sonder.label("In Minecraft, press Right Shift → Wardrobe to preview and save outfits.",14,false),BorderLayout.SOUTH);
        return body;
    }
}
