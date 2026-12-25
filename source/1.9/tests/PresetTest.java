import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.swing.*;

// Pass the directory containing the catalog downloads, named by SHA-512 or as tools/preset_metadata.py names them (the
// catalog's file name). Preset mods that are not there are downloaded. With "all" as second argument every catalog jar has to be there.
class PresetTest {
    public static void main(String[] args)throws Exception{
        var base=Files.createTempDirectory("preset-test");
        var e=new Engine(base);
        for(var m:e.catalog)for(String name:List.of(m.hash()+".jar",m.file())){
            var jar=Path.of(args[0],name);
            if(Files.exists(jar)&&Engine.hash(jar).equals(m.hash())){Files.copy(jar,e.cache.resolve(m.hash()+".jar"),StandardCopyOption.REPLACE_EXISTING);break;}
        }
        // A fixed computer: on one without a graphics card the distant terrain button asks first, as soon as background detection is done.
        var pc=new Hardware.Info("Test CPU",12,32,List.of(new Hardware.GpuInfo("AMD Radeon RX 6700 XT",12288,false)),"Test","amd64",21,60,false);
        var detected=Hardware.class.getDeclaredField("pending");detected.setAccessible(true);detected.set(null,java.util.concurrent.CompletableFuture.completedFuture(pc));
        boolean complete=falseRefusals(e,"Catalog jars",List.of(args).contains("all"));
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
        if(!complete)falseRefusals(e,"With the downloads of this run",false);
    }
    /** Every catalog jar at hand, optional ones too, alone in a profile: nothing can be accepted any more, so none may be refused. True when all were at hand. */
    static boolean falseRefusals(Engine e,String label,boolean all)throws Exception{
        var missing=new ArrayList<String>();var refused=new ArrayList<String>();int checked=0;
        var p=e.create(label,"Custom");Path mods=Files.createDirectories(p.game().resolve("mods"));
        for(var m:e.catalog){
            Path jar=e.cache.resolve(m.hash()+".jar"),placed=mods.resolve(m.file());
            if(!Files.exists(jar)){missing.add(m.file());continue;}
            Files.copy(jar,placed);checked++;
            try{
                assert !RenderBackend.settle(e,p,c->{throw new AssertionError(c.text());});
                RenderBackend.unchecked(p,q->RenderBackend.Answer.CANCEL);
                RenderBackend.neverBoth(p);RenderBackend.neverBoth(p,true);
            }catch(java.io.IOException ex){refused.add(m.file()+": "+ex.getMessage()+" ["+String.join("; ",unread(Files.readAllBytes(jar),m.file(),1))+"]");}
            Files.delete(placed);
        }
        System.out.println(label+" checked for false refusals: "+checked+" of "+e.catalog.size()+", refused: "+refused.size()+(missing.isEmpty()?"":", not at hand: "+String.join(", ",missing)));
        assert refused.isEmpty():String.join("\n",refused);
        assert !all||missing.isEmpty():"not at hand: "+missing;
        return missing.isEmpty();
    }
    /** Why the scan stops inside this jar: each nested jar that is damaged, too large or too deep. */
    static List<String> unread(byte[] jar,String path,int depth)throws Exception{
        var entries=new HashMap<String,byte[]>();
        try(var z=new ZipInputStream(new java.io.ByteArrayInputStream(jar))){for(ZipEntry x;(x=z.getNextEntry())!=null;)entries.put(x.getName(),z.readAllBytes());}
        catch(java.io.IOException ex){return List.of(path+": "+ex);}
        byte[] meta=entries.get("fabric.mod.json");
        if(meta==null)return entries.isEmpty()?List.of(path+": not a readable jar"):List.of();
        if(meta.length>ModScanner.META_LIMIT)return List.of(path+": fabric.mod.json has "+meta.length+" bytes");
        com.google.gson.JsonObject info;
        try{info=ModScanner.parse(meta);}catch(java.io.IOException ex){return List.of(path+": "+ex.getMessage());}
        var out=new ArrayList<String>();
        if(info.has("jars"))for(var el:info.getAsJsonArray("jars")){
            String file=ModScanner.text(el.getAsJsonObject(),"file");byte[] inner=entries.get(file);
            if(inner==null)continue;
            if(depth>ModScanner.MAX_DEPTH)out.add(path+"!"+file+": nested deeper than "+ModScanner.MAX_DEPTH);
            else if(inner.length>ModScanner.NESTED_LIMIT)out.add(path+"!"+file+": "+inner.length+" bytes");
            else out.addAll(unread(inner,path+"!"+file,depth+1));
        }
        return out;
    }
}
