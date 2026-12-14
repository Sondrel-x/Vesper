import java.nio.file.*;
import java.util.*;
import javax.swing.*;

final class PerformanceChoices {
    static final String PVP_WARNING=" (some PvP servers may ban players for using this mod; check their rules)";
    static final Map<String,String> names=Map.ofEntries(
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
        Map.entry("exordium","Exordium"),Map.entry("perceptiframe","PerceptiFrame"),Map.entry("ayg7iYUG","FPSFlow"));
    static final Map<String,String> tips=Map.ofEntries(
        Map.entry("fast-ip-ping","Skip reverse DNS lookups for server IPs"),
        Map.entry("optis","Texture memory use (file name is osmium)"),
        Map.entry("gnetum","Spread HUD updates over frames. Test separately from Exordium."),
        Map.entry("scalablelux","Lighting updates"),Map.entry("lomka","CPU and memory optimizations"),
        Map.entry("asynclogger","Background logging"),Map.entry("fastquit","Save singleplayer worlds in the background"),
        Map.entry("asyncparticles","Beta • particle processing. Test with your particle settings."),
        Map.entry("ixeris","Changes input polling"),Map.entry("exordium","GUI frame limiting. Leave Fast Crosshair off with ImmediatelyFast."),
        Map.entry("perceptiframe","Adaptive entity detail"),Map.entry("ayg7iYUG","Entity rendering and culling"));
    static boolean experimental(Engine.Mod m){return m.group().equals("experimental");}
    static boolean added(Engine.Mod m){return experimental(m)||m.group().equals("optional-performance");}
    static void enableStandard(Map<Engine.Mod,JCheckBox> checks){
        checks.forEach((m,c)->{if(!experimental(m))c.setSelected(true);});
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
        for(var m:engine.catalog)if(tips.containsKey(m.slug())){
            String file=state.getProperty("file/mr/"+m.id(),m.file());
            for(var i:items)if(i.name().equals(file)||i.name().equals(m.file())){
                result.put(m,i);break;
            }
        }
        return result;
    }
    static void presetRows(Engine engine,Engine.Profile p,JPanel pane,Map<Engine.Mod,Content.Item> installed,
                           Map<Engine.Mod,JCheckBox> checks){
        if(!p.hud())return;
        for(boolean experimental:new boolean[]{false,true}){
            pane.add(new JLabel(experimental?"Experimental · test individually":"Additional performance mods · 2.1"));
            for(var m:engine.catalog)if(added(m)&&experimental(m)==experimental){
                var item=installed.get(m);
                var box=new JCheckBox(names.get(m.slug()),item!=null&&item.on());
                box.setToolTipText(tips.get(m.slug()));checks.put(m,box);pane.add(box);
            }
        }
    }
    static void open(Sonder app,Engine.Profile profile)throws Exception{
        if(!app.editable(profile))return;
        var checks=new LinkedHashMap<Engine.Mod,JCheckBox>();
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
                var box=new JCheckBox(name);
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
        if(JOptionPane.showConfirmDialog(app,new Object[]{"Choose mods to enable in "+profile.name()+".",all,scroll},
                "Performance mods",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        var picks=checks.entrySet().stream().filter(x->x.getValue().isSelected()).map(Map.Entry::getKey).toList();
        install(app,profile,picks);
    }
    static void install(Sonder app,Engine.Profile profile,List<Engine.Mod> picks){
        install(app,profile,picks,0);
    }
    static void install(Sonder app,Engine.Profile profile,List<Engine.Mod> picks,int tuning){
        if(picks.isEmpty()&&tuning==0)return;
        app.work("Checking compatible performance mods…",update->{
            var catalog=new Catalog(app.e,profile,false);var issues=new ArrayList<String>();int enabled=0;
            for(var m:picks){
                String name=names.get(m.slug());update.accept("Checking "+name+"…");
                try{
                    var receipt=Engine.read(Content.stateFile(profile));
                    var managed=app.e.chosen(profile,app.e.extras(profile)).stream().filter(x->x.id().equals(m.id())).findFirst();
                    String file=managed.map(Engine.Mod::file).orElse(receipt.getProperty("file/mr/"+m.id()));
                    if(file==null||managed.isEmpty()&&!Files.isRegularFile(profile.game().resolve("mods").resolve(file))&&!Files.isRegularFile(Content.parked(profile,file))){
                        if(profile.hud()&&tips.containsKey(m.slug())){
                            catalog.installPerformance(m,update);
                        }else{
                            var versions=catalog.versions(m.id());
                            if(versions.isEmpty()){issues.add(name+" has no compatible release.");continue;}
                            var release=versions.stream().filter(x->x.channel().equals("release")).findFirst().orElse(versions.get(0));
                            catalog.install(new Catalog.Hit(m.id(),name,"",""),release.id(),update);
                        }
                        file=Engine.read(Content.stateFile(profile)).getProperty("file/mr/"+m.id());
                    }
                    if(file!=null&&!Content.active(Engine.read(Content.stateFile(profile)),file)){
                        var item=new Content.Item("mods",file,true,false,managed.isPresent());
                        Content.change(profile,item,true,false);
                    }
                    if(file==null)issues.add(name+" — installation could not be confirmed.");else enabled++;
                }catch(Exception ex){issues.add(name+" — "+Sonder.message(ex));}
            }
            String result=picks.isEmpty()?"":"Enabled "+enabled+" of "+picks.size()+" performance mods. ";
            if(tuning!=0){
                try{
                    if(tuning>0)RenderCompatibility.tune(profile);else RenderCompatibility.restore(profile);
                    result+=tuning>0?"Rendering tuned.":"Rendering settings restored.";
                }catch(Exception ex){issues.add("Rendering settings — "+Sonder.message(ex));result+="Check rendering settings.";}
            }
            if(!issues.isEmpty())SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(app,String.join("\n",issues),"Performance mod results",JOptionPane.INFORMATION_MESSAGE));
            return result;
        });
    }
}
