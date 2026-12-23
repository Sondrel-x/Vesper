import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Supplier;
import javax.swing.*;

/**
 * The Vesper 2.2 Preset options page model: which options show by default, which sit under
 * Advanced, which Vesper manages by itself, which combinations are blocked, what this computer
 * should pick, and how an older selection carries over. The rules are plain functions
 * (PresetOptionsTest covers them); {@link #wire} applies them to the page's check boxes.
 *
 * Nothing here changes what a profile stores: feature groups stay in vesper.properties
 * ("extras") and performance mods stay on or off in the Content state, so every earlier
 * selection reads back unchanged.
 */
final class PresetOptions {
    enum Tier{BASIC,ADVANCED,AUTO}
    record Toggle(String group,String label,Tier tier){
        String shortLabel(){
            int cut=label.length();
            for(String mark:List.of(" •"," ("))if(label.indexOf(mark)>0)cut=Math.min(cut,label.indexOf(mark));
            return label.substring(0,cut);
        }
    }
    /**
     * Preset features in page order. BASIC shows on the simple page, ADVANCED under Advanced.
     * AUTO groups get no check box: every preset turns them on, and without a preset their
     * current state is kept as it is.
     */
    static final List<Toggle> TOGGLES=List.of(
        new Toggle("terrain","Distant terrain • Voxy + LOD Server Support",Tier.BASIC),
        new Toggle("iris","Shader support (Iris) • costs FPS even without a shader pack",Tier.BASIC),
        new Toggle("zoom","Zoomify • adjustable in-game zoom",Tier.BASIC),
        new Toggle("maps","Xaero’s world map and minimap (SMP) • costs about 40% of FPS in Vesper’s tests",Tier.BASIC),
        new Toggle("essential","Essential social features",Tier.BASIC),
        new Toggle("c2me-fabric","C2ME parallel chunk processing • presets set this for your CPU",Tier.ADVANCED),
        new Toggle("threadtweak","ThreadTweak • thread scheduling",Tier.ADVANCED),
        new Toggle("extra-render","Better Block Entities + BadOptimizations (some PvP servers may ban you)",Tier.ADVANCED),
        new Toggle("voxy-extra","Voxy Extra settings (turns on distant terrain)",Tier.ADVANCED),
        new Toggle("fast-ip-ping","Fast IP Ping • alternative server list ping",Tier.ADVANCED),
        new Toggle("fadeless","Fadeless transitions",Tier.ADVANCED),
        new Toggle("krypton","Krypton networking",Tier.AUTO),
        new Toggle("oneclient","Extended performance set (Debugify, VMP, Particle Core, ZFastNoise and more)",Tier.AUTO));
    static Toggle toggle(String group){
        for(var t:TOGGLES)if(t.group().equals(group))return t;
        return null;
    }
    /** Feature groups that need another group to work. */
    static final Map<String,String> REQUIRES=Map.of("voxy-extra","terrain");
    /** Mods that do the same job: only one of each list can be picked. Core mods count, since every profile loads them. */
    static final Map<String,List<String>> JOBS=new LinkedHashMap<>();
    static{
        JOBS.put("HUD caching",List.of("gnetum","exordium"));
        JOBS.put("Block entity rendering",List.of("better-block-entities","fastchest-revived","obe"));
        JOBS.put("Leaf rendering",List.of("cull-leaves","cull-fewer-leaves","optileaves-fabric"));
        JOBS.put("Language reload",List.of("language-reload","lazy-language-loader"));
        JOBS.put("Adaptive particle limits",List.of("smart-particles","particull"));
        JOBS.put("Sound scheduling",List.of("audiothrottle","audio-engine-tweaks","rsls"));
        JOBS.put("Server list ping",List.of("fastserverpings","fast-ip-ping"));
        JOBS.put("Thread scheduling",List.of("smooth-boot","threadtweak"));
        JOBS.put("Idle FPS",List.of("dynamic-fps","fps-reducer","idletweaks"));
        JOBS.put("Entity detail",List.of("perceptiframe","ayg7iYUG"));
    }
    static final Map<String,String> LIBRARY_NAMES=Map.ofEntries(
        Map.entry("fabric-api","Fabric API"),Map.entry("9s6osm5g","Cloth Config"),Map.entry("e0M1UDsY","Collective"),
        Map.entry("ohNO6lps","Forge Config API Port"),Map.entry("zconfig","ZConfig"),Map.entry("fzzy_config","Fzzy Config"),
        Map.entry("fabric-language-kotlin","Fabric Language Kotlin"),Map.entry("1eAoo2KR","YetAnotherConfigLib"),
        Map.entry("midnightlib","MidnightLib"),Map.entry("libjf","LibJF"),Map.entry("resourceful-config","Resourceful Config"),
        Map.entry("eXts2L7r","Placeholder API"),Map.entry("modmenu","Mod Menu"));
    static String name(String slug){return PerformanceChoices.names.getOrDefault(slug,LIBRARY_NAMES.getOrDefault(slug,slug));}

