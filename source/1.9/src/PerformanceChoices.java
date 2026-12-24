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
        Map.entry("gnetum","Spread HUD updates over frames. Cost about 7% FPS in Vesper's tests with a normal HUD; may help with heavy HUDs such as server scoreboards. Test separately from Exordium."),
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
    // that OneClient 2.15 ships for 1.21.11 (minus Polyfrost's own closed mods). Gnetum is left out: measured on the
    // RTX 5060 PC (FPS Boost, 5 interleaved runs each) it cost 7.4% average FPS [CI 3.8-10.1%] with no gain in the lows;
    // it stays available in the advanced drawer for heavy HUDs.
    static final Set<String> FPS_MODS=Set.of("sodium-extra","scalablelux","fastquit","modernfix","krypton",
        "asynclogger","obe","fastserverpings","quick-pack","language-reload",
        "particle_core","zfastnoise","ixeris","debugify","vmp","sspb","log-cleaner","structure-layout-optimizer");
    private static final Set<String> FPS_GROUPS=Set.of("krypton","c2me-fabric","oneclient");
    /** Mods for competitive play: proven performance fixes that change nothing you see or how the game plays. */
    static final Set<String> COMPETITIVE_MODS=Set.of("fastquit","quick-pack","language-reload","asynclogger");
    private static final Set<String> COMPETITIVE_GROUPS=Set.of("krypton","oneclient");
    static final String COMPETITIVE_NOTE="Competitive leaves out mods some servers forbid (BadOptimizations, Better Block Entities), distant terrain and C2ME, "
        +"so the game behaves like vanilla with better frame times. Vesper has no cheats, but each server sets its own rules: check them before you play.";
    enum Preset{OPTIMAL("Optimal FPS"),DISTANT("Optimal FPS + Distant Terrain"),COMPETITIVE("Competitive");
        final String label;Preset(String label){this.label=label;}}

    static JButton optimalButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles){
        return presetButton(additions,toggles,Preset.OPTIMAL);
    }
    static JButton optimalButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles,boolean distant){
        return presetButton(additions,toggles,distant?Preset.DISTANT:Preset.OPTIMAL);
    }
    /** Why a part of a preset was skipped on this computer, or null. */
    static String skipReason(String what,Hardware.Info hw){
        if(hw==null)return null;
        return switch(what){
            case "c2me-fabric" -> hw.cores()<=4?"C2ME left off: it needs more than 4 CPU threads to help.":null;
            case "terrain" -> hw.distantTerrainOk()?null:"This computer may not keep distant terrain smooth ("
                +(hw.ramGb()<8?"under 8 GB memory":hw.cores()<4?"under 4 CPU threads":hw.gpus().isEmpty()?"the graphics chip wasn't detected":"integrated graphics")+").";
            default -> null;
        };
    }
    static JButton presetButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles,Preset preset){
        return presetButton(additions,toggles,preset,preset!=Preset.COMPETITIVE,false);
    }
    /** The 2.2 page: only the preset recommended for this computer is the solid button, and it says so. */
    static JButton presetButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles,Preset preset,boolean recommended){
        return presetButton(additions,toggles,preset,recommended,recommended);
    }
    private static JButton presetButton(Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles,Preset preset,boolean primary,boolean recommended){
        var button=Look.button(preset.label+(recommended?" · Recommended":""),primary);
        String lead=recommended?"Recommended for this computer. ":"";
        button.setToolTipText(switch(preset){
            case DISTANT -> lead+"Optimal FPS plus Voxy distant terrain, sized for this computer, with worker threads that adapt while you play.";
            case COMPETITIVE -> "<html><body style='width:320px'>"+lead+COMPETITIVE_NOTE+"</body></html>";
            default -> lead+"The full tested set: core mods plus Sodium Extra, ModernFix, C2ME, Debugify, VMP, Ixeris and more, adjusted to this computer. Other additions are switched off; Undo puts them back.";
        });
        button.putClientProperty("preset",preset);
        button.addActionListener(event->{
            var hw=Hardware.now();
            if(preset==Preset.DISTANT&&skipReason("terrain",hw) instanceof String why
                &&JOptionPane.showConfirmDialog(button,why+"\nTurn on distant terrain anyway?","Distant terrain",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
            var before=new LinkedHashMap<JCheckBox,Boolean>();
            additions.values().forEach(box->before.put(box,box.isSelected()));
            toggles.values().forEach(box->before.put(box,box.isSelected()));
            button.putClientProperty("undo",before);
            var notes=new ArrayList<String>();
            boolean competitive=preset==Preset.COMPETITIVE;
            additions.forEach((mod,box)->{
                // Boxes the page's rules disabled (PresetOptions.wire) still take the preset's pick; the rules re-check after.
                if(!box.isEnabled()&&box.getClientProperty(PresetOptions.RULED)==null)return;
                box.setSelected(competitive?COMPETITIVE_MODS.contains(mod.slug()):FPS_MODS.contains(mod.slug())||GpuRenderer.autoEnable(mod.slug(),preset,hw));
                if(GpuRenderer.autoEnable(mod.slug(),preset,hw))notes.add(GpuRenderer.NOTE);
            });
            toggles.forEach((group,box)->{
                if(competitive)box.setSelected(COMPETITIVE_GROUPS.contains(group)||box.isSelected()&&Set.of("zoom","maps","iris","essential","fadeless").contains(group));
                else if(group.equals("c2me-fabric")){
                    String why=skipReason(group,hw);box.setSelected(why==null);if(why!=null)notes.add(why);
                }
                else if(FPS_GROUPS.contains(group))box.setSelected(true);
                else if(group.equals("extra-render")||group.equals("fast-ip-ping"))box.setSelected(false);
                else if(group.equals("terrain")||group.equals("voxy-extra"))box.setSelected(preset==Preset.DISTANT&&(group.equals("terrain")||box.isSelected()));
            });
            if(competitive)notes.add(COMPETITIVE_NOTE);
            if(preset==Preset.DISTANT&&hw!=null)notes.add(DistantTerrain.describe(hw));
            button.putClientProperty("notes",notes);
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
    /** Mods that do the same job, both ways round; ALTERNATIVE_FIRST is the pick when the preset names neither. */
    static final Map<String,String> ALTERNATIVE=Map.of("language-reload","lazy-language-loader","lazy-language-loader","language-reload",
        "better-block-entities","obe","obe","better-block-entities");
    static final Set<String> ALTERNATIVE_FIRST=Set.of("lazy-language-loader","obe");
    static void enableStandard(Map<Engine.Mod,JCheckBox> checks){
        var available=new HashSet<String>();
        checks.keySet().forEach(m->available.add(m.slug()));
        checks.forEach((m,c)->{
            if(!c.isEnabled())return;
            // Pairs that do the same job: keep only one. The preset's own pick (FPS_MODS) wins; otherwise the first.
            String other=ALTERNATIVE.get(m.slug());
            if(other!=null&&available.contains(other)&&(FPS_MODS.contains(other)||!FPS_MODS.contains(m.slug())&&ALTERNATIVE_FIRST.contains(other)))c.setSelected(false);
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
    /**
     * Performance mod sections for the Advanced part of the Preset options page. The presets
     * pick these, so the simple page shows none of them; each box notes the libraries it brings.
     */
    static final String[][] SECTIONS={
        {"fps","Included in Optimal FPS"},
        {"optional-performance","More performance mods"},
        {"perf-visual","Rendering and view distance"},
        {"perf-loading","Loading and memory"},
        {"perf-audio","Sound and frame pacing"},
        {"perf-alt","Alternatives · these overlap, pick one per job"},
        {"experimental","Experimental · test one at a time"}};
    static String tip(Engine engine,Engine.Mod m){
        String tip=m.slug().equals("badoptimizations")?PVP_WARNING.strip():tips.get(m.slug()),brings=PresetOptions.dependencyNote(engine.catalog,m.slug());
        return brings==null?tip:tip==null?brings:tip+(tip.matches(".*[.)]")?" ":". ")+brings;
    }
    static void presetSections(Engine engine,Engine.Profile p,JPanel target,Map<Engine.Mod,Content.Item> installed,
                               Map<Engine.Mod,JCheckBox> checks){
        if(!p.hud())return;
        for(String[] row:SECTIONS){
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
                box.setToolTipText(tip(engine,m));checks.put(m,box);target.add(box);
            }
        }
    }
    /** All sections behind one drawer, open when something outside Optimal FPS is ticked. */
    static void presetRows(Engine engine,Engine.Profile p,JPanel pane,Map<Engine.Mod,Content.Item> installed,
                           Map<Engine.Mod,JCheckBox> checks){
        if(!p.hud())return;
        var advanced=new Rows();advanced.setBorder(null);
        presetSections(engine,p,advanced,installed,checks);
        boolean custom=checks.entrySet().stream().anyMatch(x->x.getValue().isSelected()&&!FPS_MODS.contains(x.getKey().slug()));
        if(advanced.getComponentCount()>0)drawer(pane,advanced,custom);
    }
    /** Adds the "Show advanced options" button and the part it opens. Returns the action that opens it. */
    static Runnable drawer(JPanel pane,JPanel advanced,boolean open){
        var button=Look.button("",false);
        Runnable label=()->{button.setText(advanced.isVisible()?"Hide advanced options":"Show advanced options");pane.revalidate();pane.repaint();};
        advanced.setVisible(open);label.run();
        button.addActionListener(e->{advanced.setVisible(!advanced.isVisible());label.run();});
        pane.add(button);pane.add(advanced);
        return ()->{advanced.setVisible(true);label.run();};
    }
    static String selectionCount(Map<Engine.Mod,JCheckBox> boxes){
        long total=boxes.values().stream().filter(AbstractButton::isSelected).count();
        long alternatives=boxes.entrySet().stream().filter(x->x.getKey().group().equals("perf-alt")&&x.getValue().isSelected()).count();
        return total+" additional mods selected  ·  "+alternatives+" in Alternatives  ·  Click OK to apply";
    }
    /**
     * The "Choose mods" list, in the Preset options style: the Optimal FPS mods first, everything else under Advanced.
     * It only adds: mods that are already on are shown ticked and locked (Content turns them off), and the same rules as
     * the preset page stop a pick that clashes with them or with another pick.
     */
    record Chooser(Rows body,Rows advanced,Map<Engine.Mod,JCheckBox> boxes,JButton all){
        List<Engine.Mod> picks(){return boxes.entrySet().stream().filter(x->x.getValue().isEnabled()&&x.getValue().isSelected()).map(Map.Entry::getKey).toList();}
    }
    /** active: the slugs of every mod that is on now, hand-added ones included ({@link PresetCheck#active}). */
    static Chooser chooser(Engine engine,Engine.Profile profile,Map<Engine.Mod,Content.Item> current,Set<String> active,Hardware.Info hw)throws java.io.IOException{
        var body=new Rows();var advanced=new Rows();advanced.setBorder(null);
        var boxes=new LinkedHashMap<Engine.Mod,JCheckBox>();var open=new LinkedHashMap<Engine.Mod,JCheckBox>();
        var on=new HashSet<String>(active);
        var sections=new ArrayList<String[]>();
        if(profile.hud()){sections.addAll(List.of(SECTIONS));sections.add(new String[]{"features","Core and feature mods"});}
        else sections.add(new String[]{"features","Performance mods"});
        for(String[] section:sections){
            var rows=new ArrayList<Engine.Mod>();
            for(var m:engine.catalog){
                if(!names.containsKey(m.slug())||added(m)&&!profile.hud())continue;
                String place=profile.hud()&&FPS_MODS.contains(m.slug())?"fps":added(m)?m.group():"features";
                if(place.equals(section[0]))rows.add(m);
            }
            if(rows.isEmpty())continue;
            rows.sort(Comparator.comparing(m->names.get(m.slug())));
            var target=profile.hud()&&!section[0].equals("fps")?advanced:body;
            target.add(Vesper.label(section[1],14,true));
            for(var m:rows){
                var item=current.get(m);boolean enabled=item!=null&&item.on();
                var box=new JCheckBox(names.get(m.slug())+(enabled?"  ·  On":""),enabled);
                box.setToolTipText(profile.hud()?tip(engine,m):m.slug().equals("badoptimizations")?PVP_WARNING.strip():tips.get(m.slug()));
                box.setEnabled(!enabled);
                boxes.put(m,box);target.add(box);
                if(enabled)on.add(m.slug());else open.put(m,box);
            }
        }
        if(profile.hud()){
            // The metadata rules are for the pinned 1.21.11 files. Core mods count only while they are really on.
            var backend=RenderBackend.read(profile);
            var loaded=engine.catalog.stream().filter(m->!m.group().equals("core")||on.contains(m.slug())).toList();
            PresetOptions.wire(new PresetOptions.Context(loaded,backend,RenderBackend.reasons(engine.catalog),hw,Set.copyOf(on)),()->backend,open,Map.of());
        }
        var all=Look.button(profile.hud()?"Pick the Optimal FPS mods":"Pick all",false);
        all.setToolTipText(profile.hud()?"Ticks every Optimal FPS mod that fits this profile. Your other picks stay.":"Ticks every mod in this list.");
        all.addActionListener(e->{
            if(!profile.hud()){enableStandard(boxes);return;}
            open.forEach((m,box)->{if(box.isEnabled()&&(FPS_MODS.contains(m.slug())||GpuRenderer.autoEnable(m.slug(),Preset.OPTIMAL,hw)))box.setSelected(true);});
        });
        return new Chooser(body,advanced,boxes,all);
    }
    static void open(Vesper app,Engine.Profile profile)throws Exception{
        if(!app.editable(profile))return;
        var chooser=chooser(app.e,profile,installed(app.e,profile),profile.hud()?PresetCheck.read(app.e,profile).active:Set.of(),Hardware.now());
        var render=new JCheckBox(GpuRenderer.RENDER_LABEL,GpuRenderer.renderOn(profile));
        String last=GpuRenderer.lastCheck(profile);
        render.setToolTipText("Off by default. Checks what your GPU supports; if a launch with it fails, Vesper turns it off."+(last==null?"":" "+last));
        // Vesper Render's individual optimizations: each maps to a switch the companion mod reads at startup.
        var f3=new JComboBox<String>(new String[]{"Every 250 ms (default)","Every 100 ms","Every 500 ms","Every second","Off (every frame)"});
        f3.setSelectedIndex(Arrays.asList(GpuRenderer.F3_CHOICES).indexOf(GpuRenderer.f3Interval(profile)));
        f3.setToolTipText("How often slow F3 lines (chunk stats, light, biome, memory) are recomputed. Coordinates, FPS and the targeted block stay live every frame.");
        var particles=new JCheckBox("Experiment: skip particles in chunk sections Sodium has hidden (no gain measured yet)",GpuRenderer.particleCulling(profile));
        particles.setToolTipText("Off by default: in our tests it skipped almost no particles, because Sodium only hides whole sections far from you.");
        Runnable sync=()->{particles.setEnabled(render.isSelected());f3.setEnabled(render.isSelected());};
        render.addActionListener(e->sync.run());sync.run();
        if(profile.hud()){
            chooser.advanced().add(Vesper.label("Vesper Render",14,true));
            chooser.advanced().add(render);chooser.advanced().add(particles);
            chooser.advanced().add(Setting.row("F3 slow lines refresh","How often slow F3 lines (chunk stats, light, biome, memory) are recomputed.",f3));
            drawer(chooser.body(),chooser.advanced(),render.isSelected());
        }
        var actions=Vesper.row();actions.add(chooser.all());
        var count=Vesper.label("",13,true);
        Runnable update=()->{int n=chooser.picks().size();count.setText(n==0?"Nothing new picked yet":n==1?"1 mod to turn on":n+" mods to turn on");};
        chooser.boxes().values().forEach(b->b.addItemListener(e->update.run()));update.run();
        while(true){
            if(JOptionPane.showConfirmDialog(app,new Object[]{profile.name()+" · "+profile.loader()+" "+profile.version(),
                    Vesper.label("Tick what you want to add. Mods that are already on are turned off under Content.",12,false),actions,count,
                    scroll(chooser.body(),app.getWidth(),app.getHeight())},"Choose mods",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)return;
            // "Review options" comes back here with the picks still ticked.
            if(chooser.picks().isEmpty()||PerformanceWarnings.confirmAdd(app.e,profile,chooser.picks()))break;
        }
        if(profile.hud()&&render.isSelected()!=GpuRenderer.renderOn(profile))GpuRenderer.setRender(profile,render.isSelected());
        if(profile.hud())GpuRenderer.setOptions(profile,GpuRenderer.F3_CHOICES[Math.max(0,f3.getSelectedIndex())],particles.isSelected());
        install(app,profile,chooser.picks(),0);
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
    static void install(Vesper app,Engine.Profile profile,List<Engine.Mod> picks,int tuning){install(app,profile,picks,tuning,null,List.of(),List.of(),null);}
    /**
     * Enables the picked mods, checks each one is the jar it should be, then shows a
     * summary: what was turned on, what was turned off, what failed, and how to undo.
     */
    static void install(Vesper app,Engine.Profile profile,List<Engine.Mod> picks,int tuning,String preset,List<String> turnedOff,List<String> notes,RestorePoints.Point point){
        if(picks.isEmpty()&&tuning==0&&preset==null&&turnedOff.isEmpty())return;
        app.work("Checking compatible performance mods…",update->{
            var issues=new ArrayList<String>();var enabled=new ArrayList<String>();
            for(var m:picks){
                String name=names.getOrDefault(m.slug(),m.slug());update.accept("Checking "+name+"…");
                try{enableOne(app.e,profile,m,update);enabled.add(name);}
                catch(Exception ex){issues.add(name+" — "+Vesper.message(ex));}
            }
            String rendering=null;
            if(tuning!=0){
                try{
                    if(tuning>0)RenderCompatibility.tune(profile);else RenderCompatibility.restore(profile);
                    rendering=tuning>0?"Rendering tuned.":"Rendering settings restored.";
                }catch(Exception ex){issues.add("Rendering settings — "+Vesper.message(ex));}
            }
            String result=(preset!=null?preset+" applied. ":"")+(picks.isEmpty()?"":"Enabled "+enabled.size()+" of "+picks.size()+" performance mods. ")+(rendering==null?"":rendering);
            if(preset!=null||!issues.isEmpty()||!turnedOff.isEmpty()){
                String text=summary(preset,enabled,turnedOff,issues,rendering,notes,point);
                SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(app,text,preset!=null?preset:"Performance mod results",
                    issues.isEmpty()?JOptionPane.INFORMATION_MESSAGE:JOptionPane.WARNING_MESSAGE));
            }
            return result.strip();
        });
    }
    static String summary(String preset,List<String> enabled,List<String> turnedOff,List<String> issues,String rendering,List<String> notes,RestorePoints.Point point){
        var out=new StringBuilder();
        if(preset!=null)out.append(preset).append(" is set for the next launch.\n\n");
        if(!enabled.isEmpty())out.append("Turned on (").append(enabled.size()).append("): ").append(shortList(enabled)).append("\n");
        if(!turnedOff.isEmpty())out.append("Turned off, not deleted (").append(turnedOff.size()).append("): ").append(shortList(turnedOff)).append("\n");
        if(rendering!=null)out.append(rendering).append("\n");
        for(String note:notes)out.append("\n").append(note).append("\n");
        if(!issues.isEmpty())out.append("\nNeeds attention:\n").append(String.join("\n",issues)).append("\n");
        else if(!enabled.isEmpty())out.append("Every mod was checked against its pinned file.\n");
        if(point!=null)out.append("\nTo undo, open Settings > Maintenance > Restore points and pick \"").append(point.label()).append("\".");
        return out.toString().strip();
    }
    static String shortList(List<String> names){
        if(names.size()<=8)return String.join(", ",names);
        return String.join(", ",names.subList(0,8))+" and "+(names.size()-8)+" more";
    }
}
