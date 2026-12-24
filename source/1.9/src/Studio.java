import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

final class Studio {
    final Vesper app;
    long shown;
    /** Pages fade and settle in over 220 ms with an ease-out curve. */
    final JPanel canvas=new JPanel(new BorderLayout(0,14)){
        public void paint(Graphics raw){
            float t=Math.min(1f,(System.nanoTime()-shown)/220e6f);
            if(t>=1||CustomTheme.active!=null&&CustomTheme.active.radius<0){super.paint(raw);return;}
            float e=1-(1-t)*(1-t)*(1-t);
            var g=(Graphics2D)raw.create();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,.35f+.65f*e));
            g.translate(0,Math.round((1-e)*10));
            super.paint(g);g.dispose();
            SwingUtilities.invokeLater(this::repaint);
        }
    };
    final Map<String,JButton> nav=new LinkedHashMap<>();
    final String[] titles={"Tide","Solstice","Ion","Custom"};
    final Color[] accents={new Color(115,229,194),new Color(255,180,86),new Color(145,176,255),new Color(115,229,194)};
    final String[] lines={"Sea glass","Burnished amber","Electric blue",""};
    CustomTheme custom;
    int theme,settingsIndex;
    Color colour=accents[0];
    final PlayHistory history=new PlayHistory();
    String page="Play",lastPage="";
    JPanel browser;
    JScrollPane settings;
    Studio(Vesper app){this.app=app;canvas.setOpaque(false);}
    void load(Properties prefs){theme=Math.max(0,List.of(titles).indexOf(prefs.getProperty("studioTheme",titles[0])));if(custom==null||theme==3)custom=CustomTheme.load(app.e.base,prefs,custom);
        CustomTheme.active=theme==3?custom:null;
        colour=theme==3?custom.colors[4]:accents[theme];Look.palette(theme,colour);}
    final JButton accountChip=new JButton();
    JPanel navigation(){
        var holder=sheet();
        // A floating pill holds the main tabs; less used pages live on Home and the account menu.
        var rail=new JPanel(new FlowLayout(FlowLayout.CENTER,2,0)){
            protected void paintComponent(Graphics raw){
                var g=Look.brush(raw);g.setColor(Look.mix(Look.base,Look.accent,.05f,6));g.fillRoundRect(0,0,getWidth(),getHeight(),getHeight(),getHeight());
                g.setColor(Look.line());g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,getHeight(),getHeight());g.dispose();
            }
        };rail.setOpaque(false);rail.setBorder(new EmptyBorder(4,4,4,4));
        var names=Map.of("Play","Home","Profiles","Profiles","Add-ons","Mods","Performance","Performance","Wardrobe","Wardrobe","Settings","Settings");
        for(String tab:List.of("Play","Profiles","Add-ons","Performance","Wardrobe","Settings")){
            // Navigation only changes what is shown, so it keeps working while a game launches.
            var button=Vesper.button(names.get(tab),false);
            button.addActionListener(v->app.safe(()->{page=tab;if(tab.equals("Add-ons"))app.activeTab=0;app.refresh();}));
            button.putClientProperty("navigation",true);button.putClientProperty("JButton.buttonType","roundRect");
            button.setBorder(new EmptyBorder(9,16,9,16));button.setHorizontalAlignment(SwingConstants.CENTER);nav.put(tab,button);rail.add(button);
        }
        var centre=new JPanel(new GridBagLayout());centre.setOpaque(false);centre.add(rail);
        holder.add(centre);
        accountChip.setContentAreaFilled(false);accountChip.setFocusPainted(true);accountChip.setForeground(Vesper.INK);
        accountChip.setFont(Look.font(13,true));accountChip.setIconTextGap(9);accountChip.setBorder(new EmptyBorder(6,8,6,12));
        accountChip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        accountChip.addActionListener(v->app.safe(this::accountMenu));
        holder.add(accountChip,BorderLayout.EAST);
        return holder;
    }
    void refreshAccountChip(){
        String name;boolean signed;
        try{signed=java.nio.file.Files.isRegularFile(app.accounts.vault());name=signed?app.accounts.display():"Sign in";}catch(Exception ex){signed=false;name="Account";}
        accountChip.setText(name);
        final String who=name;
        accountChip.setIcon(new Icon(){
            public int getIconWidth(){return 28;}public int getIconHeight(){return 28;}
            public void paintIcon(Component c,Graphics raw,int x,int y){
                var g=Look.brush(raw);g.setColor(Look.mix(Look.base,Look.accent,.35f,0));g.fillOval(x,y,28,28);
                g.setColor(Vesper.INK);g.setFont(Look.font(13,true));String l=who.isBlank()?"?":who.substring(0,1).toUpperCase();
                var fm=g.getFontMetrics();g.drawString(l,x+(28-fm.stringWidth(l))/2,y+(28+fm.getAscent()-fm.getDescent())/2);g.dispose();
            }
        });
        accountChip.getAccessibleContext().setAccessibleName("Account: "+name);
    }
    void accountMenu()throws Exception{
        var menu=new JPopupMenu();
        for(var saved:app.shelf.saved()){
            String label;try{label=saved.display();}catch(Exception ex){label="Saved account";}
            var entry=menu.add((app.accounts.base.equals(saved.base)?"✓  ":"     ")+label);
            entry.addActionListener(ev->app.safe(()->{if(app.busy)return;app.shelf.activate(saved);app.accounts=saved;app.refresh();}));
        }
        menu.add("+  Add account…").addActionListener(ev->app.safe(app::addAccount));
        menu.addSeparator();
        for(String[] go:new String[][]{{"Player","Account and skin"},{"Screenshots","Screenshots"},{"Themes","Themes and background"}})
            menu.add(go[1]).addActionListener(ev->app.safe(()->{page=go[0];app.refresh();}));
        menu.add("Account settings…").addActionListener(ev->app.safe(()->{app.accountSetup();app.refresh();}));
        menu.show(accountChip,accountChip.getWidth()-menu.getPreferredSize().width,accountChip.getHeight()+4);
    }
    void openProfile(Engine.Profile profile)throws Exception{
        page="Add-ons";app.activeTab=0;
        if(profile.equals(app.profile()))app.refresh();else app.list.setSelectedValue(profile,true);
    }
    JPanel sheet(){var p=new JPanel(new BorderLayout(12,12));p.setOpaque(false);return p;}
    JPanel card(){var p=Look.card(new BorderLayout(8,8));p.setBorder(new EmptyBorder(15,18,15,18));p.setBackground(app.side.tint(14));return p;}
    void show(Engine.Profile p)throws Exception{
        refreshAccountChip();boolean browsing=page.equals("Browse");if(!browsing)browser=null;if(!page.equals(lastPage)){shown=System.nanoTime();lastPage=page;}canvas.removeAll();nav.forEach((n,b)->{b.putClientProperty("selected",(n.equals(page)||(browsing&&n.equals("Add-ons"))));b.setBackground(app.side.tint((n.equals(page)||(browsing&&n.equals("Add-ons")))?23:9));b.setForeground((n.equals(page)||(browsing&&n.equals("Add-ons")))?Color.WHITE:Vesper.MUTED);});
        if(!browsing&&!page.equals("Play")&&!page.equals("Performance")){
            var header=sheet();header.add(Vesper.label(switch(page){case "Play"->"Play";case "Profiles"->"Your library";case "Add-ons"->p.name();case "Player"->"Account";case "Themes"->"Appearance";default->page;},31,true));
            var switcher=Vesper.action(p.name()+"  ⌄",()->{
                var menu=new JPopupMenu();
                for(int i=0;i<app.model.size();i++){var pr=app.model.get(i);var entry=menu.add(pr.name());entry.addActionListener(ev->app.safe(()->openProfile(pr)));}
                var origin=(Component)((BorderLayout)header.getLayout()).getLayoutComponent(BorderLayout.EAST);menu.show(origin,0,origin.getHeight());
            },app);
            if(page.equals("Add-ons")){var crumb=Vesper.action("‹  Profiles",()->{page="Profiles";app.refresh();},app);header.add(crumb,BorderLayout.WEST);}
            if(page.equals("Play")||page.equals("Profiles")){var buttons=Vesper.row();buttons.add(Vesper.action("Import modpack",app::importPack,app));buttons.add(Vesper.action("Import instance",app::importInstance,app));buttons.add(Vesper.action("+  New profile",app::create,app));header.add(buttons,BorderLayout.EAST);}else if(!page.equals("Player"))header.add(switcher,BorderLayout.EAST);canvas.add(header,BorderLayout.NORTH);
        }
        switch(page){
            case "Profiles" -> canvas.add(library());
            case "Browse" -> canvas.add(browser);
            case "Play" -> canvas.add(HomePage.build(app,this,p));
            case "Themes" -> canvas.add(themes());
            case "Wardrobe" -> canvas.add(LauncherWardrobe.page(app,p));
            case "Screenshots" -> canvas.add(Screenshots.page(app,p));
            case "Player" -> canvas.add(player(p));
            case "Add-ons" -> canvas.add(content(p));
            case "Performance" -> canvas.add(PerformancePage.build(app,this,p));
            case "Settings" -> canvas.add(settings);
        }
        app.getRootPane().setDefaultButton(page.equals("Play")?app.play:null);
        canvas.revalidate();canvas.repaint();
    }
    void showEmpty(){
        page="Profiles";
        canvas.removeAll();
        canvas.add(Vesper.label(app.damaged.isEmpty()?"Your library is empty":"No profile can be opened",28,true),BorderLayout.NORTH);
        var actions=Vesper.row();
        actions.add(Vesper.action("Create profile",app::create,app));
        actions.add(Vesper.action("Import modpack",app::importPack,app));
        actions.add(app.discordToggle());
        if(app.damaged.isEmpty())canvas.add(actions);
        else{
            var body=sheet();body.add(actions,BorderLayout.NORTH);
            var rows=new JPanel(new GridLayout(0,3,12,12));rows.setOpaque(false);
            for(var d:app.damaged)rows.add(damagedTile(d,app));
            var tiles=gridHolder(rows,3,1020);tiles.add(rows,BorderLayout.NORTH);
            body.add(Look.scroll(tiles));canvas.add(body);
        }
        app.getRootPane().setDefaultButton(null);
        canvas.revalidate();
        canvas.repaint();
    }
    /** A profile whose settings cannot be read: what is wrong and its folder, nothing that launches or changes it. */
    static JPanel damagedTile(Engine.Damaged d,Vesper app){
        var tile=new HomePage.Card();
        var head=new JPanel(new BorderLayout(12,0));head.setOpaque(false);head.add(Vesper.label(d.name(),19,true));
        head.add(HomePage.chip(d.locked()?"In use":"Damaged"),BorderLayout.EAST);tile.add(head,BorderLayout.NORTH);
        String reason=d.reason().replace("&","&amp;").replace("<","&lt;");
        tile.body.add(HomePage.muted("<html><body style='width:200px'>"+reason+"<br>Vesper left the folder as it is. "+(d.locked()?"Close the program that is using the file":"Repair or replace the file")+", then restart Vesper.</body></html>",12));
        var open=Vesper.action("Open folder",()->Desktop.getDesktop().open(d.dir().toFile()),app);
        open.getAccessibleContext().setAccessibleName("Open folder of "+d.name());tile.add(open,BorderLayout.SOUTH);
        tile.putClientProperty("filter",(d.name()+(d.locked()?" in use":" damaged")).toLowerCase(Locale.ROOT));
        return tile;
    }
    JPanel play(Engine.Profile p)throws Exception{
        var body=sheet();
        var tools=Vesper.row();var version=new JComboBox<>(Engine.VERSIONS);var loader=new JComboBox<>(new String[]{"Fabric","Vanilla"});
        version.setSelectedItem(p.version());loader.setSelectedItem(p.loader());tools.add(Vesper.label("Version",13,true));tools.add(version);tools.add(Vesper.label("Loader",13,true));tools.add(loader);
        Runnable select=()->app.safe(()->{
            String v=(String)version.getSelectedItem(),l=(String)loader.getSelectedItem();
            if(v.equals(p.version())&&l.equals(p.loader()))return;
            Engine.Profile other=app.e.profiles().stream().filter(x->x.version().equals(v)&&x.loader().equals(l)&&x.kind().equals("Custom")).findFirst().orElse(null);
            if(other==null){String name="Vesper "+l+" "+v;var names=new HashSet<String>();for(var x:app.e.profiles())names.add(x.name().toLowerCase(Locale.ROOT));String base=name;for(int i=2;names.contains(name.toLowerCase(Locale.ROOT));i++)name=base+" ("+i+")";other=app.e.create(name,"Custom",v,l);app.model.addElement(other);}
            app.list.setSelectedValue(other,true);
        });
        version.addActionListener(a->{if(!app.busy)select.run();});loader.addActionListener(a->{if(!app.busy)select.run();});
        var hero=new SignaturePanel(theme,colour);hero.setBorder(new EmptyBorder(22,24,22,24));
        if(app.cover.image!=app.cover.art)hero.cover=app.cover.image;
        var intro=sheet();var tag=Vesper.label("ACTIVE PROFILE",12,true);if(theme==3)tag.setForeground(custom.colors[5]);intro.add(tag,BorderLayout.NORTH);
        intro.add(Vesper.label(app.cover.title,29,true));var meta=Vesper.label(Content.list(app.e,p,false).stream().filter(Content.Item::on).count()+" enabled mods    /    "+Content.list(app.e,p,true).stream().filter(Content.Item::on).count()+" active packs    /    "+app.personal(p).getProperty("ram",Tuning.defaultMemory())+" GB RAM",13,false);
        var summary=sheet();String story=app.personal(p).getProperty("story","").strip();if(!story.isEmpty())summary.add(Vesper.label(story,13,false),BorderLayout.NORTH);summary.add(meta);intro.add(summary,BorderLayout.SOUTH);hero.add(intro,BorderLayout.NORTH);
        var launch=sheet();launch.add(tools,BorderLayout.NORTH);var actions=Vesper.row();app.play.setText("Launch Minecraft");app.play.setIcon(Look.icon("Play"));actions.add(app.play);var playActions=sheet();playActions.add(actions,BorderLayout.WEST);app.official.setText("Official launcher");playActions.add(app.official,BorderLayout.EAST);launch.add(playActions,BorderLayout.SOUTH);hero.add(launch,BorderLayout.SOUTH);
        var center=sheet();var recent=history.latest(Collections.list(app.model.elements()));var area=sheet();area.add(Vesper.label("Last played",21,true),BorderLayout.NORTH);
        var last=card();
        if(recent==null){
            last.add(Vesper.label("Your first played profile will appear here.",14,false));
            last.add(Vesper.action("Browse profiles",()->{page="Profiles";app.refresh();},app),BorderLayout.EAST);
        }else{
            var pr=recent.profile();var mark=profileMark(pr,theme);mark.setPreferredSize(new Dimension(56,54));last.add(mark,BorderLayout.WEST);
            var info=sheet();info.add(Vesper.label(pr.name(),18,true));
            var date=java.time.Instant.ofEpochMilli(recent.time()).atZone(java.time.ZoneId.systemDefault());
            info.add(Vesper.label(pr.loader()+"  ·  "+pr.version()+"  ·  "+date.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm")),12,false),BorderLayout.SOUTH);last.add(info);
            var buttons=Vesper.row();buttons.add(Vesper.action("Open",()->openProfile(pr),app));buttons.add(Vesper.action("Play again",()->{app.list.setSelectedValue(pr,true);app.runGame(pr,false);},app));last.add(buttons,BorderLayout.EAST);
        }
        var wrap=sheet();wrap.add(last,BorderLayout.NORTH);area.add(wrap);
        var spotlight=identity();
        var top=new JPanel(new BorderLayout(16,0));top.setOpaque(false);
        spotlight.setPreferredSize(new Dimension(260,310));top.add(hero);top.add(spotlight,BorderLayout.EAST);top.setPreferredSize(new Dimension(600,310));
        body.add(top,BorderLayout.NORTH);
        center.add(area,BorderLayout.NORTH);
        var shortcuts=Vesper.row();
        shortcuts.add(Vesper.action("Manage profiles",()->{page="Profiles";app.refresh();},app));
        shortcuts.add(Vesper.action("Browse Modrinth",()->{if(app.editable(p))new Catalog(app.e,p,false).open(app);},app));
        shortcuts.add(Vesper.action("Frame settings",()->{page="Performance";app.refresh();},app));
        center.add(shortcuts,BorderLayout.SOUTH);body.add(center);return body;
    }
    JPanel library(){
        var library=sheet();var filter=Look.search();filter.putClientProperty("JTextField.placeholderText","Find a profile by name, version, or loader");filter.getAccessibleContext().setAccessibleName("Find profile");
        library.add(filter,BorderLayout.NORTH);
        var rows=new JPanel(new GridLayout(0,3,12,12));rows.setOpaque(false);
        for(int i=0;i<app.model.size();i++){
            var profile=app.model.get(i);
            boolean active=profile.equals(app.profile());
            var tile=new JPanel(new BorderLayout(0,14)){
                protected void paintComponent(Graphics raw){var g=Look.brush(raw);Look.surface(g,getWidth(),getHeight(),Look.surface);
                    if(active){g.setColor(Look.accent);g.setStroke(new BasicStroke(2f));g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,18,18);}g.dispose();}
            };tile.setOpaque(false);tile.setBorder(new EmptyBorder(16,16,16,16));
            var head=new JPanel(new BorderLayout(12,0));head.setOpaque(false);
            var mark=profileMark(profile,theme==3?3:i%3);mark.setPreferredSize(new Dimension(52,52));head.add(mark,BorderLayout.WEST);
            var names=HomePage.column();
            var open=new JButton(profile.name());open.setFont(Look.font(19,true));open.setForeground(Vesper.INK);open.setContentAreaFilled(false);open.setBorderPainted(false);
            open.setBorder(new EmptyBorder(0,0,0,0));open.setHorizontalAlignment(SwingConstants.LEFT);open.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            open.setToolTipText("Open mods and resource packs");open.addActionListener(ev->app.safe(()->openProfile(profile)));
            names.add(open);names.add(HomePage.gap(3));names.add(HomePage.muted(profile.loader()+" "+profile.version(),12));
            head.add(names);
            if(active){var badge=HomePage.chip("Selected");badge.setForeground(Look.accent);badge.setFont(Look.font(11,true));var east=new JPanel(new BorderLayout());east.setOpaque(false);east.add(badge,BorderLayout.NORTH);head.add(east,BorderLayout.EAST);}
            tile.add(head,BorderLayout.NORTH);
            long played=history.last(profile);
            tile.add(HomePage.muted(played>0?"Last played "+java.time.Instant.ofEpochMilli(played).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm")):"Not played yet",12));
            var actions=new JPanel(new GridLayout(1,3,6,0));actions.setOpaque(false);
            var launch=Look.button("Play",true);launch.addActionListener(ev->app.safe(()->{app.list.setSelectedValue(profile,true);app.runGame(profile,false);}));
            launch.getAccessibleContext().setAccessibleName("Play "+profile.name());actions.add(launch);
            var modsButton=Vesper.action("Mods",()->openProfile(profile),app);modsButton.getAccessibleContext().setAccessibleName("Mods in "+profile.name());actions.add(modsButton);
            var more=Vesper.button("More",false);more.setIcon(Look.icon("Down"));more.setHorizontalTextPosition(SwingConstants.LEFT);more.getAccessibleContext().setAccessibleName("More for "+profile.name());var menu=new JPopupMenu();
            for(var entry:new Object[][]{{"Customize icon and cover…",(Vesper.Action)()->{app.list.setSelectedValue(profile,true);app.customize();}},{"Duplicate",(Vesper.Action)()->app.duplicateProfile(profile)},
                {"Export as .mrpack…",(Vesper.Action)()->app.exportPack(profile)},{"Open folder",(Vesper.Action)()->Desktop.getDesktop().open(profile.game().toFile())},{"Delete…",(Vesper.Action)()->app.deleteProfile(profile)}}){
                var item=new JMenuItem((String)entry[0]);var run=(Vesper.Action)entry[1];item.addActionListener(ev->app.safe(()->{if(!app.busy)run.run();}));menu.add(item);}
            more.addActionListener(ev->menu.show(more,0,more.getHeight()));actions.add(more);
            tile.add(actions,BorderLayout.SOUTH);
            tile.putClientProperty("filter",(profile.name()+" "+profile.loader()+" "+profile.version()).toLowerCase(Locale.ROOT));rows.add(tile);
        }
        for(var d:app.damaged)rows.add(damagedTile(d,app));
        var results=gridHolder(rows,3,1020);results.add(rows,BorderLayout.NORTH);
        var empty=Vesper.label("No matching profiles.",14,false);empty.setVisible(false);results.add(empty);
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            void update(){String query=filter.getText().strip().toLowerCase(Locale.ROOT);int hits=0;for(var c:rows.getComponents())if(c instanceof JPanel row){
                boolean match=row.getClientProperty("filter").toString().contains(query);row.setVisible(match);if(match)hits++;
            }empty.setVisible(hits==0);rows.revalidate();rows.repaint();}
            public void insertUpdate(javax.swing.event.DocumentEvent e){update();}public void removeUpdate(javax.swing.event.DocumentEvent e){update();}public void changedUpdate(javax.swing.event.DocumentEvent e){update();}
        });library.add(Look.scroll(results));return library;
    }
    static JPanel gridHolder(JPanel grid,int columns,int breakpoint){
        var layout=(GridLayout)grid.getLayout();
        var holder=new PerformancePage.Fit(){
            @Override public Dimension getPreferredSize(){
                // Measure all rows before the viewport decides whether to scroll.
                int width=getParent() instanceof JViewport v?v.getWidth():getWidth();
                layout.setColumns(width<breakpoint?2:columns);
                return super.getPreferredSize();
            }
        };
        holder.setOpaque(false);
        return holder;
    }
    JPanel identity()throws Exception{
        boolean connected=Files.isRegularFile(app.accounts.vault());
        var panel=new SignaturePanel(theme,colour);panel.setBorder(new EmptyBorder(17,14,15,14));panel.add(Vesper.label("JAVA EDITION",12,true),BorderLayout.NORTH);
        var skin=app.accounts.portrait();if(connected&&Files.isRegularFile(skin))panel.add(new SkinPortrait(skin,colour));
        var info=sheet();info.add(Vesper.label(connected?app.accounts.display():"Java account",18,true),BorderLayout.NORTH);
        var button=Vesper.action(connected?"Switch account  ⌄":"Connect account",connected||!app.shelf.saved().isEmpty()?app::account:app::connectAccount,app);
        info.add(button,BorderLayout.SOUTH);panel.add(info,BorderLayout.SOUTH);return panel;
    }
    String accountCaption()throws Exception{
        if(!Files.isRegularFile(app.accounts.vault()))return "Minecraft account";
        if(app.accountsProfileReady())return "Java Edition";
        if(app.accounts.linked().containsKey("name"))return "Local Java profile  ·  direct launch pending";
        return "Microsoft connected  ·  Java profile pending";
    }
    SignaturePanel profileMark(Engine.Profile p,int scene){
        var mark=new SignaturePanel(scene,colour);Path icon=p.dir().resolve("profile-icon.jpg");if(Files.isRegularFile(icon))mark.cover=new ImageIcon(icon.toString()).getImage();mark.plainCover=true;return mark;
    }
    /** The last five results the in-game benchmark saved, newest first. */
    static List<String> benchmarks(Engine.Profile p){
        try{var lines=Files.readAllLines(p.game().resolve("vesper-benchmarks.csv"));var out=new ArrayList<String>();
            for(int i=lines.size()-1;i>=1&&out.size()<5;i--){var c=lines.get(i).split(",");if(c.length<6)continue;
                String mode=switch(c[5]){case "low-latency"->"ZGC";case "plain"->"Java defaults";case "balanced"->"Balanced";default->c[5];};
                String preset=c.length>6&&!c[6].isBlank()&&!c[6].equals("custom")?"   ·   "+c[6].replace('-',' '):"";
                out.add(c[0].replace('T',' ').substring(0,Math.min(16,c[0].length()))+"   "+c[1]+" FPS average   "+c[2]+" FPS 1% low   "+c[3]+" FPS 0.1% low   ·   "+mode+preset);}
            return out;}catch(Exception none){return List.of();}
    }
    JPanel content(Engine.Profile p){
        var body=sheet();var toolbar=new JPanel(new BorderLayout(12,0)){protected void paintComponent(Graphics raw){var g=Look.brush(raw);Look.surface(g,getWidth(),getHeight(),Look.surface);g.dispose();}};toolbar.setOpaque(false);toolbar.setBorder(new EmptyBorder(14,15,14,15));var profileBadge=profileMark(p,theme);profileBadge.setPreferredSize(new Dimension(46,46));toolbar.add(profileBadge,BorderLayout.WEST);
        toolbar.add(Vesper.label(p.loader()+"   /   Minecraft "+p.version(),14,true));var commands=Vesper.row();
        commands.add(Vesper.action("Customize",app::customize,app));commands.add(Vesper.action("Open folder",()->Desktop.getDesktop().open(p.game().toFile()),app));
        Path launchLog=Game.launchLog(p);
        if(Files.isRegularFile(launchLog))commands.add(Vesper.action("Launch log",()->Desktop.getDesktop().open(launchLog.toFile()),app));
        Path log=p.game().resolve("logs/latest.log");if(Files.isRegularFile(log))commands.add(Vesper.action("Game log",()->Desktop.getDesktop().open(log.toFile()),app));
        commands.add(Vesper.action("Play profile",()->app.runGame(p,false),app));toolbar.add(commands,BorderLayout.EAST);
        body.add(toolbar,BorderLayout.NORTH);body.add(app.tabs);return body;
    }
    JPanel themes(){
        var cards=new JPanel(new GridLayout(0,2,14,14));cards.setOpaque(false);
        for(int i:new int[]{0,1,2,3}){
            final int n=i;
            var card=sheet();var preview=new SignaturePanel(i,i==3?custom.colors[4]:accents[i]);
            preview.putClientProperty("themeSample",true);
            preview.setBorder(new EmptyBorder(14,16,14,16));
            if(i==3){
                preview.sample=custom;
                preview.setToolTipText("Drop a wallpaper here to customize Vesper");
                preview.setTransferHandler(ThemeEditor.drop(()->!app.busy,path->app.safe(()->{
                    var editor=new ThemeEditor(this);editor.picture(path);editor.setVisible(true);
                })));
            }
            else{
                var name=Vesper.label(lines[i],14,true);name.setForeground(accents[i]);
                preview.add(name,BorderLayout.NORTH);
            }
            card.add(preview);
            var bar=sheet();bar.add(Vesper.label(titles[i],18,true));
            var actions=Vesper.row();
            if(i==3){
                actions.add(Vesper.action("Customize…",()->new ThemeEditor(this).setVisible(true),app));
                var share=Vesper.action("Share ⌄",()->{},app);
                for(var l:share.getActionListeners())share.removeActionListener(l);
                share.addActionListener(ev->{
                    var menu=new JPopupMenu();
                    menu.add("Export theme…").addActionListener(x->app.safe(()->{
                        var fc=new JFileChooser();fc.setSelectedFile(new java.io.File("My theme."+ThemeShare.EXTENSION));
                        if(fc.showSaveDialog(app)!=JFileChooser.APPROVE_OPTION)return;
                        var target=fc.getSelectedFile().toPath();
                        if(!target.toString().endsWith("."+ThemeShare.EXTENSION))target=target.resolveSibling(target.getFileName()+"."+ThemeShare.EXTENSION);
                        ThemeShare.export(custom,target);app.status.setText("Theme exported to "+target.getFileName()+".");}));
                    menu.add("Import theme…").addActionListener(x->app.safe(()->{
                        var fc=new JFileChooser();fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Vesper themes","vespertheme"));
                        if(fc.showOpenDialog(app)!=JFileChooser.APPROVE_OPTION)return;
                        var t=ThemeShare.read(fc.getSelectedFile().toPath());t.save(app.e.base);custom=t;app.refresh();app.status.setText("Theme imported and applied.");}));
                    menu.show(share,0,share.getHeight());
                });
                actions.add(share);
            }else{
                final int from=i;
                actions.add(Vesper.action("Copy to Custom",()->{
                    if(JOptionPane.showConfirmDialog(app,"Replace your Custom theme colours with "+titles[from]+"'s, so you can edit them?","Copy theme",JOptionPane.OK_CANCEL_OPTION)!=0)return;
                    Look.palette(from,accents[from]);var t=ThemeShare.from(Look.base,accents[from]);t.image=custom.image;t.file=custom.file;
                    t.save(app.e.base);custom=t;app.refresh();app.status.setText("Copied "+titles[from]+" to Custom. Customize it from the Custom card.");
                },app));
            }
            var apply=Vesper.action(theme==i?"Selected":"Apply theme",()->{
                var prefs=Engine.launcherSettings(app.e.base);
                prefs.setProperty("studioTheme",titles[n]);Engine.saveLauncher(app.e.base,prefs);app.refresh();
            },app);apply.setEnabled(theme!=i);actions.add(apply);bar.add(actions,BorderLayout.EAST);
            card.add(bar,BorderLayout.SOUTH);cards.add(card);
        }
        return cards;
    }
    JPanel player(Engine.Profile p)throws Exception{
        var panel=sheet();var portrait=identity();portrait.setPreferredSize(new Dimension(320,320));
        var accountCard=sheet();accountCard.add(portrait);
        var changeSkin=Vesper.action("Change skin",()->Desktop.getDesktop().browse(java.net.URI.create("https://www.minecraft.net/en-us/msaprofile/mygames/editskin")),app);
        changeSkin.setToolTipText("Open Minecraft’s Java skin editor in your browser");
        accountCard.add(changeSkin,BorderLayout.SOUTH);panel.add(accountCard,BorderLayout.EAST);
        var left=HomePage.column();
        var accounts=HomePage.card("Microsoft accounts","Account settings",()->{app.accountSetup();app.refresh();},app);accounts.setAlignmentX(0);
        var list=HomePage.column();
        list.add(HomePage.muted(accountCaption(),13));list.add(HomePage.gap(10));
        boolean signed=Files.isRegularFile(app.accounts.vault());
        for(var saved:app.shelf.saved()){
            String name;try{name=saved.display();}catch(Exception ex){name="Saved account";}
            boolean current=saved.base.equals(app.accounts.base)&&signed;
            var row=new JPanel(new BorderLayout(12,0)){
                protected void paintComponent(Graphics raw){var g=Look.brush(raw);if(current){g.setColor(Look.mix(Look.base,Look.accent,.05f,2));g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);}
                    g.setColor(current?Look.mix(Look.line(),Look.accent,.35f,0):Look.line());g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);g.dispose();}
            };row.setOpaque(false);row.setBorder(new EmptyBorder(10,12,10,12));row.setAlignmentX(0);
            row.add(HomePage.avatar(name),BorderLayout.WEST);
            var who=new JPanel(new GridLayout(2,1));who.setOpaque(false);who.add(Vesper.label(name,14,true));
            var state=HomePage.muted(current?"Playing as this account":"Saved",12);if(current)state.setForeground(Look.accent);who.add(state);row.add(who);
            if(!current){var sw=Vesper.button("Switch",false);sw.getAccessibleContext().setAccessibleName("Switch to "+name);
                sw.addActionListener(ev->app.safe(()->{if(app.busy)return;app.shelf.activate(saved);app.accounts=saved;app.refresh();}));
                var east=new JPanel(new GridBagLayout());east.setOpaque(false);east.add(sw);row.add(east,BorderLayout.EAST);}
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));
            list.add(row);list.add(HomePage.gap(8));
        }
        var buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));buttons.setOpaque(false);buttons.setAlignmentX(0);
        var add=Look.button(signed?"+  Add account":"Sign in with Microsoft",!signed);add.addActionListener(ev->app.safe(app::addAccount));buttons.add(add);
        if(!signed&&!app.shelf.saved().isEmpty()){buttons.add(Box.createHorizontalStrut(8));buttons.add(Vesper.action("Reconnect",app::connectAccount,app));}
        list.add(HomePage.gap(4));list.add(buttons);
        accounts.body.add(list,BorderLayout.NORTH);
        left.add(accounts);left.add(HomePage.gap(14));
        var note=HomePage.card("Profile note",null,null,app);note.setAlignmentX(0);
        var story=new JTextArea(app.accountPrefs().getProperty("bio",""),5,30);story.setLineWrap(true);story.setWrapStyleWord(true);story.setMargin(new Insets(10,10,10,10));
        story.getAccessibleContext().setAccessibleName("Profile note");story.putClientProperty("JTextField.placeholderText","A few words about you, shown on your Vesper profile");
        note.body.add(new JScrollPane(story));
        var save=Vesper.action("Save note",()->{app.accountSetting("bio",story.getText().strip());app.status.setText("Note saved.");},app);
        var foot=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));foot.setOpaque(false);foot.add(save);note.body.add(foot,BorderLayout.SOUTH);
        left.add(note);
        var holder=new PerformancePage.Fit();holder.setOpaque(false);holder.add(left,BorderLayout.NORTH);
        panel.add(Look.scroll(holder));return panel;
    }
    JScrollPane performanceScroll;
    Engine.Profile performanceProfile;
    JComponent smoothness(Engine.Profile p)throws Exception{
        var display=HomePage.card("Smoothness",null,null,app);
        var sync=new JCheckBox("VSync · reduce screen tearing",FrameSettings.vsync(p));
        sync.setOpaque(false);
        sync.addActionListener(ev->app.safe(()->{
            if(app.editable(p))FrameSettings.vsync(p,sync.isSelected());
            sync.setSelected(FrameSettings.vsync(p));
        }));
        var choices=new JPanel(new GridLayout(0,1,0,4));choices.setOpaque(false);choices.add(sync);
        var raw=new JCheckBox("Raw mouse input",Boolean.parseBoolean(FrameSettings.option(p,"rawMouseInput","true")));
        raw.setOpaque(false);raw.setToolTipText("Try switching this off if opening or closing containers hitches when Minecraft releases or captures the mouse. This also changes in-game mouse handling.");
        raw.addActionListener(ev->app.safe(()->{if(app.editable(p))FrameSettings.setOption(p,"rawMouseInput",Boolean.toString(raw.isSelected()));
            raw.setSelected(Boolean.parseBoolean(FrameSettings.option(p,"rawMouseInput","true")));}));
        choices.add(raw);
        choices.add(Vesper.label("Menu background blur",12,true));
        var blur=new JSpinner(new SpinnerNumberModel(Math.clamp(Integer.parseInt(FrameSettings.option(p,"menuBackgroundBlurriness","5")),0,10),0,10,1));
        blur.setToolTipText("Set to 0 to skip the blur effect on menus that use it.");
        blur.addChangeListener(ev->app.safe(()->{if(app.editable(p))FrameSettings.setOption(p,"menuBackgroundBlurriness",blur.getValue().toString());}));
        var blurRow=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));blurRow.setOpaque(false);blur.setPreferredSize(new Dimension(90,30));blurRow.add(blur);choices.add(blurRow);
        boolean workaround=Files.exists(FrameSettings.menuBackup(p));
        raw.setEnabled(!workaround);blur.setEnabled(!workaround);
        var menuFix=new JCheckBox("Menu stutter workaround",workaround);menuFix.setOpaque(false);
        menuFix.setToolTipText("For hitches opening or closing inventories and containers. Turns off raw mouse input and menu blur for this profile. Disable to restore your settings.");
        menuFix.addActionListener(ev->{boolean enable=menuFix.isSelected();menuFix.setSelected(workaround);
            app.safe(()->{if(!app.editable(p))return;FrameSettings.menuWorkaround(p,enable);app.refresh();
                app.status.setText(enable?"Menu workaround enabled for the next launch.":"Previous mouse and menu settings restored.");});
        });
        choices.add(menuFix);
        var laptop=new JCheckBox("Laptop mode · lighter settings when unplugged",Battery.laptopMode);laptop.setOpaque(false);
        laptop.setToolTipText("When you launch on battery, caps FPS at 60, view distance at 8 and simulation distance at 6. Your own settings come back the next time you launch plugged in.");
        laptop.addActionListener(ev->app.safe(()->{var pr=Engine.launcherSettings(app.e.base);pr.setProperty("laptopMode",Boolean.toString(laptop.isSelected()));Engine.saveLauncher(app.e.base,pr);Battery.laptopMode=laptop.isSelected();
            if(laptop.isSelected())return;
            var failed=new ArrayList<String>();
            for(var each:app.e.profiles())try{Battery.restore(each);}catch(Exception ex){failed.add(each.name()+": "+Vesper.message(ex));}
            if(!failed.isEmpty())throw new java.io.IOException("Some video settings could not be restored.\n"+String.join("\n",failed));}));
        choices.add(laptop);
        if(Battery.discordRunning()){var hint=Vesper.label("<html>Discord is running. If you use its in-game overlay, turning it off in Discord's settings can smooth out frame times.</html>",12,false);hint.setForeground(Vesper.MUTED);choices.add(hint);}
        display.body.add(choices);
        return display;
    }
    static class Scene extends Look.Art {
        Scene(int scene,Color accent){super(scene,145,false);}
    }
}
