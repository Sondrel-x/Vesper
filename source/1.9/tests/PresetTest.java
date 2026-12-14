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
        for(String kind:List.of("FPS Boost","FPS + QoL")){
            var p=e.create(kind,kind);
            e.prepare(p,x->{});
            var restart=new Engine(base);
            var items=PerformanceChoices.installed(restart,p);
            var boxes=new LinkedHashMap<Engine.Mod,JCheckBox>();
            var pane=new JPanel();
            PerformanceChoices.presetRows(restart,p,pane,items,boxes);
            assert boxes.values().stream().filter(AbstractButton::isSelected).count()==14;
            for(boolean far:List.of(false,true)){
                boxes.values().forEach(b->b.setSelected(false));
                PerformanceChoices.optimalButton(boxes,Map.of(),far).doClick(0);
                var selected=new HashSet<String>();
                boolean alternatives=false;
                for(var component:pane.getComponents()){
                    if(component instanceof JLabel label)alternatives=label.getText().startsWith("Alternatives");
                    if(alternatives&&component instanceof JCheckBox box&&box.isSelected())
                        selected.add(box.getText().split("  ·")[0]);
                }
                assert selected.equals(Set.of("Optimized Block Entities","Smart Particles","Lazy Language Loader")):selected;
                assert PerformanceChoices.selectionCount(boxes).contains("3 in Alternatives");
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