    // ---- Dependencies ----------------------------------------------------------
    /** Libraries: never a choice on the page, added with whatever needs them. */
    static Set<String> libraries(List<Engine.Mod> catalog){
        var needed=new HashSet<String>();
        for(var m:catalog)needed.addAll(m.deps());
        var out=new LinkedHashSet<String>();
        for(var m:catalog)
            if(m.group().equals("perf-dep")||needed.contains(m.id())&&!PerformanceChoices.names.containsKey(m.slug())&&!Set.of("core","terrain").contains(m.group()))
                out.add(m.slug());
        return out;
    }
    /** The picked slugs plus everything they need, following catalog dependencies (Modrinth project ids) to the end. */
    static Set<String> withDependencies(List<Engine.Mod> catalog,Collection<String> slugs){
        var byId=new HashMap<String,Engine.Mod>();var bySlug=new HashMap<String,Engine.Mod>();
        for(var m:catalog){byId.putIfAbsent(m.id(),m);bySlug.putIfAbsent(m.slug(),m);}
        var out=new LinkedHashSet<String>();var queue=new ArrayDeque<Engine.Mod>();
        for(String s:slugs){var m=bySlug.get(s);if(m!=null)queue.add(m);else out.add(s);}
        while(!queue.isEmpty()){
            var m=queue.remove();
            if(!out.add(m.slug()))continue;
            for(String id:m.deps()){var dep=byId.get(id);if(dep!=null)queue.add(dep);}
        }
        return out;
    }
    /** "Adds Cloth Config automatically." for a pick that brings libraries, else null. */
    static String dependencyNote(List<Engine.Mod> catalog,String slug){
        var libs=libraries(catalog);var found=new ArrayList<String>();
        for(String s:withDependencies(catalog,Set.of(slug)))if(!s.equals(slug)&&libs.contains(s))found.add(name(s));
        return found.isEmpty()?null:"Adds "+String.join(", ",found)+" automatically.";
    }
    static Set<String> withGroupDependencies(Set<String> groups){
        var out=new HashSet<String>(groups);
        REQUIRES.forEach((group,need)->{if(out.contains(group))out.add(need);});
        return out;
    }
    /**
     * The profile's feature groups after OK: groups the page has no box for are kept exactly
     * as they were, groups with a box follow it, and required groups come along.
     */
    static Set<String> mergeGroups(Set<String> before,Map<String,Boolean> shown){
        var out=new HashSet<String>(before);out.removeAll(shown.keySet());
        shown.forEach((group,on)->{if(on)out.add(group);});
        return withGroupDependencies(out);
    }

