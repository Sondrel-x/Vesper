import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

final class Studio {
    final Sonder app;
    final JPanel canvas=new JPanel(new BorderLayout(0,14));
    final Map<String,JButton> nav=new LinkedHashMap<>();
    final String[] titles={"Tide","Solstice","Ion","Custom"};
    final Color[] accents={new Color(115,229,194),new Color(255,180,86),new Color(145,176,255)};
    final String[] lines={"Sea glass","Burnished amber","Electric blue"};
    CustomTheme custom;
    int theme,settingsIndex;
    Color colour=accents[0];
    final PlayHistory history=new PlayHistory();
    String page="Play";
    JPanel browser;
    JScrollPane settings;
    Studio(Sonder app){this.app=app;canvas.setOpaque(false);}
    void load(Properties prefs){theme=Math.max(0,List.of(titles).indexOf(prefs.getProperty("studioTheme",titles[0])));if(custom==null||theme==3)custom=CustomTheme.load(app.e.base,prefs,custom);
        CustomTheme.active=theme==3?custom:null;
        colour=theme==3?custom.colors[4]:accents[theme];}
    JPanel navigation(){
        var holder=sheet();var rail=new JPanel(new GridLayout(1,0,3,0));rail.setOpaque(false);
        var names=Map.of("Play","Home","Profiles","Profiles","Add-ons","Content","Player","Account","Performance","Performance","Themes","Themes","Settings","Settings","Wardrobe","Wardrobe");
        for(String tab:List.of("Play","Profiles","Add-ons","Player","Performance","Themes","Wardrobe","Settings")){
            var button=Sonder.action(names.get(tab),()->{page=tab;if(tab.equals("Add-ons"))app.activeTab=0;app.refresh();},app);
            button.putClientProperty("navigation",true);button.setIconTextGap(9);
            button.setBorder(new EmptyBorder(13,2,13,2));button.setHorizontalAlignment(SwingConstants.CENTER);nav.put(tab,button);rail.add(button);
        }
        holder.add(rail);return holder;
    }
    void openProfile(Engine.Profile profile)throws Exception{
        page="Add-ons";app.activeTab=0;
        if(profile.equals(app.profile()))app.refresh();else app.list.setSelectedValue(profile,true);
    }
    JPanel sheet(){var p=new JPanel(new BorderLayout(12,12));p.setOpaque(false);return p;}
    JPanel card(){var p=Look.card(new BorderLayout(8,8));p.setBorder(new EmptyBorder(15,18,15,18));p.setBackground(app.side.tint(14));return p;}
    void show(Engine.Profile p)throws Exception{
        boolean browsing=page.equals("Browse");if(!browsing)browser=null;canvas.removeAll();nav.forEach((n,b)->{b.putClientProperty("selected",(n.equals(page)||(browsing&&n.equals("Add-ons"))));b.setBackground(app.side.tint((n.equals(page)||(browsing&&n.equals("Add-ons")))?23:9));b.setForeground((n.equals(page)||(browsing&&n.equals("Add-ons")))?Color.WHITE:Sonder.MUTED);});
        if(!browsing){
            var header=sheet();header.add(Sonder.label(switch(page){case "Play"->"Play";case "Profiles"->"Your library";case "Add-ons"->p.name();case "Player"->"Java account";case "Themes"->"Appearance";default->page;},31,true));
            var switcher=Sonder.action(p.name()+"  ▾",()->{
                var menu=new JPopupMenu();
                for(int i=0;i<app.model.size();i++){var pr=app.model.get(i);var entry=menu.add(pr.name());entry.addActionListener(ev->app.safe(()->openProfile(pr)));}
                var origin=(Component)((BorderLayout)header.getLayout()).getLayoutComponent(BorderLayout.EAST);menu.show(origin,0,origin.getHeight());
            },app);
            if(page.equals("Add-ons")){var crumb=Sonder.action("‹  Profiles",()->{page="Profiles";app.refresh();},app);header.add(crumb,BorderLayout.WEST);}
            if(page.equals("Play")||page.equals("Profiles")){var buttons=Sonder.row();buttons.add(Sonder.action("Import modpack",app::importPack,app));buttons.add(Sonder.action("+  New profile",app::create,app));header.add(buttons,BorderLayout.EAST);}else header.add(switcher,BorderLayout.EAST);canvas.add(header,BorderLayout.NORTH);
        }
        switch(page){
            case "Profiles" -> canvas.add(library());
            case "Browse" -> canvas.add(browser);
            case "Play" -> canvas.add(play(p));
            case "Themes" -> canvas.add(themes());
            case "Wardrobe" -> canvas.add(LauncherWardrobe.page(app,p));
            case "Player" -> canvas.add(player(p));
            case "Add-ons" -> canvas.add(content(p));
            case "Performance" -> canvas.add(performance(p));
            case "Settings" -> canvas.add(settings);
        }
        app.getRootPane().setDefaultButton(page.equals("Play")?app.play:null);
        canvas.revalidate();canvas.repaint();
    }
    void showEmpty(){
        page="Profiles";
        canvas.removeAll();
        canvas.add(Sonder.label("Your library is empty",28,true),BorderLayout.NORTH);
        var actions=Sonder.row();
        actions.add(Sonder.action("Create profile",app::create,app));
        actions.add(Sonder.action("Import modpack",app::importPack,app));
        actions.add(app.discordToggle());
        canvas.add(actions);
        app.getRootPane().setDefaultButton(null);
        canvas.revalidate();
        canvas.repaint();
    }
    JPanel play(Engine.Profile p)throws Exception{
        var body=sheet();
        var tools=Sonder.row();var version=new JComboBox<>(Engine.VERSIONS);var loader=new JComboBox<>(new String[]{"Fabric","Vanilla"});
        version.setSelectedItem(p.version());loader.setSelectedItem(p.loader());tools.add(Sonder.label("Version",13,true));tools.add(version);tools.add(Sonder.label("Loader",13,true));tools.add(loader);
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
        var intro=sheet();var tag=Sonder.label("ACTIVE PROFILE",12,true);if(theme==3)tag.setForeground(custom.colors[5]);intro.add(tag,BorderLayout.NORTH);
        intro.add(Sonder.label(app.cover.title,29,true));var meta=Sonder.label(Content.list(app.e,p,false).stream().filter(Content.Item::on).count()+" enabled mods    /    "+Content.list(app.e,p,true).stream().filter(Content.Item::on).count()+" active packs    /    "+app.personal(p).getProperty("ram","4")+" GB RAM",13,false);
        var summary=sheet();String story=app.personal(p).getProperty("story","").strip();if(!story.isEmpty())summary.add(Sonder.label(story,13,false),BorderLayout.NORTH);summary.add(meta);intro.add(summary,BorderLayout.SOUTH);hero.add(intro,BorderLayout.NORTH);
        var launch=sheet();launch.add(tools,BorderLayout.NORTH);var actions=Sonder.row();app.play.setText("Launch Minecraft");app.play.setIcon(Look.icon("Play"));actions.add(app.play);var playActions=sheet();playActions.add(actions,BorderLayout.WEST);app.official.setText("Official launcher");playActions.add(app.official,BorderLayout.EAST);launch.add(playActions,BorderLayout.SOUTH);hero.add(launch,BorderLayout.SOUTH);
        var center=sheet();var recent=history.latest(Collections.list(app.model.elements()));var area=sheet();area.add(Sonder.label("Last played",21,true),BorderLayout.NORTH);
        var last=card();
        if(recent==null){
            last.add(Sonder.label("Your first played profile will appear here.",14,false));
            last.add(Sonder.action("Browse profiles",()->{page="Profiles";app.refresh();},app),BorderLayout.EAST);
        }else{
            var pr=recent.profile();var mark=profileMark(pr,theme);mark.setPreferredSize(new Dimension(56,54));last.add(mark,BorderLayout.WEST);
            var info=sheet();info.add(Sonder.label(pr.name(),18,true));
            var date=java.time.Instant.ofEpochMilli(recent.time()).atZone(java.time.ZoneId.systemDefault());
            info.add(Sonder.label(pr.loader()+"  ·  "+pr.version()+"  ·  "+date.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm")),12,false),BorderLayout.SOUTH);last.add(info);
            var buttons=Sonder.row();buttons.add(Sonder.action("Open",()->openProfile(pr),app));buttons.add(Sonder.action("Play again",()->{app.list.setSelectedValue(pr,true);app.runGame(pr,false);},app));last.add(buttons,BorderLayout.EAST);
        }
        var wrap=sheet();wrap.add(last,BorderLayout.NORTH);area.add(wrap);
        var spotlight=identity();
        var top=new JPanel(new BorderLayout(16,0));top.setOpaque(false);
        spotlight.setPreferredSize(new Dimension(260,310));top.add(hero);top.add(spotlight,BorderLayout.EAST);top.setPreferredSize(new Dimension(600,310));
        body.add(top,BorderLayout.NORTH);
        center.add(area,BorderLayout.NORTH);
        var shortcuts=Sonder.row();
        shortcuts.add(Sonder.action("Manage profiles",()->{page="Profiles";app.refresh();},app));
        shortcuts.add(Sonder.action("Browse Modrinth",()->{if(app.editable(p))new Catalog(app.e,p,false).open(app);},app));
        shortcuts.add(Sonder.action("Frame settings",()->{page="Performance";app.refresh();},app));
        center.add(shortcuts,BorderLayout.SOUTH);body.add(center);return body;
    }
    JPanel library(){
        var library=sheet();var filter=new JTextField();filter.putClientProperty("JTextField.placeholderText","Find a profile by name, version, or loader");filter.getAccessibleContext().setAccessibleName("Find profile");
        library.add(filter,BorderLayout.NORTH);
        var rows=new JPanel(new GridLayout(0,3,12,12));rows.setOpaque(false);
        for(int i=0;i<app.model.size();i++){
            var profile=app.model.get(i);
            var tile=profileMark(profile,theme==3?3:i%3);tile.setPreferredSize(new Dimension(210,156));
            var open=Sonder.action(profile.name(),()->openProfile(profile),app);
            open.setFont(new Font("Dialog",Font.BOLD,21));open.setToolTipText("Open mods and resource packs");
            open.setHorizontalAlignment(SwingConstants.LEFT);
            tile.setBorder(new EmptyBorder(14,14,14,14));
            tile.add(Sonder.label(profile.loader()+"  /  "+profile.version(),12,true),BorderLayout.NORTH);
            tile.add(open,BorderLayout.CENTER);
            var actions=new JPanel(new GridLayout(1,2,5,0));actions.setOpaque(false);
            actions.add(Sonder.action("Launch game",()->{app.list.setSelectedValue(profile,true);app.runGame(profile,false);},app));
            actions.add(Sonder.action("Delete profile",()->app.deleteProfile(profile),app));
            tile.add(actions,BorderLayout.SOUTH);
            tile.putClientProperty("filter",(profile.name()+" "+profile.loader()+" "+profile.version()).toLowerCase(Locale.ROOT));rows.add(tile);
        }
        var results=sheet();results.add(rows,BorderLayout.NORTH);
        var empty=Sonder.label("No matching profiles.",14,false);empty.setVisible(false);results.add(empty);
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            void update(){String query=filter.getText().strip().toLowerCase(Locale.ROOT);int hits=0;for(var c:rows.getComponents())if(c instanceof JPanel row){
                boolean match=row.getClientProperty("filter").toString().contains(query);row.setVisible(match);if(match)hits++;
            }empty.setVisible(hits==0);rows.revalidate();rows.repaint();}
            public void insertUpdate(javax.swing.event.DocumentEvent e){update();}public void removeUpdate(javax.swing.event.DocumentEvent e){update();}public void changedUpdate(javax.swing.event.DocumentEvent e){update();}
        });library.add(Look.scroll(results));return library;
    }
    JPanel identity()throws Exception{
        boolean connected=Files.isRegularFile(app.accounts.vault());
        var panel=new SignaturePanel(theme,colour);panel.setBorder(new EmptyBorder(17,14,15,14));panel.add(Sonder.label("JAVA EDITION",12,true),BorderLayout.NORTH);
        var skin=app.accounts.portrait();if(connected&&Files.isRegularFile(skin))panel.add(new SkinPortrait(skin,colour));
        var info=sheet();info.add(Sonder.label(connected?app.accounts.display():"Java account",18,true),BorderLayout.NORTH);
        var button=Sonder.action(connected?"Switch account  ▾":"Connect account",connected||!app.shelf.saved().isEmpty()?app::account:app::connectAccount,app);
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
    JPanel content(Engine.Profile p){
        var body=sheet();var toolbar=new SignaturePanel(theme,colour);if(app.cover.image!=app.cover.art)toolbar.cover=app.cover.image;toolbar.setBorder(new EmptyBorder(14,15,14,15));var profileBadge=profileMark(p,theme);profileBadge.setPreferredSize(new Dimension(46,46));toolbar.add(profileBadge,BorderLayout.WEST);
        toolbar.add(Sonder.label(p.loader()+"   /   Minecraft "+p.version(),14,true));var commands=Sonder.row();
        commands.add(Sonder.action("Customize",app::customize,app));commands.add(Sonder.action("Open folder",()->Desktop.getDesktop().open(p.game().toFile()),app));
        Path launchLog=Game.launchLog(p);
        if(Files.isRegularFile(launchLog))commands.add(Sonder.action("Launch log",()->Desktop.getDesktop().open(launchLog.toFile()),app));
        Path log=p.game().resolve("logs/latest.log");if(Files.isRegularFile(log))commands.add(Sonder.action("Game log",()->Desktop.getDesktop().open(log.toFile()),app));
        commands.add(Sonder.action("Play profile",()->app.runGame(p,false),app));toolbar.add(commands,BorderLayout.EAST);
        body.add(toolbar,BorderLayout.NORTH);body.add(app.tabs);return body;
    }
    JPanel themes(){
        var cards=new JPanel(new GridLayout(2,2,14,14));cards.setOpaque(false);
        for(int i=0;i<titles.length;i++){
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
                var name=Sonder.label(lines[i],14,true);name.setForeground(accents[i]);
                preview.add(name,BorderLayout.NORTH);
            }
            card.add(preview);
            var bar=sheet();bar.add(Sonder.label(titles[i],18,true));
            var actions=Sonder.row();
            if(i==3)actions.add(Sonder.action("Customize…",()->new ThemeEditor(this).setVisible(true),app));
            var apply=Sonder.action(theme==i?"Selected":"Apply theme",()->{
                var file=app.e.base.resolve("launcher.properties");var prefs=Engine.read(file);
                prefs.setProperty("studioTheme",titles[n]);Engine.save(file,prefs);app.refresh();
            },app);apply.setEnabled(theme!=i);actions.add(apply);bar.add(actions,BorderLayout.EAST);
            card.add(bar,BorderLayout.SOUTH);cards.add(card);
        }
        return cards;
    }
    JPanel player(Engine.Profile p)throws Exception{
        var panel=sheet();var portrait=identity();portrait.setPreferredSize(new Dimension(320,320));
        var accountCard=sheet();accountCard.add(portrait);
        var changeSkin=Sonder.action("Change skin",()->Desktop.getDesktop().browse(java.net.URI.create("https://www.minecraft.net/en-us/msaprofile/mygames/editskin")),app);
        changeSkin.setToolTipText("Open Minecraft’s Java skin editor in your browser");
        accountCard.add(changeSkin,BorderLayout.SOUTH);panel.add(accountCard,BorderLayout.EAST);
        var editor=card();editor.add(Sonder.label(accountCaption(),17,true),BorderLayout.NORTH);
        var story=new JTextArea(app.accountPrefs().getProperty("bio",""));story.setLineWrap(true);story.setWrapStyleWord(true);story.setMargin(new Insets(12,12,12,12));story.getAccessibleContext().setAccessibleName("Your story");story.putClientProperty("JTextField.placeholderText","Your story");
        var content=sheet();content.add(Sonder.label("Your story",14,true),BorderLayout.NORTH);content.add(Look.scroll(story));editor.add(content);
        editor.add(Sonder.action("Save story",()->{app.accountSetting("bio",story.getText().strip());app.status.setText("Story saved.");},app),BorderLayout.SOUTH);panel.add(editor);return panel;
    }
    JScrollPane performanceScroll;
    Engine.Profile performanceProfile;
    JComponent performance(Engine.Profile p)throws Exception{
        int position=p.equals(performanceProfile)&&performanceScroll!=null?performanceScroll.getVerticalScrollBar().getValue():0;
        var top=sheet();var buttons=Sonder.row();
        if(p.loader().equals("Fabric"))buttons.add(Sonder.action("Choose performance mods…",()->PerformanceChoices.open(app,p),app));
        if(!p.kind().equals("Custom"))buttons.add(Sonder.action("Preset options",app::options,app));
        top.add(buttons,BorderLayout.NORTH);
        top.add(Sonder.label(p.loader()+" "+p.version()+(p.hud()?"   ·   Vesper 2.1 performance mods":"   ·   Select Fabric 1.21.11 for the new performance mods"),14,true));
        var extra=new JPanel(new GridLayout(0,3,8,8));extra.setOpaque(false);
        if(p.hud()){
            boolean restore=Files.isDirectory(RenderCompatibility.backup(p));
            var tuning=Sonder.row();
            tuning.add(Sonder.action(restore?"Restore rendering settings":"Tune rendering",()->{
                if(!app.editable(p))return;
                String prompt=restore?"Restore the original FPSFlow and Exordium settings? Later edits to those files will be lost.":
                    "Use Gnetum instead of Exordium for HUD caching when both are installed.\nLet dedicated mods handle overlapping FPSFlow features.\nOriginal settings will be backed up for this profile.";
                if(JOptionPane.showConfirmDialog(app,prompt,"Rendering · "+p.name(),JOptionPane.OK_CANCEL_OPTION)!=0)return;
                app.work("Updating rendering settings…",progress->{
                    if(restore)RenderCompatibility.restore(p);else RenderCompatibility.tune(p);
                    return restore?"Original rendering settings restored.":"Rendering tuned. Launch to apply.";
                });
            },app));
            tuning.add(Sonder.label("Optis 1.0.0 is repaired automatically on launch.",12,false));
            top.add(tuning,BorderLayout.SOUTH);
            var installed=PerformanceChoices.installed(app.e,p);
            var enabled=installed.entrySet().stream().filter(x->PerformanceChoices.added(x.getKey())&&x.getValue().on()).toList();
            if(!enabled.isEmpty())buttons.add(Sonder.action("Disable 2.1 additions",()->{
                if(!app.editable(p))return;
                String names=enabled.stream().map(x->PerformanceChoices.names.get(x.getKey().slug())).collect(java.util.stream.Collectors.joining(", "));
                if(JOptionPane.showConfirmDialog(app,"Disable these mods for "+p.name()+"?\n"+names+"\nYou can enable them again individually.",
                        "Test startup",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                try{for(var entry:enabled)Content.change(p,entry.getValue(),false,false);}
                finally{app.refresh();}
                app.status.setText("Disabled "+enabled.size()+" mods for "+p.name()+". Try launching again.");
            },app));
            for(boolean experimental:new boolean[]{false,true})for(var m:app.e.catalog){
                if(!PerformanceChoices.tips.containsKey(m.slug())||PerformanceChoices.experimental(m)!=experimental)continue;
                var item=installed.get(m);var c=card();
                var title=Sonder.label(experimental?"EXPERIMENTAL":"PERFORMANCE",11,true);
                title.setForeground(experimental?new Color(255,185,105):colour);c.add(title,BorderLayout.NORTH);
                var label=Sonder.label(PerformanceChoices.names.get(m.slug()),17,true);
                label.setToolTipText(PerformanceChoices.tips.get(m.slug()));c.add(label);
                var action=Sonder.action(item==null?"Install":item.on()?"Disable":"Enable",()->{
                    if(!app.editable(p))return;
                    if(item==null)PerformanceChoices.install(app,p,List.of(m));
                    else if(item.on()||PerformanceWarnings.confirmAdd(app.e,p,List.of(m))){Content.change(p,item,!item.on(),false);app.refresh();}
                },app);
                action.setToolTipText(PerformanceChoices.tips.get(m.slug()));c.add(action,BorderLayout.SOUTH);extra.add(c);
            }
        }
        var grid=new JPanel(new GridLayout(0,3,8,8));grid.setOpaque(false);var items=Content.list(app.e,p,false);
        var names=Map.of("sodium","Terrain rendering","lithium","Game logic","ferrite-core","Memory use","entityculling","Entity visibility","immediatelyfast","Immediate rendering","dynamic-fps","Background frame rate","krypton","Network processing","c2me-fabric","Chunk loading","moreculling","Block-face rendering");
        for(var m:app.e.catalog){if(!names.containsKey(m.slug()))continue;var item=items.stream().filter(x->x.name().equals(m.file())).findFirst().orElse(null);if(item==null){
                if(!p.kind().equals("Custom")&&m.group().equals("krypton")){
                    var c=card();c.add(Sonder.label("NETWORK PROCESSING",11,true),BorderLayout.NORTH);c.add(Sonder.label("Krypton",19,true));
                    var enable=Sonder.action("Enable Krypton",()->{if(!app.editable(p))return;var extras=app.e.extras(p);extras.add("krypton");app.e.extras(p,extras);Content.imported(p,"mods",m.file());app.refresh();},app);c.add(enable,BorderLayout.SOUTH);grid.add(c);
                }continue;
            }
            var c=card();var category=Sonder.label(names.get(m.slug()).toUpperCase(Locale.ROOT),11,true);category.setForeground(colour);c.add(category,BorderLayout.NORTH);c.add(ContentArt.tile(p,item,"mr/"+m.id(),colour),BorderLayout.WEST);c.add(Sonder.label(Sonder.displayMod(m.file()),19,true));var check=new JCheckBox("Enabled",item.on());check.setOpaque(false);
            check.addActionListener(a->{check.setSelected(item.on());app.safe(()->{if(app.editable(p)){Content.change(p,item,!item.on(),false);app.refresh();}});});c.add(check,BorderLayout.SOUTH);grid.add(c);}
        var display=card();display.add(Sonder.label("Display",17,true),BorderLayout.WEST);
        var sync=new JCheckBox("VSync · reduce screen tearing",FrameSettings.vsync(p));
        sync.setOpaque(false);
        sync.addActionListener(ev->app.safe(()->{
            if(app.editable(p))FrameSettings.vsync(p,sync.isSelected());
            sync.setSelected(FrameSettings.vsync(p));
        }));
        var choices=new JPanel(new GridLayout(0,1));choices.setOpaque(false);choices.add(sync);
        var raw=new JCheckBox("Raw mouse input",Boolean.parseBoolean(FrameSettings.option(p,"rawMouseInput","true")));
        raw.setOpaque(false);raw.setToolTipText("Try switching this off if opening or closing containers hitches when Minecraft releases or captures the mouse. This also changes in-game mouse handling.");
        raw.addActionListener(ev->app.safe(()->{if(app.editable(p))FrameSettings.setOption(p,"rawMouseInput",Boolean.toString(raw.isSelected()));
            raw.setSelected(Boolean.parseBoolean(FrameSettings.option(p,"rawMouseInput","true")));}));
        choices.add(raw);
        choices.add(Sonder.label("Menu background blur",12,true));
        var blur=new JSpinner(new SpinnerNumberModel(Math.clamp(Integer.parseInt(FrameSettings.option(p,"menuBackgroundBlurriness","5")),0,10),0,10,1));
        blur.setToolTipText("Set to 0 to skip the blur effect on menus that use it.");
        blur.addChangeListener(ev->app.safe(()->{if(app.editable(p))FrameSettings.setOption(p,"menuBackgroundBlurriness",blur.getValue().toString());}));
        choices.add(blur);
        boolean workaround=Files.exists(FrameSettings.menuBackup(p));
        raw.setEnabled(!workaround);blur.setEnabled(!workaround);
        var menuFix=new JCheckBox("Menu stutter workaround",workaround);menuFix.setOpaque(false);
        menuFix.setToolTipText("For hitches opening or closing inventories and containers. Turns off raw mouse input and menu blur for this profile. Disable to restore your settings.");
        menuFix.addActionListener(ev->{boolean enable=menuFix.isSelected();menuFix.setSelected(workaround);
            app.safe(()->{if(!app.editable(p))return;FrameSettings.menuWorkaround(p,enable);app.refresh();
                app.status.setText(enable?"Menu workaround enabled for the next launch.":"Previous mouse and menu settings restored.");});
        });
        choices.add(menuFix);display.add(choices);
        var panel=sheet();panel.add(display,BorderLayout.NORTH);if(grid.getComponentCount()>0)panel.add(grid,BorderLayout.CENTER);else if(!p.hud())panel.add(Sonder.label("No performance mods are selected in this profile.",15,false),BorderLayout.CENTER);
        var content=sheet();if(p.hud())content.add(extra,BorderLayout.NORTH);content.add(panel);
        var view=Look.scroll(content);performanceScroll=view;performanceProfile=p;
        var pagePanel=sheet();pagePanel.add(top,BorderLayout.NORTH);pagePanel.add(view);
        SwingUtilities.invokeLater(()->view.getVerticalScrollBar().setValue(position));
        return pagePanel;
    }
    static class Scene extends Look.Art {
        Scene(int scene,Color accent){super(scene,145,false);}
    }
}
