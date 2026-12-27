import java.io.IOException;
import java.util.*;
import java.util.function.Function;
import javax.swing.*;
import com.google.gson.JsonObject;

enum RenderBackend {
    OPENGL("Sodium + Vesper engine (OpenGL)","The default. Sodium draws the game with OpenGL. Works with shaders and distant terrain."),
    VULKAN("VulkanMod + Vesper engine","VulkanMod draws the game with Vulkan. Needs a Vulkan 1.2 graphics driver. No shaders or distant terrain."),
    ENGINE_VULKAN("Sodium + Lithium + Vesper engine (Vulkan)","New in 2.2. Requires a Vulkan graphics card and driver. Turning the engine off uses Sodium with OpenGL.");

    static boolean internalVulkan=false;
    static RenderBackend[] choices(){return internalVulkan?values():new RenderBackend[]{OPENGL,VULKAN};}
    static final String OPTION="-Dvesper.engine.vkgame";
    static final String UNKNOWN="not checked with Vulkan yet";
    private static final Properties policy=new Properties();
    static {
        try(var in=RenderBackend.class.getResourceAsStream("/engine-vulkan.properties")){
            if(in!=null)policy.load(in);
        }catch(IOException ex){policy.clear();}
    }
    static Map<String,String> engineOff(List<Engine.Mod> catalog){
        var off=new LinkedHashMap<String,String>();
        for(var m:catalog){
            String rule=policy.getProperty(m.slug(),UNKNOWN);
            if(rule.endsWith(".jar")){if(!rule.equals(m.file()))off.put(m.slug(),UNKNOWN);}
            else if(!rule.equals("allowed"))off.put(m.slug(),rule);
        }
        return off;
    }
    static String reason(ModScanner.ModInfo info){
        if(info==null)return null;
        for(String slug:policy.stringPropertyNames()){
            String rule=policy.getProperty(slug);
            if(rule.equals("allowed")||rule.endsWith(".jar"))continue;
            var meta=PresetMetadata.data.getAsJsonObject(slug);
            if(carries(info,meta==null?slug:meta.get("id").getAsString()))return rule;
        }
        return null;
    }
    static void excludeAdded(Engine.Profile p,Properties controls)throws IOException{
        for(var entry:loads(p,true)){
            String why=reason(entry.mod());
            if(why!=null)controls.putIfAbsent("mods/"+entry.file(),"backend-off");
        }
    }
    static String lastRenderer(Engine.Profile p){
        try{
            var path=p.game().resolve("vesper-engine.json");
            var backend=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject().getAsJsonObject("backend");
            return switch(Net.str(backend,"activeRenderer")){
                case "engine_vulkan" -> "Vesper Vulkan";
                case "vulkanmod" -> "VulkanMod";
                case "opengl" -> {
                    String reason=Net.str(backend,"fallbackReason");
                    yield reason.isBlank()?"OpenGL":"OpenGL ("+reason+")";
                }
                default -> null;
            };
        }catch(IOException|RuntimeException unavailable){return null;}
    }
    static boolean supported(Engine.Profile p){
        try{
            var probe=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(p.game().resolve("vesper-vulkan.json"))).getAsJsonObject();
            return probe.get("hooked").getAsBoolean()&&!probe.has("failure")&&!probe.get("timedOut").getAsBoolean()
                &&"ok".equals(Net.str(probe,"status"))&&probe.get("devices").getAsInt()>0;
        }catch(Exception unavailable){return false;}
    }
    static boolean requested(Engine.Profile p)throws IOException{
        return internalVulkan&&p.hud()&&!p.kind().equals("Custom")
            &&"engine_vulkan".equals(Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).getProperty("renderBackend"));
    }
    static String option(Engine.Profile p)throws IOException{return read(p)==ENGINE_VULKAN?OPTION+"=on":"";}
    static void officialArgs(JsonObject entry,Engine.Profile p)throws IOException{
        String old=entry.has("javaArgs")&&!entry.get("javaArgs").isJsonNull()?entry.get("javaArgs").getAsString():"";
        String clean=old.replaceAll("(?<!\\S)"+java.util.regex.Pattern.quote(OPTION)+"(?:=\\S*)?(?!\\S)","").strip();
        String arg=option(p);
        if(!arg.isEmpty()||!clean.equals(old.strip()))entry.addProperty("javaArgs",(clean+" "+arg).strip());
    }
    /** The setups a player chooses from, in the preset page, for a new profile and when both renderers are installed. */
    final String setup,about;
    RenderBackend(String setup,String about){this.setup=setup;this.about=about;}
    static final String NEVER_BOTH="Sodium and VulkanMod replace the same part of the game, so only one of them can load.";
    static final String KEPT="Nothing is deleted. What is turned off stays in the profile folder: switched off in mods, or moved to disabled-mods or retired-mods.";
    static JComboBox<String> picker(RenderBackend selected){
        var box=new JComboBox<String>();
        for(var b:choices())box.addItem(b.setup+(b==PresetOptions.DEFAULT_BACKEND?" (default)":""));
        box.setSelectedIndex(selected.ordinal()<box.getItemCount()?selected.ordinal():0);box.getAccessibleContext().setAccessibleName("Setup");
        return box;
    }

    /** The player picked this setup: save it, and turn its renderer back on if it was switched off under Content. */
    static void choose(Engine e,Engine.Profile p,RenderBackend backend)throws IOException{
        write(p,backend);
        if(read(p)!=backend)return;
        String slug=backend==VULKAN?"vulkanmod":"sodium";
        var state=Engine.read(Content.stateFile(p));
        for(var m:e.chosen(p,e.extras(p)))
            if((m.slug().equals(slug)||backend==ENGINE_VULKAN)&&Set.of("disabled","removed").contains(state.getProperty("mods/"+m.file(),"")))
                Content.change(p,new Content.Item("mods",m.file(),true,false,true),true,false);
    }

    // ---- Both renderers in one profile -------------------------------------------------------------------
    /** The jars that bring each renderer, by what is inside them: file names, presets and imports do not matter. */
    record Clash(List<ModScanner.Entry> sodium,List<ModScanner.Entry> vulkan,List<ModScanner.Entry> all){
        /** What has to go for this setup: the other renderer, and the mods that cannot run without it. */
        List<ModScanner.Entry> off(RenderBackend keep){
            var off=new LinkedHashSet<>(keep==VULKAN?sodium:vulkan);
            if(keep==VULKAN)for(var e:all)if(!vulkan.contains(e)&&ConflictResolver.openGlOnly(e,vulkan.getFirst()))off.add(e);
            for(boolean more=true;more;){
                more=false;
                var gone=new HashSet<String>();for(var e:off){gone.add(e.id());gone.addAll(e.mod().provides());}
                for(var e:all)if(!off.contains(e)){gone.remove(e.id());gone.removeAll(e.mod().provides());}
                for(var e:all)if(!off.contains(e)&&!Collections.disjoint(e.mod().depends().keySet(),gone)){off.add(e);more=true;}
            }
            return List.copyOf(off);
        }
        boolean maps(){return all.stream().anyMatch(e->exact(e.mod(),"xaerolib","1.8.5"))
            &&vulkan.stream().anyMatch(e->exact(e.mod(),"vulkanmod","0.6.8+1.21.11"));}
        String text(){
            if(maps())return MAP_CONFLICT+"\n\nSwitch to OpenGL and turn off "+names(off(OPENGL))+"?\n\n"+KEPT;
            return "This profile contains both Sodium ("+names(sodium)+") and VulkanMod ("+names(vulkan)+").\n"+NEVER_BOTH+" Choose a setup:\n\n"
                +OPENGL.setup+": "+OPENGL.about+"\nTurns off "+names(off(OPENGL))+".\n\n"
                +VULKAN.setup+": "+VULKAN.about+"\nTurns off "+names(off(VULKAN))+".\n\n"+KEPT;
        }
    }
    private static String names(List<ModScanner.Entry> list){return String.join(", ",list.stream().map(ModScanner.Entry::file).toList());}
    private static boolean carries(ModScanner.ModInfo m,String id){
        return m.clientSide()&&(id.equals(m.id())||m.provides().contains(id)||m.nested().stream().anyMatch(n->carries(n,id)));
    }
    static final String MAP_CONFLICT="XaeroLib 1.8.5 and VulkanMod 0.6.8 both change the same Minecraft rendering method. Use OpenGL to keep your maps.";
    private static boolean exact(ModScanner.ModInfo m,String id,String version){
        return m!=null&&m.clientSide()&&((id.equals(m.id())&&version.equals(m.version()))||
            m.nested().stream().anyMatch(child->exact(child,id,version)));
    }
    /** The jars Fabric loads. official: started by the official launcher, where the switches under Content do not count. */
    private static List<ModScanner.Entry> loads(Engine.Profile p,boolean official)throws IOException{
        if(!p.loader().equals("Fabric"))return List.of();
        var ctx=new ModScanner.Context();
        // Only profiles with the HUD start from an explicit file list; for others Fabric loads the whole folder.
        if(p.hud()&&!official)ctx.controls=Engine.read(Content.stateFile(p));
        return ModScanner.scan(p.game().resolve("mods"),null,ctx).active().stream().filter(e->!e.file().startsWith(".")).toList();
    }
    /** Null unless Fabric would load both renderers from this profile's mods folder, as far as its jars can be read. */
    static Clash clash(Engine.Profile p)throws IOException{return clash(loads(p,false));}
    private static Clash clash(List<ModScanner.Entry> loads){
        var all=loads.stream().filter(e->e.mod()!=null).toList();
        var sodium=all.stream().filter(e->carries(e.mod(),"sodium")).toList();
        var vulkan=all.stream().filter(e->carries(e.mod(),"vulkanmod")).toList();
        if(vulkan.isEmpty())return null;
        var result=new Clash(sodium,vulkan,all);
        return sodium.isEmpty()&&!result.maps()?null:result;
    }
    /**
     * Before every launch, also through the official launcher: if both renderers would load, the player chooses one.
     * The other one's jars move to disabled-mods (undo: "Undo mod changes"). ask returns null to cancel.
     * True when something changed, so the profile has to be prepared again.
     */
    static boolean settle(Engine e,Engine.Profile p,Function<Clash,RenderBackend> ask)throws IOException{
        var clash=clash(p);
        if(clash==null)return false;
        if(clash.maps()){
            if(Bisect.running(p)||Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).containsKey(BackendTrial.REC_ORIGINAL))
                throw new IOException(MAP_CONFLICT+" End the active test first.");
            if(clash.off(OPENGL).stream().anyMatch(x->exact(x.mod(),"xaerolib","1.8.5")))
                throw new IOException(MAP_CONFLICT+" Separate the bundled mods before switching.");
        }
        for(var both:clash.sodium())if(clash.vulkan().contains(both))
            throw new IOException(both.file()+" contains both Sodium and VulkanMod. "+NEVER_BOTH+" Remove it under Content, then launch again.");
        if(Bisect.running(p))throw new IOException("Both Sodium and VulkanMod are on. "+NEVER_BOTH+" Stop \"Find a broken mod\" in Settings first, then launch again.");
        // A running backend test switches the setup itself; an answer here would change what it measures.
        if(Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).containsKey(BackendTrial.REC_ORIGINAL))
            throw new IOException("Both Sodium and VulkanMod are on. "+NEVER_BOTH+" Turn one of them off under Content before testing for the fastest setup.");
        var before=read(p);
        var pick=ask.apply(clash);
        if(clash.maps()&&pick!=OPENGL)throw new IOException("Launch cancelled. "+MAP_CONFLICT);
        if(pick==null)throw new IOException("Launch cancelled. "+NEVER_BOTH+" Turn one of them off under Content.");
        boolean preset=p.hud()&&!p.kind().equals("Custom");
        // The preset's own OpenGL files follow the setup by themselves and come back with it.
        var managed=new HashSet<String>();
        if(preset&&pick==VULKAN){
            var reasons=reasons(e.catalog);
            for(var m:e.chosenForOpenGL(p,e.extras(p)))if(reasons.containsKey(m.slug()))managed.add(m.file());
        }
        var actions=clash.off(pick).stream().filter(x->!managed.contains(x.file()))
            .map(x->new ConflictResolver.Action(ConflictResolver.ActionType.PARK,x.file(),x.id(),false,"not used with "+pick.setup,x.sha512())).toList();
        var done=ModActions.apply(p,actions,"Setup: "+pick.setup);
        try{
            if(!done.skipped().isEmpty())throw new IOException("The setup was not changed: "+String.join("; ",done.skipped()));
            if(preset)choose(e,p,pick);
        }catch(IOException|RuntimeException ex){
            if(done.manifest()!=null)try{ModActions.undo(p,done.manifest());}catch(IOException again){ex.addSuppressed(again);}
            try{if(read(p)!=before)write(p,before);}catch(IOException again){ex.addSuppressed(again);}
            throw ex;
        }
        return true;
    }
    // ---- Jars that could not be read completely: unknown, never clean -------------------------------------
    private static List<ModScanner.Entry> unknown(List<ModScanner.Entry> loads){return loads.stream().filter(ModScanner.Entry::unknown).toList();}
    /** The renderer mods that load, with their files: "Sodium (sodium.jar)". Empty when there is none. */
    private static String renderers(List<ModScanner.Entry> loads){
        var out=new ArrayList<String>();
        for(String id:List.of("sodium","vulkanmod")){
            var files=loads.stream().filter(e->e.mod()!=null&&carries(e.mod(),id)).toList();
            if(!files.isEmpty())out.add((id.equals("sodium")?"Sodium":"VulkanMod")+" ("+names(files)+")");
        }
        return String.join(" and ",out);
    }
    /** There is no "launch with it": one unchecked jar alone can bundle both renderers, however well the player knows it. */
    enum Answer{OFF,FOLDER,CANCEL}
    /**
     * One jar that could not be read completely.
     * others: the other jars that could not be read completely, or empty.
     * identified: its digest is known. If not, OFF is no choice: it could hit another file.
     */
    record Unchecked(Engine.Profile profile,String file,String renderers,String others,boolean identified,List<Answer> choices){
        /** Why this jar is a problem here. */
        private String risk(){
            return !renderers.isEmpty()?"This profile loads "+renderers+", and there may be a second renderer in "+file+". "
                :!others.isEmpty()?"Vesper could not check "+others+" completely either. One of these files may contain Sodium and another VulkanMod. "
                :"It may contain both Sodium and VulkanMod. ";
        }
        String text(){
            if(!identified)return "Vesper could not read "+file+".\n\n"+risk()
                +NEVER_BOTH+" Minecraft does not start until Vesper can read this file.\n\n"
                +"Another program may be using it, or you may not have permission to open it. Close other programs and launch again, or open the folder and replace or remove the file. Vesper has not changed it.";
            boolean off=choices.contains(Answer.OFF);
            return "Vesper could not check everything inside "+file+".\n\n"+risk()+NEVER_BOTH
                +" Minecraft does not start until this is certain.\n\n"+(off?"Switch this mod off to launch without it. Nothing is deleted: the file stays in the profile folder, and you can switch it on again under Content."
                    :"A mod search or a setup test is running in this profile. Stop it before you switch mods off.")
                +" If the file is damaged, open the folder and replace it with a complete copy.";
        }
    }
    /**
     * Before every launch: jars that could not be read completely. Each one, also when it is the only mod, may bring both
     * renderers, so the launch is refused until it is switched off or replaced.
     * Switching off is for the exact file that was scanned, so a jar without a digest does not get that answer.
     */
    static void unchecked(Engine.Profile p,Function<Unchecked,Answer> ask)throws IOException{
        while(true){
            var loads=loads(p,false);String renderers=renderers(loads);var unknown=unknown(loads);
            if(unknown.isEmpty())return;
            var jar=unknown.getFirst();boolean identified=jar.sha512()!=null;
            var choices=new ArrayList<Answer>();
            // A running mod search or backend test keeps its own list of what is on.
            boolean search=Bisect.running(p),trial=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).containsKey(BackendTrial.REC_ORIGINAL);
            if(identified&&!search&&!trial)choices.add(Answer.OFF);
            choices.add(Answer.FOLDER);
            choices.add(Answer.CANCEL);
            String others=names(unknown.stream().filter(e->e!=jar).toList());
            var answer=ask.apply(new Unchecked(p,jar.file(),renderers,others,identified,List.copyOf(choices)));
            if(answer==null||!choices.contains(answer))answer=Answer.CANCEL;
            switch(answer){
                case OFF -> {
                    // Engine.prepare lists the preset's files here and installs one that is missing again, so that kind needs an "off" entry.
                    boolean preset=Engine.read(p.dir().resolve("verified-mods.properties")).containsKey(jar.file());
                    var types=new ArrayList<ConflictResolver.ActionType>();
                    // One that has the entry already (switched off under Content, without the HUD) only has to leave the folder.
                    if(preset&&Content.active(Engine.read(Content.stateFile(p)),jar.file()))types.add(ConflictResolver.ActionType.KEEP_OFF);
                    // Without the HUD, Fabric loads the whole folder whatever is switched off.
                    if(!preset||!p.hud())types.add(ConflictResolver.ActionType.PARK);
                    var done=ModActions.apply(p,types.stream().map(type->new ConflictResolver.Action(type,jar.file(),jar.id(),false,
                        "could not be checked completely",jar.sha512())).toList(),"Switched off: "+jar.file());
                    if(!done.skipped().isEmpty())throw new IOException("Minecraft was not started. The mod was not switched off: "+String.join("; ",done.skipped()));
                }
                case FOLDER -> throw new IOException("Launch cancelled. Replace or remove "+jar.file()+" in "+p.game().resolve("mods")+", then launch again.");
                case CANCEL -> throw new IOException("Launch cancelled. "+jar.file()+(!identified?" could not be read. Close programs that may be using it, or replace it, then launch again."
                    :" could not be checked completely. "+(search?"Stop \"Find a broken mod\" in Settings first, then switch this mod off under Content and launch again."
                    :trial?"Stop \"Find the fastest setup\" first, then switch this mod off under Content and launch again."
                    :"Switch it off under Content, then launch again.")));
            }
        }
    }
    /** The question, on the UI thread. */
    static Answer askUnchecked(Unchecked question){
        var answer=new Answer[]{Answer.CANCEL};
        try{
            SwingUtilities.invokeAndWait(()->{
                var text=new JTextArea(question.text(),11,56);text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
                text.setFont(Look.font(13,false));text.setCaretPosition(0);
                var choices=question.choices().stream().map(RenderBackend::label).toArray(String[]::new);
                int n=JOptionPane.showOptionDialog(null,new JScrollPane(text),"Mod not fully checked",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,choices,choices[choices.length-1]);
                if(n>=0)answer[0]=question.choices().get(n);
            });
        }catch(InterruptedException stop){Thread.currentThread().interrupt();}
        catch(java.lang.reflect.InvocationTargetException ex){throw new IllegalStateException(ex.getCause());}
        // If the folder cannot be shown, the message that follows still names it.
        if(answer[0]==Answer.FOLDER)try{java.awt.Desktop.getDesktop().open(question.profile().game().resolve("mods").toFile());}
        catch(IOException|RuntimeException ex){System.err.println("Vesper could not open the mods folder: "+ex);}
        return answer[0];
    }
    static String label(Answer answer){
        return switch(answer){case OFF -> "Switch this mod off";case FOLDER -> "Open folder";case CANCEL -> "Cancel launch";};
    }

    /** The last word before the game process starts: a mod may have been added while the game files were downloading. */
    static void neverBoth(Engine.Profile p)throws IOException{neverBoth(p,false);}
    static void neverBoth(Engine.Profile p,boolean official)throws IOException{
        var loads=loads(p,official);var unknown=unknown(loads);
        var collision=clash(loads);
        if(collision!=null&&collision.maps())throw new IOException(MAP_CONFLICT+" Launch again to switch or disable VulkanMod under Content.");
        if(collision!=null)throw new IOException("Minecraft was not started. Both Sodium and VulkanMod are on. "+NEVER_BOTH+" Launch again to choose one.");
        if(internalVulkan&&read(p)==ENGINE_VULKAN){
            for(var jar:loads)if(reason(jar.mod())!=null)throw new IOException(jar.file()+" cannot load with Vulkan: "+reason(jar.mod()));
            for(String id:List.of("sodium","lithium","fabric-api"))
                if(loads.stream().noneMatch(j->j.mod()!=null&&carries(j.mod(),id)))throw new IOException("Enable "+id+" or choose OpenGL.");
        }
        if(unknown.isEmpty())return;
        String renderers=renderers(loads);
        boolean one=unknown.size()==1;
        throw new IOException("Minecraft was not started. "+(renderers.isEmpty()?"":"This profile loads "+renderers+", and ")+names(unknown)
            +" could not be checked completely. "+(!renderers.isEmpty()?"":one?"It may contain both Sodium and VulkanMod. ":"One of these files may contain Sodium and another VulkanMod. ")+NEVER_BOTH
            +(one?" Launch again to switch it off, or turn it off under Content.":" Launch again to switch them off, or turn them off under Content."));
    }
    /** The question, on the UI thread. */
    static RenderBackend ask(Clash clash){
        var pick=new RenderBackend[1];
        try{
            SwingUtilities.invokeAndWait(()->{
                var text=new JTextArea(clash.text(),14,56);text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
                text.setFont(Look.font(13,false));text.setCaretPosition(0);
                if(clash.maps()){
                    String[] actions={"Switch to OpenGL","Cancel launch"};
                    if(JOptionPane.showOptionDialog(null,new JScrollPane(text),"Xaero map compatibility",JOptionPane.DEFAULT_OPTION,
                        JOptionPane.WARNING_MESSAGE,null,actions,actions[1])==0)pick[0]=OPENGL;
                    return;
                }
                String[] choices={OPENGL.setup,VULKAN.setup,"Cancel launch"};
                int n=JOptionPane.showOptionDialog(null,new JScrollPane(text),"Choose a setup",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,choices,choices[2]);
                if(n==0||n==1)pick[0]=values()[n];
            });
        }catch(InterruptedException stop){Thread.currentThread().interrupt();}
        catch(java.lang.reflect.InvocationTargetException ex){throw new IllegalStateException(ex.getCause());}
        return pick[0];
    }

    static RenderBackend read(Engine.Profile p)throws IOException{
        if(!p.hud()||p.kind().equals("Custom"))return OPENGL;
        var props=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties"));
        if(internalVulkan&&"engine_vulkan".equals(props.getProperty("renderBackend"))
            &&EngineSwitch.on(p)&&supported(p)&&Content.active(Engine.read(Content.stateFile(p)),p.hudName()))
            return ENGINE_VULKAN;
        return "vulkan".equals(props.getProperty("renderBackend"))?VULKAN:OPENGL;
    }
    static void write(Engine.Profile p,RenderBackend backend)throws IOException{
        if(!p.hud()||p.kind().equals("Custom"))return;
        Engine.checkSettings(p);
        var file=ProfileUpgrade.settings(p.dir(),"vesper.properties");
        var props=Engine.read(file);
        props.setProperty("renderBackend",backend.name().toLowerCase(Locale.ROOT));
        Engine.save(file,props);
    }
    private static boolean breaks(JsonObject meta,String id){
        return meta!=null&&meta.has("breaks")&&meta.getAsJsonObject("breaks").has(id);
    }
    static Map<String,String> reasons(List<Engine.Mod> catalog){
        var out=new LinkedHashMap<String,String>();
        var blocked=new HashMap<String,String>();
        var vk=PresetMetadata.data.getAsJsonObject("vulkanmod");
        for(var m:catalog){
            var meta=PresetMetadata.data.getAsJsonObject(m.slug());
            String id=meta==null?m.slug():meta.get("id").getAsString();
            if(Set.of("sodium","iris","distanthorizons","voxy","nvidium").contains(id)
                    // Whole groups only where every member is OpenGL-side; "voxy-extra" also files shared libraries
                    // (Cloth Config, needed by MoreCulling and FastQuit), so only Voxy Extra itself is blocked there.
                    ||Set.of("iris","terrain").contains(m.group())||m.slug().equals("voxy-extra")
                    ||breaks(meta,"vulkanmod")||breaks(vk,id)){
                out.put(m.slug(),id.equals("sodium")?"replaced by VulkanMod":"OpenGL only");
                blocked.put(m.id(),id.equals("sodium")?"needs Sodium":"needs "+m.slug());
            }
        }
        boolean changed;
        do{
            changed=false;
            for(var m:catalog)if(!blocked.containsKey(m.id()))for(String dep:m.deps()){
                if(!blocked.containsKey(dep))continue;
                out.put(m.slug(),blocked.get(dep));blocked.put(m.id(),blocked.get(dep));
                changed=true;break;
            }
        }while(changed);
        return out;
    }
    static List<Engine.Mod> apply(List<Engine.Mod> chosen,List<Engine.Mod> catalog,RenderBackend backend){
        if(backend==OPENGL)return chosen;
        if(backend==ENGINE_VULKAN){
            var off=engineOff(catalog);
            var mods=catalog.stream().filter(m->!off.containsKey(m.slug())).toList();
            if(mods.size()!=3)throw new IllegalStateException("Check the Vulkan preset versions or choose OpenGL.");
            return mods;
        }
        var off=reasons(catalog);
        var result=new ArrayList<Engine.Mod>();
        for(var m:chosen)if(!off.containsKey(m.slug())&&!m.slug().equals("vulkanmod"))result.add(m);
        result.add(catalog.stream().filter(m->m.slug().equals("vulkanmod")).findFirst().orElseThrow());
        return result;
    }
    // Performance additions can also be installed separately. Preserve explicit Content switches.
    static boolean sync(Properties state,List<Engine.Mod> catalog,RenderBackend backend){
        boolean changed=state.values().removeIf("backend-off"::equals);
        if(backend!=OPENGL){
            var off=backend==ENGINE_VULKAN?engineOff(catalog):reasons(catalog);
            for(var m:catalog)if(off.containsKey(m.slug())){
                state.putIfAbsent("mods/"+m.file(),"backend-off");
                state.putIfAbsent("mods/"+state.getProperty("file/mr/"+m.id(),m.file()),"backend-off");
                changed=true;
            }
        }
        return changed;
    }
}

