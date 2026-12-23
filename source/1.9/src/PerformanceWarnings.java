import java.util.*;
import javax.swing.*;
import java.awt.Color;

// Advisories for overlapping features. Fabric's declared version rules are
// checked separately using the actual installed JARs before launch.
final class PerformanceWarnings {
    static void overlap(List<String> result,Set<String> selected,String label,String... keys){
        var hits=new ArrayList<String>();
        for(String id:keys)if(selected.contains(id))hits.add(PerformanceChoices.names.getOrDefault(id,id));
        if(hits.size()>1)result.add(label+" — "+String.join(" + ",hits)+". Try using one.");
    }
    static List<String> warnings(Set<String> s){
        var out=new ArrayList<String>();
        overlap(out,s,"HUD caching","gnetum","exordium");
        overlap(out,s,"Block entity rendering","better-block-entities","fastchest-revived","obe");
        overlap(out,s,"Leaf rendering","cull-leaves","cull-fewer-leaves","optileaves-fabric");
        overlap(out,s,"Language reload","language-reload","lazy-language-loader");
        overlap(out,s,"Adaptive particle limits","smart-particles","particull");
        if(s.contains("asyncparticles")&&s.contains("c2me-fabric"))out.add("AsyncParticles + C2ME can cause issues on some systems. Test separately if the game stalls.");
        if(s.contains("asyncparticles")&&(s.contains("optifine")||s.contains("optifabric")||s.contains("madparticle")))out.add("Incompatible: AsyncParticles does not support OptiFine or MadParticle.");
        if(s.contains("zfastnoise")&&s.contains("noisium"))out.add("Incompatible: ZFastNoise + Noisium. Disable one.");
        if(s.contains("forcecloseworldloadingscreen")&&(s.contains("fastload")||s.contains("feather")))out.add("Incompatible: Force Close World Loading Screen does not support Fastload or Feather.");
        overlap(out,s,"Sound scheduling","audiothrottle","audio-engine-tweaks","rsls");
        overlap(out,s,"Server list ping","fastserverpings","fast-ip-ping");
        overlap(out,s,"Thread scheduling","smooth-boot","threadtweak");
        overlap(out,s,"Idle FPS controls","dynamic-fps","fps-reducer","idletweaks");
        overlap(out,s,"Entity detail","perceptiframe","ayg7iYUG");
        if(s.contains("nvidium")&&!s.contains("sodium"))out.add("Nvidium requires Sodium. Enable Sodium before launching.");
        if(s.contains("voxy")&&!s.contains("sodium"))out.add("Voxy requires Sodium. Enable Sodium before launching.");
        if(s.contains("nvidium")){
            out.add("Nvidium needs a supported NVIDIA GPU and Sodium. Active shaders disable its renderer.");
            if(s.contains("voxy"))out.add("Nvidium + Voxy change terrain rendering. Test separately if distant terrain glitches.");
        }
        if(s.contains("exordium"))out.add("Exordium can cause visual glitches. Leave Fast Crosshair off with ImmediatelyFast.");
        if(s.contains("ayg7iYUG")&&(s.contains("gnetum")||s.contains("exordium")||s.contains("entityculling")))
            out.add("FPSFlow overlaps HUD or entity optimizers. Use Tune rendering or disable FPSFlow.");
        if(s.contains("voxy")&&s.contains("iris"))out.add("If shaders are active, use a shader pack with explicit Voxy support.");
        if(s.contains("moreculling")&&(s.contains("cull-leaves")||s.contains("cull-fewer-leaves")||s.contains("optileaves-fabric")))
            out.add("A leaf optimizer is selected with More Culling. Avoid enabling leaf culling in both.");
        return out;
    }
    static Set<String> selection(Engine e,Map<Engine.Mod,JCheckBox> mods,Map<String,JCheckBox> groups,Properties state){
        var selected=new HashSet<String>();
        mods.forEach((m,b)->{if(b.isSelected())selected.add(m.slug());});
        for(var m:e.catalog){
            if(m.group().equals("core")&&Content.active(state,m.file()))selected.add(m.slug());
            if(groups.containsKey(m.group())&&groups.get(m.group()).isSelected())selected.add(m.slug());
        }
        if(selected.contains("voxy-extra"))selected.add("voxy");
        return selected;
    }
    private static JScrollPane listing(List<String> issues){
        var text=new JTextArea(String.join("\n\n",issues),Math.min(12,issues.size()*3),48);
        text.setLineWrap(true);text.setWrapStyleWord(true);text.setEditable(false);text.setCaretPosition(0);
        return new JScrollPane(text);
    }
    /** Issues with no way past them: the only button goes back to the options. */
    static void mustResolve(java.awt.Component owner,String lead,List<String> issues){
        JOptionPane.showMessageDialog(owner,new Object[]{lead,listing(issues)},"Performance compatibility",JOptionPane.WARNING_MESSAGE);
    }
    static boolean confirm(java.awt.Component owner,List<String> issues){
        if(issues.isEmpty())return true;
        if(issues.stream().anyMatch(x->x.startsWith("Incompatible:"))){
            mustResolve(owner,"Resolve these incompatibilities before enabling the mods.",issues);
            return false;
        }
        return JOptionPane.showOptionDialog(owner,new Object[]{"Review these combinations before continuing.",listing(issues)},
            "Performance compatibility",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,
            new String[]{"Review options","Continue anyway"},"Review options")==1;
    }
    static boolean confirmAdd(Engine e,Engine.Profile p,List<Engine.Mod> picks)throws Exception{
        if(!p.hud())return true;
        return PresetCheck.read(e,p).confirmEnable(picks.stream().map(Engine.Mod::slug).toList());
    }
    static JButton live(Engine e,Map<Engine.Mod,JCheckBox> mods,Map<String,JCheckBox> groups,Properties state){
        return live(e,mods,groups,state,new PresetCheck());
    }
    static JButton live(Engine e,Map<Engine.Mod,JCheckBox> mods,Map<String,JCheckBox> groups,Properties state,PresetCheck check){
        var bar=Look.button("",false);
        Runnable refresh=()->{
            var notes=check.preset(selection(e,mods,groups,state));
            bar.setEnabled(!notes.isEmpty());
            bar.setForeground(notes.isEmpty()?Vesper.MUTED:new Color(255,190,115));
            String line=notes.isEmpty()?"Fabric also checks installed mods at launch.":notes.getFirst();
            if(line.length()>74)line=line.substring(0,71)+"…";
            bar.setText(notes.isEmpty()?line:"Review ("+notes.size()+")  "+line);
        };
        bar.addActionListener(ev->confirm(bar,check.preset(selection(e,mods,groups,state))));
        for(var b:mods.values())b.addItemListener(ev->refresh.run());
        for(var b:groups.values())b.addItemListener(ev->refresh.run());
        refresh.run();return bar;
    }
}
