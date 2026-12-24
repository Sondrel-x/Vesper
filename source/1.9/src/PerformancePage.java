import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** The Performance page: this computer, the two presets, real benchmark results, the mods in this setup and smoothness settings. */
final class PerformancePage {
    private PerformancePage(){}

    static JComponent build(Vesper app,Studio studio,Engine.Profile p)throws Exception{
        int position=p.equals(studio.performanceProfile)&&studio.performanceScroll!=null?studio.performanceScroll.getVerticalScrollBar().getValue():0;
        var page=HomePage.column();
        page.add(header(app,p));page.add(HomePage.gap(16));
        page.add(hardware(app,p));page.add(HomePage.gap(16));
        if(p.hud()){page.add(presets(app,p));page.add(HomePage.gap(16));}
        else{
            var note=HomePage.muted(p.loader().equals("Fabric")?"Presets are made for Fabric 1.21.11 profiles. You can still pick performance mods for this profile.":"Select a Fabric 1.21.11 profile to use the Vesper performance presets.",13);
            note.setAlignmentX(0);page.add(note);page.add(HomePage.gap(16));
        }
        page.add(benchmarks(app,p));page.add(HomePage.gap(16));
        var mods=mods(app,studio,p);if(mods!=null){page.add(mods);page.add(HomePage.gap(16));}
        var smooth=studio.smoothness(p);smooth.setAlignmentX(0);page.add(smooth);
        var holder=new Fit();holder.setOpaque(false);holder.add(page,BorderLayout.NORTH);
        var view=Look.scroll(holder);studio.performanceScroll=view;studio.performanceProfile=p;
        SwingUtilities.invokeLater(()->view.getVerticalScrollBar().setValue(position));
        return view;
    }

