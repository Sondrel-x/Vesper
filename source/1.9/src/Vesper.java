import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.util.*;
import java.util.List;

public final class Vesper extends JFrame {
    private final RepairGuard repairs = new RepairGuard();
    static final Color BG=new Color(14,26,30), INK=new Color(236,244,242), MUTED=new Color(150,170,172), PURPLE=new Color(115,229,194);
    final Engine e;
    final Studio studio=new Studio(this);
    final DefaultListModel<Engine.Profile> model=new DefaultListModel<>();
    final JList<Engine.Profile> list=new JList<>(model);
    /** Never in the model, so no page, shortcut or command line can launch or change them. */
    final List<Engine.Damaged> damaged;
    final JLabel title=label("",29,true), subtitle=label("",14,false),status=label("Ready",12,false);
    final JPanel contents=new JPanel(); final JButton play=button("Launch Minecraft",true),settings=button("Profile options",false);
    boolean busy;
    final JTabbedPane tabs=new JTabbedPane();
    final Neighborhood side=new Neighborhood();
    final JLabel accountState=label("",12,false);
    final JButton official=button("Play via Minecraft Launcher",false);
    final Landscape cover=new Landscape();
    JPanel mast;
    volatile Accounts accounts;
    final AccountShelf shelf;
    final Map<Path,Process> running=new HashMap<>();
    final String discordId;
    boolean shareOnDiscord;
    JCheckBox discordToggle(){
        var toggle=new JCheckBox("Show Vesper on Discord while playing",shareOnDiscord);
        toggle.setEnabled(!discordId.isEmpty());
        toggle.setToolTipText(discordId.isEmpty()?"Discord activity is awaiting the Vesper Application ID.":"Shows Minecraft Java Edition and the Vesper GitHub link for all profiles.");
        toggle.addActionListener(event->safe(()->{
            try{
                var prefs=Engine.launcherSettings(e.base);
                prefs.setProperty("discordPresence",Boolean.toString(toggle.isSelected()));
                Engine.saveLauncher(e.base,prefs);
                shareOnDiscord=toggle.isSelected();
                if(shareOnDiscord) Thread.startVirtualThread(()->{
                    try { GamePresence.resume(e.base); } catch(Exception ex){SwingUtilities.invokeLater(()->status.setText("Discord activity: "+message(ex)));}
                });

            }finally{toggle.setSelected(shareOnDiscord);}
        }));
        return toggle;
    }
    int activeTab;
    static String message(Throwable ex){while(ex.getCause()!=null&&(ex instanceof java.util.concurrent.ExecutionException||ex instanceof java.util.concurrent.CompletionException))ex=ex.getCause();if(ex instanceof FileSystemException err&&err.getFile()!=null){
            String file=Path.of(err.getFile()).getFileName().toString();
            if(ModFiles.locked(err))return ModFiles.stillRunning(file);
            return "Vesper could not access "+file+". "+Objects.toString(err.getReason(),"Check file permissions.");
        }
        return ProfileUpgrade.display(ex.getMessage()==null?ex.toString():ex.getMessage());}
    static JButton action(String name,Action a,Vesper owner){var b=button(name,false);b.addActionListener(v->owner.safe(()->{if(!owner.busy)a.run();}));return b;}
    /** Dialogs, menus and form controls follow the launcher theme: one hue, flat fills, accent for the main action. */
    static void themeDialogs(Color accent){
        Color base=Look.base,card=Look.surface,line=Look.line();
        for(String key:List.of("OptionPane.background","Panel.background","RootPane.background","Viewport.background","ScrollPane.background","List.background","Table.background","Tree.background","FileChooser.background"))UIManager.put(key,base);
        for(String key:List.of("ComboBox.background","Spinner.background","TextField.background","TextArea.background","PasswordField.background","FormattedTextField.background","EditorPane.background","PopupMenu.background","MenuItem.background","ToolTip.background"))UIManager.put(key,card);
        for(String key:List.of("Component.borderColor","Button.borderColor","PopupMenu.borderColor","Separator.foreground","ScrollBar.thumb","TitlePane.borderColor"))UIManager.put(key,line);
        UIManager.put("Button.background",card);UIManager.put("Button.foreground",INK);UIManager.put("Button.hoverBackground",Look.mix(card,Color.WHITE,.06f,0));UIManager.put("Button.pressedBackground",Look.mix(card,Color.WHITE,.10f,0));
        UIManager.put("Button.hoverBorderColor",Look.mix(line,accent,.45f,0));
        // Button.default.* is left to FlatLaf: it caches part of those colours per look and feel,
        // so changing them here could pair dark text with a dark fill (a blank-looking button).
        UIManager.put("Component.focusColor",accent);UIManager.put("Component.focusedBorderColor",Look.mix(line,accent,.6f,0));UIManager.put("Component.accentColor",accent);
        UIManager.put("CheckBox.icon.selectedBackground",accent);UIManager.put("CheckBox.icon.selectedBorderColor",accent);UIManager.put("CheckBox.icon.checkmarkColor",Look.on(accent));
        UIManager.put("CheckBox.icon.background",card);UIManager.put("CheckBox.icon.borderColor",Look.mix(line,Color.WHITE,.12f,0));
        UIManager.put("RadioButton.icon.selectedBackground",accent);UIManager.put("RadioButton.icon.centerDiameter",6);
        UIManager.put("MenuItem.selectionBackground",Look.mix(card,accent,.22f,0));UIManager.put("ComboBox.selectionBackground",Look.mix(card,accent,.22f,0));UIManager.put("List.selectionBackground",Look.mix(card,accent,.22f,0));
        UIManager.put("TitlePane.background",base);UIManager.put("TitlePane.inactiveBackground",base);UIManager.put("TitlePane.foreground",INK);
        UIManager.put("Slider.thumbColor",accent);UIManager.put("Slider.trackValueColor",accent);UIManager.put("Slider.trackColor",line);UIManager.put("ProgressBar.foreground",accent);UIManager.put("ProgressBar.background",card);
        UIManager.put("Button.arc",12);UIManager.put("Component.arc",12);UIManager.put("TextComponent.arc",12);UIManager.put("CheckBox.arc",5);
        UIManager.put("Label.disabledForeground",MUTED);
    }
    Properties personal(Engine.Profile p)throws IOException{return Engine.personalSettings(p);}
    void personal(Engine.Profile p,Properties v)throws IOException{Engine.personalSettings(p,v);}
    /** Why the launcher runs on default settings, or null. A damaged or locked launcher.properties never stops the launcher. */
    private String settingsNotice;
    private Properties startSettings(){
        Path file=Engine.launcherFile(e.base);
        try{return Engine.read(file);}
        catch(Engine.DamagedFile ex){
            String kept;
            try{kept="The damaged file is kept as "+Engine.keepDamaged(file).getFileName()+" in "+e.base+".";}
            catch(IOException full){kept="It could not be copied, so Vesper leaves it alone and cannot save launcher settings until you repair or move it: "+file;}
            settingsNotice="launcher.properties is damaged. Vesper opened with its default settings; your profiles are not affected. "+kept;
        }catch(IOException ex){
            settingsNotice="launcher.properties could not be opened. Vesper opened with its default settings and left the file as it is. Close the program that is using it, then restart Vesper.";
        }
        return Engine.launcherDefaults();
    }
    String settingsNotice(){return settingsNotice;}
    /** The status line for profiles that are listed but cannot be used. */
    private static String unusable(List<Engine.Damaged> all){
        if(all.size()==1)return all.getFirst().name()+" "+all.getFirst().problem()+". See Profiles.";
        long locked=all.stream().filter(Engine.Damaged::locked).count();
        return all.size()+(locked==0?" profiles are damaged and cannot be launched":locked==all.size()?" profiles could not be opened":" profiles are damaged or could not be opened")+". See Profiles.";
    }

