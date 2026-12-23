import java.nio.file.*;
import java.util.*;
import javax.swing.*;

// Vesper 2.2 Preset options rules: dependency resolution, conflict blocking, recommendation and migration.
// Needs no downloads: run with tools/test-launcher.sh PresetOptionsTest.
class PresetOptionsTest {
    static JCheckBox box(Map<Engine.Mod,JCheckBox> boxes,String slug){
        for(var x:boxes.entrySet())if(x.getKey().slug().equals(slug))return x.getValue();
        throw new AssertionError("no box for "+slug);
    }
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
        var reducer=PresetOptions.blocked(gl,"fps-reducer",core);
        assert reducer!=null&&reducer.kind()==PresetOptions.Kind.SAME_JOB&&reducer.reason().contains("always included"):reducer;
        var leaves=PresetOptions.blocked(gl,"cull-fewer-leaves",core); // declares breaks moreculling:* in its fabric.mod.json
        assert leaves!=null&&leaves.kind()==PresetOptions.Kind.INCOMPATIBLE&&leaves.reason().contains("More Culling"):leaves;
        // Version ranges count: Sodium only breaks SSPB and More Culling below the pinned versions.
        assert PresetOptions.breaks("sspb",Set.of("sodium"))==null;
        assert PresetOptions.breaks("moreculling",Set.of("sodium"))==null;
        var nvArc=PresetOptions.blocked(new PresetOptions.Context(e.catalog,RenderBackend.OPENGL,off,arc),"nvidium",core);
        assert nvArc!=null&&nvArc.kind()==PresetOptions.Kind.HARDWARE:nvArc;
        assert PresetOptions.blocked(new PresetOptions.Context(e.catalog,RenderBackend.OPENGL,off,rtx),"nvidium",core)==null;

        // ---- Recommendation
        var unknown=PresetOptions.recommend(null);
        assert unknown.preset()==PerformanceChoices.Preset.OPTIMAL&&unknown.backend()==RenderBackend.OPENGL;
        var arcAdvice=PresetOptions.recommend(arc);
        assert arcAdvice.preset()==PerformanceChoices.Preset.OPTIMAL&&arcAdvice.backend()==RenderBackend.OPENGL;
        assert arcAdvice.notes().stream().anyMatch(x->x.contains("not recommended")):arcAdvice.notes(); // integrated: no distant terrain push
        assert arcAdvice.notes().stream().noneMatch(x->x.contains("Nvidium")&&x.startsWith("Adds"));
        assert PresetOptions.recommend(rtx).notes().stream().anyMatch(x->x.startsWith("Adds Nvidium"));
        assert PresetOptions.recommend(small).notes().stream().anyMatch(x->x.startsWith("C2ME left off"));
        assert arcAdvice.summary().startsWith("Recommended for this computer: Optimal FPS");

        // ---- Migration: nothing chosen earlier is lost
        var plain=PresetOptions.migrate(gl,Set.of("sodium-extra","quick-pack"),Set.of("fps-defaults","krypton"));
        assert !plain.openAdvanced()&&plain.kept().isEmpty()&&plain.note()==null:plain;
        var own=PresetOptions.migrate(gl,Set.of("gnetum","renderscale"),Set.of("fps-defaults","extra-render"));
        assert own.openAdvanced()&&own.kept().containsAll(List.of("Gnetum","RenderScale","Better Block Entities + BadOptimizations")):own;
        var clash=PresetOptions.migrate(gl,Set.of("gnetum","exordium"),Set.of()); // Set.of is read-only: any removal would throw
        assert clash.openAdvanced()&&clash.conflicts().size()==2:clash;
        assert clash.note().contains("Pick one of each");
        var vulkan=PresetOptions.migrate(vk,Set.of("sodium-extra"),Set.of("fps-defaults"));
        assert vulkan.conflicts().isEmpty()&&!vulkan.openAdvanced():vulkan; // a backend lock is not a clash to settle
        var hidden=PresetOptions.mergeGroups(Set.of("reload","maps","krypton"),Map.of("maps",false));
        assert hidden.contains("reload")&&hidden.contains("krypton")&&!hidden.contains("maps"):hidden; // groups without a box survive