    // ---- Conflicts -------------------------------------------------------------
    enum Kind{BACKEND,HARDWARE,SAME_JOB,INCOMPATIBLE,REQUIRED}
    record Block(String reason,Kind kind){
        /** Backend and required locks hold even when ticked; the rest only stop new picks, so a ticked box can still be unticked. */
        boolean hard(){return kind==Kind.BACKEND||kind==Kind.REQUIRED;}
    }
    /** Everything a conflict check needs about the page right now. backendOff is {@link RenderBackend#reasons}. */
    record Context(List<Engine.Mod> catalog,RenderBackend backend,Map<String,String> backendOff,Hardware.Info hw){
        Set<String> core(){
            var out=new HashSet<String>();
            for(var m:catalog)if(m.group().equals("core"))out.add(m.slug());
            if(backend==RenderBackend.VULKAN){out.removeAll(backendOff.keySet());out.add("vulkanmod");}
            return out;
        }
    }
    /** Every mod the page's current picks would load (before libraries). */
    static Set<String> selection(Context c,Set<String> additionsOn,Set<String> groups){
        var gs=withGroupDependencies(groups);
        var out=new HashSet<String>(c.core());out.addAll(additionsOn);
        for(var m:c.catalog())if(gs.contains(m.group()))out.add(m.slug());
        if(c.backend()==RenderBackend.VULKAN)out.removeAll(c.backendOff().keySet());
        return out;
    }
    /** Why this mod can't be picked next to the others, or null. */
    static Block blocked(Context c,String slug,Set<String> others){
        if(c.backend()==RenderBackend.VULKAN&&c.backendOff().containsKey(slug))
            return new Block("Not available with VulkanMod ("+c.backendOff().get(slug)+"). Your choice is kept for OpenGL.",Kind.BACKEND);
        if(slug.equals(GpuRenderer.SLUG)&&c.hw()!=null&&!GpuRenderer.supported(c.hw()))
            return new Block("Needs an NVIDIA graphics card with mesh shaders (GTX 16 series or RTX).",Kind.HARDWARE);
        var core=c.core();
        for(var job:JOBS.entrySet()){
            if(!job.getValue().contains(slug))continue;
            for(String other:job.getValue()){
                if(other.equals(slug)||!others.contains(other))continue;
                return new Block(core.contains(other)?name(other)+" (always included) already does this ("+job.getKey().toLowerCase(Locale.ROOT)+")."
                    :name(other)+" already does this ("+job.getKey().toLowerCase(Locale.ROOT)+"). Untick it to switch.",Kind.SAME_JOB);
            }
        }
        String clash=breaks(slug,others);
        if(clash!=null)return new Block("Can’t load together with "+name(clash)+(core.contains(clash)?" (always included).":"."),Kind.INCOMPATIBLE);
        return null;
    }
    /** The first of others that declares a Fabric break or conflict with slug (either way round, at the pinned versions), or null. */
    static String breaks(String slug,Set<String> others){
        for(String other:new TreeSet<>(others))if(clash(slug,other,Map.of()))return other;
        return null;
    }
    /** Whether two mods declare a break or conflict, using the installed jar's metadata where there is one. */
    private static boolean clash(String a,String b,Map<String,JsonObject> installed){
        if(a.equals(b))return false;
        var one=installed.getOrDefault(a,PresetMetadata.data.getAsJsonObject(a));
        var two=installed.getOrDefault(b,PresetMetadata.data.getAsJsonObject(b));
        return one!=null&&two!=null&&(declares(one,two)||declares(two,one));
    }
    /**
     * Clashes the user must settle before the page may save, one line each; empty means it can.
     * Only clashes a box on this page can settle are listed: mods the user added by hand
     * (external) count, but two of those clashing with each other never lock the page. Picks
     * VulkanMod turns off are not loaded, so they don't count until the profile is back on OpenGL.
     */
    static List<String> unresolved(Context c,Set<String> additionsOn,Set<String> groups,Set<String> external,Map<String,JsonObject> installed){
        var active=new TreeSet<>(selection(c,additionsOn,groups));
        for(String slug:external)if(c.backend()!=RenderBackend.VULKAN||!c.backendOff().containsKey(slug))active.add(slug);
        // What the user can untick here, with the box it belongs to.
        var boxOf=new TreeMap<String,String>();
        for(var m:c.catalog())
            if(withGroupDependencies(groups).contains(m.group())&&toggle(m.group()) instanceof Toggle t&&t.tier()!=Tier.AUTO)boxOf.put(m.slug(),m.group());
        for(String slug:additionsOn)boxOf.put(slug,slug);
        boxOf.keySet().retainAll(active);
        var core=c.core();var out=new ArrayList<String>();
        for(var job:JOBS.entrySet()){
            var hits=job.getValue().stream().filter(active::contains).toList();
            if(hits.size()<2||hits.stream().noneMatch(boxOf::containsKey))continue;
            out.add(job.getKey()+": "+String.join(" + ",hits.stream().map(s->name(s)+(core.contains(s)?" (always included)":"")).toList())+". Keep only one.");
        }
        var seen=new HashSet<Set<String>>();
        for(var pick:boxOf.entrySet())for(String other:active){
            if(pick.getValue().equals(boxOf.get(other))||!clash(pick.getKey(),other,installed)||!seen.add(Set.of(pick.getKey(),other)))continue;
            out.add(name(pick.getKey())+" can’t load together with "+name(other)+(core.contains(other)?" (always included)":"")+". Keep only one.");
        }
        return out;
    }
    /** {@link #unresolved} for the boxes as they are ticked right now. */
    static List<String> unresolved(Context base,RenderBackend backend,Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles,PresetCheck check){
        var on=new HashSet<String>();additions.forEach((m,b)->{if(b.isSelected())on.add(m.slug());});
        var c=new Context(base.catalog(),backend,base.backendOff(),base.hw());
        return unresolved(c,on,ticked(toggles),check.external,check.installed);
    }
    static Set<String> ticked(Map<String,JCheckBox> toggles){
        var out=new HashSet<String>();toggles.forEach((g,b)->{if(b.isSelected())out.add(g);});
        return out;
    }
    /** The catalog without always-included mods the user turned off in Content: those can't clash with a pick. */
    static List<Engine.Mod> loaded(List<Engine.Mod> catalog,Properties state){
        return catalog.stream().filter(m->!m.group().equals("core")||Content.active(state,m.file())).toList();
    }
    private static boolean declares(JsonObject mod,JsonObject other){
        String id=Net.str(other,"id");
        for(String kind:List.of("breaks","conflicts")){
            if(!mod.has(kind)||!mod.get(kind).isJsonObject())continue;
            var rule=mod.getAsJsonObject(kind).get(id);
            if(rule==null)continue;
            try{if(Compatibility.matches(Net.str(other,"version"),rule))return true;}
            catch(Exception unreadable){/* PresetCheck asks the user to check odd version rules. */}
        }
        return false;
    }

