import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Launcher wardrobe: browse the full catalog with search, slot and collection filters and
 * favourites, and equip pieces before launching. Writes the same "look" key the in-game wardrobe
 * uses (one token per slot), keeping any colours, sizes and poses already set in game for other
 * slots. Recolouring and the 3D preview live in game (Right Shift → Wardrobe).
 */
final class LauncherWardrobe {
    record Item(String id,String name,String slotName,String collection,String slot,List<String> legacy){}

    /** The pieces this account may wear; owner-locked capes are left out for everyone else. */
    static List<Item> items(String account)throws IOException{
        var items=new ArrayList<Item>();
        try(var input=LauncherWardrobe.class.getResourceAsStream("/wardrobe.tsv");
            var reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            for(String line:reader.lines().toList()){
                var p=line.split("\t",-1);
                if(p.length<6||!CapeAccess.allows(p[0],account))continue;
                items.add(new Item(p[0],p[1],p[2],p[3],p[5],p.length<7||p[6].isBlank()?List.of():List.of(p[6].split(","))));
            }
        }
        return items;
    }

    static JPanel page(Vesper app,Engine.Profile profile)throws Exception{
        var body=app.studio.sheet();
        if(!profile.hud()||!Content.active(Engine.read(Content.stateFile(profile)),profile.hudName())){
            body.add(Vesper.label("Choose a Fabric 1.21.11 profile with Vesper HUD enabled.",16,false),BorderLayout.NORTH);
            return body;
        }
        Path file=profile.game().resolve("config/vesper-cosmetics.properties");
        String account=app.accounts.profile().getProperty("uuid","");
        var items=items(account);

        // ---- filters: All, Equipped, Favourites, then slots, then collections
        var filters=new DefaultListModel<String>();
        filters.addElement("All");filters.addElement("Equipped");filters.addElement("Favourites");
        var slots=new LinkedHashSet<String>();var collections=new TreeSet<String>();
        for(var it:items){slots.add(it.slotName());if(!it.collection().isEmpty())collections.add(it.collection());}
        slots.forEach(filters::addElement);
        collections.forEach(c->filters.addElement("· "+c));
        var list=new JList<>(filters);list.setSelectedIndex(0);list.setOpaque(false);
        list.setFixedCellHeight(26);list.setFont(list.getFont().deriveFont(13f));
        var rail=new JScrollPane(list);rail.setPreferredSize(new Dimension(170,0));rail.setOpaque(false);rail.getViewport().setOpaque(false);

        var grid=new JPanel(new GridLayout(0,3,8,8));grid.setOpaque(false);
        var wrap=Studio.gridHolder(grid,3,700);wrap.add(grid,BorderLayout.NORTH); // 2 columns in narrow windows, no sideways scroll
        var scroll=new JScrollPane(wrap);scroll.getVerticalScrollBar().setUnitIncrement(22);
        var search=new JTextField(18);search.setToolTipText("Search by name, slot or collection");
        var count=Vesper.label("",13,false);

        Runnable[] refresh=new Runnable[1];
        refresh[0]=()->{
            var live=read(file);
            var equipped=equipped(live,items);
            var favourites=new HashSet<>(Arrays.asList(live.getProperty("favourites","").split(",")));
            String f=list.getSelectedValue()==null?"All":list.getSelectedValue();
            String q=search.getText().strip().toLowerCase(Locale.ROOT);
            grid.removeAll();int shown=0;
            for(var it:items){
                boolean on=equipped.containsKey(it.id());
                boolean match=switch(f){
                    case "All"->true; case "Equipped"->on; case "Favourites"->favourites.contains(it.id());
                    default->f.startsWith("· ")?it.collection().equals(f.substring(2)):it.slotName().equals(f);
                };
                if(!match)continue;
                if(!q.isEmpty()&&!(it.name()+" "+it.slotName()+" "+it.collection()).toLowerCase(Locale.ROOT).contains(q))continue;
                String text="<html><b>"+(on?"✓ ":"")+esc(it.name())+"</b><br><span style='font-size:9px'>"+esc(it.slotName())
                    +(it.collection().isEmpty()?"":" · "+esc(it.collection()))+"</span></html>";
                var card=Vesper.action(text,()->{
                    if(!app.editable(profile))return;
                    toggle(file,it,items);
                    refresh[0].run();
                },app);
                card.setHorizontalAlignment(SwingConstants.LEFT);
                card.setToolTipText(on?"Click to take off":"Click to wear");
                var image=LauncherWardrobe.class.getResource("/wardrobe-icons/"+it.id()+".png");
                if(image!=null)card.setIcon(new ImageIcon(new ImageIcon(image).getImage().getScaledInstance(44,44,Image.SCALE_REPLICATE)));
                grid.add(card);shown++;
            }
            if(shown==0)grid.add(Vesper.label(f.equals("Favourites")?"Star pieces in the in-game wardrobe to see them here.":"Nothing matches.",14,false));
            count.setText(shown+" of "+items.size()+" pieces · "+equipped.size()+" equipped");
            grid.revalidate();grid.repaint();
        };
        list.addListSelectionListener(e->{if(!e.getValueIsAdjusting())refresh[0].run();});
        search.getDocument().addDocumentListener(new DocumentListener(){
            public void insertUpdate(DocumentEvent e){refresh[0].run();}
            public void removeUpdate(DocumentEvent e){refresh[0].run();}
            public void changedUpdate(DocumentEvent e){refresh[0].run();}
        });

        // ---- toolbar
        var settings=read(file);
        var toolbar=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));toolbar.setOpaque(false);
        var master=new JCheckBox("Cosmetics",Boolean.parseBoolean(settings.getProperty("cosmeticsEnabled",settings.getProperty("sharing","true"))));
        master.setOpaque(false);
        master.setToolTipText("Show cosmetics and share your outfit with other Vesper players in multiplayer");
        master.addActionListener(event->{
            try{if(app.editable(profile)){
                var live=Engine.read(file);live.remove("sharing");
                live.setProperty("cosmeticsEnabled",Boolean.toString(master.isSelected()));
                save(file,live);return;
            }}catch(Exception ex){JOptionPane.showMessageDialog(body,ex.getMessage(),"Vesper",JOptionPane.ERROR_MESSAGE);}
            master.setSelected(!master.isSelected());
        });
        var reset=Vesper.action("Take everything off",()->{
            if(!app.editable(profile))return;
            var live=Engine.read(file);live.setProperty("look","");live.setProperty("style","badge");save(file,live);refresh[0].run();
        },app);
        toolbar.add(master);toolbar.add(Vesper.label("Search",13,false));toolbar.add(search);toolbar.add(reset);toolbar.add(count);

        var centre=new JPanel(new BorderLayout(12,0));centre.setOpaque(false);
        centre.add(rail,BorderLayout.WEST);centre.add(scroll);
        body.add(toolbar,BorderLayout.NORTH);body.add(centre);
        body.add(Vesper.label("In Minecraft, press Right Shift → Wardrobe to recolour, resize and preview outfits, and hold B for emotes.",14,false),BorderLayout.SOUTH);
        refresh[0].run();
        return body;
    }

    /**
     * Performance presets set the cosmetic quality too (called by the Optimal FPS, Optimal FPS +
     * Distant Terrain and Competitive presets). Cosmetics stay on and outfits are untouched; only the
     * cost knobs change. Automatic keeps adapting in game, and it also tightens its budget when Voxy runs.
     */
    static void applyPerformancePreset(Path gameDir,String preset)throws IOException{
        Path file=gameDir.resolve("config/vesper-cosmetics.properties");
        var p=Engine.read(file);
        switch(preset){
            case "COMPETITIVE" -> {p.setProperty("quality.preset","PERFORMANCE");p.setProperty("quality.distance","32");
                p.setProperty("quality.animation","1");p.setProperty("quality.particles","0");}
            case "DISTANT" -> {p.setProperty("quality.preset","AUTO");p.setProperty("quality.distance","64");
                p.setProperty("quality.animation","1");p.setProperty("quality.particles","1");}
            default -> {p.setProperty("quality.preset","AUTO");p.setProperty("quality.distance","64");
                p.setProperty("quality.animation","2");p.setProperty("quality.particles","1");}
        }
        p.setProperty("quality.source","preset:"+preset.toLowerCase(Locale.ROOT));
        save(file,p);
    }

    private static String esc(String s){return s.replace("&","&amp;").replace("<","&lt;");}
    /** For showing the page only. Every save reads with Engine.read: an outfit that cannot be read must not be replaced by an empty one. */
    private static Properties read(Path file){try{return Engine.read(file);}catch(Exception e){return new Properties();}}
    private static void save(Path file,Properties p)throws IOException{Files.createDirectories(file.getParent());Engine.save(file,p);}

    /** Equipped item id -> its full token (with any in-game customisation). */
    static Map<String,String> equipped(Properties p,List<Item> items){
        var out=new LinkedHashMap<String,String>();
        if(!p.containsKey("look")){   // a 2.1 install: the old outfit, with 2.1 ids mapped like the game's Look.legacy
            var worn=new HashSet<String>();
            for(String id:p.getProperty("style","").split(",")){
                var hit=items.stream().filter(i->i.id().equals(id)).findFirst().or(()->items.stream().filter(i->i.legacy().contains(id)).findFirst());
                if(hit.isPresent()&&worn.add(hit.get().slot()))out.put(hit.get().id(),hit.get().id());
            }
            return out;
        }
        for(String token:p.getProperty("look","").split(",")){
            if(token.isBlank())continue;
            out.put(token.split("~",2)[0],token);
        }
        return out;
    }

    /** Wear or take off one piece: one piece per slot, other slots keep their tokens untouched. */
    static void toggle(Path file,Item item,List<Item> items)throws IOException{
        var bySlot=new HashMap<String,String>();for(var it:items)bySlot.put(it.id(),it.slot());
        var live=Engine.read(file);
        live.remove("customPixels");
        var tokens=equipped(live,items);
        boolean remove=tokens.containsKey(item.id());
        tokens.keySet().removeIf(id->item.slot().equals(bySlot.get(id)));
        if(!remove)tokens.put(item.id(),item.id());
        List<String> out=new ArrayList<>(tokens.values());
        live.setProperty("look",String.join(",",out));
        // "style" is refreshed by the game on its next save; legacy capes keep 2.1 installs in step.
        save(file,live);
    }
}
