import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;

/**
 * Vesper 2.2 mod management, part 1: the entry points the UI calls. A run point scans the profile
 * ({@link ModScanner}), works out findings ({@link ConflictResolver}) and, where the policy allows, applies only the
 * safe actions ({@link ModActions}, undoable). Everything else is returned for the player to decide.
 *
 * Per-profile selections live in &lt;profile&gt;/mod-choices.properties:
 *   keep.&lt;mod id&gt;=&lt;file&gt;         the copy the player chose to keep
 *   keep.job.&lt;job label&gt;=&lt;file&gt;  the mod the player chose for a same-job group
 *   ignore.&lt;finding key&gt;=1         a suspected/redundant finding the player dismissed
 *   presetFile.&lt;catalog id&gt;=&lt;file&gt; the preset file installed last (keeps a player's "off" across preset updates)
 */
final class ModManager {
    enum RunPoint{IMPORT,PROFILE_CHANGE,PRESET_CHANGE,PRE_LAUNCH}
    /** applied is null when nothing was changed. plan is the state after applying. */
    record Report(RunPoint point,ModScanner.Scan scan,ConflictResolver.Plan plan,ModActions.Receipt applied){}

    static Path choicesFile(Engine.Profile p){return p.dir().resolve("mod-choices.properties");}

    /** Safe actions (second copies of the same mod, jars for another loader) run by themselves at every run point. */
    static boolean autoApplies(RunPoint point){return true;}

    /** Scan and analyse only; changes nothing. */
    static Report check(Engine e,Engine.Profile p,RunPoint point)throws IOException{
        var ctx=context(e,p);
        var scan=ModScanner.scan(p.game().resolve("mods"),p.dir().resolve("disabled-mods"),ctx);
        return new Report(point,scan,withoutIgnored(ConflictResolver.analyze(scan,ctx),ctx.choices),null);
    }
    /** The run point: check, apply the safe actions if the policy allows, and report what is left. */
    static Report run(Engine e,Engine.Profile p,RunPoint point)throws IOException{
        var first=check(e,p,point);
        var safe=first.plan().safeActions();
        if(!autoApplies(point)||safe.isEmpty())return first;
        var receipt=ModActions.apply(p,safe,label(point));
        var after=check(e,p,point);
        return new Report(point,after.scan(),after.plan(),receipt);
    }
    /** What a run point tells the player. changed: files or switches were changed, so the page needs a refresh. */
    record Notice(String text,boolean changed){
        String after(String lead){return text.isEmpty()?lead:lead.isEmpty()?text:lead+" "+text;}
    }
    /**
     * The run point as the launcher calls it (import, content switch, preset options, launch). A failed check never
     * fails the import or change it follows; before a launch, Compatibility.inspect still stops an unusable set.
     */
    static Notice auto(Engine e,Engine.Profile p,RunPoint point){
        // A crash search (Bisect) switches mods itself and must not be disturbed.
        if(!"Fabric".equals(p.loader())||Bisect.running(p))return new Notice("",false);
        try{return notice(run(e,p,point));}
        catch(IOException|RuntimeException ex){return new Notice("The mod check could not finish: "+(ex.getMessage()==null?ex.toString():ex.getMessage()),true);}
    }
    static Notice notice(Report r){
        var parts=new ArrayList<String>();
        var done=r.applied()==null?List.<String>of():r.applied().done();
        if(!done.isEmpty())parts.add("Mod clean-up, nothing deleted: "+String.join("; ",done.subList(0,Math.min(3,done.size())))+(done.size()>3?" and "+(done.size()-3)+" more":"")+".");
        if(r.applied()!=null&&!r.applied().skipped().isEmpty())parts.add("Not changed: "+String.join("; ",r.applied().skipped())+".");
        var confirmed=r.plan().labelled(ConflictResolver.Label.CONFIRMED);
        // Before a launch the compatibility dialog lists these.
        if(r.point()!=RunPoint.PRE_LAUNCH&&!confirmed.isEmpty())
            parts.add((confirmed.size()==1?"1 mod problem":confirmed.size()+" mod problems")+" to look at: "+confirmed.getFirst().reason());
        return new Notice(String.join(" ",parts),!done.isEmpty());
    }
    /** The player pressed Auto-fix: settle every duplicate, also those a run point leaves for the player. One undo entry. */
    static List<String> resolveDuplicates(Engine e,Engine.Profile p)throws IOException{
        var actions=check(e,p,RunPoint.PRE_LAUNCH).plan().findings().stream()
            .filter(f->f.kind()==ConflictResolver.Kind.DUPLICATE&&f.label()==ConflictResolver.Label.CONFIRMED).flatMap(f->f.actions().stream()).toList();
        if(actions.isEmpty())return List.of();
        var receipt=ModActions.apply(p,actions,"Auto-fix: duplicate mods");
        if(!receipt.skipped().isEmpty())throw new IOException("Could not turn off every duplicate mod. "+String.join("\n",receipt.skipped()));
        return receipt.done();
    }
    /** Apply actions the player picked in the UI (one undo entry). */
    static ModActions.Receipt apply(Engine.Profile p,List<ConflictResolver.Action> picked)throws IOException{
        return ModActions.apply(p,picked,"Mod fixes you chose");
    }
    static ModActions.Receipt undo(Engine.Profile p,ModActions.Change change)throws IOException{return ModActions.undo(p,change.manifest());}