    // ---- Recommendation ----------------------------------------------------------
    record Recommendation(PerformanceChoices.Preset preset,RenderBackend backend,List<String> notes){
        String summary(){
            return "Recommended for this computer: "+preset.label+" with "+(backend==RenderBackend.VULKAN?"VulkanMod":"OpenGL (Sodium)")+". "+String.join(" ",notes);
        }
    }
    /**
     * The pick for this computer from what Hardware detected. Optimal FPS is Vesper's tested set
     * and the presets already adjust it per computer (C2ME, Nvidium); OpenGL stays the
     * recommendation while VulkanMod is a beta. Distant terrain is offered, never pushed: it
     * trades frame rate for view distance.
     */
    static Recommendation recommend(Hardware.Info hw){
        var notes=new ArrayList<String>();
        if(hw==null){
            notes.add("Still checking this computer, so this is the general pick.");
            return new Recommendation(PerformanceChoices.Preset.OPTIMAL,RenderBackend.OPENGL,notes);
        }
        String c2me=PerformanceChoices.skipReason("c2me-fabric",hw);
        if(c2me!=null)notes.add(c2me);
        if(GpuRenderer.supported(hw))notes.add("Adds Nvidium: this NVIDIA card supports mesh shaders.");
        String terrain=PerformanceChoices.skipReason("terrain",hw);
        notes.add(terrain==null?"Distant terrain is available here if you want a longer view.":terrain+" Distant terrain is not recommended.");
        return new Recommendation(PerformanceChoices.Preset.OPTIMAL,RenderBackend.OPENGL,notes);
    }

    // ---- Migration ---------------------------------------------------------------
    record Migration(boolean openAdvanced,List<String> kept,List<String> conflicts){
        /** One line for the page, or null when there is nothing to say. */
        String note(){
            if(kept.isEmpty()&&conflicts.isEmpty())return null;
            var out=new StringBuilder("Your earlier choices are kept");
            out.append(kept.isEmpty()?".":" under Advanced: "+String.join(", ",kept)+".");
            if(!conflicts.isEmpty())out.append(" Pick one of each: ").append(String.join("; ",conflicts));
            return out.toString();
        }
    }
    /**
     * What the page must show so nothing chosen earlier is lost. Picks outside the recommended
     * set stay ticked and open Advanced; picks that now clash stay ticked and are listed for
     * the user to settle, never switched off silently. Inputs are only read.
     */
    static Migration migrate(Context c,Set<String> additionsOn,Set<String> groups){
        var kept=new ArrayList<String>();var conflicts=new ArrayList<String>();
        var active=selection(c,additionsOn,groups);
        for(String slug:new TreeSet<>(additionsOn)){
            boolean automatic=PerformanceChoices.FPS_MODS.contains(slug)||slug.equals(GpuRenderer.SLUG)&&GpuRenderer.supported(c.hw());
            if(!automatic)kept.add(name(slug));
            var others=new HashSet<>(active);others.remove(slug);
            var block=blocked(c,slug,others);
            if(block!=null&&block.kind()!=Kind.BACKEND)conflicts.add(name(slug)+": "+block.reason());
        }
        for(var t:TOGGLES)
            if(t.tier()==Tier.ADVANCED&&!t.group().equals("c2me-fabric")&&groups.contains(t.group()))kept.add(t.shortLabel());
        return new Migration(!kept.isEmpty()||!conflicts.isEmpty(),List.copyOf(kept),List.copyOf(conflicts));
    }
    /** The muted line about what Vesper looks after by itself. */
    static String managedSummary(List<Engine.Mod> catalog,Set<String> groups){
        var parts=new ArrayList<String>();
        for(var t:TOGGLES)if(t.tier()==Tier.AUTO&&catalog.stream().anyMatch(m->m.group().equals(t.group())))
            parts.add(t.shortLabel()+(groups.contains(t.group())?" (on)":" (off until you pick a preset)"));
        parts.add("fixes for your operating system");
        return "Managed automatically: "+String.join(", ",parts)+". Every preset turns these on, and each mod brings the "
            +libraries(catalog).size()+" supporting libraries it may need, so there is nothing to tick for them.";
    }
    /** Keeps the managed line in step with the boxes, so a preset button or Undo updates it at once. */
    static void bindSummary(JLabel line,List<Engine.Mod> catalog,Map<String,JCheckBox> toggles){
        Runnable update=()->line.setText("<html><body style='width:560px'>"+managedSummary(catalog,ticked(toggles))+"</body></html>");
        toggles.values().forEach(b->b.addItemListener(e->update.run()));
        update.run();
    }