        // ---- The page wiring
        var boxes=new LinkedHashMap<Engine.Mod,JCheckBox>();
        for(var m:e.catalog)if(PerformanceChoices.added(m))boxes.put(m,new JCheckBox(m.slug()));
        var toggles=new LinkedHashMap<String,JCheckBox>();
        for(var t:PresetOptions.TOGGLES)toggles.put(t.group(),new JCheckBox(t.label()));
        var backend=new RenderBackend[]{RenderBackend.OPENGL};
        var refresh=PresetOptions.wire(gl,()->backend[0],boxes,toggles);
        JCheckBox lang=box(boxes,"language-reload"),lazyBox=box(boxes,"lazy-language-loader");
        lang.setSelected(true);
        assert !lazyBox.isEnabled()&&lazyBox.getToolTipText().contains("Language Reload"):"same-job pick not blocked";
        lang.setSelected(false);
        assert lazyBox.isEnabled();
        lazyBox.setSelected(true);lang.setSelected(true);refresh.run(); // a migrated clash: both stay ticked and can be unticked
        assert lang.isSelected()&&lazyBox.isSelected()&&lang.isEnabled()&&lazyBox.isEnabled();
        lang.setSelected(false);
        assert !lang.isEnabled()&&lang.getClientProperty(PresetOptions.RULED)!=null;
        assert !box(boxes,"cull-fewer-leaves").isEnabled()&&!box(boxes,"fps-reducer").isEnabled();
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
        // A preset still reaches boxes the rules disabled, and its own set has no clash.
        PerformanceChoices.presetButton(boxes,toggles,PerformanceChoices.Preset.OPTIMAL,true).doClick(0);
        assert lang.isSelected()&&!lazyBox.isSelected():"Optimal must pick Language Reload even while it was blocked";
        assert !toggles.get("terrain").isSelected()&&!toggles.get("extra-render").isSelected();
        assert !toggles.get("extra-render").isEnabled():"Better Block Entities must be blocked while Optimized Block Entities is on";
        var on=new HashSet<String>();boxes.forEach((m,b)->{if(b.isSelected())on.add(m.slug());});
        var groups=new HashSet<String>();toggles.forEach((g,b)->{if(b.isSelected())groups.add(g);});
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
        assert gate.get().size()==3:gate.get(); // HUD caching, block entities (feature box + mod), idle FPS against a core mod
        box(saved,"exordium").setSelected(false);
        assert gate.get().size()==2&&gate.get().stream().noneMatch(x->x.startsWith("HUD caching")):gate.get();
        savedToggles.get("extra-render").setSelected(false);
        assert gate.get().size()==1&&gate.get().get(0).contains("Dynamic FPS (always included)"):gate.get();
        box(saved,"fps-reducer").setSelected(false);
        assert gate.get().isEmpty():gate.get();
        assert box(saved,"gnetum").isSelected()&&box(saved,"obe").isSelected()&&box(saved,"sodium-extra").isSelected():"settling a clash must keep the other picks";
        assert PresetOptions.unresolved(gl,Set.of("cull-fewer-leaves"),Set.of(),Set.of(),Map.of()).size()==1; // declared break with More Culling
        // A core mod turned off in Content doesn't clash with its replacement.
        var state=new Properties();
        String dynamic=e.catalog.stream().filter(m->m.slug().equals("dynamic-fps")).findFirst().orElseThrow().file();
        assert PresetOptions.loaded(e.catalog,state).size()==e.catalog.size();
        state.setProperty("mods/"+dynamic,"false"); // how Content records a mod that is off
        var without=new PresetOptions.Context(PresetOptions.loaded(e.catalog,state),RenderBackend.OPENGL,off,null);
        assert PresetOptions.unresolved(gl,Set.of("fps-reducer"),Set.of(),Set.of(),Map.of()).size()==1;
        assert PresetOptions.unresolved(without,Set.of("fps-reducer"),Set.of(),Set.of(),Map.of()).isEmpty();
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
        System.out.println("PresetOptionsTest passed");
    }
}