    /** Remember which copy of a mod (or which mod of a same-job group: modId "job.&lt;label&gt;") to keep in this profile. */
    static void keep(Engine.Profile p,String modId,String file)throws IOException{
        Engine.checkSettings(p);
        var choices=Engine.read(choicesFile(p));choices.setProperty("keep."+modId,file);Engine.save(choicesFile(p),choices);
    }
    /** Hide a suspected or redundant finding in this profile. Confirmed findings cannot be hidden: Fabric would not start. */
    static void ignore(Engine.Profile p,ConflictResolver.Finding f)throws IOException{
        if(f.label()==ConflictResolver.Label.CONFIRMED)throw new IOException("Fabric will not start with this problem, so it cannot be hidden.");
        Engine.checkSettings(p);
        var choices=Engine.read(choicesFile(p));choices.setProperty("ignore."+f.key(),"1");Engine.save(choicesFile(p),choices);
    }
    static ConflictResolver.Plan withoutIgnored(ConflictResolver.Plan plan,Properties choices){
        var kept=plan.findings().stream().filter(f->f.label()==ConflictResolver.Label.CONFIRMED||!choices.containsKey("ignore."+f.key())).toList();
        return kept.size()==plan.findings().size()?plan:new ConflictResolver.Plan(kept,plan.kept());
    }
    static String label(RunPoint point){
        return switch(point){
            case IMPORT->"Mod clean-up after import";
            case PROFILE_CHANGE->"Mod clean-up after a profile change";
            case PRESET_CHANGE->"Mod clean-up after a preset change";
            case PRE_LAUNCH->"Mod clean-up before launch";
        };
    }

    /** Everything ConflictResolver needs, read from the profile. Reads no network. */
    static ModScanner.Context context(Engine e,Engine.Profile p)throws IOException{
        var ctx=new ModScanner.Context();
        ctx.minecraft=p.version();ctx.loader=p.loader();ctx.preset=!p.kind().equals("Custom");
        ctx.loaderVersion=ModpackExport.loader(p);
        try{ctx.java=Game.resource(p.resource("game")).getAsJsonObject("javaVersion").get("majorVersion").getAsString();}
        catch(IOException|RuntimeException ex){ctx.java="21";}
        ctx.backend=RenderBackend.read(p);
        ctx.controls=Engine.read(Content.stateFile(p));
        ctx.choices=Engine.read(choicesFile(p));
        if(p.hud())ctx.hudFile=p.hudName();
        if(ctx.preset&&e!=null){
            var chosen=e.chosen(p,e.extras(p));
            var depIds=new HashSet<String>();for(var m:chosen)depIds.addAll(m.deps());
            Path mods=p.game().resolve("mods");
            for(var m:chosen){
                ctx.presetFiles.add(m.file());
                if(depIds.contains(m.id()))ctx.dependencyFiles.add(m.file());
                var meta=PresetMetadata.data.getAsJsonObject(m.slug());
                if(meta==null||!meta.has("id"))continue;
                String id=meta.get("id").getAsString(),version=ModScanner.text(meta,"version");
                ctx.presetPins.put(id,version);
                if(!Files.exists(mods.resolve(m.file())))ctx.pending.put(m.file(),new ModScanner.ModInfo(id,version,Set.of(),Map.of(),
                    ModScanner.rules(meta,"breaks"),ModScanner.rules(meta,"conflicts"),"*",List.of()));
            }
        }
        // Vesper Engine modules live in the HUD jar (hud/src/vesper/engine/Modules.ALL, empty today); the UI task passes them in once they ship.
        return ctx;
    }

