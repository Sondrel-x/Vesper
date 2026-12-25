import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.swing.*;

// Pass the directory containing the catalog downloads named by SHA-512.
class PresetTest {
    public static void main(String[] args)throws Exception{
        var base=Files.createTempDirectory("preset-test");
        var e=new Engine(base);
        for(var m:e.catalog){
            var jar=Path.of(args[0],m.hash()+".jar");
            if(Files.exists(jar))Files.copy(jar,e.cache.resolve(jar.getFileName()),StandardCopyOption.REPLACE_EXISTING);
        }
        // The real Sodium and Lithium, alone in a profile: no question, and neither launch path refuses.
        var plain=e.create("Sodium and Lithium","Custom");Files.createDirectories(plain.game().resolve("mods"));
        for(String slug:List.of("sodium","lithium")){
            var m=e.catalog.stream().filter(x->x.slug().equals(slug)).findFirst().orElseThrow();
            Path jar=e.cache.resolve(m.hash()+".jar");
            if(!Files.exists(jar)){var fill=e.create("Download "+slug,"FPS Boost");e.prepare(fill,x->{});jar=fill.game().resolve("mods").resolve(m.file());}
            assert Engine.hash(jar).equals(m.hash()):slug;
            Files.copy(jar,plain.game().resolve("mods").resolve(m.file()));
        }
        assert !RenderBackend.settle(e,plain,c->{throw new AssertionError(c.text());});
        RenderBackend.unchecked(plain,q->{throw new AssertionError("false alarm: "+q.text());});
        RenderBackend.neverBoth(plain);
        var opened=new int[1];OfficialLauncher.open(plain,()->opened[0]++);assert opened[0]==1;
        for(String kind:List.of("FPS Boost","FPS + QoL")){
            var p=e.create(kind,kind);
            e.prepare(p,x->{});
            // The real mods of both setups are read completely: the launch is neither asked about nor refused.
            var vulkan=e.create(kind+" Vulkan",kind,RenderBackend.VULKAN);e.prepare(vulkan,x->{});
            for(var ready:List.of(p,vulkan)){
                RenderBackend.unchecked(ready,q->{throw new AssertionError("false alarm: "+q.text());});
                RenderBackend.neverBoth(ready);
            }
            var restart=new Engine(base);
            var items=PerformanceChoices.installed(restart,p);
            var boxes=new LinkedHashMap<Engine.Mod,JCheckBox>();
            var pane=new JPanel();
            PerformanceChoices.presetRows(restart,p,pane,items,boxes);
            // Every listed option that the preset's FPS_MODS names starts ticked, and nothing else (list ported from OneClient 2.15).
            var on=new TreeSet<String>();var want=new TreeSet<String>();
            boxes.forEach((m,b)->{if(b.isSelected())on.add(m.slug());if(PerformanceChoices.FPS_MODS.contains(m.slug()))want.add(m.slug());});
            assert on.equals(want)&&want.size()>=9:kind+": ticked "+on+", expected "+want; // 9 listed since Gnetum left the defaults (measured cost)
            for(boolean far:List.of(false,true)){
                boxes.values().forEach(b->b.setSelected(false));
                PerformanceChoices.optimalButton(boxes,Map.of(),far).doClick(0);
                var byBox=new HashMap<JCheckBox,Engine.Mod>();boxes.forEach((m,b)->byBox.put(b,m));
                var selected=new TreeSet<String>();var expected=new TreeSet<String>();
                boolean alternatives=false;
                for(var component:pane.getComponents()){
                    if(component instanceof JLabel label)alternatives=label.getText().startsWith("Alternatives");
                    if(alternatives&&component instanceof JCheckBox box&&byBox.get(box) instanceof Engine.Mod m){
                        if(box.isSelected())selected.add(m.slug());
                        if(PerformanceChoices.FPS_MODS.contains(m.slug()))expected.add(m.slug());
                    }
                }
                // Optimal ticks the preset's own list (OneClient 2.15 port) and no other alternative.
                assert selected.equals(expected):selected+" vs "+expected;
            }
            // Standard set: of each same-job pair exactly one stays on, the one the preset names.
            boxes.values().forEach(b->b.setSelected(false));
            PerformanceChoices.enableStandard(boxes);
            var ticked=new HashSet<String>();boxes.forEach((m,b)->{if(b.isSelected())ticked.add(m.slug());});
            for(var pair:List.of(List.of("language-reload","lazy-language-loader"),List.of("obe","better-block-entities"))){
                boolean both=boxes.keySet().stream().filter(m->pair.contains(m.slug())).count()==2;
                if(!both)continue;
                long both_on=pair.stream().filter(ticked::contains).count();
                assert both_on==1:kind+": "+pair+" ticked "+both_on;
                String pick=PerformanceChoices.FPS_MODS.contains(pair.get(0))?pair.get(0):PerformanceChoices.FPS_MODS.contains(pair.get(1))?pair.get(1):null;
                assert pick==null||ticked.contains(pick):kind+": expected "+pick;
            }
            for(var m:boxes.keySet())if(PerformanceChoices.FPS_MODS.contains(m.slug())){
                var item=items.get(m);
                assert item.on()&&Files.isRegularFile(item.file(p));
                Content.change(p,item,false,false);
                assert !PerformanceChoices.installed(restart,p).get(m).on();
                PerformanceChoices.enableOne(restart,p,m,x->{});
                assert PerformanceChoices.installed(restart,p).get(m).on();
            }
            var check=PresetCheck.read(e,p);
            assert check.review(check.active).isEmpty():check.review(check.active);
            try(var z=new ZipOutputStream(Files.newOutputStream(p.game().resolve("mods/unrelated-name.jar")))){
                z.putNextEntry(new ZipEntry("fabric.mod.json"));
                z.write("{'id':'phosphor','version':'1.0'}".replace((char)39,(char)34).getBytes());
            }
            check=PresetCheck.read(e,p);
            assert check.preset(Set.of("scalablelux")).stream().anyMatch(x->x.startsWith("Incompatible:")&&x.contains("phosphor"));
            assert check.preset(Set.of("gnetum","exordium")).stream().anyMatch(x->x.contains("HUD caching"));
            assert check.preset(Set.of("asyncparticles","particle_core")).isEmpty();
            System.out.println(kind+" passed default, restart, toggle, imported conflict and advisory checks.");
        }
    }
}
