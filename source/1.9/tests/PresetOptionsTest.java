import java.nio.file.*;
import java.util.*;
import javax.swing.*;

// Vesper 2.2 Preset options rules: dependency resolution, conflict blocking, recommendation and migration,
// and the "Choose mods" list that shares them. Needs no downloads: run with tools/test-launcher.sh PresetOptionsTest.
class PresetOptionsTest {
    static JCheckBox box(Map<Engine.Mod,JCheckBox> boxes,String slug){
        for(var x:boxes.entrySet())if(x.getKey().slug().equals(slug))return x.getValue();
        throw new AssertionError("no box for "+slug);
    }
    static Engine.Mod mod(Engine e,String slug){return e.catalog.stream().filter(m->m.slug().equals(slug)).findFirst().orElseThrow();}
    static Hardware.Info pc(String gpu,boolean integrated,int cores,long ram){
        return new Hardware.Info("Test CPU",cores,ram,List.of(new Hardware.GpuInfo(gpu,integrated?128:8192,integrated)),"Windows","amd64",21,120,integrated);
    }
    public static void main(String[] args)throws Exception{
        var e=new Engine(Files.createTempDirectory("preset-options"));
        var off=RenderBackend.reasons(e.catalog);
        var gl=new PresetOptions.Context(e.catalog,RenderBackend.OPENGL,off,null);
        var vk=new PresetOptions.Context(e.catalog,RenderBackend.VULKAN,off,null);
        var arc=pc("Intel(R) Arc(TM) Graphics",true,22,32);
        var rtx=pc("NVIDIA GeForce RTX 5060",false,16,32);
        var small=pc("Intel(R) UHD Graphics",true,4,8);

        // ---- Dependency resolution
        var zoom=PresetOptions.withDependencies(e.catalog,Set.of("zoomify"));
        assert zoom.containsAll(List.of("zoomify","fabric-api","fabric-language-kotlin","1eAoo2KR")):zoom;
        var particles=PresetOptions.withDependencies(e.catalog,Set.of("particle_core"));
        assert particles.containsAll(List.of("fzzy_config","fabric-language-kotlin","fabric-api")):particles; // two levels deep
        assert PresetOptions.withDependencies(e.catalog,Set.of("async-pack-scan")).containsAll(List.of("libjf","fabric-api"));
        for(var m:e.catalog)for(String id:m.deps())
            assert e.catalog.stream().anyMatch(x->x.id().equals(id)):m.slug()+" needs "+id+", which is not in the catalog";
        var libs=PresetOptions.libraries(e.catalog);
        assert libs.containsAll(List.of("9s6osm5g","midnightlib","libjf","resourceful-config","fabric-language-kotlin","fzzy_config","zconfig")):libs;
        assert Collections.disjoint(libs,PerformanceChoices.names.keySet()):"an option is filed as a library: "+libs;
        assert !libs.contains("voxy")&&!libs.contains("sodium")&&!libs.contains("fabric-api"):libs;
        // No library is ever a box on the page.
        for(var m:e.catalog)if(PerformanceChoices.added(m))assert !libs.contains(m.slug()):m.slug();
        for(var t:PresetOptions.TOGGLES)assert !libs.contains(t.group()):t.group();
        String note=PresetOptions.dependencyNote(e.catalog,"cull-leaves");
        assert note!=null&&note.contains("MidnightLib"):note;
        assert PresetOptions.dependencyNote(e.catalog,"quick-pack")==null;
        var merged=PresetOptions.mergeGroups(Set.of("fps-defaults","krypton","oneclient"),Map.of("voxy-extra",true,"terrain",false,"iris",false));
        assert merged.containsAll(List.of("voxy-extra","terrain","fps-defaults","krypton","oneclient"))&&!merged.contains("iris"):merged;

        // ---- Conflict blocking
        var core=gl.core();
        assert core.contains("sodium")&&core.contains("dynamic-fps")&&!core.contains("vulkanmod");
        assert vk.core().contains("vulkanmod")&&!vk.core().contains("sodium");
        var sodiumExtra=PresetOptions.blocked(vk,"sodium-extra",vk.core());
        assert sodiumExtra!=null&&sodiumExtra.kind()==PresetOptions.Kind.BACKEND&&sodiumExtra.hard():sodiumExtra;
        assert PresetOptions.blocked(gl,"sodium-extra",core)==null;
        var lazy=PresetOptions.blocked(gl,"lazy-language-loader",Set.of("language-reload"));
        assert lazy!=null&&lazy.kind()==PresetOptions.Kind.SAME_JOB&&lazy.reason().contains("Language Reload")&&!lazy.hard():lazy;
        var leaves=PresetOptions.blocked(gl,"cull-fewer-leaves",core); // declares breaks moreculling:* in its fabric.mod.json
        assert leaves!=null&&leaves.kind()==PresetOptions.Kind.INCOMPATIBLE&&leaves.reason().contains("More Culling (always included)"):leaves;
        // Version ranges count: Sodium only breaks SSPB and More Culling below the pinned versions.
        assert PresetOptions.breaks("sspb",Set.of("sodium"))==null;
        assert PresetOptions.breaks("moreculling",Set.of("sodium"))==null;
        var nvArc=PresetOptions.blocked(new PresetOptions.Context(e.catalog,RenderBackend.OPENGL,off,arc),"nvidium",core);
        assert nvArc!=null&&nvArc.kind()==PresetOptions.Kind.HARDWARE:nvArc;
        assert PresetOptions.blocked(new PresetOptions.Context(e.catalog,RenderBackend.OPENGL,off,rtx),"nvidium",core)==null;
        // Owner default: FPS Reducer and IdleTweaks warn about Dynamic FPS (and each other) but can be picked and saved.
        for(String idle:List.of("fps-reducer","idletweaks")){
            assert PresetOptions.blocked(gl,idle,core)==null:idle;
            assert PresetOptions.advisory(idle,core).contains("Dynamic FPS"):idle;
            assert PresetOptions.unresolved(gl,Set.of(idle),Set.of(),Set.of(),Map.of()).isEmpty():idle;
            assert PerformanceWarnings.warnings(Set.of("dynamic-fps",idle)).stream().anyMatch(x->x.startsWith("Idle FPS controls")):idle;
        }
        assert PresetOptions.advisory("sodium-extra",core)==null;
        assert Collections.disjoint(PresetOptions.JOBS.keySet(),PresetOptions.WARN_ONLY.keySet());

        // ---- Recommendation (owner default: Optimal FPS on OpenGL everywhere)
        for(var hw:Arrays.asList(null,arc,rtx,small)){
            var advice=PresetOptions.recommend(hw);
            assert advice.preset()==PerformanceChoices.Preset.OPTIMAL&&advice.backend()==RenderBackend.OPENGL:advice;
            assert advice.summary().startsWith("Recommended for this computer: Optimal FPS with Sodium + Vesper engine"):advice.summary();
        }
        var arcNotes=PresetOptions.recommend(arc).notes();
        assert arcNotes.stream().anyMatch(x->x.contains("not recommended")):arcNotes; // integrated: no distant terrain push
        assert arcNotes.stream().noneMatch(x->x.startsWith("Adds Nvidium")):arcNotes;
        assert PresetOptions.recommend(rtx).notes().stream().anyMatch(x->x.startsWith("Adds Nvidium"));
        assert PresetOptions.recommend(small).notes().stream().anyMatch(x->x.startsWith("C2ME left off"));

        // ---- Migration: nothing chosen earlier is lost
        var plain=PresetOptions.migrate(gl,Set.of("sodium-extra","quick-pack"),Set.of("fps-defaults","krypton"));
        assert !plain.openAdvanced()&&plain.kept().isEmpty()&&plain.note()==null:plain;
        var own=PresetOptions.migrate(gl,Set.of("gnetum","renderscale"),Set.of("fps-defaults","extra-render"));
        assert own.openAdvanced()&&own.kept().containsAll(List.of("Gnetum","RenderScale","Better Block Entities + BadOptimizations")):own;
        var clash=PresetOptions.migrate(gl,Set.of("gnetum","exordium"),Set.of()); // Set.of is read-only: any removal would throw
        assert clash.openAdvanced()&&clash.conflicts().size()==2:clash;
        assert clash.note().contains("Pick one of each");
        var idleKept=PresetOptions.migrate(gl,Set.of("fps-reducer"),Set.of());
        assert idleKept.kept().contains("FPS Reducer")&&idleKept.conflicts().isEmpty():idleKept;
        var vulkan=PresetOptions.migrate(vk,Set.of("sodium-extra"),Set.of("fps-defaults"));
        assert vulkan.conflicts().isEmpty()&&!vulkan.openAdvanced():vulkan; // a backend lock is not a clash to settle
        var hidden=PresetOptions.mergeGroups(Set.of("reload","maps","krypton"),Map.of("maps",false));
        assert hidden.contains("reload")&&hidden.contains("krypton")&&!hidden.contains("maps"):hidden; // groups without a box survive

        // ---- The page wiring
        var boxes=new LinkedHashMap<Engine.Mod,JCheckBox>();
        for(var m:e.catalog)if(PerformanceChoices.added(m))boxes.put(m,new JCheckBox(m.slug()));
        var toggles=new LinkedHashMap<String,JCheckBox>();
        for(var t:PresetOptions.TOGGLES)toggles.put(t.group(),new JCheckBox(t.label()));
        var rows=new Rows();boxes.values().forEach(rows::add);
        var backend=new RenderBackend[]{RenderBackend.OPENGL};
        var refresh=PresetOptions.wire(gl,()->backend[0],boxes,toggles);
        JCheckBox lang=box(boxes,"language-reload"),lazyBox=box(boxes,"lazy-language-loader");
        lang.setSelected(true);
        assert !lazyBox.isEnabled()&&lazyBox.getToolTipText().contains("Language Reload"):"same-job pick not blocked";
        var hint=(JLabel)((java.awt.BorderLayout)lazyBox.getParent().getLayout()).getLayoutComponent(java.awt.BorderLayout.CENTER);
        assert hint.isVisible()&&hint.getText().startsWith("Blocked: Language Reload"):hint.getText(); // explained without hovering
        lang.setSelected(false);
        assert lazyBox.isEnabled()&&!hint.getText().contains("Blocked"):hint.getText();
        lazyBox.setSelected(true);lang.setSelected(true);refresh.run(); // a migrated clash: both stay ticked and can be unticked
        assert lang.isSelected()&&lazyBox.isSelected()&&lang.isEnabled()&&lazyBox.isEnabled();
        lang.setSelected(false);
        assert !lang.isEnabled()&&lang.getClientProperty(PresetOptions.RULED)!=null;
        assert !box(boxes,"cull-fewer-leaves").isEnabled()&&box(boxes,"fps-reducer").isEnabled();
        var extra=box(boxes,"sodium-extra");extra.setSelected(true);
        backend[0]=RenderBackend.VULKAN;refresh.run();
        assert !extra.isEnabled()&&extra.isSelected():"OpenGL-only pick must lock and keep its state";
        assert !toggles.get("iris").isEnabled()&&!toggles.get("terrain").isEnabled()&&!toggles.get("voxy-extra").isEnabled();
        backend[0]=RenderBackend.OPENGL;refresh.run();
        assert extra.isEnabled()&&extra.isSelected()&&toggles.get("iris").isEnabled();
        toggles.get("voxy-extra").setSelected(true);
        assert toggles.get("terrain").isSelected()&&!toggles.get("terrain").isEnabled():"Voxy Extra must bring distant terrain";
        toggles.get("voxy-extra").setSelected(false);
        assert toggles.get("terrain").isEnabled()&&toggles.get("terrain").isSelected();
        toggles.get("terrain").setSelected(false);
        lang.setSelected(false);
        var automatic=new Properties();
        RenderBackend.sync(automatic,e.catalog,RenderBackend.VULKAN);
        var nvMod=mod(e,"nvidium");
        assert !Content.active(automatic,nvMod.file());
        automatic.setProperty("mods/"+mod(e,"language-reload").file(),"disabled");
        PresetOptions.preserveChoices(new Engine.Profile(Files.createTempDirectory("choices"),"Test","Custom",Engine.MC,"Fabric"),automatic,boxes);
        assert box(boxes,"nvidium").getClientProperty("preserveModChoice")==null;
        assert PresetOptions.loaded(e.catalog,automatic).contains(mod(e,"sodium"));
        PerformanceChoices.presetButton(boxes,toggles,PerformanceChoices.Preset.OPTIMAL,true).doClick(0);
        assert !lang.isSelected():"Preset restored a disabled mod";
        lang.putClientProperty("preserveModChoice",null);
        lazyBox.setSelected(true);
        // A preset still reaches boxes the rules disabled, and its own set has no clash.
        PerformanceChoices.presetButton(boxes,toggles,PerformanceChoices.Preset.OPTIMAL,true).doClick(0);
        assert lang.isSelected()&&!lazyBox.isSelected():"Optimal must pick Language Reload even while it was blocked";
        assert !toggles.get("terrain").isSelected()&&!toggles.get("extra-render").isSelected();
        assert !toggles.get("extra-render").isEnabled():"Better Block Entities must be blocked while Optimized Block Entities is on";
        var on=PresetOptions.picked(boxes);var groups=PresetOptions.ticked(toggles);
        var active=PresetOptions.selection(gl,on,groups);
        for(String slug:on){
            var others=new HashSet<>(active);others.remove(slug);
            assert PresetOptions.blocked(gl,slug,others)==null:"Optimal FPS picks a blocked mod: "+slug+" "+PresetOptions.blocked(gl,slug,others);
        }
        assert groups.containsAll(List.of("krypton","oneclient")):"backend optimizations are on with the preset: "+groups;

        // ---- Saving: an earlier selection with clashes opens untouched, but can't be saved until they are settled
        var saved=new LinkedHashMap<Engine.Mod,JCheckBox>();
        var earlier=Set.of("gnetum","exordium","obe","fps-reducer","sodium-extra");
        for(var m:e.catalog)if(PerformanceChoices.added(m))saved.put(m,new JCheckBox(m.slug(),earlier.contains(m.slug())));
        var savedToggles=new LinkedHashMap<String,JCheckBox>();
        for(var t:PresetOptions.TOGGLES)savedToggles.put(t.group(),new JCheckBox(t.label(),t.group().equals("extra-render")));
        PresetOptions.wire(gl,()->RenderBackend.OPENGL,saved,savedToggles);
        for(String slug:earlier)assert box(saved,slug).isSelected()&&box(saved,slug).isEnabled():"migration changed or locked "+slug;
        var plainCheck=new PresetCheck();
        java.util.function.Supplier<List<String>> gate=()->PresetOptions.unresolved(gl,RenderBackend.OPENGL,saved,savedToggles,plainCheck);
        assert gate.get().size()==2:gate.get(); // HUD caching and block entities (feature box + mod); idle FPS only warns
        box(saved,"exordium").setSelected(false);
        assert gate.get().size()==1&&gate.get().get(0).startsWith("Block entity rendering"):gate.get();
        savedToggles.get("extra-render").setSelected(false);
        assert gate.get().isEmpty():gate.get();
        for(String slug:List.of("gnetum","obe","sodium-extra","fps-reducer"))assert box(saved,slug).isSelected():"settling a clash must keep "+slug;
        assert PresetOptions.unresolved(gl,Set.of("cull-fewer-leaves"),Set.of(),Set.of(),Map.of()).size()==1; // declared break with More Culling
        // A core mod turned off in Content doesn't clash with a pick.
        var state=new Properties();
        assert PresetOptions.loaded(e.catalog,state).size()==e.catalog.size();
        state.setProperty("mods/"+mod(e,"moreculling").file(),"false"); // how Content records a mod that is off
        var without=new PresetOptions.Context(PresetOptions.loaded(e.catalog,state),RenderBackend.OPENGL,off,null);
        assert PresetOptions.unresolved(without,Set.of("cull-fewer-leaves"),Set.of(),Set.of(),Map.of()).isEmpty();
        // Mods added by hand count, but two of them clashing can't be settled here and must not lock the page.
        assert PresetOptions.unresolved(gl,Set.of("gnetum"),Set.of(),Set.of("exordium"),Map.of()).size()==1;
        assert PresetOptions.unresolved(gl,Set.of(),Set.of(),Set.of("gnetum","exordium"),Map.of()).isEmpty();
        // VulkanMod turns both of these off, and their boxes are locked: not a clash until OpenGL is back.
        if(off.containsKey("obe")&&off.containsKey("better-block-entities"))
            assert PresetOptions.unresolved(vk,Set.of("obe"),Set.of("extra-render"),Set.of(),Map.of()).isEmpty();
        // Every preset can be saved as it comes, with Nvidium and with the features Competitive keeps.
        var presetGroups=Set.of("krypton","c2me-fabric","oneclient","iris","zoom","maps","essential","fadeless");
        var distantGroups=new HashSet<>(presetGroups);distantGroups.addAll(List.of("terrain","voxy-extra"));
        var withNvidium=new HashSet<>(PerformanceChoices.FPS_MODS);withNvidium.add("nvidium");
        for(var mods:List.of(PerformanceChoices.FPS_MODS,withNvidium,PerformanceChoices.COMPETITIVE_MODS))for(var set:List.of(presetGroups,distantGroups)){
            var left=PresetOptions.unresolved(gl,mods,set,Set.of(),Map.of());
            assert left.isEmpty():left;
        }

        // ---- The managed line follows preset buttons and Undo
        savedToggles.get("krypton").setSelected(false);savedToggles.get("oneclient").setSelected(false);
        var line=new JLabel();PresetOptions.bindSummary(line,e.catalog,savedToggles);
        String before=line.getText();
        assert before.contains("Krypton networking (off until you pick a preset)"):before;
        var optimal=PerformanceChoices.presetButton(saved,savedToggles,PerformanceChoices.Preset.OPTIMAL,true);
        var undo=PerformanceChoices.undoButton(optimal);
        optimal.doClick(0);
        assert line.getText().contains("Krypton networking (on)")&&!line.getText().contains("(off until"):line.getText();
        undo.doClick(0);
        assert line.getText().equals(before):line.getText();

        // ---- A 2.1 profile on disk: saving the page's groups touches only "extras"
        var p=e.create("Migration","FPS + QoL");
        var settings=ProfileUpgrade.settings(p.dir(),"vesper.properties");
        var old=Engine.read(settings);
        old.setProperty("extras","fps-defaults,krypton,maps,some-future-group");old.setProperty("visualDefaults","2");
        old.setProperty("renderBackend","vulkan");old.setProperty("preset","Optimal FPS");old.setProperty("custom-key","kept");
        Engine.save(settings,old);
        var personal=p.dir().resolve("personal.properties");Files.writeString(personal,"ram=6\nnickname=Mine\n");
        var options=p.game().resolve("options.txt");Files.writeString(options,"key_key.jump:key.keyboard.j\nrenderDistance:12\n");
        var wardrobe=p.game().resolve("config/vesper-cosmetics.properties");Files.createDirectories(wardrobe.getParent());Files.writeString(wardrobe,"look=phoenix_wings\n");
        var had=e.extras(p);
        var shown=new LinkedHashMap<String,Boolean>();for(var t:PresetOptions.TOGGLES)shown.put(t.group(),had.contains(t.group()));
        e.extras(p,PresetOptions.mergeGroups(had,shown)); // OK without touching anything
        assert e.extras(p).equals(had)&&had.contains("some-future-group"):e.extras(p);
        var now=Engine.read(settings);now.remove("extras");old.remove("extras");
        assert now.equals(old):now;
        assert Files.readString(personal).equals("ram=6\nnickname=Mine\n")&&Files.readString(options).startsWith("key_key.jump:key.keyboard.j")&&Files.readString(wardrobe).equals("look=phoenix_wings\n");

        // ---- "Choose mods": adds only, same rules
        var q=e.create("Chooser","FPS Boost");
        var current=new HashMap<Engine.Mod,Content.Item>();
        for(String slug:List.of("exordium","sodium"))current.put(mod(e,slug),new Content.Item("mods",mod(e,slug).file(),true,true,false));
        var chooser=PerformanceChoices.chooser(e,q,current,Set.of("moreculling"),arc);
        var exordium=box(chooser.boxes(),"exordium");
        assert exordium.isSelected()&&!exordium.isEnabled()&&chooser.picks().isEmpty():"a mod that is on is shown, locked, and not a pick";
        var gnetum=box(chooser.boxes(),"gnetum");
        assert !gnetum.isEnabled()&&gnetum.getToolTipText().contains("already on; turn it off under Content"):gnetum.getToolTipText();
        assert !box(chooser.boxes(),"cull-fewer-leaves").isEnabled():"clashes with More Culling, which is on";
        assert !box(chooser.boxes(),"nvidium").isEnabled():"needs NVIDIA";
        box(chooser.boxes(),"lazy-language-loader").setSelected(true);
        chooser.all().doClick(0);
        var picks=new HashSet<String>();chooser.picks().forEach(m->picks.add(m.slug()));
        assert picks.contains("lazy-language-loader")&&!picks.contains("language-reload"):"the button must not replace your pick: "+picks;
        assert picks.contains("sodium-extra")&&!picks.contains("exordium")&&!picks.contains("sodium"):picks;
        for(String slug:picks){
            var others=new HashSet<>(picks);others.remove(slug);others.addAll(List.of("exordium","sodium","moreculling"));
            assert PresetOptions.blocked(gl,slug,others)==null:slug;
        }
        // More Culling off (not in the active set): its replacement can be picked.
        assert box(PerformanceChoices.chooser(e,q,Map.of(),Set.of(),arc).boxes(),"cull-fewer-leaves").isEnabled();
        // VulkanMod profile: OpenGL-only mods can't be picked.
        RenderBackend.write(q,RenderBackend.VULKAN);
        assert !box(PerformanceChoices.chooser(e,q,Map.of(),Set.of(),arc).boxes(),"sodium-extra").isEnabled();
        // Other versions: one plain list, no 1.21.11-only additions.
        var r=e.create("Older","Custom","1.21.8","Fabric");
        var older=PerformanceChoices.chooser(e,r,Map.of(),Set.of(),arc);
        assert older.boxes().keySet().stream().noneMatch(PerformanceChoices::added)&&older.advanced().getComponentCount()==0;
        assert !older.boxes().isEmpty()&&older.boxes().values().stream().allMatch(JCheckBox::isEnabled);
        System.out.println("PresetOptionsTest passed");
    }
}