    // Only a live replacement can satisfy the dependency in place of the preset jar. When the player turned that
    // replacement off, the mod stays off: bringing the preset jar back would switch it on again behind their back.
    static boolean restoreMissingCopies(Engine.Profile p,Properties controls,List<Engine.Mod> chosen)throws IOException{
        Set<String> keepOff=null;
        boolean changed=false;
        for(var m:chosen){
            String key="mods/"+m.file();
            if(!ModActions.RESOLVER_OFF.equals(controls.getProperty(key)))continue;
            if(keepOff==null){
                keepOff=new HashSet<>();
                var ctx=new ModScanner.Context();ctx.controls=controls;
                for(var entry:ModScanner.scan(p.game().resolve("mods"),p.dir().resolve("disabled-mods"),ctx).entries())
                    if(entry.id()!=null&&(entry.active()||"disabled".equals(controls.getProperty("mods/"+entry.file()))))keepOff.add(entry.id());
            }
            var meta=PresetMetadata.data.getAsJsonObject(m.slug());
            if(meta==null||!keepOff.contains(ModScanner.text(meta,"id"))){
                controls.remove(key);
                changed=true;
            }
        }
        return changed;
    }
    /**
     * Catalog ids of the preset mods that are off because another copy of the same mod loads in their place. Unlike
     * {@link #restoreMissingCopies}, a copy the player turned off does not count: it keeps the preset's file off, but
     * nothing is there for the mods that need it.
     */
    static Set<String> liveReplacements(Engine.Profile p,Properties controls,List<Engine.Mod> chosen)throws IOException{
        var replaced=chosen.stream().filter(m->ModActions.RESOLVER_OFF.equals(controls.getProperty("mods/"+m.file()))).toList();
        if(replaced.isEmpty())return Set.of();
        var ctx=new ModScanner.Context();ctx.controls=controls;
        var live=new HashSet<String>();
        for(var entry:ModScanner.scan(p.game().resolve("mods"),null,ctx).active())if(entry.id()!=null)live.add(entry.id());
        var out=new HashSet<String>();
        for(var m:replaced){
            var meta=PresetMetadata.data.getAsJsonObject(m.slug());
            if(meta!=null&&live.contains(ModScanner.text(meta,"id")))out.add(m.id());
        }
        return out;
    }

    /**
     * The preset files of 2.1 and the earlier 2.2 previews that have another name now, by catalog id. Those versions kept
     * no presetFile record, so without this list the first launch after an update switches these mods back on.
     */
    static final Map<String,String> EARLIER_FILES=Map.ofEntries(
        Map.entry("P7dR8mSH","fabric-api-0.141.6+1.21.11.jar"),
        Map.entry("AANobbMI","sodium-fabric-0.8.15+mc1.21.11.jar"),
        Map.entry("5ZwdcRci","ImmediatelyFast-Fabric-1.14.3+1.21.11.jar"),
        Map.entry("NNAgCjsB","entityculling-fabric-1.12.1-mc1.21.11.jar"),
        Map.entry("9eGKb6K1","voicechat-fabric-1.21.11-2.6.22.jar"),
        Map.entry("VSNURh3q","c2me-fabric-mc1.21.11-0.3.6.0.0.jar"),
        Map.entry("9s6osm5g","cloth-config-21.11.153-fabric.jar"),
        Map.entry("Ha28R6CL","fabric-language-kotlin-1.14.2+kotlin.2.4.21.jar"),
        Map.entry("7MoE34WK","Gnetum-4.6.5+1.21.11-fabric.jar"),
        Map.entry("p8RJPJIC","Ixeris-4.7.0+1.21.11-fabric.jar"),
        Map.entry("PtjYWJkn","sodium-extra-fabric-0.9.6+mc1.21.11.jar"),
        Map.entry("codAaoxh","midnightlib-fabric-1.10.0+1.21.11.jar"));
    /**
     * Keeps a player's "off" when a preset update renames a mod's file: "mods/&lt;old file&gt;=disabled" in content.properties
     * would not match the new file and the preset would install it again. Called from Engine.prepare before it picks
     * the files to install. Pure: returns true when controls changed; choices records the files for next time.
     *
     * installed: the files this profile already has under their new name. Switching a mod on only removes its entry, so
     * such a file without an entry is one that is on, and that is newer than the "off" of the earlier file.
     */
    static boolean carryPresetOffs(Properties controls,Properties choices,List<Engine.Mod> chosen,Predicate<String> installed){
        boolean changed=false;
        for(var m:chosen){
            String key="presetFile."+m.id(),old=choices.getProperty(key,EARLIER_FILES.get(m.id()));
            if(old!=null&&!old.equals(m.file())&&!controls.containsKey("mods/"+m.file())&&!installed.test(m.file())){
                String mode=controls.getProperty("mods/"+old);
                if("disabled".equals(mode)||"removed".equals(mode)){controls.setProperty("mods/"+m.file(),mode);changed=true;}
            }
            if(!m.file().equals(old))choices.setProperty(key,m.file());
        }
        return changed;
    }
    static boolean carryPresetOffs(Engine.Profile p,Properties controls,List<Engine.Mod> chosen)throws IOException{
        return carryPresetOffs(p,controls,chosen,(phase,i)->{});
    }
    static boolean carryPresetOffs(Engine.Profile p,Properties controls,List<Engine.Mod> chosen,ModActions.Probe probe)throws IOException{
        var choices=Engine.read(choicesFile(p));var before=(Properties)choices.clone();
        // The record of the last launch, or the file itself if it was added or switched on after that.
        var verified=Engine.read(p.dir().resolve("verified-mods.properties"));Path mods=p.game().resolve("mods");
        boolean changed=carryPresetOffs(controls,choices,chosen,file->verified.containsKey(file)||Files.isRegularFile(mods.resolve(file)));
        if(changed){
            Engine.save(Content.stateFile(p),controls);
            probe.at("controls",0);
        }
        if(!choices.equals(before))Engine.save(choicesFile(p),choices);
        return changed;
    }
}
