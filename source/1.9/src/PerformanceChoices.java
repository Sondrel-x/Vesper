import java.nio.file.*;
import java.util.*;
import javax.swing.*;

final class PerformanceChoices {
    static final String PVP_WARNING=" (some PvP servers may ban players for using this mod; check their rules)";
    static final Map<String,String> names=Map.ofEntries(
        Map.entry("sodium-extra","Sodium Extra"),
        Map.entry("entity-view-distance","Entity View Distance"),
        Map.entry("block-entity-rd","Block Entity Render Distance"),
        Map.entry("optipainting-reloaded","OptiPainting"),
        Map.entry("better-biome-blend","Better Biome Blend"),
        Map.entry("quick-pack","Quick Pack"),
        Map.entry("language-reload","Language Reload"),
        Map.entry("0pack2reload","0Pack2Reload"),
        Map.entry("dimension-leak-fix","Dimension Leak Fix"),
        Map.entry("hotbar-lag-fixer","Hotbar Lag Fixer"),
        Map.entry("sound-culling","Sound Culling"),
        Map.entry("framepacer","FramePacer"),
        Map.entry("nvidium","Nvidium"),
        Map.entry("renderscale","RenderScale"),
        Map.entry("obe","Optimized Block Entities"),
        Map.entry("fastchest-revived","FastChest Revived"),
        Map.entry("cull-leaves","Cull Leaves"),
        Map.entry("optileaves-fabric","OptiLeaves"),
        Map.entry("smart-particles","Smart Particles"),
        Map.entry("particull","PartiCull"),
        Map.entry("particleculling","Particle Culling"),
        Map.entry("lazy-language-loader","Lazy Language Loader"),
        Map.entry("async-pack-scan","Async Pack Scan"),
        Map.entry("resourcepackcached","Resource Pack Cached"),
        Map.entry("forcecloseworldloadingscreen","Force Close World Loading Screen"),
        Map.entry("smooth-boot","Smooth Boot"),
        Map.entry("rsls","Raise Sound Limit Simplified"),
        Map.entry("audiothrottle","AudioThrottle"),
        Map.entry("audio-engine-tweaks","Audio Engine Tweaks"),
        Map.entry("fps-reducer","FPS Reducer"),
        Map.entry("idletweaks","IdleTweaks"),
        Map.entry("fastserverpings","FastServerPings"),
        Map.entry("better-block-entities","Better Block Entities"),Map.entry("badoptimizations","BadOptimizations"),
        Map.entry("threadtweak","ThreadTweak"),Map.entry("sodium-relief","Sodium Relief"),
        Map.entry("c2me-fabric","C2ME"),Map.entry("krypton","Krypton"),Map.entry("modernfix","ModernFix"),
        Map.entry("particle_core","Particle Core"),Map.entry("zfastnoise","ZFastNoise"),
        Map.entry("sodium","Sodium"),Map.entry("lithium","Lithium"),Map.entry("ferrite-core","FerriteCore"),
        Map.entry("entityculling","Entity Culling"),Map.entry("moreculling","More Culling"),
        Map.entry("dynamic-fps","Dynamic FPS"),Map.entry("immediatelyfast","ImmediatelyFast"),
        Map.entry("fast-ip-ping","Fast IP Ping"),Map.entry("fastquit","FastQuit"),
        Map.entry("optis","Optis"),Map.entry("gnetum","Gnetum"),Map.entry("scalablelux","ScalableLux"),
        Map.entry("lomka","Lomka"),Map.entry("asynclogger","Async Logger"),
        Map.entry("asyncparticles","AsyncParticles"),Map.entry("ixeris","Ixeris"),
        Map.entry("exordium","Exordium"),
        Map.entry("tekst","Tekst"),Map.entry("debugify","Debugify"),Map.entry("vmp","Very Many Players"),Map.entry("sspb","Sodium Shadowy Path Blocks"),
        Map.entry("log-cleaner","Log Cleaner"),Map.entry("structure-layout-optimizer","Structure Layout Optimizer"),Map.entry("cull-fewer-leaves","Cull Fewer Leaves"),
        Map.entry("fastershadowmapper","Faster Shadow Mapper"),Map.entry("sciophobia","Sciophobia"),Map.entry("windows-priority-boost","Windows Priority Boost"),
        Map.entry("macos-input-fixes","macOS Input Fixes"),Map.entry("fix-keyboard-on-linux","Fix Keyboard on Linux"),Map.entry("gla","GLA"),Map.entry("slipstream","Slipstream"),Map.entry("perceptiframe","PerceptiFrame"),Map.entry("ayg7iYUG","FPSFlow"));
    static final Map<String,String> tips=Map.ofEntries(
        Map.entry("tekst","Caches text so menus, chat and the HUD draw faster."),
        Map.entry("debugify","Fixes dozens of vanilla bugs, some of which waste frames."),
        Map.entry("vmp","Speeds up the built-in server that runs your singleplayer worlds."),
        Map.entry("sspb","Fixes path block shading under Sodium."),
        Map.entry("log-cleaner","Stops log spam that slows the game down."),
        Map.entry("structure-layout-optimizer","Speeds up structure generation in new chunks."),
        Map.entry("cull-fewer-leaves","Skips hidden leaf faces while keeping trees looking full."),
        Map.entry("fastershadowmapper","Speeds up shader shadows (with Iris)."),
        Map.entry("sciophobia","Text shadow options. Hiding shadows saves a little performance."),
        Map.entry("windows-priority-boost","Gives Minecraft higher CPU priority on Windows."),
        Map.entry("macos-input-fixes","Fixes scrolling and keyboard issues on macOS."),
        Map.entry("fix-keyboard-on-linux","Fixes stuck and missed keys on Linux."),
        Map.entry("gla","Modern OpenGL on Apple Silicon Macs (macOS 15.4+)."),
        Map.entry("slipstream","Sends frames straight to the macOS compositor."),
        Map.entry("sodium-extra","Adds controls for animations, particles and rendering."),
        Map.entry("entity-view-distance","Set separate view distances for entities."),
        Map.entry("block-entity-rd","Limit distant block entity rendering."),
        Map.entry("optipainting-reloaded","Optimizes painting rendering."),
        Map.entry("better-biome-blend","Changes biome color blending."),
        Map.entry("quick-pack","Speeds up opening resource and data pack archives."),
        Map.entry("language-reload","Reloads language files without a full resource reload."),
        Map.entry("0pack2reload","Skips pack reloads when your selection is unchanged."),
        Map.entry("dimension-leak-fix","Releases references to closed worlds."),
        Map.entry("hotbar-lag-fixer","Moves large item-data handling off the main thread."),
        Map.entry("sound-culling","Limits overlapping sounds in busy areas."),
        Map.entry("framepacer","Improves timing for capped frame rates."),
        Map.entry("nvidium","Beta terrain renderer for compatible NVIDIA GPUs with Sodium. Shaders can disable it."),
        Map.entry("renderscale","Alpha. Lower the 3D resolution while keeping the interface sharp."),
        Map.entry("obe","Alternative renderer for block entities. Use one renderer at a time."),
        Map.entry("fastchest-revived","Uses static chest models instead of animated lids."),
        Map.entry("cull-leaves","Hides interior leaf faces. Check your More Culling settings."),
        Map.entry("optileaves-fabric","Alternative leaf rendering optimization."),
        Map.entry("smart-particles","Adjusts particle rendering and limits."),
        Map.entry("particull","Dynamically reduces particles under load."),
        Map.entry("particleculling","Hide selected particle types with Mod Menu."),
        Map.entry("lazy-language-loader","Alternative language-only reload."),
        Map.entry("async-pack-scan","Beta. Scans the resource pack list asynchronously."),
        Map.entry("resourcepackcached","Keeps server resource packs loaded for reconnects."),
        Map.entry("forcecloseworldloadingscreen","Dismisses terrain loading screens earlier. Chunks may still be loading."),
        Map.entry("smooth-boot","Beta startup scheduling alternative to ThreadTweak."),
        Map.entry("rsls","Changes sound processing and raises the source limit."),
        Map.entry("audiothrottle","Reduces work in the sound engine."),
        Map.entry("audio-engine-tweaks","Changes how sounds are scheduled."),
        Map.entry("fps-reducer","Lowers idle FPS. Overlaps with Dynamic FPS."),
        Map.entry("idletweaks","Alternative background resource management."),
        Map.entry("fastserverpings","Alternative multiplayer server list cache."),
        Map.entry("fast-ip-ping","Skip reverse DNS lookups for server IPs"),
        Map.entry("optis","Texture memory use (file name is osmium)"),
        Map.entry("gnetum","Spread HUD updates over frames. Test separately from Exordium."),
        Map.entry("scalablelux","Lighting updates"),Map.entry("lomka","CPU and memory optimizations"),
        Map.entry("asynclogger","Background logging"),Map.entry("fastquit","Save singleplayer worlds in the background"),
        Map.entry("asyncparticles","Beta • particle processing. Test with your particle settings."),
        Map.entry("ixeris","Changes input polling"),Map.entry("exordium","GUI frame limiting. Leave Fast Crosshair off with ImmediatelyFast."),
        Map.entry("perceptiframe","Adaptive entity detail"),Map.entry("ayg7iYUG","Entity rendering and culling"));
    static boolean experimental(Engine.Mod m){return m.group().equals("experimental")||m.group().equals("perf-alt");}
    static boolean added(Engine.Mod m){return experimental(m)||m.group().equals("optional-performance")||names.containsKey(m.slug())&&m.group().startsWith("perf-");}
    // One tested default on top of the core group (Sodium, Lithium, FerriteCore, ImmediatelyFast,
    // Entity Culling, More Culling, Dynamic FPS). Each of these is widely used and does not
    // overlap with another entry. Everything else stays available under Advanced.
    // The tested Optimal FPS set: Vesper's core plus the full client performance list
    // that OneClient 2.15 ships for 1.21.11 (minus Polyfrost's own closed mods).
    static final Set<String> FPS_MODS=Set.of("sodium-extra","scalablelux","fastquit","modernfix","krypton",
        "gnetum","asynclogger","obe","fastserverpings","quick-pack","language-reload",
        "particle_core","zfastnoise","ixeris","c2me-fabric","tekst","debugify","vmp","sspb","log-cleaner","structure-layout-optimizer");
    private static final Set<String> FPS_GROUPS=Set.of("krypton","c2me-fabric","oneclient");
    static JButton optimalButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles){
        return optimalButton(additions,toggles,false);
    }
    static JButton optimalButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles,boolean distant){
        var button=Look.button(distant?"Optimal FPS + Distant Terrain":"Optimal FPS",true);
        button.setToolTipText(distant?"The recommended mods plus Voxy distant terrain. Distant terrain costs GPU time and memory."
            :"The full tested set: core mods plus Sodium Extra, ModernFix, C2ME, Gnetum, Tekst, Debugify, VMP, Ixeris and more. Other additions are switched off; Undo puts them back.");
        button.addActionListener(event->{
            var before=new LinkedHashMap<JCheckBox,Boolean>();
            additions.values().forEach(box->before.put(box,box.isSelected()));
            toggles.values().forEach(box->before.put(box,box.isSelected()));
            button.putClientProperty("undo",before);
            additions.forEach((mod,box)->box.setSelected(FPS_MODS.contains(mod.slug())));
            toggles.forEach((group,box)->{
                if(FPS_GROUPS.contains(group))box.setSelected(true);
                else if(group.equals("extra-render")||group.equals("fast-ip-ping"))box.setSelected(false);
                else if(group.equals("terrain")||group.equals("voxy-extra"))box.setSelected(distant);
            });
            button.putClientProperty("fpsApplied",Boolean.TRUE);
            if(button.getClientProperty("undoButton") instanceof JButton undo)undo.setEnabled(true);
        });
        return button;
    }
    /** Restores the check boxes as they were before the last preset button was pressed. */
    static JButton undoButton(JButton... presets){
        var undo=Look.button("Undo",false);undo.setEnabled(false);
        undo.setToolTipText("Put back the selection from before you pressed a preset");
        for(var preset:presets)preset.putClientProperty("undoButton",undo);
        undo.addActionListener(event->{
            for(var preset:presets){
                if(preset.getClientProperty("undo") instanceof Map<?,?> saved){
                    saved.forEach((box,on)->((JCheckBox)box).setSelected((Boolean)on));
                    preset.putClientProperty("undo",null);preset.putClientProperty("fpsApplied",null);
                }
            }
            undo.setEnabled(false);
        });
        return undo;
    }
    static void restoreFpsGroups(Engine engine,Engine.Profile profile,Set<String> selected)throws Exception{
        var controls=Engine.read(Content.stateFile(profile));
        for(var mod:engine.chosen(profile,selected)){
            boolean core=Set.of("fabric-api","sodium","immediatelyfast","lithium","entityculling","moreculling","ferrite-core").contains(mod.slug());
            boolean terrain=Set.of("terrain","voxy-extra").contains(mod.group());
            if(!core&&(!(FPS_GROUPS.contains(mod.group())||terrain)||!selected.contains(mod.group())))continue;
            if(!Content.active(controls,mod.file())||Files.exists(Content.parked(profile,mod.file()))){
                Content.change(profile,new Content.Item("mods",mod.file(),true,false,true),true,false);
            }
        }
    }
    static void enableStandard(Map<Engine.Mod,JCheckBox> checks){
        var available=new HashSet<String>();
        checks.keySet().forEach(m->available.add(m.slug()));
        checks.forEach((m,c)->{
            if(!c.isEnabled())return;
            if(m.slug().equals("language-reload")&&available.contains("lazy-language-loader")
                ||m.slug().equals("better-block-entities")&&available.contains("obe"))c.setSelected(false);
            else if(!experimental(m)||FPS_MODS.contains(m.slug()))c.setSelected(true);
        });
    }
    static JScrollPane scroll(JPanel body,int width,int height){
        var scroll=Look.scroll(body);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        scroll.setPreferredSize(new java.awt.Dimension(Math.min(710,width-80),Math.min(440,height/2)));
        return scroll;
    }
    static Map<Engine.Mod,Content.Item> installed(Engine engine,Engine.Profile p)throws Exception{
        var state=Engine.read(Content.stateFile(p));
        var items=Content.list(engine,p,false);
        var result=new LinkedHashMap<Engine.Mod,Content.Item>();
        for(var m:engine.catalog)if(names.containsKey(m.slug())){
            String file=state.getProperty("file/mr/"+m.id(),m.file());
            for(var i:items)if(i.name().equals(file)){result.put(m,i);break;}
            if(!result.containsKey(m))for(var i:items)if(i.name().equals(m.file())){result.put(m,i);break;}
        }
        return result;
    }
    static void presetRows(Engine engine,Engine.Profile p,JPanel pane,Map<Engine.Mod,Content.Item> installed,
                           Map<Engine.Mod,JCheckBox> checks){
        if(!p.hud())return;
        var advanced=new JPanel(new java.awt.GridLayout(0,1,0,3));advanced.setOpaque(false);
        var drawer=Look.button("",false);
        boolean[] anyAdvanced={false};
        for(String[] row:new String[][]{
            {"fps","Recommended · part of Optimal FPS"},
            {"optional-performance","Additional performance mods"},
            {"perf-visual","Rendering and view distance"},
            {"perf-loading","Loading and memory"},
            {"perf-audio","Sound and frame pacing"},
            {"perf-alt","Alternatives · these overlap, pick one per job"},
            {"experimental","Experimental · test one at a time"}}){
            var target=row[0].equals("fps")?pane:advanced;
            var rows=new ArrayList<Engine.Mod>();
            for(var m:engine.catalog)if(added(m)){
                String section=FPS_MODS.contains(m.slug())?"fps":m.group();
                if(section.equals(row[0]))rows.add(m);
            }
            if(rows.isEmpty())continue;
            target.add(Vesper.label(row[1],14,true));
            rows.sort(Comparator.comparing(m->names.getOrDefault(m.slug(),m.slug())));
            for(var m:rows){
                var item=installed.get(m);
                var box=new JCheckBox(names.get(m.slug()),item!=null&&item.on());
                box.setToolTipText(tips.get(m.slug()));checks.put(m,box);target.add(box);
                if(target==advanced&&box.isSelected())anyAdvanced[0]=true;
            }
        }
        int count=advanced.getComponentCount();
        Runnable label=()->drawer.setText((advanced.isVisible()?"Hide":"Show")+" advanced performance mods");
        advanced.setVisible(anyAdvanced[0]);label.run();
        drawer.addActionListener(e->{advanced.setVisible(!advanced.isVisible());label.run();pane.revalidate();pane.repaint();});
        if(count>0){pane.add(drawer);pane.add(advanced);}
    }
    static String selectionCount(Map<Engine.Mod,JCheckBox> boxes){
        long total=boxes.values().stream().filter(AbstractButton::isSelected).count();
        long alternatives=boxes.entrySet().stream().filter(x->x.getKey().group().equals("perf-alt")&&x.getValue().isSelected()).count();
        return total+" additional mods selected  ·  "+alternatives+" in Alternatives  ·  Click OK to apply";
    }
    static void open(Vesper app,Engine.Profile profile)throws Exception{
        if(!app.editable(profile))return;
        var checks=new LinkedHashMap<Engine.Mod,JCheckBox>();
        var current=installed(app.e,profile);
        var body=new JPanel();
        body.setLayout(new BoxLayout(body,BoxLayout.Y_AXIS));
        for(int section=0;section<3;section++){
            if(section==2&&!profile.hud())break;
            body.add(new JLabel(switch(section){
                case 1 -> "Additional performance mods";
                case 2 -> "Experimental • select individually and test one at a time";
                default -> "Standard performance mods";
            }));
            for(var m:app.e.catalog){
                String name=names.get(m.slug());
                if(name==null||(added(m)&&!profile.hud())||section!=(experimental(m)?2:tips.containsKey(m.slug())?1:0))continue;
                var item=current.get(m);
                var box=new JCheckBox(name,item!=null&&item.on());
                if(box.isSelected()){box.setEnabled(false);box.setText(name+"  ·  Enabled");}
                String hint=m.slug().equals("badoptimizations")?PVP_WARNING.strip():tips.get(m.slug());
                checks.put(m,box);body.add(box);
                if(hint!=null){
                    var label=new JLabel(hint);
                    label.setBorder(BorderFactory.createEmptyBorder(0,24,6,0));
                    label.setFont(label.getFont().deriveFont(12f));
                    body.add(label);
                }
            }
        }
        var all=new JButton("Enable all standard and additional mods");
        all.addActionListener(e->enableStandard(checks));
        var scroll=scroll(body,app.getWidth(),app.getHeight());
        if(JOptionPane.showConfirmDialog(app,new Object[]{"Choose mods to enable in "+profile.name()+". Disable existing mods under Content.",all,scroll},
                "Performance mods",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        var picks=checks.entrySet().stream().filter(x->x.getValue().isEnabled()&&x.getValue().isSelected()).map(Map.Entry::getKey).toList();
        install(app,profile,picks);
    }
    static void install(Vesper app,Engine.Profile profile,List<Engine.Mod> picks){
        try{if(PerformanceWarnings.confirmAdd(app.e,profile,picks))install(app,profile,picks,0);}
        catch(Exception ex){JOptionPane.showMessageDialog(app,Vesper.message(ex));}
    }
    static void enableOne(Engine engine,Engine.Profile profile,Engine.Mod m,java.util.function.Consumer<String> update)throws Exception{
        var catalog=new Catalog(engine,profile,false);String name=names.get(m.slug());
        var receipt=Engine.read(Content.stateFile(profile));
        var managed=engine.chosen(profile,engine.extras(profile)).stream().filter(x->x.id().equals(m.id())).findFirst();
        String file=managed.map(Engine.Mod::file).orElse(receipt.getProperty("file/mr/"+m.id(),m.file()));
        if(file==null||managed.isEmpty()&&!Files.isRegularFile(profile.game().resolve("mods").resolve(file))&&!Files.isRegularFile(Content.parked(profile,file))){
            if(profile.hud()&&tips.containsKey(m.slug())){
                catalog.installPerformance(m,update);
            }else{
                var versions=catalog.versions(m.id());
                if(versions.isEmpty())throw new java.io.IOException("No compatible release.");
                var release=versions.stream().filter(x->x.channel().equals("release")).findFirst().orElse(versions.get(0));
                catalog.install(new Catalog.Hit(m.id(),name,"",""),release.id(),update);
            }
            file=Engine.read(Content.stateFile(profile)).getProperty("file/mr/"+m.id());
        }
        if(file!=null&&(!Content.active(Engine.read(Content.stateFile(profile)),file)||!Files.exists(profile.game().resolve("mods").resolve(file)))){
            var item=new Content.Item("mods",file,true,false,managed.isPresent());
            Content.change(profile,item,true,false);
        }
        if(file==null||!Content.active(Engine.read(Content.stateFile(profile)),file))
            throw new java.io.IOException("Could not enable this mod.");
        if(managed.isPresent()&&!Files.exists(profile.game().resolve("mods").resolve(file)))return; // Managed files are prepared at launch.
        Path jar=profile.game().resolve("mods").resolve(file);
        if(!Files.isRegularFile(jar))throw new java.io.IOException("Missing "+file);
        var expected=PresetMetadata.data.getAsJsonObject(m.slug());
        if(profile.hud()&&expected!=null&&!Net.str(expected,"id").equals(Catalog.modId(jar)))
            throw new java.io.IOException("Unexpected mod in "+file);
    }
    static void install(Vesper app,Engine.Profile profile,List<Engine.Mod> picks,int tuning){
        if(picks.isEmpty()&&tuning==0)return;
        app.work("Checking compatible performance mods…",update->{
            var issues=new ArrayList<String>();int enabled=0;
            for(var m:picks){
                String name=names.get(m.slug());update.accept("Checking "+name+"…");
                try{
                    enableOne(app.e,profile,m,update);enabled++;
                }catch(Exception ex){issues.add(name+" — "+Vesper.message(ex));}
            }
            String result=picks.isEmpty()?"":"Enabled "+enabled+" of "+picks.size()+" performance mods. ";
            if(tuning!=0){
                try{
                    if(tuning>0)RenderCompatibility.tune(profile);else RenderCompatibility.restore(profile);
                    result+=tuning>0?"Rendering tuned.":"Rendering settings restored.";
                }catch(Exception ex){issues.add("Rendering settings — "+Vesper.message(ex));result+="Check rendering settings.";}
            }
            if(!issues.isEmpty())SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(app,String.join("\n",issues),"Performance mod results",JOptionPane.INFORMATION_MESSAGE));
            return result;
        });
    }
}