    /** Follows the window width so nothing scrolls sideways. */
    static class Fit extends JPanel implements Scrollable{
        Fit(){super(new BorderLayout());}
        public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 32;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return r.height-40;}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
    }
    static final class Segment extends JToggleButton{
        Segment(String text,boolean on){super(text,on);setFont(Look.font(12,true));setContentAreaFilled(false);setBorderPainted(false);setFocusPainted(false);setBorder(new EmptyBorder(7,6,7,6));setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));tint();addItemListener(e->tint());}
        void tint(){setForeground(isSelected()?Look.mix(Look.accent,Color.BLACK,.82f,0):Vesper.MUTED);}
        protected void paintComponent(Graphics raw){
            var g=Look.brush(raw);
            if(isSelected()){g.setColor(Look.accent);g.fillRoundRect(0,0,getWidth(),getHeight(),10,10);}
            else if(getModel().isRollover()){g.setColor(Look.alpha(Look.accent,30));g.fillRoundRect(0,0,getWidth(),getHeight(),10,10);}
            if(hasFocus()){g.setColor(Look.alpha(Vesper.INK,140));g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,9,9);}
            g.dispose();
            super.paintComponent(raw);
        }
    }
    static JComponent header(Vesper app,Engine.Profile p){
        var head=new JPanel(new BorderLayout(12,0));head.setOpaque(false);head.setAlignmentX(0);
        var titles=HomePage.column();
        titles.add(Vesper.label("Performance",31,true));
        titles.add(HomePage.muted(p.name()+"  ·  "+p.loader()+" "+p.version(),13));
        head.add(titles);
        var buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));buttons.setOpaque(false);
        if(!p.kind().equals("Custom"))buttons.add(Vesper.action("Restore points",()->app.restorePoints(p),app));
        if(p.hud()){
            boolean restore=Files.isDirectory(RenderCompatibility.backup(p));
            var tune=Vesper.action(restore?"Restore rendering settings":"Tune rendering",()->{
                if(!app.editable(p))return;
                String prompt=restore?"Restore the original FPSFlow and Exordium settings? Later edits to those files will be lost.":
                    "Use Gnetum instead of Exordium for HUD caching when both are installed.\nLet dedicated mods handle overlapping FPSFlow features.\nOriginal settings will be backed up for this profile.";
                if(JOptionPane.showConfirmDialog(app,prompt,"Rendering · "+p.name(),JOptionPane.OK_CANCEL_OPTION)!=0)return;
                app.work("Updating rendering settings…",progress->{
                    if(restore)RenderCompatibility.restore(p);else RenderCompatibility.tune(p);
                    return restore?"Original rendering settings restored.":"Rendering tuned. Launch to apply.";
                });
            },app);
            tune.setToolTipText("Optis 1.0.0 is repaired automatically on launch.");buttons.add(tune);
        }
        if(p.loader().equals("Fabric"))buttons.add(Vesper.action("Choose mods…",()->PerformanceChoices.open(app,p),app));
        head.add(buttons,BorderLayout.EAST);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE,head.getPreferredSize().height));
        return head;
    }

    static JComponent hardware(Vesper app,Engine.Profile p){
        var row=new JPanel(new GridLayout(1,4,12,0));row.setOpaque(false);row.setAlignmentX(0);
        var hw=Hardware.now();
        String memory;try{memory=app.personal(p).getProperty("ram",Tuning.defaultMemory());}catch(Exception ex){memory=Tuning.defaultMemory();}
        if(hw==null){
            row.add(tile("Processor","Detecting…",""));row.add(tile("Graphics","Detecting…",""));
            row.add(tile("Memory","Detecting…",memory+" GB for Minecraft"));row.add(tile("Display","Detecting…",""));
        }else{
            var gpu=hw.bestGpu();
            row.add(tile("Processor",shorten(hw.cpu()),hw.cores()+" threads"));
            row.add(tile("Graphics",gpu==null?"Not detected":shorten(gpu.name()),gpu==null?"":gpu.integrated()?"Integrated":gpu.vramMb()>0?(gpu.vramMb()>=1024?Math.round(gpu.vramMb()/1024.0)+" GB":gpu.vramMb()+" MB")+" video memory":"Dedicated"));
            row.add(tile("Memory",hw.ramGb()+" GB",memory+" GB for Minecraft"));
            row.add(tile("Display",hw.refreshHz()>0?hw.refreshHz()+" Hz":"Unknown",hw.tierName()+(hw.laptop()?" · laptop":"")));
        }
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));
        return row;
    }
    static String shorten(String s){
        if(s==null||s.isBlank()||s.startsWith("Get-CimInstance")||s.startsWith("+")||s.startsWith("At line:"))return "Unknown";
        s=s.replace("(R)","").replace("(TM)","").replace(" CPU","").replaceAll("\\s+"," ").strip();
        return s.length()>30?s.substring(0,29)+"…":s;
    }
    static JComponent tile(String label,String value,String detail){
        var t=new JPanel(new GridLayout(3,1,0,2)){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);Look.surface(g,getWidth(),getHeight(),Look.surface);g.dispose();}
        };t.setOpaque(false);t.setBorder(new EmptyBorder(14,16,14,16));
        var tag=Vesper.label(label.toUpperCase(Locale.ROOT),11,true);tag.setForeground(Look.accent);
        var v=Vesper.label(value,16,true);v.setToolTipText(value);
        t.add(tag);t.add(v);t.add(HomePage.muted(detail,12));return t;
    }

    // ---- Presets -------------------------------------------------------------------
    static JComponent presets(Vesper app,Engine.Profile p)throws Exception{
        String active=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).getProperty("preset","");
        var row=new JPanel(new GridLayout(1,2,12,0));row.setOpaque(false);row.setAlignmentX(0);
        var hw=Hardware.now();
        row.add(preset(app,p,PerformanceChoices.Preset.OPTIMAL,active,
            "The highest frame rate this profile can reach. Distant terrain stays off.",null));
        var distant=preset(app,p,PerformanceChoices.Preset.DISTANT,active,
            "Optimal FPS plus Voxy distant terrain, sized for this computer.",PerformanceChoices.skipReason("terrain",hw));
        distant.body.add(protection(app,p),BorderLayout.SOUTH);
        row.add(distant);
        var wrap=HomePage.column();wrap.add(row);
        var competitive=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));competitive.setOpaque(false);competitive.setAlignmentX(0);
        var link=Vesper.action("Competitive preset…",()->{app.presetChoice=PerformanceChoices.Preset.COMPETITIVE;app.options();},app);
        link.setToolTipText("<html><body style='width:320px'>"+PerformanceChoices.COMPETITIVE_NOTE+"</body></html>");
        competitive.add(link);
        if(active.equals(PerformanceChoices.Preset.COMPETITIVE.label)){var on=HomePage.muted("   Active",12);on.setForeground(Look.accent);competitive.add(on);}
        wrap.add(HomePage.gap(10));wrap.add(competitive);
        return wrap;
    }
    static final class PresetCard extends JPanel{
        final boolean on;final JPanel body=new JPanel(new BorderLayout(0,12));
        PresetCard(boolean on){super(new BorderLayout(0,12));this.on=on;setOpaque(false);setBorder(new EmptyBorder(18,20,18,20));body.setOpaque(false);add(body);}
        protected void paintComponent(Graphics raw){
            var g=Look.brush(raw);Look.surface(g,getWidth(),getHeight(),Look.surface);
            if(on){g.setColor(Look.accent);g.setStroke(new BasicStroke(2f));g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,18,18);}
            g.dispose();
        }
    }
    static PresetCard preset(Vesper app,Engine.Profile p,PerformanceChoices.Preset preset,String active,String text,String warning){
        boolean on=active.equals(preset.label);
        var card=new PresetCard(on);
        var head=new JPanel(new BorderLayout());head.setOpaque(false);
        head.add(Vesper.label(preset.label,18,true),BorderLayout.WEST);
        if(on){var badge=HomePage.chip("Active");badge.setForeground(Look.accent);head.add(badge,BorderLayout.EAST);}
        card.add(head,BorderLayout.NORTH);
        var about=HomePage.column();
        about.add(new JLabel("<html><body style='width:380px'>"+text+"</body></html>"){{setFont(Look.font(13,false));setForeground(Vesper.MUTED);setAlignmentX(0);}});
        if(warning!=null){about.add(HomePage.gap(6));about.add(new JLabel("<html><body style='width:380px'>"+warning+"</body></html>"){{setFont(Look.font(12,false));setForeground(new Color(255,185,105));setAlignmentX(0);}});}
        card.body.add(about,BorderLayout.NORTH);
        if(preset==PerformanceChoices.Preset.OPTIMAL){
            var lineup=HomePage.column();
            var tag=Vesper.label("WHAT IT DOES",11,true);tag.setForeground(Look.accent);lineup.add(tag);lineup.add(HomePage.gap(8));
            for(String line:new String[]{"Turns on the standard performance mods for this computer","Picks one mod where two overlap, so they never fight","Leaves out mods your hardware can't benefit from","Saves a restore point first, so you can undo it"})
                lineup.add(new JLabel("•  "+line){{setFont(Look.font(13,false));setForeground(Vesper.INK);setAlignmentX(0);setBorder(new EmptyBorder(2,0,2,0));}});
            card.body.add(lineup);
        }
        var use=Look.button(on?"Review this preset":"Use this preset",!on);
        use.addActionListener(e->app.safe(()->{app.presetChoice=preset;app.options();}));
        use.setToolTipText("Opens Preset options with this preset picked. Nothing changes until you press OK, and a restore point is saved first.");
        var foot=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));foot.setOpaque(false);foot.add(use);
        card.add(foot,BorderLayout.SOUTH);
        return card;
    }

    /** Distant terrain FPS protection: which frame rate the adaptive terrain workers protect. */
    static JComponent protection(Vesper app,Engine.Profile p)throws Exception{
        var box=HomePage.column();
        var tag=Vesper.label("FPS PROTECTION",11,true);tag.setForeground(Look.accent);box.add(tag);box.add(HomePage.gap(6));
        var personal=Engine.personalSettings(p);
        String mode=DistantTerrain.protection(personal);
        var segments=new JPanel(new GridLayout(1,4,4,0)){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.mix(Look.base,Look.accent,.03f,2));g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);g.dispose();}
        };segments.setOpaque(false);segments.setBorder(new EmptyBorder(3,3,3,3));segments.setAlignmentX(0);
        var hint=HomePage.muted("",12);
        var custom=new JSpinner(new SpinnerNumberModel(DistantTerrain.customTarget(personal),30,500,10));
        custom.setVisible(mode.equals("custom"));custom.setMaximumSize(new Dimension(110,32));custom.setAlignmentX(0);
        custom.getAccessibleContext().setAccessibleName("Custom FPS target");
        Runnable describe=()->{
            try{
                var now=Engine.personalSettings(p);var hw=Hardware.now();
                String target=hw==null?"":"  Target now: "+DistantTerrain.targetFps(p,hw,now)+" FPS.";
                hint.setText(switch(DistantTerrain.protection(now)){
                    case "max" -> "Terrain workers back off whenever frames drop, so FPS stays as high as possible."+target;
                    case "custom" -> "Terrain workers back off below the FPS you set."+target;
                    case "quality" -> "Terrain loads faster and farther, at a lower frame rate floor."+target;
                    default -> "Keeps your frame rate at your display's refresh rate or FPS cap."+target;
                });
            }catch(Exception ex){hint.setText("");}
        };
        var group=new ButtonGroup();
        for(var m:DistantTerrain.PROTECTION){
            var b=new Segment(m[1],m[0].equals(mode));b.getAccessibleContext().setAccessibleName("FPS protection: "+m[1]);
            b.addActionListener(e->app.safe(()->{
                if(!app.editable(p)){b.setSelected(false);return;}
                var now=Engine.personalSettings(p);now.setProperty("terrainProtection",m[0]);Engine.save(p.dir().resolve("personal.properties"),now);
                custom.setVisible(m[0].equals("custom"));describe.run();box.revalidate();
            }));
            group.add(b);segments.add(b);
        }
        custom.addChangeListener(e->app.safe(()->{
            var now=Engine.personalSettings(p);now.setProperty("terrainTargetFps",custom.getValue().toString());Engine.save(p.dir().resolve("personal.properties"),now);describe.run();
        }));
        describe.run();
        segments.setMaximumSize(new Dimension(Integer.MAX_VALUE,segments.getPreferredSize().height));
        box.add(segments);box.add(HomePage.gap(6));box.add(custom);box.add(HomePage.gap(4));box.add(hint);
        if(!DistantTerrain.enabled(personal)){box.add(HomePage.gap(4));box.add(HomePage.muted("Distant terrain tuning is off in Settings, so this has no effect.",12));}
        return box;
    }

    // ---- Benchmarks ----------------------------------------------------------------
    static JComponent benchmarks(Vesper app,Engine.Profile p){
        // Measures OpenGL and VulkanMod on this computer and recommends one (BackendTrial); only where the backend can switch.
        boolean trial=BackendTrial.available(app,p);
        var card=HomePage.card("Benchmark results",trial?"Find the fastest setup":null,trial?()->BackendTrial.start(app,p):null,app);card.setAlignmentX(0);
        List<String[]> runs=new ArrayList<>();
        try{
            var lines=Files.readAllLines(p.game().resolve("vesper-benchmarks.csv"));
            for(int i=lines.size()-1;i>=1&&runs.size()<6;i--){var c=lines.get(i).split(",");if(c.length>=6)runs.add(c);}
        }catch(Exception none){}
        if(runs.isEmpty()){
            card.body.add(HomePage.muted("<html>No runs yet. In a world, press Right Shift and choose Benchmark to measure 60 seconds of real play. Results appear here.</html>",13));
        }else{
            var table=new JPanel(new GridLayout(0,6,10,8));table.setOpaque(false);
            for(String h:new String[]{"When","Average","1% low","0.1% low","Preset","Memory mode"}){var l=HomePage.muted(h,12);table.add(l);}
            for(var c:runs){
                table.add(Vesper.label(c[0].replace('T',' ').substring(0,Math.min(16,c[0].length())),13,false));
                table.add(Vesper.label(c[1]+" FPS",13,true));table.add(Vesper.label(c[2]+" FPS",13,true));table.add(Vesper.label(c[3]+" FPS",13,true));
                table.add(Vesper.label(c.length>6&&!c[6].isBlank()&&!c[6].equals("custom")?c[6].replace('-',' '):"Custom",13,false));
                table.add(Vesper.label(switch(c[5]){case "low-latency"->"ZGC";case "plain"->"Java defaults";case "balanced"->"Balanced";default->c[5];},13,false));
            }
            card.body.add(table);
            var south=new JPanel();south.setOpaque(false);south.setLayout(new BoxLayout(south,BoxLayout.Y_AXIS));
            south.add(HomePage.muted("Lows matter more than the average for smoothness. Compare runs in the same place.",12));
            // Recommendations come only from runs measured on this computer (BenchmarkAdvisor); no estimates.
            for(String line:BenchmarkAdvisor.lines(p.game())){south.add(HomePage.gap(2));south.add(HomePage.muted("<html>"+line.replace("&","&amp;").replace("<","&lt;")+"</html>",12));}
            card.body.add(south,BorderLayout.SOUTH);
        }
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE,card.getPreferredSize().height));
        return card;
    }

    // ---- Mods in this setup --------------------------------------------------------
    record Row(JComponent view,String text){}
    static final Map<String,String> CORE=Map.of("sodium","Rendering","lithium","Game logic","ferrite-core","Memory","entityculling","Rendering","immediatelyfast","Rendering","dynamic-fps","Background","krypton","Network","c2me-fabric","Chunk loading","moreculling","Rendering");

    static JComponent mods(Vesper app,Studio studio,Engine.Profile p)throws Exception{
        var items=Content.list(app.e,p,false);
        var installed=p.hud()?PerformanceChoices.installed(app.e,p):Map.<Engine.Mod,Content.Item>of();
        var rows=new ArrayList<Row>();
        var seen=new HashSet<String>();
        for(var m:app.e.catalog){
            if(!CORE.containsKey(m.slug())||!seen.add(m.slug()))continue;
            var item=items.stream().filter(x->x.name().equals(m.file())).findFirst().orElse(null);
            String name=PerformanceChoices.names.getOrDefault(m.slug(),Vesper.displayMod(m.file()));
            String tip=PerformanceChoices.tips.getOrDefault(m.slug(),"");
            if(item==null){
                if(p.kind().equals("Custom")||!m.group().equals("krypton"))continue;
                rows.add(row(name,tip,CORE.get(m.slug()),"Enable",()->{if(!app.editable(p))return;var extras=app.e.extras(p);extras.add("krypton");app.e.extras(p,extras);Content.imported(p,"mods",m.file());app.refresh();},app,false));
                continue;
            }
            rows.add(toggle(name,tip,CORE.get(m.slug()),item.on(),()->{if(app.editable(p)){Content.change(p,item,!item.on(),false);app.refresh();app.checkMods(p,ModManager.RunPoint.PROFILE_CHANGE,"");}},app));
        }
        if(p.hud())for(boolean experimental:new boolean[]{false,true})for(var m:app.e.catalog){
            if(!PerformanceChoices.tips.containsKey(m.slug())||PerformanceChoices.experimental(m)!=experimental||!seen.add(m.slug()))continue;
            var item=installed.get(m);
            String name=PerformanceChoices.names.getOrDefault(m.slug(),m.slug());
            String tip=PerformanceChoices.tips.get(m.slug());
            String tag=experimental?"Experimental":"Optional";
            if(item==null)rows.add(row(name,tip,tag,"Install",()->{if(app.editable(p))PerformanceChoices.install(app,p,List.of(m));},app,experimental));
            else rows.add(toggle(name,tip,tag,item.on(),()->{
                if(!app.editable(p))return;
                if(item.on()||PerformanceWarnings.confirmAdd(app.e,p,List.of(m))){Content.change(p,item,!item.on(),false);app.refresh();app.checkMods(p,ModManager.RunPoint.PROFILE_CHANGE,"");}
            },app));
        }
        if(rows.isEmpty())return null;
        var card=HomePage.card("Mods in this setup",null,null,app);card.setAlignmentX(0);
        var search=new JTextField();search.putClientProperty("JTextField.placeholderText","Search performance mods");
        search.putClientProperty("JTextField.showClearButton",true);search.setPreferredSize(new Dimension(260,34));
        search.getAccessibleContext().setAccessibleName("Search performance mods");
        var top=new JPanel(new BorderLayout(10,0));top.setOpaque(false);
        long on=rows.stream().filter(r->Boolean.TRUE.equals(r.view().getClientProperty("on"))).count();
        top.add(HomePage.muted(on+" on  ·  "+rows.size()+" available",12));top.add(search,BorderLayout.EAST);
        card.body.add(top,BorderLayout.NORTH);
        var list=HomePage.column();
        for(var r:rows){list.add(r.view());}
        var empty=HomePage.muted("No mods match.",13);empty.setVisible(false);list.add(empty);
        search.getDocument().addDocumentListener(new DocumentListener(){
            void filter(){
                String q=search.getText().strip().toLowerCase(Locale.ROOT);int shown=0;
                for(var r:rows){boolean v=q.isEmpty()||r.text().contains(q);r.view().setVisible(v);if(v)shown++;}
                empty.setVisible(shown==0);list.revalidate();list.repaint();
            }
            public void insertUpdate(DocumentEvent e){filter();}public void removeUpdate(DocumentEvent e){filter();}public void changedUpdate(DocumentEvent e){filter();}
        });
        card.body.add(list);
        if(p.hud()){
            var enabled=installed.entrySet().stream().filter(x->PerformanceChoices.added(x.getKey())&&x.getValue().on()).toList();
            if(!enabled.isEmpty()){
                var off=Vesper.action("Turn off optional mods",()->{
                    if(!app.editable(p))return;
                    String names=enabled.stream().map(x->PerformanceChoices.names.get(x.getKey().slug())).collect(java.util.stream.Collectors.joining(", "));
                    if(JOptionPane.showConfirmDialog(app,"Turn off these mods for "+p.name()+"?\n"+names+"\nYou can turn them on again one by one.",
                            "Test startup",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                    try{for(var entry:enabled)Content.change(p,entry.getValue(),false,false);}
                    finally{app.refresh();}
                    app.status.setText("Turned off "+enabled.size()+" mods for "+p.name()+". Try launching again.");
                },app);
                off.setToolTipText("Useful when a profile will not start: turns off the optional additions so you can test.");
                var foot=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));foot.setOpaque(false);foot.add(off);
                card.body.add(foot,BorderLayout.SOUTH);
            }
        }
        return card;
    }
    static JPanel line(String name,String tip,String tag,boolean experimental){
        var line=new JPanel(new BorderLayout(12,0)){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.line());g.drawLine(0,getHeight()-1,getWidth(),getHeight()-1);g.dispose();}
        };line.setOpaque(false);line.setBorder(new EmptyBorder(10,2,10,2));line.setAlignmentX(0);
        var text=HomePage.column();
        var title=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));title.setOpaque(false);title.setAlignmentX(0);
        title.add(Vesper.label(name,14,true));title.add(Box.createHorizontalStrut(8));
        var t=HomePage.chip(tag);t.setFont(Look.font(11,true));t.setBorder(new EmptyBorder(3,8,3,8));
        if(experimental)t.setForeground(new Color(255,185,105));
        title.add(t);text.add(title);
        if(!tip.isBlank()){
            String plain=tip.replaceAll("<[^>]+>","");
            var sub=HomePage.muted(plain.length()>120?plain.substring(0,119)+"…":plain,12);sub.setToolTipText("<html><body style='width:320px'>"+plain+"</body></html>");text.add(HomePage.gap(3));text.add(sub);
        }
        line.add(text);
        return line;
    }
    static Row row(String name,String tip,String tag,String action,Vesper.Action run,Vesper app,boolean experimental){
        var line=line(name,tip,tag,experimental);
        var b=Vesper.action(action,run,app);b.getAccessibleContext().setAccessibleName(action+" "+name);
        var east=new JPanel(new GridBagLayout());east.setOpaque(false);east.add(b);line.add(east,BorderLayout.EAST);
        line.putClientProperty("on",false);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE,line.getPreferredSize().height));
        return new Row(line,(name+" "+tip+" "+tag).toLowerCase(Locale.ROOT));
    }
    static Row toggle(String name,String tip,String tag,boolean on,Vesper.Action run,Vesper app){
        var line=line(name,tip,tag,tag.equals("Experimental"));
        var check=new JCheckBox("",on);check.setOpaque(false);check.putClientProperty("JComponent.sizeVariant","large");
        check.getAccessibleContext().setAccessibleName(name);check.setToolTipText(on?"On":"Off");
        check.addActionListener(e->{check.setSelected(on);app.safe(run);});
        var east=new JPanel(new GridBagLayout());east.setOpaque(false);east.add(check);line.add(east,BorderLayout.EAST);
        line.putClientProperty("on",on);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE,line.getPreferredSize().height));
        return new Row(line,(name+" "+tip+" "+tag).toLowerCase(Locale.ROOT));
    }
}