    // ---- Page wiring -------------------------------------------------------------
    /** Set on a box this class disabled, so a preset button still applies its pick to it. */
    static final String RULED="vesper.presetRule";
    /**
     * Keeps the boxes in line with the rules as the user clicks: blocks clashing picks, locks
     * OpenGL-only options under VulkanMod (keeping their state), adds required groups and
     * explains each block in the tooltip. Returns the refresh to run when the backend changes.
     */
    static Runnable wire(Context base,Supplier<RenderBackend> backend,Map<Engine.Mod,JCheckBox> additions,Map<String,JCheckBox> toggles){
        var tips=new HashMap<JCheckBox,String>();
        additions.values().forEach(b->tips.put(b,b.getToolTipText()));
        toggles.values().forEach(b->tips.put(b,b.getToolTipText()));
        var libs=libraries(base.catalog());
        boolean[] busy={false};
        Runnable refresh=()->{
            if(busy[0])return;
            busy[0]=true;
            try{
                var c=new Context(base.catalog(),backend.get(),base.backendOff(),base.hw());
                var on=new HashSet<String>();additions.forEach((m,b)->{if(b.isSelected())on.add(m.slug());});
                var groups=new HashSet<String>();toggles.forEach((g,b)->{if(b.isSelected())groups.add(g);});
                var active=selection(c,on,groups);
                additions.forEach((m,b)->{
                    var others=new HashSet<>(active);others.remove(m.slug());
                    apply(b,blocked(c,m.slug(),others),tips.get(b));
                });
                toggles.forEach((g,b)->{
                    var members=new ArrayList<String>();
                    for(var m:c.catalog())if(m.group().equals(g)&&!libs.contains(m.slug()))members.add(m.slug());
                    var others=new HashSet<>(active);members.forEach(others::remove);
                    Block block=null;
                    for(String s:members){block=blocked(c,s,others);if(block!=null)break;}
                    if(block==null)for(var need:REQUIRES.entrySet())
                        if(need.getValue().equals(g)&&toggles.get(need.getKey()) instanceof JCheckBox by&&by.isSelected())
                            block=new Block("Needed by "+toggle(need.getKey()).shortLabel()+".",Kind.REQUIRED);
                    apply(b,block,tips.get(b));
                });
            }finally{busy[0]=false;}
        };
        // Picking a group that needs another ticks that one too (it stays locked while needed).
        REQUIRES.forEach((group,need)->{
            if(toggles.get(group) instanceof JCheckBox from&&toggles.get(need) instanceof JCheckBox to)
                from.addItemListener(e->{if(from.isSelected()&&!to.isSelected())to.setSelected(true);});
        });
        additions.values().forEach(b->b.addItemListener(e->refresh.run()));
        toggles.values().forEach(b->b.addItemListener(e->refresh.run()));
        refresh.run();
        return refresh;
    }
    private static void apply(JCheckBox box,Block block,String tip){
        boolean off=block!=null&&(block.hard()||!box.isSelected());
        box.setEnabled(!off);
        box.putClientProperty(RULED,off?Boolean.TRUE:null);
        String text=block==null?tip:(tip==null||tip.isBlank()?"":tip+" ")+"⚠ "+block.reason();
        box.setToolTipText(text==null||text.isBlank()?null:text);
    }
}