    interface Action{void run()throws Exception;}
    static JLabel label(String t,int size,boolean bold){var l=new JLabel(t);l.setFont(Look.font(size,bold));l.setForeground(bold?INK:MUTED);return l;}
    static JButton button(String text,boolean solid){return Look.button(text,solid);}
    static JPanel row(){var p=new JPanel(new FlowLayout(FlowLayout.LEFT,8,5));p.setOpaque(false);return p;}
    void safe(Action a){try{a.run();}catch(Exception ex){JOptionPane.showMessageDialog(this,message(ex),"Vesper Client",JOptionPane.ERROR_MESSAGE);}}
    Vesper(Engine engine)throws Exception{
        super("Vesper "+ReleaseUpdates.LABEL);e=engine;discordId=DiscordPresence.applicationId();shelf=new AccountShelf(e.base);accounts=shelf.current();
        setIconImage(new ImageIcon(getClass().getResource("/vesper.png")).getImage());setDefaultCloseOperation(EXIT_ON_CLOSE);setMinimumSize(new Dimension(870,680));
        var body=new CustomTheme.Background();setContentPane(body);play.putClientProperty("launch",true);
        mast=new JPanel(new BorderLayout(12,0));
        mast.setBorder(new EmptyBorder(9,20,9,20));
        var brand=label("VESPER",20,true);brand.setIcon(new ImageIcon(getIconImage().getScaledInstance(34,34,Image.SCALE_SMOOTH)));brand.setIconTextGap(10);
        brand.setForeground(INK);mast.setBackground(Look.base);
        mast.setBorder(new EmptyBorder(8,17,8,12));mast.add(brand,BorderLayout.WEST);
        mast.putClientProperty("mast",true);mast.add(studio.navigation(),BorderLayout.CENTER);body.add(mast,BorderLayout.NORTH);
        var main=new JPanel(new BorderLayout(0,10));main.setOpaque(false);main.setBorder(new EmptyBorder(20,24,10,24));body.add(main);
        main.add(studio.canvas);tabs.addChangeListener(ev->{if(tabs.getSelectedIndex()>=0)activeTab=tabs.getSelectedIndex();});
        var foot=new JPanel(new BorderLayout(10,0));foot.setOpaque(false);foot.add(status);foot.add(accountState,BorderLayout.EAST);main.add(foot,BorderLayout.SOUTH);
        list.addListSelectionListener(a->{if(!a.getValueIsAdjusting())safe(this::refresh);});settings.addActionListener(a->safe(this::options));

        var found=e.library();if(found.profiles().isEmpty()&&found.damaged().isEmpty()&&!Files.isDirectory(e.deletedProfiles())){e.create("Velocity","FPS Boost");e.create("Horizon","FPS + QoL");e.create("Workshop","Custom");found=e.library();}
        damaged=found.damaged();
        for(var p:found.profiles())model.addElement(p);var prefs=startSettings();
        if(!damaged.isEmpty()||settingsNotice!=null)status.setText(((settingsNotice==null?"":settingsNotice+" ")+(damaged.isEmpty()?"":unusable(damaged))).strip());
        shareOnDiscord=Boolean.parseBoolean(prefs.getProperty("discordPresence","false"));
        Gpu.enabled=Boolean.parseBoolean(prefs.getProperty("dedicatedGpu","true"));
        LaunchOptions.globalEnv=prefs.getProperty("env","");LaunchOptions.gamemode=Boolean.parseBoolean(prefs.getProperty("gamemode","false"));LaunchOptions.mangohud=Boolean.parseBoolean(prefs.getProperty("mangohud","false"));
        Battery.laptopMode=Boolean.parseBoolean(prefs.getProperty("laptopMode","false"));
        String last=prefs.getProperty("lastProfile","");int idx=0;
        for(int i=0;i<model.size();i++){var item=model.get(i);if(item.dir().getFileName().toString().equals(last)){idx=i;break;}if(item.kind().equals("FPS Boost"))idx=i;}
        if(model.isEmpty())refresh();else list.setSelectedIndex(idx);
        setSize(1160,760);setLocationRelativeTo(null);
        SwingUtilities.invokeLater(()->ReleaseUpdates.check(this));
        shortcuts();
        if(settingsNotice==null)SwingUtilities.invokeLater(()->safe(()->Welcome.show(this)));

    }
    Engine.Profile profile(){return list.getSelectedValue();}
    /** Ctrl/Cmd+, settings · Ctrl/Cmd+Enter launch · Ctrl/Cmd+Shift+O logs · Ctrl/Cmd+1..4 pages. */
    void shortcuts(){
        int menu=Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        var input=getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);var actions=getRootPane().getActionMap();
        java.util.function.BiConsumer<KeyStroke,Action> bind=(key,run)->{
            String id="vesper-"+key;input.put(key,id);
            actions.put(id,new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent ev){safe(()->{if(!busy)run.run();});}});
        };
        // Page switches work even while a game is launching.
        java.util.function.BiConsumer<KeyStroke,Action> go=(key,run)->{
            String id="vesper-go-"+key;input.put(key,id);
            actions.put(id,new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent ev){safe(run);}});
        };
        go.accept(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_COMMA,menu),()->{studio.page="Settings";refresh();});
        bind.accept(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER,menu),()->runGame(profile(),false));
        bind.accept(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O,menu|java.awt.event.InputEvent.SHIFT_DOWN_MASK),()->{
            var p=profile();if(p==null)return;Path logs=p.game().resolve("logs");Files.createDirectories(logs);Desktop.getDesktop().open(logs.toFile());});
        // Ctrl/Cmd+K jumps to the search box on the current page.
        bind.accept(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_K,menu),()->{var box=Look.findSearch(getContentPane());
            if(box==null){studio.page="Profiles";refresh();box=Look.findSearch(getContentPane());}if(box!=null){box.requestFocusInWindow();box.selectAll();}});
        String[] pages={"Play","Profiles","Add-ons","Performance"};
        for(int i=0;i<pages.length;i++){String page=pages[i];
            go.accept(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_1+i,menu),()->{studio.page=page;refresh();});}
    }
    void refresh()throws Exception{
        var p=profile();if(p==null){studio.showEmpty();return;}
        var prefs=Engine.launcherDefaults();
        try{
            prefs=Engine.launcherSettings(e.base);
            if(!p.dir().getFileName().toString().equals(prefs.getProperty("lastProfile"))){prefs.setProperty("lastProfile",p.dir().getFileName().toString());Engine.saveLauncher(e.base,prefs);}
        }catch(IOException ex){/* The page still opens; only the last profile is not remembered. */}
        refreshAccount();var prefsProfile=personal(p);
        CustomTheme.active=null;CustomTheme.style(getContentPane());studio.load(prefs);Color accent=studio.colour;
        for(String key:List.of("ComboBox.background","Spinner.background","TextArea.background","TextField.background","TabbedPane.contentAreaColor","TabbedPane.selectedBackground"))UIManager.put(key,Look.surface);
        themeDialogs(accent);
        side.accent=accent;side.style=prefsProfile.getProperty("district",Neighborhood.styles[studio.theme%3]);cover.scene=studio.theme%3;side.repaint();cover.showProfile(p,prefsProfile,accent);play.setBackground(Color.decode(prefsProfile.getProperty("accent",String.format("#%06x",accent.getRGB()&0xffffff))));play.setForeground(play.getBackground().getRed()*.299+play.getBackground().getGreen()*.587+play.getBackground().getBlue()*.114>145?BG:Color.WHITE);list.setSelectionBackground(accent.darker().darker());
        Color shade=new Color(17+accent.getRed()/20,17+accent.getGreen()/20,19+accent.getBlue()/20);
        UIManager.put("Panel.background",side.tint(7));UIManager.put("TabbedPane.background",side.tint(10));UIManager.put("Component.focusColor",accent);UIManager.put("ScrollPane.background",side.tint(7));getContentPane().setBackground(Look.base);mast.setBackground(Look.mix(Look.base,accent,.03f,3));list.setBackground(shade);tabs.putClientProperty("JTabbedPane.showTabSeparators",false);tabs.putClientProperty("JTabbedPane.tabType","card");
        if(studio.page.equals("Add-ons")||studio.page.equals("Settings")){
        int index=activeTab;
        boolean showContent=studio.page.equals("Add-ons");
        if(showContent){
        tabs.removeAll();
        tabs.setTabPlacement(JTabbedPane.LEFT);tabs.addTab("Mods",contentTab(p,false));tabs.addTab("Resource Packs",contentTab(p,true));
        }
        contents.removeAll();contents.setLayout(new BoxLayout(contents,BoxLayout.Y_AXIS));contents.setAlignmentX(Component.LEFT_ALIGNMENT);
        if(!p.kind().equals("Custom")){var groups=e.extras(p);quickSwitch(p,"fullbright","Fullbright","Press G in game to switch brightness.",groups);quickSwitch(p,"reload","Hide Mojang loading screen","Show resource-loading progress.",groups);}
        var appearance=row();appearance.setAlignmentX(Component.LEFT_ALIGNMENT);
        appearance.add(action("Customize this profile",this::customize,this));if(!p.kind().equals("Custom"))appearance.add(action("Preset options",this::options,this));
        appearance.add(action("Open folder",()->Desktop.getDesktop().open(p.game().toFile()),this));
        var memory=row();memory.setAlignmentX(Component.LEFT_ALIGNMENT);var ram=new JSpinner(new SpinnerNumberModel(Integer.parseInt(prefsProfile.getProperty("ram",Tuning.defaultMemory())),2,32,1));memory.add(label("Game memory (GB)",14,true));memory.add(ram);ram.addChangeListener(ev->safe(()->{var values=personal(p);values.setProperty("ram",ram.getValue().toString());personal(p,values);}));
        var recommend=button("Recommend",false);long systemGb=Tuning.systemMemoryGb();
        recommend.setToolTipText("Pick a memory limit from this computer's "+(systemGb>0?systemGb+" GB":"memory")+" and the profile's mods. More is not faster.");
        recommend.addActionListener(ev->safe(()->{var groups=e.extras(p);int mods=Content.list(e,p,false).size();
            int gb=Tuning.recommendedMemory(systemGb,mods,groups.contains("terrain"),groups.contains("iris"));ram.setValue(gb);
            status.setText("Recommended "+gb+" GB for "+mods+" mods"+(systemGb>0?" on a "+systemGb+" GB computer.":"."));}));
        memory.add(recommend);
        var tuningRow=row();tuningRow.setAlignmentX(Component.LEFT_ALIGNMENT);tuningRow.add(label("Java tuning",14,true));
        var collector=new JComboBox<>(Tuning.MODES);collector.setSelectedItem(Tuning.mode(prefsProfile));
        collector.setRenderer(new DefaultListCellRenderer(){public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean sel,boolean focus){return super.getListCellRendererComponent(l,Tuning.label(String.valueOf(v)),i,sel,focus);}});
        collector.addActionListener(ev->safe(()->{var values=personal(p);values.setProperty("collector",(String)collector.getSelectedItem());personal(p,values);status.setText("Java tuning saved for the next launch.");}));
        tuningRow.add(collector);
        var extras=row();extras.setAlignmentX(Component.LEFT_ALIGNMENT);extras.add(action("Play Minecraft demo",()->runGame(p,true),this));
        var restore=row();restore.setAlignmentX(Component.LEFT_ALIGNMENT);restore.add(action("Restore removed preset entries",()->{if(!editable(p))return;var state=Engine.read(Content.stateFile(p));Set<String> keys=new HashSet<>();keys.add("mods/"+p.hudName());for(var m:e.chosen(p,e.extras(p)))keys.add("mods/"+m.file());for(String k:keys)if("removed".equals(state.getProperty(k)))state.remove(k);Engine.save(Content.stateFile(p),state);refresh();},this));
        var groupsView=new Setting.Page();groupsView.setBorder(new EmptyBorder(4,2,16,6));
        java.util.function.BiFunction<String,Boolean,JCheckBox> globalSwitch=(key,value)->{var t=Setting.toggle(value);t.addActionListener(ev->safe(()->{var pr=Engine.launcherSettings(e.base);pr.setProperty(key,Boolean.toString(t.isSelected()));Engine.saveLauncher(e.base,pr);
            switch(key){case "dedicatedGpu"->Gpu.enabled=t.isSelected();case "gamemode"->LaunchOptions.gamemode=t.isSelected();case "mangohud"->LaunchOptions.mangohud=t.isSelected();default->{}}status.setText("Saved.");}));return t;};
        var game=new ArrayList<JComponent>();
        if(p.hud())game.add(engineSwitch(p));
        game.add(Setting.row("Game memory","The most memory Minecraft may use. More is not faster: Recommend picks a limit for this PC and these mods.",ram,recommend));
        game.add(Setting.row("Java tuning","How Java cleans up memory. Balanced suits most players; ZGC trades a little FPS for the fewest pauses.",collector));
        if(System.getProperty("os.name","").startsWith("Windows"))game.add(Setting.row("Use the high-performance graphics card","On laptops with two GPUs, run Minecraft on the faster one.",globalSwitch.apply("dedicatedGpu",Gpu.enabled)));
        if(LaunchOptions.LINUX){
            game.add(Setting.row("GameMode","Ask Feral GameMode to boost the CPU while you play"+(LaunchOptions.onPath("gamemoderun")?".":" (install gamemode to use this)."),globalSwitch.apply("gamemode",LaunchOptions.gamemode)));
            game.add(Setting.row("MangoHud","Show the MangoHud performance overlay in game"+(LaunchOptions.onPath("mangohud")?".":" (install mangohud to use this)."),globalSwitch.apply("mangohud",LaunchOptions.mangohud)));
        }
        var discord=discordToggle();
        var discordSwitch=Setting.toggle(discord.isSelected());discordSwitch.setEnabled(discord.isEnabled());discordSwitch.setToolTipText(discord.getToolTipText());
        discordSwitch.addActionListener(ev->{discord.setSelected(discordSwitch.isSelected());for(var l:discord.getActionListeners())l.actionPerformed(ev);discordSwitch.setSelected(discord.isSelected());});
        game.add(Setting.row("Show Vesper on Discord","Shows that you're playing Minecraft with Vesper on your Discord profile.",discordSwitch));
        if(!p.kind().equals("Custom")){var groups=e.extras(p);
            game.add(quickSwitch(p,"fullbright","Fullbright","Press G in game to switch brightness.",groups));
            game.add(quickSwitch(p,"reload","Hide Mojang loading screen","Show resource-loading progress instead.",groups));
            if(p.hud()){var tuneTerrain=Setting.toggle(DistantTerrain.enabled(Engine.personalSettings(p)));
                tuneTerrain.addActionListener(a->{boolean on=tuneTerrain.isSelected();tuneTerrain.setSelected(!on);safe(()->{var props=personal(p);
                    if(on)props.remove("distantTerrainTuning");else props.setProperty("distantTerrainTuning","off");
                    personal(p,props);tuneTerrain.setSelected(on);status.setText("Saved for next launch.");});});
                game.add(Setting.row("Tune distant terrain","With distant terrain on, size Voxy for this computer and adapt its worker threads while you play. Changes you make in Voxy's own settings are kept.",tuneTerrain));}}
        game.add(Setting.row("Environment variables","Extra variables for the game, one KEY=value per line. This profile's override the ones for all profiles.",
            action("This profile…",()->editEnv(p,false),this),action("All profiles…",()->editEnv(p,true),this)));
        game.add(Setting.row("Minecraft demo","Play the free demo world without a Java account.",action("Play demo",()->runGame(p,true),this)));
        groupsView.add(Setting.section("Game",game.toArray(JComponent[]::new)));groupsView.add(Box.createVerticalStrut(22));
        var look=new ArrayList<JComponent>();
        look.add(Setting.row("Customize this profile","Cover title, story, icon, cover image and accent colour.",action("Customize…",this::customize,this)));
        if(!p.kind().equals("Custom"))look.add(Setting.row("Preset options","Choose the performance mods and features this preset installs.",action("Preset options…",this::options,this)));
        look.add(Setting.row("Profile folder","Open this profile's game folder.",action("Open folder",()->Desktop.getDesktop().open(p.game().toFile()),this)));
        groupsView.add(Setting.section("Profile",look.toArray(JComponent[]::new)));groupsView.add(Box.createVerticalStrut(22));
        groupsView.add(Setting.section("Worlds",
            Setting.row("World backups","Zip every world in this profile. Restoring adds the worlds next to your current ones and never overwrites one.",
                action("Back up now",()->{if(!editable(p))return;work("Backing up worlds…",updates->"Saved "+Worlds.backup(p,updates).getFileName()+".");},this),
                action("Restore…",()->{if(!editable(p))return;var fc=new JFileChooser(Files.isDirectory(Worlds.folder(p))?Worlds.folder(p).toFile():null);
                    fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("World backups (*.zip)","zip"));
                    if(fc.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;Path zip=fc.getSelectedFile().toPath();
                    work("Restoring worlds…",updates->"Restored "+Worlds.restore(p,zip)+" worlds. Existing worlds were kept.");},this),
                action("Open backups",()->Desktop.getDesktop().open(Files.createDirectories(Worlds.folder(p)).toFile()),this))));
        groupsView.add(Box.createVerticalStrut(22));
        JComponent bisectRow;
        if(!Bisect.running(p))bisectRow=Setting.row("Find a broken mod","Vesper switches off half of the mods you added, you play, and say whether the problem is still there. After a few rounds it names the mod and puts everything back.",
            action("Start",()->{if(!editable(p))return;String m=Bisect.start(e,p);refresh();JOptionPane.showMessageDialog(this,m);},this));
        else bisectRow=Setting.row("Finding a broken mod","Launch the game, check for the problem, then answer here.",
            action("Still happens",()->{if(!editable(p))return;String m=Bisect.answer(e,p,true);refresh();JOptionPane.showMessageDialog(this,m);},this),
            action("It's gone",()->{if(!editable(p))return;String m=Bisect.answer(e,p,false);refresh();JOptionPane.showMessageDialog(this,m);},this),
            action("Stop and restore",()->{if(!editable(p))return;Bisect.stop(e,p);refresh();status.setText("Mods restored.");},this));
        var points=Setting.row("Restore points","Vesper saves one before every preset change: which mods are on, preset choices, options and mod configs. Restoring never deletes mods.",
            action("Restore points…",()->restorePoints(p),this));
        groupsView.add(Setting.section("Maintenance",points,Setting.row("Restore removed preset entries","Bring back preset mods you removed from this profile.",restore.getComponent(0) instanceof JComponent c0?c0:restore),bisectRow));
        var hw=Hardware.now();
        if(hw!=null){
            groupsView.add(Box.createVerticalStrut(22));
            var hwRows=new ArrayList<JComponent>();
            hwRows.add(Setting.row(hw.tierName(),String.join("\n",hw.lines()).replace("\n","  ·  ")));
            hwRows.add(Setting.row("Suggested preset",hw.distantTerrainOk()?"Optimal FPS + Distant Terrain runs well here. "+DistantTerrain.describe(hw)
                :"Optimal FPS. "+(PerformanceChoices.skipReason("terrain",hw)==null?"":PerformanceChoices.skipReason("terrain",hw))));
            if(!hw.gpus().isEmpty()&&!hw.dedicated()&&!hw.appleSilicon())hwRows.add(Setting.note("Integrated graphics share memory with the game: keep Game memory at the recommended value, not higher."));
            groupsView.add(Setting.section("This computer",hwRows.toArray(JComponent[]::new)));
        }
        groupsView.add(Box.createVerticalStrut(22));
        groupsView.add(Setting.section("Privacy",Setting.note("No ads, no paid cosmetics and no tracking. Vesper only goes online to sign in, download the game and the mods you choose, check GitHub for updates, and show wardrobe cosmetics to other Vesper players. Nothing runs in the background after you close it. The source code is public on GitHub.")));
        studio.settings=Look.scroll(groupsView);
        if(showContent){tabs.addTab("Settings",studio.settings);tabs.setSelectedIndex(Math.clamp(index,0,2));}
        }
        for(var listener:official.getActionListeners())official.removeActionListener(listener);
        official.addActionListener(a->safe(()->openOfficial(p)));
        official.setToolTipText("Open "+p.name()+" in the official Minecraft Launcher");
        for(var listener:play.getActionListeners())play.removeActionListener(listener);
        play.addActionListener(a->safe(()->runGame(p,false)));
        play.setText("Launch "+p.name());
        play.setToolTipText("Launch "+p.name()+" directly with Vesper");
        play.getAccessibleContext().setAccessibleDescription(play.getToolTipText());
        studio.show(p);CustomTheme.style(getContentPane());getContentPane().repaint();tabs.revalidate();tabs.repaint();
    }
    JPanel contentTab(Engine.Profile p,boolean packs)throws Exception{
        var panel=new JPanel(new BorderLayout(0,8));if(!packs&&p.loader().equals("Vanilla")){panel.add(label("Vanilla profiles run without Fabric mods.",15,false));return panel;}panel.setBorder(new EmptyBorder(10,9,7,9));
        var bar=row();bar.add(action("Browse Modrinth",()->{if(editable(p))new Catalog(e,p,packs).open(this);},this));
        if(packs)bar.add(action("Share selection",()->{
            if(!editable(p))return;
            if(JOptionPane.showConfirmDialog(this,"Use the selected local texture packs from "+p.name()+" in other profiles on their next launch?","Share texture packs",JOptionPane.OK_CANCEL_OPTION)!=0)return;
            work("Saving shared packs…",updates->{SharedPacks.publish(e,p);return "Pack selection saved for all profiles.";});
        },this));
        if(packs)bar.add(action("Pack collection",()->{if(!editable(p))return;Packs.open(this,e,p);refresh();},this));
        if(packs)bar.add(action("From Minecraft…",()->{if(!editable(p))return;int n=MinecraftFolder.choose(this,p);if(n>0){refresh();status.setText("Copied "+n+" from your Minecraft folder.");}},this));
        if(!packs&&!ModActions.history(p).isEmpty())bar.add(undoButton(p,change->safe(()->{
            if(busy||!editable(p))return;
            if(JOptionPane.showConfirmDialog(this,"Undo "+change.label()+" ("+change.time()+")?",
                    "Undo mod changes",JOptionPane.OK_CANCEL_OPTION)==0)
                work("Restoring mods",updates->undoMods(p,change));
        })));
        bar.add(action("Update all",()->{if(!editable(p))return;work("Checking for updates…",updates->{var catalog=new Catalog(e,p,packs);return catalog.checked(catalog.updateAll(updates));});},this));
        bar.add(action("Import…",()->importFiles(packs),this));var search=Look.search();search.setColumns(16);search.putClientProperty("JTextField.placeholderText",packs?"Find a pack…":"Find a mod…");search.getAccessibleContext().setAccessibleName("Filter installed content");
        var toolbar=studio.sheet();toolbar.add(bar);toolbar.add(search,BorderLayout.EAST);panel.add(toolbar,BorderLayout.NORTH);
        var rows=new JPanel();rows.setLayout(new BoxLayout(rows,BoxLayout.Y_AXIS));rows.setBackground(side.tint(6));
        var items=Content.list(e,p,packs);
        var sources=Engine.read(Content.stateFile(p));var byFile=new HashMap<String,String>();
        if(!packs)for(var m:e.chosen(p,e.extras(p)))byFile.put(m.file(),"mr/"+m.id());
        var syncRows=new ArrayList<Runnable>();
        for(var item:items){
            var line=Look.card(new BorderLayout(10,0));line.setBackground(side.tint(14));line.setBorder(new EmptyBorder(4,12,4,8));line.setMaximumSize(new Dimension(Integer.MAX_VALUE,62));
            var text=new JPanel(new GridLayout(2,1));text.setOpaque(false);
            String name=ProfileUpgrade.isHud(item.name())?"Vesper HUD":packs?item.name().replaceFirst("(?i)\\.zip$","").replace('_',' '):displayMod(item.name());
            text.add(label(name+(item.name().toLowerCase(Locale.ROOT).contains("badoptimizations")?PerformanceChoices.PVP_WARNING:""),14,true));text.add(label((item.on()?(item.available()?"Enabled":"On next launch"):"Disabled")+(item.group().equals("shaderpacks")?"  ·  Shader":""),11,false));var tile=ContentArt.tile(p,item,sources.getProperty("source/"+item.name(),byFile.get(item.name())),side.accent);line.add(tile,BorderLayout.WEST);line.add(text);line.setToolTipText(item.name());
            var controls=row();var toggle=new JToggleButton(){protected void paintComponent(Graphics raw){var g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(isSelected()?side.accent:new Color(92,86,99));g.fillRoundRect(3,6,33,17,17,17);g.setColor(isSelected()?side.tint(6):Color.WHITE);g.fillOval(isSelected()?21:6,9,11,11);if(hasFocus()){g.setColor(Color.WHITE);g.drawRoundRect(1,4,37,21,19,19);}g.dispose();}};
            toggle.setSelected(item.on());toggle.setPreferredSize(new Dimension(40,29));toggle.setToolTipText((item.on()?"Disable ":"Enable ")+name);toggle.getAccessibleContext().setAccessibleName(toggle.getToolTipText());
            toggle.addActionListener(a->{boolean desired=toggle.isSelected();toggle.setSelected(!desired);
                safe(()->{if(!editable(p)||desired&&!PresetCheck.toggle(e,p,item))return;Content.change(p,item,desired,false);
                    if(desired&&item.group().equals("shaderpacks"))for(var reset:syncRows)reset.run();
                    String state=desired?(item.available()?"Enabled":"On next launch"):"Disabled";
                    ((JLabel)text.getComponent(1)).setText(state+(item.group().equals("shaderpacks")?"  ·  Shader":""));
                    toggle.setSelected(desired);toggle.setToolTipText((desired?"Disable ":"Enable ")+name);
                    toggle.getAccessibleContext().setAccessibleName(toggle.getToolTipText());
                    if(item.group().equals("mods"))checkMods(p,ModManager.RunPoint.PROFILE_CHANGE,"");
                });});
            if(item.group().equals("shaderpacks"))syncRows.add(()->{toggle.setSelected(false);((JLabel)text.getComponent(1)).setText("Disabled  ·  Shader");toggle.setToolTipText("Enable "+name);toggle.getAccessibleContext().setAccessibleName(toggle.getToolTipText());});
            var remove=new JButton("×");remove.setToolTipText("Remove "+name);remove.getAccessibleContext().setAccessibleName(remove.getToolTipText());remove.addActionListener(a->safe(()->{if(editable(p)&&JOptionPane.showConfirmDialog(this,"Remove "+name+" from "+p.name()+"?","Remove from profile",JOptionPane.OK_CANCEL_OPTION)==0){Content.change(p,item,false,true);refresh();}}));
            String source=sources.getProperty("source/"+item.name(),byFile.get(item.name()));
            if(source!=null&&source.startsWith("mr/")){
                String id=source.substring(3);
                var switchVersion=action("Swap version",()->{if(editable(p))new Catalog(e,p,packs).open(this,new Catalog.Hit(id,name,"Installed file: "+item.name(),"https://modrinth.com/"+(packs?"resourcepack/":"mod/")+id));},this);
                controls.add(switchVersion);
            }
            controls.add(toggle);controls.add(remove);line.add(controls,BorderLayout.EAST);rows.add(line);rows.add(Box.createVerticalStrut(4));}
        if(items.isEmpty())rows.add(label(packs?"Choose or import a resource pack.":"Choose or import a Fabric mod.",14,false));
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            void filter(){String query=search.getText().strip().toLowerCase(Locale.ROOT);
                for(var child:rows.getComponents())if(child instanceof JPanel row)row.setVisible(row.getToolTipText().toLowerCase(Locale.ROOT).contains(query));
                rows.revalidate();rows.repaint();}
            public void insertUpdate(javax.swing.event.DocumentEvent event){filter();}
            public void removeUpdate(javax.swing.event.DocumentEvent event){filter();}
            public void changedUpdate(javax.swing.event.DocumentEvent event){filter();}
        });
        var sc=Look.scroll(rows);sc.getVerticalScrollBar().setUnitIncrement(28);panel.add(sc);
        var drop=button(packs?"Drop pack ZIPs here or choose files":"Drop mod JARs here or choose files",false);
        drop.addActionListener(event->safe(()->importFiles(packs)));
        var handler=new TransferHandler(){
            public boolean canImport(TransferSupport transfer){return !busy&&transfer.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport transfer){
                if(!canImport(transfer)||!editable(p))return false;
                try{var raw=(List<?>)transfer.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    var paths=raw.stream().filter(File.class::isInstance).map(File.class::cast).map(File::toPath).toList();
                    importInto(p,packs,paths);return true;
                }catch(Exception ex){status.setText(message(ex));return false;}
            }
        };
        drop.setTransferHandler(handler);rows.setTransferHandler(handler);sc.setTransferHandler(handler);panel.setTransferHandler(handler);
        panel.add(drop,BorderLayout.SOUTH);return panel;
    }
    /** Asked before every action on a profile's pages. What an action calls checks the settings again: a dialog or download can take minutes. */
    boolean editable(Engine.Profile p){
        if(busy||running.containsKey(p.dir())&&running.get(p.dir()).isAlive()){status.setText("Close the game or wait for the current action before editing this profile.");return false;}
        try{Engine.checkSettings(p);return true;}
        catch(IOException ex){status.setText(p.name()+" was not changed: "+ex.getMessage());return false;}
    }
    static String displayMod(String filename){
        String name=filename.split("(?i)(?:[-_]fabric|[-_+](?=v?[0-9]))",2)[0].replace('_',' ').replace('-',' ');
        return name.isBlank()?filename:Character.toUpperCase(name.charAt(0))+name.substring(1);
    }
    void importFiles(boolean packs)throws Exception{
        var p=profile();if(!editable(p))return;var choose=new JFileChooser();choose.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        choose.setDialogTitle("Choose a folder or file to see the import checklist");choose.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(packs?"Pack ZIPs":"Fabric JARs",packs?"zip":"jar"));
        if(choose.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;Path first=choose.getSelectedFile().toPath(),dir=Files.isDirectory(first)?first:first.getParent();
        var paths=packs?Imports.zips(dir):e.importSources(dir);
        var files=Imports.select(this,paths,first,"Import into "+p.name());importInto(p,packs,files);
    }
    void importInto(Engine.Profile p,boolean packs,List<Path> files){
        if(files.isEmpty()||!editable(p))return;
        work("Importing into "+p.name()+"…",updates->{
            var errors=new ArrayList<String>();int added=0;
            for(Path f:files)try{
                if(!Files.isRegularFile(f)||!f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(packs?".zip":".jar"))throw new IOException("Expected "+(packs?"a pack ZIP":"a Fabric JAR"));
                updates.accept("Importing "+f.getFileName());if(packs)Packs.add(e,p,f);else e.importMod(p,f);added++;
            }catch(Exception ex){errors.add(f.getFileName()+": "+message(ex));}
            String result="Imported "+added+" of "+files.size()+" into "+p.name()+".";
            if(!packs&&added>0)result=ModManager.auto(e,p,ModManager.RunPoint.IMPORT).after(result);
            if(!errors.isEmpty())throw new IOException(result+"\n"+String.join("\n",errors));return result;
        });
    }

    void customize()throws Exception{
        var p=profile();var pref=personal(p);var story=new JTextField(pref.getProperty("story",""),28);
        var alias=new JTextField(pref.getProperty("nickname",p.name()),22);
        var accent=button("Choose accent",false);accent.setBackground(Color.decode(pref.getProperty("accent","#ba91d5")));
        accent.addActionListener(v->{var c=JColorChooser.showDialog(this,"Profile accent",accent.getBackground());if(c!=null)accent.setBackground(c);});
        Path[] iconFile={null};var iconButton=button("Choose profile icon…",false);
        iconButton.addActionListener(event->{var fc=new JFileChooser();fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PNG or JPEG","png","jpg","jpeg"));if(fc.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){iconFile[0]=fc.getSelectedFile().toPath();iconButton.setText(iconFile[0].getFileName().toString());}});
        var banner=button("Choose a screenshot…",false);Path[] chosen={null};var original=new JCheckBox("Use theme artwork",Boolean.parseBoolean(pref.getProperty("useArt",Boolean.toString(!Files.exists(p.dir().resolve("cover.jpg"))))));
        banner.addActionListener(v->{var fc=new JFileChooser();fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PNG or JPEG","png","jpg","jpeg"));if(fc.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){chosen[0]=fc.getSelectedFile().toPath();original.setSelected(false);banner.setText(chosen[0].getFileName().toString());}});
        var ram=new JSpinner(new SpinnerNumberModel(Integer.parseInt(pref.getProperty("ram",Tuning.defaultMemory())),2,32,1));
        if(JOptionPane.showConfirmDialog(this,new Object[]{"Cover title",alias,"A memory, a goal, or the name of your world",story,accent,iconButton,banner,original,"Game memory (GB)",ram},"Customize "+p.name(),JOptionPane.OK_CANCEL_OPTION)!=0)return;
        Engine.checkSettings(p);
        if(iconFile[0]!=null)Landscape.copyCover(iconFile[0],p.dir().resolve("profile-icon.jpg"));
        if(chosen[0]!=null&&!original.isSelected())Landscape.copyCover(chosen[0],p.dir().resolve("cover.jpg"));
        pref.setProperty("useArt",Boolean.toString(original.isSelected()));pref.setProperty("nickname",alias.getText().strip());pref.setProperty("story",story.getText().strip());
        pref.setProperty("accent",String.format("#%06x",accent.getBackground().getRGB()&0xffffff));pref.setProperty("ram",ram.getValue().toString());personal(p,pref);refresh();
    }
    /** The one switch for the whole engine; see {@link EngineSwitch}. */
    JComponent engineSwitch(Engine.Profile p){
        boolean now=true;String hint=EngineSwitch.HINT;boolean readable=true;
        try{now=EngineSwitch.on(p);}catch(IOException ex){readable=false;hint="config/vesper-engine.properties could not be read, so this cannot be changed now: "+message(ex);}
        var check=Setting.toggle(now);check.setEnabled(readable);check.getAccessibleContext().setAccessibleName(EngineSwitch.TITLE);
        check.addActionListener(a->{boolean on=check.isSelected();check.setSelected(!on);safe(()->{if(!editable(p))return;
            EngineSwitch.set(p,on);check.setSelected(on);status.setText("Vesper engine "+(on?"on":"off")+" for "+p.name()+" from the next launch.");});});
        return Setting.row(EngineSwitch.TITLE,hint,check);
    }
    JComponent quickSwitch(Engine.Profile p,String key,String name,String hint,Set<String> groups){
        var check=Setting.toggle(groups.contains(key));check.getAccessibleContext().setAccessibleName(name);
        check.addActionListener(a->{boolean on=check.isSelected();check.setSelected(!on);safe(()->{if(busy)return;var selected=e.extras(p);
            if(on)selected.add(key);else selected.remove(key);
            e.extras(p,selected);check.setSelected(on);status.setText("Saved for next launch.");});});
        return Setting.row(name,hint,check);
    }
    void restorePoints(Engine.Profile p)throws Exception{
        if(!editable(p))return;
        var all=RestorePoints.list(p);
        if(all.isEmpty()){JOptionPane.showMessageDialog(this,"No restore points yet. Vesper makes one the next time you change Preset options.","Restore points",JOptionPane.INFORMATION_MESSAGE);return;}
        var list=new JList<>(all.toArray(RestorePoints.Point[]::new));list.setSelectedIndex(0);list.setVisibleRowCount(Math.min(8,all.size()));
        if(JOptionPane.showConfirmDialog(this,new Object[]{"Put "+p.name()+" back as it was. Your current state is saved first, so you can undo this too.",Look.scroll(list)},
            "Restore points",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=0||list.getSelectedValue()==null)return;
        var point=list.getSelectedValue();
        work("Restoring "+point.label()+"…",u->{String m=RestorePoints.restore(p,point);repairs.clear(p.dir());SwingUtilities.invokeLater(()->safe(this::refresh));return m;});
    }
    void editEnv(Engine.Profile p,boolean global)throws Exception{
        var prefs=global?Engine.launcherSettings(e.base):personal(p);
        var area=new JTextArea(prefs.getProperty("env","").replace("\\n","\n"),8,40);area.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
        if(JOptionPane.showConfirmDialog(this,new Object[]{global?"Environment variables for all profiles":"Environment variables for "+p.name(),"One KEY=value per line. Lines starting with # are ignored.",Look.scroll(area)},"Environment variables",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=0)return;
        var bad=area.getText().lines().map(String::strip).filter(l->!l.isEmpty()&&!l.startsWith("#")&&!l.matches("[A-Za-z_][A-Za-z0-9_]*=.*")).toList();
        if(!bad.isEmpty())throw new IOException("Use KEY=value on each line. Check: "+bad.get(0));
        prefs.setProperty("env",area.getText().strip());if(global){Engine.saveLauncher(e.base,prefs);LaunchOptions.globalEnv=prefs.getProperty("env");}else personal(p,prefs);
        status.setText("Environment variables saved for the next launch.");
    }
    /** Command line: --launch "Profile name" starts that profile, --profile "name" selects it. */
    void commandLine(String[] args){
        for(int i=0;i+1<args.length;i++){
            boolean launch=args[i].equals("--launch");if(!launch&&!args[i].equals("--profile"))continue;String name=args[i+1];
            Engine.Profile match=null;for(int j=0;j<model.size();j++)if(model.get(j).name().equalsIgnoreCase(name))match=model.get(j);
            if(match==null){status.setText(damaged.stream().filter(d->d.name().equalsIgnoreCase(name)).findFirst().map(d->unusable(List.of(d))).orElse("No profile named "+name+"."));return;}
            list.setSelectedValue(match,true);var target=match;
            if(launch)SwingUtilities.invokeLater(()->safe(()->runGame(target,false)));
            return;
        }
    }
    void importPack(){
        if(busy)return;
        var picker=new JFileChooser();picker.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Modrinth modpacks (*.mrpack)","mrpack"));
        if(picker.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        Path archive=picker.getSelectedFile().toPath();
        work("Importing modpack…",updates->{
            var imported=Modpack.install(e,archive,updates);
            var mods=ModManager.auto(e,imported,ModManager.RunPoint.IMPORT);
            SwingUtilities.invokeLater(()->safe(()->{model.addElement(imported);studio.openProfile(imported);}));
            return mods.after("Imported "+imported.name()+".");
        });
    }
    void importInstance(){
        if(busy)return;
        var picker=new JFileChooser();picker.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);picker.setDialogTitle("Choose a Prism, CurseForge or Modrinth App instance folder");
        if(picker.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        safe(()->{
            var found=InstanceImport.detect(picker.getSelectedFile().toPath());String mc=found.mc();
            if(mc.isEmpty()){var pick=(String)JOptionPane.showInputDialog(this,"Which Minecraft version does "+found.name()+" use?","Import instance",JOptionPane.QUESTION_MESSAGE,null,Engine.VERSIONS,Engine.MC);if(pick==null)return;mc=pick;}
            String version=mc;
            work("Importing "+found.name()+"…",updates->{
                var imported=InstanceImport.install(e,found,version,updates);
                var mods=ModManager.auto(e,imported,ModManager.RunPoint.IMPORT);
                SwingUtilities.invokeLater(()->safe(()->{model.addElement(imported);studio.openProfile(imported);}));
                return mods.after("Imported "+imported.name()+" from "+found.source()+".");
            });
        });
    }
    void exportPack(Engine.Profile target){
        if(busy)return;
        var picker=new JFileChooser();picker.setSelectedFile(new java.io.File(target.name().replaceAll("[\\\\/:*?\"<>|]","_")+".mrpack"));
        picker.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Modrinth modpacks (*.mrpack)","mrpack"));
        if(picker.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        Path out=picker.getSelectedFile().toPath();if(!out.getFileName().toString().endsWith(".mrpack"))out=out.resolveSibling(out.getFileName()+".mrpack");
        Path dest=out;work("Exporting "+target.name()+"…",updates->ModpackExport.export(e,target,dest,updates));
    }
    void deleteProfile(Engine.Profile target)throws Exception{
        if(!editable(target))return;
        String prompt="Delete "+target.name()+" from your library?\nIts worlds, mods, and settings will be kept in "
                +e.deletedProfiles()+".";
        String[] choices={"Cancel","Delete profile"};
        if(JOptionPane.showOptionDialog(this,prompt,"Delete profile",JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE,null,choices,choices[0])!=1)return;
        e.deleteProfile(target);
        var selected=profile();
        model.removeElement(target);
        if(!model.isEmpty()&&(selected==null||selected.equals(target)))list.setSelectedIndex(0);
        refresh();
        status.setText("Deleted "+target.name()+" from your library.");
    }
    void duplicateProfile(Engine.Profile source)throws Exception{
        if(!editable(source))return;
        String name=(String)JOptionPane.showInputDialog(this,"Name for the copy of "+source.name()+".\nWorlds, mods, packs and settings are copied.",
            "Duplicate profile",JOptionPane.PLAIN_MESSAGE,null,null,source.name()+" copy");
        if(name==null||name.isBlank())return;
        work("Copying "+source.name()+"…",updates->{
            var copy=e.duplicate(source,name);
            SwingUtilities.invokeLater(()->safe(()->{model.addElement(copy);refresh();}));
            return "Created "+copy.name()+".";
        });
    }
    void create()throws Exception{
        var name=new JTextField(22);var type=new JComboBox<>(new String[]{"Competitive PvP","FPS Boost","FPS + QoL","Custom"});
        var next=new JComboBox<>(new String[]{"Open profile","Browse Modrinth mods","Browse Modrinth resource packs"});
        var setup=RenderBackend.picker(PresetOptions.DEFAULT_BACKEND);var about=label(" ",12,false);
        Runnable explain=()->{
            boolean own="Custom".equals(type.getSelectedItem());setup.setEnabled(!own);
            about.setText("<html><body style='width:380px'>"+(own?"You add your own mods. "+RenderBackend.NEVER_BOTH
                :RenderBackend.choices()[setup.getSelectedIndex()].about+" The Vesper engine is on by default.")+"</body></html>");
        };
        type.addActionListener(ev->explain.run());setup.addActionListener(ev->explain.run());explain.run();
        if(JOptionPane.showConfirmDialog(this,new Object[]{"Profile name",name,"Preset",type,"Setup",setup,about,"After creating",next},"New profile",JOptionPane.OK_CANCEL_OPTION)!=0)return;
        var p=e.create(name.getText(),(String)type.getSelectedItem(),RenderBackend.choices()[setup.getSelectedIndex()]);model.addElement(p);studio.page="Add-ons";list.setSelectedValue(p,true);int choice=next.getSelectedIndex();tabs.setSelectedIndex(choice==2?1:0);if(choice>0)new Catalog(e,p,choice==2).open(this);
    }
    /** Set by the Performance page so the preset dialog opens with that preset picked; you still review it and press OK. */
    PerformanceChoices.Preset presetChoice;
    void options()throws Exception{
        var p=profile();if(p==null)return;
        if(p.kind().equals("Custom")){Engine.checkSettings(p);var chooser=new JFileChooser();chooser.setMultiSelectionEnabled(true);
            chooser.setDialogTitle("Select Fabric JARs, a mods folder, or a launcher profile folder");
            chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Fabric mods (*.jar) or a profile folder","jar"));
            if(chooser.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){List<String> errors=new ArrayList<>();int imported=0;
                for(File f:chooser.getSelectedFiles())try{for(Path src:e.importSources(f.toPath()))try{e.importMod(p,src);imported++;}catch(Exception ex){errors.add(message(ex));}}catch(Exception ex){errors.add(message(ex));}
                status.setText("Imported "+imported+" mod JARs.");refresh();if(imported>0)checkMods(p,ModManager.RunPoint.IMPORT,"Imported "+imported+" mod JARs.");if(!errors.isEmpty())throw new IOException(String.join("\n",errors));}return;}
        if(!editable(p))return;
        // Undo an interrupted backend trial first, or the page shows its temporary backend and the next Play reverts what is saved here.
        // If that fails it throws, and the page does not open.
        String undone=BackendTrial.recover(p);if(undone!=null)status.setText(undone);
        // Vesper 2.2 layout: presets with the one for this computer marked Recommended, the backend and
        // a few features on the simple page; every individual mod and niche feature under Advanced;
        // libraries and backend optimizations managed by PresetOptions with no box of their own.
        var groups=e.extras(p);var pane=new Rows();var advanced=new Rows();advanced.setBorder(null);
        var additions=new LinkedHashMap<Engine.Mod,JCheckBox>();
        var installed=PerformanceChoices.installed(e,p);
        var original=RenderBackend.requested(p)?RenderBackend.ENGINE_VULKAN:RenderBackend.read(p);
        var hw=Hardware.now();
        var advice=PresetOptions.recommend(hw);
        var backend=RenderBackend.picker(original);
        // Only what this profile would actually lose, not every OpenGL-only mod in the catalog.
        var blocked=RenderBackend.reasons(e.catalog);var unavailable=new LinkedHashMap<String,String>();
        var loads=e.chosenForOpenGL(p,new HashSet<>(groups)).stream().map(Engine.Mod::slug).collect(java.util.stream.Collectors.toSet());
        blocked.forEach((slug,reason)->{if(loads.contains(slug))unavailable.put(slug,reason);});
        if(p.hud()){
            pane.add(Setting.row("Setup","Which mod draws the game. The Vesper engine is on by default for all setups.",backend));
            for(var b:RenderBackend.choices()){var about=label(b.setup+": "+b.about,12,false);about.setBorder(BorderFactory.createEmptyBorder(0,4,4,0));pane.add(about);}
            var details=label("",12,false);details.setBorder(BorderFactory.createEmptyBorder(0,4,8,0));
            details.setVisible(false);
            pane.add(details);
            details.setMaximumSize(new Dimension(Integer.MAX_VALUE,400));
            Runnable explain=()->{
                boolean engine=backend.getSelectedIndex()==2;
                var off=engine?RenderBackend.engineOff(e.catalog):unavailable;
                var text=new StringBuilder(engine?"<html>"+(RenderBackend.supported(p)?"Vulkan device detected.":"No successful Vulkan graphics card and driver check. Using OpenGL.")+"<br>Outside this preset:":off.isEmpty()?"<html>Nothing in this profile is turned off.":"<html>Turned off with VulkanMod:");
                off.forEach((slug,reason)->text.append("<br>").append(PerformanceChoices.names.getOrDefault(slug,slug)).append(" - ").append(reason));
                details.setText(text.append("</html>").toString());
                details.setVisible(backend.getSelectedIndex()!=0);
                pane.revalidate();
            };
            backend.addActionListener(ev->explain.run());explain.run();
        }
        // Every feature group keeps a box, so presets and saving see them all; AUTO ones are never shown.
        var toggles=new LinkedHashMap<String,JCheckBox>();
        for(var t:PresetOptions.TOGGLES){
            if(e.catalog.stream().noneMatch(m->m.group().equals(t.group())))continue;
            toggles.put(t.group(),new JCheckBox(t.label(),groups.contains(t.group())));
        }
        var ping=e.catalog.stream().filter(m->m.slug().equals("fast-ip-ping")).findFirst().orElseThrow();
        var pingItem=installed.get(ping);
        var pingBox=toggles.get("fast-ip-ping");
        if(pingItem!=null&&pingBox!=null)pingBox.setSelected(pingItem.on());
        pane.add(label("Features",15,true));
        for(var t:PresetOptions.TOGGLES)if(t.tier()==PresetOptions.Tier.BASIC&&toggles.get(t.group()) instanceof JCheckBox box)pane.add(box);
        pane.add(label("Maps and far players depend on server rules and support.",12,false));
        if(p.hud()){
            var managed=label("",12,false);PresetOptions.bindSummary(managed,e.catalog,toggles);
            managed.setBorder(BorderFactory.createEmptyBorder(10,4,4,0));pane.add(managed);
        }
        PerformanceChoices.presetSections(e,p,advanced,installed,additions);
        advanced.add(label("Advanced features",14,true));
        for(var t:PresetOptions.TOGGLES)if(t.tier()==PresetOptions.Tier.ADVANCED&&toggles.get(t.group()) instanceof JCheckBox box)advanced.add(box);
        boolean tuned=p.hud()&&Files.isDirectory(RenderCompatibility.backup(p));
        var tune=new JCheckBox("Tune rendering",tuned);
        if(p.hud()){
            tune.setToolTipText(tuned?"Uncheck to restore saved FPSFlow and Exordium settings, replacing later edits.":
                "Reduce overlapping HUD and entity effects. Original settings are backed up.");
            advanced.add(tune);
        }
        // Earlier selections: anything outside the recommended set opens Advanced; clashes are listed, never dropped.
        var state=Engine.read(Content.stateFile(p));
        PresetOptions.preserveChoices(p,state,additions);
        var rules=new PresetOptions.Context(PresetOptions.loaded(e.catalog,state),original,blocked,hw);
        var migration=PresetOptions.migrate(rules,PresetOptions.picked(additions),PresetOptions.ticked(toggles));
        var showAdvanced=PerformanceChoices.drawer(pane,advanced,migration.openAdvanced());
        var refreshRules=PresetOptions.wire(rules,()->RenderBackend.choices()[backend.getSelectedIndex()],additions,toggles);
        backend.addActionListener(ev->refreshRules.run());
        var scroll=PerformanceChoices.scroll(pane,getWidth(),getHeight());
        var controls=new ArrayList<Object>();
        controls.add(p.name()+" · "+p.loader()+" "+p.version());
        var check=p.hud()?PresetCheck.read(e,p):new PresetCheck();
        var optimal=PerformanceChoices.presetButton(additions,toggles,PerformanceChoices.Preset.OPTIMAL,advice.preset()==PerformanceChoices.Preset.OPTIMAL);
        var distant=PerformanceChoices.presetButton(additions,toggles,PerformanceChoices.Preset.DISTANT,advice.preset()==PerformanceChoices.Preset.DISTANT);
        var competitive=PerformanceChoices.presetButton(additions,toggles,PerformanceChoices.Preset.COMPETITIVE,advice.preset()==PerformanceChoices.Preset.COMPETITIVE);
        var presets=List.of(optimal,distant,competitive);
        if(p.hud()&&presetChoice!=null){var chosen=presetChoice;presetChoice=null;SwingUtilities.invokeLater(()->presets.get(chosen.ordinal()).doClick());}
        if(p.hud()){
            var actions=new JPanel(new GridLayout(1,2,8,0));actions.setOpaque(false);
            actions.setLayout(new BorderLayout(8,0));
            var presetButtons=new JPanel(new GridLayout(1,3,8,0));presetButtons.setOpaque(false);
            for(var button:presets){
                presetButtons.add(button);
                button.addActionListener(ev->scroll.getVerticalScrollBar().setValue(0));
            }
            actions.add(presetButtons);actions.add(PerformanceChoices.undoButton(optimal,distant,competitive),BorderLayout.EAST);
            if(hw!=null)controls.add(label("This computer: "+hw.tierName()+" · "+(hw.bestGpu()==null?"graphics not detected":hw.bestGpu().label())+" · "+hw.ramGb()+" GB · "+hw.cores()+" threads",12,false));
            controls.add(actions);
            controls.add(label("<html><body style='width:480px'>"+advice.summary()+"</body></html>",12,false));
            if(migration.note() instanceof String note)controls.add(label("<html><body style='width:480px'>"+note+"</body></html>",12,false));
            var count=label("",13,true);
            Runnable updateCount=()->count.setText(PerformanceChoices.selectionCount(additions));
            additions.values().forEach(box->box.addItemListener(ev->updateCount.run()));
            updateCount.run();controls.add(count);
            controls.add(PerformanceWarnings.live(e,additions,toggles,state,check));
        }
        controls.add(scroll);
        while(true){
            if(JOptionPane.showConfirmDialog(this,controls.toArray(),
                    "Preset options",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=0)return;
            // Clashing picks can't be saved, earlier selections included; the other notes stay advice.
            var clashes=PresetOptions.unresolved(rules,RenderBackend.choices()[backend.getSelectedIndex()],additions,toggles,check);
            if(!clashes.isEmpty()){
                PerformanceWarnings.mustResolve(this,"These picks clash. Untick all but one of each, then press OK again.",clashes);
                showAdvanced.run();
                continue;
            }
            if(PerformanceWarnings.confirm(this,check.preset(PerformanceWarnings.selection(e,additions,toggles,state))))break;
        }
        Engine.checkSettings(p); // the dialog may have been open for a while
        var shown=new LinkedHashMap<String,Boolean>();toggles.forEach((k,v)->shown.put(k,v.isSelected()));
        var selected=PresetOptions.mergeGroups(groups,shown);
        if(pingItem!=null&&pingBox!=null){
            if(!pingItem.preset())selected.remove("fast-ip-ping");
            if(pingBox.isSelected()!=pingItem.on())Content.change(p,pingItem,pingBox.isSelected(),false);
        }
        JButton applied=null;for(var b:presets)if(Boolean.TRUE.equals(b.getClientProperty("fpsApplied")))applied=b;
        var preset=applied==null?null:(PerformanceChoices.Preset)applied.getClientProperty("preset");
        var point=RestorePoints.create(p,"Before "+(preset==null?"Preset options":preset.label));
        var next=RenderBackend.choices()[backend.getSelectedIndex()];
        if(next!=original)RenderBackend.choose(e,p,next);
        if(preset!=null)try{LauncherWardrobe.applyPerformancePreset(p.game(),preset.name());}catch(IOException ex){status.setText("Cosmetic quality not updated: "+message(ex));}
        if(preset==PerformanceChoices.Preset.COMPETITIVE)selected.remove("fps-defaults");
        else if(preset!=null){
            selected.add("fps-defaults");
        }
        e.extras(p,selected);
        if(preset!=null){var settingsFile=ProfileUpgrade.settings(p.dir(),"vesper.properties");var props=Engine.read(settingsFile);props.setProperty("preset",preset.label);Engine.save(settingsFile,props);}
        var picks=new ArrayList<Engine.Mod>();var turnedOff=new ArrayList<String>();
        for(var entry:additions.entrySet()){
            var m=entry.getKey();var item=installed.get(m);
            if(next==RenderBackend.ENGINE_VULKAN||next==RenderBackend.VULKAN&&blocked.containsKey(m.slug()))continue; // never install an OpenGL-only pick with VulkanMod
            if(entry.getValue().isSelected()){
                if(item==null||!item.on()||!item.available()&&!item.preset())picks.add(m);
            }else if(item!=null&&item.on()){Content.change(p,item,false,false);turnedOff.add(PerformanceChoices.names.getOrDefault(m.slug(),m.slug()));}
        }
        refresh();status.setText("Options saved for the next launch.");
        int tuning=Boolean.compare(tune.isSelected(),tuned);
        @SuppressWarnings("unchecked") var notes=applied==null?List.<String>of():(List<String>)applied.getClientProperty("notes");
        PerformanceChoices.install(this,p,picks,tuning,preset==null?null:preset.label,turnedOff,notes==null?List.of():notes,point);
    }
    void accountSetup()throws Exception{
        var pref=Engine.launcherSettings(e.base);var id=new JTextField(accounts.client(),36);
        var signout=new JCheckBox("Disconnect the saved Minecraft account");
        if(JOptionPane.showConfirmDialog(this,new Object[]{"Vesper’s public Microsoft Application (client) ID",id,"Desktop redirect URI: http://localhost",signout},"Account setup",JOptionPane.OK_CANCEL_OPTION)!=0)return;
        String value=id.getText().strip();if(!value.isEmpty())UUID.fromString(value);pref.setProperty("clientId",value);Engine.saveLauncher(e.base,pref);
        if(signout.isSelected()){Files.deleteIfExists(accounts.vault());accounts.clearProfile();status.setText("Account disconnected.");}
    }
    Properties accountPrefs()throws IOException{return Engine.read(e.base.resolve("account-ui.properties"));}
    void accountSetting(String key,String value)throws IOException{var props=accountPrefs();props.setProperty(key,value);Engine.save(e.base.resolve("account-ui.properties"),props);}
    boolean accountsProfileReady(){try{return accounts.profile().containsKey("name");}catch(IOException ex){return false;}}
    void refreshAccount()throws IOException{
        String name=accounts.display();
        accountState.setText(!Files.isRegularFile(accounts.vault())?"All profiles · Connect account":
            accounts.profile().containsKey("name")?"Minecraft connected · "+name:"Microsoft connected · Java profile pending");
        accountState.setToolTipText(accountState.getText());
    }
    void openOfficial(Engine.Profile p)throws Exception{
        if(!editable(p))return;work("Finding Minecraft Launcher…",updates->OfficialLauncher.handoff(e,p,updates));
    }
    void addAccount()throws Exception{
        if(busy)return;
        var id=accounts.client();if(id.isBlank()){accountSetup();id=accounts.client();}
        if(id.isBlank())return;
        final String client=id;
        work("Opening Microsoft account picker…",updates->{
            var fresh=shelf.create();
            try{var session=fresh.connect(client);shelf.activate(fresh);accounts=fresh;return "Playing as "+session.name();}
            finally{if(accounts!=fresh)shelf.discard(fresh);}
        });
    }
    void account()throws Exception{
        var menu=new JPopupMenu();
        for(var saved:shelf.saved()){
            var entry=menu.add(saved.display()+(accounts.base.equals(saved.base)?"   ✓":""));
            entry.addActionListener(ev->safe(()->{if(busy)return; shelf.activate(saved);accounts=saved;refresh();}));
        }
        menu.addSeparator();
        menu.add("Add Microsoft account…").addActionListener(ev->safe(this::addAccount));
        menu.add("Account settings…").addActionListener(ev->safe(()->{accountSetup();refresh();}));
        Component anchor=KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if(anchor==null||!anchor.isShowing())anchor=getRootPane();
        menu.show(anchor,0,anchor.getHeight());
    }
    void previewPlayer()throws Exception{
        String name=JOptionPane.showInputDialog(this,"Java username for your public skin preview",Engine.read(e.base.resolve("preview-player.properties")).getProperty("name",""));
        if(name!=null)work("Loading Minecraft skin…",updates->{accounts.preview(name.strip());return "Public profile preview · "+name.strip();});
    }
    void connectAccount()throws Exception{
        if(Files.isRegularFile(accounts.vault())){
            work("Checking Minecraft access…",updates->"Minecraft connected as "+accounts.refresh().name()+".");return;
        }
        if(accounts.client().isBlank()){accountSetup();if(accounts.client().isBlank())return;}
        String appId=accounts.client();work("Opening Microsoft sign-in…",updates->{var session=accounts.connect(appId);accountSetting("player",session.name());return "Connected as "+session.name()+" for all profiles.";});
    }
    interface Job{String run(java.util.function.Consumer<String> updates)throws Exception;}
    /**
     * The mod check after a change made on this page. Reads jars, so it runs off the event thread; unlike work() it
     * leaves the page (and its scroll position) alone unless the check changed something.
     */
    static JButton undoButton(Engine.Profile p,java.util.function.Consumer<ModActions.Change> selected){
        var button=new JButton("Undo mod changes");
        button.addActionListener(event->{
            var history=ModActions.history(p);
            if(history.size()==1)selected.accept(history.getFirst());
            else if(!history.isEmpty()){
                var labels=history.stream().map(c->c.label()+"   "+c.time()+"   ("+c.steps()+" remaining)").toList();
                Object choice=JOptionPane.showInputDialog(button,"Choose a change to undo","Undo mod changes",
                    JOptionPane.QUESTION_MESSAGE,null,labels.toArray(),labels.getFirst());
                if(choice!=null)selected.accept(history.get(labels.indexOf(choice)));
            }
        });
        return button;
    }
    static String undoMods(Engine.Profile p,ModActions.Change change)throws IOException{
        var result=ModManager.undo(p,change);
        return "Restored "+result.done().size()+" changes. "+String.join(" ",result.pending())+" "+String.join(" ",result.skipped());
    }
    void checkMods(Engine.Profile p,ModManager.RunPoint point,String lead){
        if(busy||running.containsKey(p.dir())&&running.get(p.dir()).isAlive())return;
        busy=true;official.setEnabled(false);play.setEnabled(false);list.setEnabled(false);
        new SwingWorker<ModManager.Notice,Void>(){
            protected ModManager.Notice doInBackground(){return ModManager.auto(e,p,point);}
            protected void done(){
                busy=false;official.setEnabled(true);play.setEnabled(true);list.setEnabled(true);
                safe(()->{var notice=get();if(notice.changed())refresh();if(!notice.text().isEmpty())status.setText(notice.after(lead));});
            }
        }.execute();
    }
    void repairBlocked(RepairLog.Blocked blocked){
        if(openFolder(blocked,pane->{
            var dialog=pane.createDialog(this,"Unfinished Auto-Fix");
            try{dialog.setVisible(true);}finally{dialog.dispose();}
        }))safe(()->Desktop.getDesktop().open(blocked.folder.toFile()));
    }
    /** True when the player chose Open folder. There is no way to launch anyway. */
    static boolean openFolder(RepairLog.Blocked blocked,java.util.function.Consumer<JOptionPane> display){
        var details=new JTextArea(blocked.getMessage(),12,52);
        details.setEditable(false);details.setLineWrap(true);details.setWrapStyleWord(true);
        details.setFont(Look.font(13,false));details.setCaretPosition(0);
        var pane=new JOptionPane(new JScrollPane(details),JOptionPane.ERROR_MESSAGE,
            JOptionPane.DEFAULT_OPTION,null,new String[]{"Open folder","Close"},"Open folder");
        display.accept(pane);
        return "Open folder".equals(pane.getValue());
    }
    void work(String start,Job job){work(start,job,null);}
    void work(String start,Job job,Engine.Profile launchTarget){
        if(busy)return;status.setToolTipText(null);busy=true;official.setEnabled(false);play.setEnabled(false);list.setEnabled(false);status.setText(start);
        new SwingWorker<String,String>(){
            protected String doInBackground()throws Exception{return job.run(s->publish(s));}
            protected void process(List<String> messages){status.setText(messages.getLast());}
            protected void done(){
                busy=false;official.setEnabled(true);play.setEnabled(true);list.setEnabled(true);
                try{String result=get();if(result!=null)status.setText(result);refresh();}
                catch(Exception ex){
                    safe(Vesper.this::refresh);
                    if(ex.getCause() instanceof Net.MinecraftAccessDenied denied && Files.isRegularFile(accounts.vault())){
                        status.setText("Sign-in saved. To play now, use Play via Minecraft Launcher.");
                        status.setToolTipText(denied.getMessage());
                        if(launchTarget!=null){
                            int next=JOptionPane.showOptionDialog(Vesper.this,"Minecraft declined direct access for Vesper. Open "+launchTarget.name()+" in the official launcher?","Minecraft sign-in",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,new String[]{"Open Minecraft Launcher","Stay in Vesper"},"Open Minecraft Launcher");
                            if(next==0)safe(()->openOfficial(launchTarget));
                        }
                        return;
                    }
                    Throwable failure = ex;
                    while (failure instanceof java.util.concurrent.ExecutionException && failure.getCause() != null)
                        failure = failure.getCause();
                    if (failure instanceof RepairLog.Blocked blocked) {
                        status.setText("Launch stopped: an interrupted Auto-Fix could not be undone.");
                        repairBlocked(blocked);
                        return;
                    }
                    if (failure instanceof ModDownload.Failure modFailure) {
                        int choice=JOptionPane.showOptionDialog(Vesper.this, message(modFailure)+"\nSearch for an exact copy locally or on Modrinth?",
                            "Mod download",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,new String[]{"Auto-fix","Cancel"},"Auto-fix");
                        if (choice==0) work("Repairing "+modFailure.request.filename(), updates->{
                            ModDownload.repair(e,modFailure.request);
                            return job.run(updates);
                        },launchTarget);
                        return;
                    }
                    if (failure instanceof Game.DownloadFailure) {
                        status.setText("Game file download failed.");
                        int choice = JOptionPane.showOptionDialog(Vesper.this, message(failure), "Game file download",
                                JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE, null, new String[]{"Retry", "Cancel"}, "Retry");
                        if (choice == 0) work(start, job, launchTarget);
                        return;
                    }
                    status.setText("Action stopped.");JOptionPane.showMessageDialog(Vesper.this,message(ex),"Vesper Launcher",JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
    void runGame(Engine.Profile p,boolean demo)throws Exception{runGame(p,demo,null);}
    /** server: a multiplayer address to join on start (party "Join"), or null; it applies to this launch only. */
    void runGame(Engine.Profile p,boolean demo,String server)throws Exception{runGame(p,demo,server,null);}
    /** A launch the launcher watches itself (the backend trial): benchmark properties for this run, callbacks when the game
     *  process is registered and when it exits (both on the UI thread) and one when it never started. The normal crash
     *  dialogs are skipped; the caller reports. */
    record Watch(Map<String,String> bench,java.util.function.Consumer<Process> started,java.util.function.Consumer<Process> exited,java.util.function.Consumer<String> failed){}
    void runGame(Engine.Profile p,boolean demo,String server,Watch watch)throws Exception{
        if(p==null||busy){if(watch!=null)watch.failed().accept("The launcher is busy.");return;}
        // Undoing a trial writes to the profile, so settings damaged since the launcher started stop the launch first.
        if(watch==null)try{Engine.checkSettings(p.dir());String undone=BackendTrial.recover(p);if(undone!=null)status.setText(undone);} // a trial the launcher was closed during
        catch(IOException ex){Game.quickPlayWorld=null;throw ex;} // no launch on the trial's backend; drop the one-time world choice
        if(server!=null&&!Game.validServer(server))throw new IllegalArgumentException("That server address can't be joined from here.");
        if(running.containsKey(p.dir())&&running.get(p.dir()).isAlive()){status.setText("Minecraft is already running for this profile.");if(watch!=null)watch.failed().accept("Minecraft is already running for this profile.");return;}
        if(!demo&&!Files.exists(accounts.vault())&&accounts.client().isBlank()){accountSetup();if(accounts.client().isBlank()){if(watch!=null)watch.failed().accept("Sign in first.");return;}}
        int ram=Integer.parseInt(personal(p).getProperty("ram",Tuning.defaultMemory()));
        long started=System.currentTimeMillis();
        work(demo?"Preparing demo…":"Connecting your Minecraft account…",updates->{
            Process proc;
            try{
                var user=demo?Accounts.Session.trial():Files.exists(accounts.vault())?accounts.forPlay():accounts.connect(accounts.client());
                updates.accept("Preparing "+p.name()+"…");if(!demo)accountSetting("player",user.name());
                e.prepare(p,updates);Compatibility.check(e,p,updates);
                proc=new Game(e.base,p).join(demo?null:server).bench(watch==null?Map.of():watch.bench()).launch(p,user,ram,updates);
            }catch(Exception x){
                // A watched launch (backend trial) has one terminal error path: report to the trial, no retry dialogs.
                if(watch==null)throw x;
                SwingUtilities.invokeLater(()->watch.failed().accept(message(x)));
                return "Backend test stopped: "+message(x);
            }
            try { GamePresence.register(e.base,proc); } catch(Exception ex){updates.accept("Discord activity: "+message(ex));}
            SwingUtilities.invokeLater(()->{
                running.put(p.dir(),proc);
                if(watch!=null)watch.started().accept(proc); // before onExit, so exited always follows it
                status.setText("Minecraft process started · "+p.name()+" · PID "+proc.pid());
                proc.onExit().thenRun(()->SwingUtilities.invokeLater(()->{
                    if(!running.remove(p.dir(),proc)||!isDisplayable())return;
                    if(watch!=null){watch.exited().accept(proc);return;}
                    int code=proc.exitValue();
                    if(code==0)repairs.clear(p.dir());
                    String result=p.name()+" closed"+(code==0?".":" with exit code "+code+".");
                    if(!busy&&p.equals(profile()))status.setText(result);
                    if(code!=0){
                        var crash=CrashReport.find(p,started);
                        if(GpuRenderer.blamed(p,crash)&&JOptionPane.showOptionDialog(this,result+"\n"+crash.summary()+"\n\nThis crash points at Nvidium, the GPU terrain renderer. Turn it off for this profile? Sodium's own renderer takes over and you can switch Nvidium back on under Content.",
                            "Vesper Launcher",JOptionPane.YES_NO_OPTION,JOptionPane.ERROR_MESSAGE,null,new String[]{"Turn off Nvidium","Show details"},"Turn off Nvidium")==0){
                            safe(()->{GpuRenderer.disable(p);status.setText("Nvidium turned off for "+p.name()+". Press Play to try again.");});
                            return;
                        }
                        if(CrashRepair.offer(repairs,this,e,p,started,result))return;
                        String detail=crash==null?"Open the Vesper launch log for startup errors.":crash.summary();
                        String[] choices=crash==null?new String[]{"Open launch log","Copy cleaned log","Close"}:new String[]{"Open crash report","Open launch log","Copy cleaned log","Close"};
                        int choice=JOptionPane.showOptionDialog(this,result+"\n"+detail,
                            "Vesper Launcher",JOptionPane.DEFAULT_OPTION,JOptionPane.ERROR_MESSAGE,null,choices,choices[0]);
                        if(crash!=null&&choice==0)safe(()->Desktop.getDesktop().open(crash.file().toFile()));
                        else if(choice==(crash==null?0:1))safe(()->Desktop.getDesktop().open(Game.launchLog(p).toFile()));
                        else if(choice==(crash==null?1:2))safe(()->{
                            var text=new StringBuilder();
                            if(crash!=null)text.append(Files.readString(crash.file(),java.nio.charset.StandardCharsets.UTF_8)).append("\n\n---- Launch log ----\n");
                            Path log=Game.launchLog(p);
                            if(Files.isRegularFile(log)){var all=Files.readAllLines(log,java.nio.charset.StandardCharsets.ISO_8859_1);text.append(String.join("\n",all.subList(Math.max(0,all.size()-400),all.size())));}
                            var clean=LogCleaner.clean(text.toString(),accountPrefs().getProperty("player",""));
                            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(clean),null);
                            status.setText("Cleaned log copied. Account details, server addresses and folders are hidden.");
                        });
                    }
                }));
            });
            if(!demo&&watch==null)PlayHistory.started(p);
            return null;
        },demo?null:p);
    }
    static class Landscape extends JPanel{
        final Image art=Look.scenes[0];
        int scene;Image image=art;String title="Vesper",note="";Color accent=PURPLE;Path last;long modified;
        Landscape(){setPreferredSize(new Dimension(550,204));setOpaque(false);}
        void showProfile(Engine.Profile p,Properties pref,Color colour){
            title=pref.getProperty("nickname",p.name());if(title.isBlank())title=p.name();
            note=pref.getProperty("story","");if(note.isBlank())note="";
            accent=colour;Path cover=p.dir().resolve("cover.jpg");long m=cover.toFile().lastModified();
            if(!Boolean.parseBoolean(pref.getProperty("useArt","false"))&&m>0){if(!cover.equals(last)||modified!=m){try{image=javax.imageio.ImageIO.read(cover.toFile());}catch(Exception ex){image=art;}last=cover;modified=m;}}
            else{image=art;last=null;}repaint();
        }
        static void copyCover(Path from,Path to)throws IOException{
            if(Files.size(from)>32*1024*1024)throw new IOException("Choose an image smaller than 32 MB.");
            try(var stream=javax.imageio.ImageIO.createImageInputStream(from.toFile())){var readers=javax.imageio.ImageIO.getImageReaders(stream);if(!readers.hasNext())throw new IOException("Choose a PNG or JPEG.");
                var reader=readers.next();try{reader.setInput(stream);int w=reader.getWidth(0),h=reader.getHeight(0);var param=reader.getDefaultReadParam();int sample=Math.max(1,Math.max(w,h)/2000);param.setSourceSubsampling(sample,sample,0,0);
                    var img=reader.read(0,param);var rgb=new java.awt.image.BufferedImage(img.getWidth(),img.getHeight(),java.awt.image.BufferedImage.TYPE_INT_RGB);var g=rgb.createGraphics();g.drawImage(img,0,0,null);g.dispose();
                    Path tmp=Files.createTempFile(to.getParent(),"cover",".jpg");try{javax.imageio.ImageIO.write(rgb,"jpg",tmp.toFile());Engine.commit(tmp,to);}finally{Files.deleteIfExists(tmp);}
                }finally{reader.dispose();}}
        }
        protected void paintComponent(Graphics raw){var g=(Graphics2D)raw.create();int w=getWidth(),h=getHeight();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.clip(new RoundRectangle2D.Double(0,0,w,h,18,18));if(image==art&&scene>0){var city=new Studio.Scene(scene,accent);city.setSize(w,h);city.paintComponent(g);}else if(image!=null){double s=Math.max(w/(double)image.getWidth(null),h/(double)image.getHeight(null));int iw=(int)(image.getWidth(null)*s),ih=(int)(image.getHeight(null)*s);g.drawImage(image,(w-iw)/2,(h-ih)/2,iw,ih,this);}
            g.setPaint(new GradientPaint(0,0,new Color(15,13,25,64),0,h,new Color(15,12,25,238)));g.fillRect(0,0,w,h);g.dispose();}
        static String fit(Graphics2D g,String s,int max){if(g.getFontMetrics().stringWidth(s)<=max)return s;while(!s.isEmpty()&&g.getFontMetrics().stringWidth(s+"…")>max)s=s.substring(0,s.length()-1);return s+"…";}
    }
    static void watchLauncher(){
        long owner=Long.getLong("vesper.launcher.pid",0L);
        if(owner<=0)return;
        // Only the launcher UI belongs to the wrapper. Minecraft runs independently.
        var parent=ProcessHandle.current().parent().filter(p->p.pid()==owner);
        if(parent.isEmpty()){Runtime.getRuntime().halt(0);return;}
        parent.get().onExit().thenRun(()->Runtime.getRuntime().halt(0));
    }
    public static void main(String[] args)throws Exception{
        watchLauncher();
        Hardware.detect();
        Look.installFonts();
        com.formdev.flatlaf.FlatDarkLaf.setup();
        Look.trackFocusSource();
        UIManager.put("defaultFont",Look.font(13,false));
        UIManager.put("ScrollPane.smoothScrolling",true);
        UIManager.put("ScrollBar.showButtons",false);UIManager.put("ScrollBar.thumbInsets",new Insets(2,2,2,2));
        UIManager.put("ScrollBar.track",new Color(0,0,0,0));
        UIManager.put("Component.innerFocusWidth",0);UIManager.put("Component.focusWidth",1);
        UIManager.put("TextComponent.arc",10);UIManager.put("CheckBox.arc",6);
        UIManager.put("PopupMenu.borderCornerRadius",10);UIManager.put("Popup.dropShadowPainted",true);
        UIManager.put("ToolTip.background",new Color(36,32,50));UIManager.put("ToolTip.foreground",INK);
        UIManager.put("Component.accentColor",PURPLE);UIManager.put("ProgressBar.arc",999);
        for(String key:List.of("ComboBox.background","Spinner.background","TextArea.background","TextField.background","Viewport.background","TabbedPane.contentAreaColor"))UIManager.put(key,Look.surface);
        UIManager.put("TextArea.foreground",INK);UIManager.put("TabbedPane.selectedBackground",Look.surface);
        UIManager.put("TabbedPane.underlineColor",PURPLE);UIManager.put("TabbedPane.tabHeight",40);
        UIManager.put("ScrollBar.width",10);UIManager.put("ScrollBar.thumbArc",999);
        UIManager.put("Component.arc",10);UIManager.put("Button.arc",10);
        UIManager.put("Component.focusColor",PURPLE);UIManager.put("Panel.background",BG);
        UIManager.put("OptionPane.background",BG);UIManager.put("Label.foreground",INK);
        Path current=Mac.active?Mac.support.resolve("Vesper"):Path.of(System.getProperty("user.home"),".vesper-client");
        final Path home;
        try{
            if(!ProfileUpgrade.lock(current)){
                JOptionPane.showMessageDialog(null,"Vesper is already running. Close the previous launcher or import window first.");return;
            }
            home=Mac.active?current:ProfileUpgrade.home(current);
            if(!home.equals(current)&&!ProfileUpgrade.lock(home)){
                JOptionPane.showMessageDialog(null,"An older Vesper launcher is using these profiles. Close it first.");return;
            }
        }catch(IOException ex){
            JOptionPane.showMessageDialog(null,"Cannot open Vesper data folder.\n"+ex,"Vesper Launcher",JOptionPane.ERROR_MESSAGE);return;
        }
        final Engine engine;final RepairLog.Recovery recovery;
        try{
            engine=new Engine(home);
            // Before the window reads any profile. Both launcher locks are held, so no repair is still running.
            recovery=RepairLog.recoverAll(engine.profiles());
        }catch(Exception ex){JOptionPane.showMessageDialog(null,ex.toString(),"Vesper Client",JOptionPane.ERROR_MESSAGE);System.exit(1);return;}
        SwingUtilities.invokeLater(()->{try{var app=new Vesper(engine);app.setVisible(true);
            if(!recovery.restored().isEmpty())app.status.setText("An interrupted Auto-Fix was undone for "+String.join(", ",recovery.restored())+".");
            if(app.settingsNotice()!=null)JOptionPane.showMessageDialog(app,new JLabel("<html><body style='width:380px'>"+app.settingsNotice().replace("&","&amp;").replace("<","&lt;")+"</body></html>"),"Vesper Client",JOptionPane.WARNING_MESSAGE);
            for(var blocked:recovery.blocked())app.repairBlocked(blocked);
            app.commandLine(args);}catch(Exception ex){JOptionPane.showMessageDialog(null,ex.toString(),"Vesper Client",JOptionPane.ERROR_MESSAGE);System.exit(1);}});
    }
}
