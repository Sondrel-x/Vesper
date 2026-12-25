import java.io.IOException;
import java.util.*;
import java.util.function.Function;
import javax.swing.*;
import com.google.gson.JsonObject;

enum RenderBackend {
    OPENGL("Sodium + Vesper engine","The default. Sodium draws the game with OpenGL. Works with shaders and distant terrain."),
    VULKAN("VulkanMod + Vesper engine","VulkanMod draws the game with Vulkan. Needs a Vulkan 1.2 graphics driver. No shaders or distant terrain.");

    /** The two setups a player chooses from, in the preset page, for a new profile and when both renderers are installed. */
    final String setup,about;
    RenderBackend(String setup,String about){this.setup=setup;this.about=about;}
    static final String NEVER_BOTH="Sodium and VulkanMod replace the same part of the game, so only one of them can load.";
    static final String KEPT="Nothing is deleted. What is turned off stays in the profile folder: switched off in mods, or moved to disabled-mods or retired-mods.";
    static JComboBox<String> picker(RenderBackend selected){
        var box=new JComboBox<String>();
        for(var b:values())box.addItem(b.setup+(b==PresetOptions.DEFAULT_BACKEND?" (default)":""));
        box.setSelectedIndex(selected.ordinal());box.getAccessibleContext().setAccessibleName("Setup");
        return box;
    }

    /** The player picked this setup: save it, and turn its renderer back on if it was switched off under Content. */
    static void choose(Engine e,Engine.Profile p,RenderBackend backend)throws IOException{
        write(p,backend);
        if(read(p)!=backend)return;
        String slug=backend==VULKAN?"vulkanmod":"sodium";
        var state=Engine.read(Content.stateFile(p));
        for(var m:e.chosen(p,e.extras(p)))
            if(m.slug().equals(slug)&&Set.of("disabled","removed").contains(state.getProperty("mods/"+m.file(),"")))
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
        String text(){
            return "This profile contains both Sodium ("+names(sodium)+") and VulkanMod ("+names(vulkan)+").\n"+NEVER_BOTH+" Choose a setup:\n\n"
                +OPENGL.setup+": "+OPENGL.about+"\nTurns off "+names(off(OPENGL))+".\n\n"
                +VULKAN.setup+": "+VULKAN.about+"\nTurns off "+names(off(VULKAN))+".\n\n"+KEPT;
        }
    }
    private static String names(List<ModScanner.Entry> list){return String.join(", ",list.stream().map(ModScanner.Entry::file).toList());}
    private static boolean carries(ModScanner.ModInfo m,String id){
        return m.clientSide()&&(id.equals(m.id())||m.provides().contains(id)||m.nested().stream().anyMatch(n->carries(n,id)));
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
        return sodium.isEmpty()||vulkan.isEmpty()?null:new Clash(sodium,vulkan,all);
    }
    /**
     * Before every launch, also through the official launcher: if both renderers would load, the player chooses one.
     * The other one's jars move to disabled-mods (undo: "Undo mod changes"). ask returns null to cancel.
     * True when something changed, so the profile has to be prepared again.
     */
    static boolean settle(Engine e,Engine.Profile p,Function<Clash,RenderBackend> ask)throws IOException{
        var clash=clash(p);
        if(clash==null)return false;
        for(var both:clash.sodium())if(clash.vulkan().contains(both))
            throw new IOException(both.file()+" contains both Sodium and VulkanMod. "+NEVER_BOTH+" Remove it under Content, then launch again.");
        if(Bisect.running(p))throw new IOException("Both Sodium and VulkanMod are on. "+NEVER_BOTH+" Stop \"Find a broken mod\" in Settings first, then launch again.");
        // A running backend test switches the setup itself; an answer here would change what it measures.
        if(Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).containsKey(BackendTrial.REC_ORIGINAL))
            throw new IOException("Both Sodium and VulkanMod are on. "+NEVER_BOTH+" Turn one of them off under Content before testing for the fastest setup.");
        var before=read(p);
        var pick=ask.apply(clash);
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
    /** What the player accepted while no renderer mod was there, until Vesper closes: these exact files in this profile. */
    private static final Set<String> ACCEPTED=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static List<ModScanner.Entry> unknown(List<ModScanner.Entry> loads){return loads.stream().filter(ModScanner.Entry::unknown).toList();}
    private static String key(Engine.Profile p,ModScanner.Entry e){return p.dir().toAbsolutePath().normalize()+"|"+e.file()+"="+e.sha512();}
    /** Without a digest (the file could not even be read) nothing tells this file from its replacement, so it never counts as accepted. */
    private static boolean accepted(Engine.Profile p,ModScanner.Entry e){return e.sha512()!=null&&ACCEPTED.contains(key(p,e));}
    /** The renderer mods that load, with their files: "Sodium (sodium.jar)". Empty when there is none. */
    private static String renderers(List<ModScanner.Entry> loads){
        var out=new ArrayList<String>();
        for(String id:List.of("sodium","vulkanmod")){
            var files=loads.stream().filter(e->e.mod()!=null&&carries(e.mod(),id)).toList();
            if(!files.isEmpty())out.add((id.equals("sodium")?"Sodium":"VulkanMod")+" ("+names(files)+")");
        }
        return String.join(" and ",out);
    }
    /**
     * What an acceptance never overrides: an unchecked jar next to a renderer mod, or next to another unchecked jar.
     * In both cases one file may bring Sodium and another VulkanMod, however well the player knows each of them.
     */
    private static boolean bothPossible(List<ModScanner.Entry> unknown,String renderers){
        return !unknown.isEmpty()&&(!renderers.isEmpty()||unknown.size()>1);
    }
    enum Answer{OFF,FOLDER,CANCEL,ACCEPT}
    /**
     * One jar that could not be read completely. ACCEPT is only a choice when it is the only one and the profile has no renderer mod.
     * others: the other jars that could not be read completely, or empty.
     * identified: its digest is known. If not, neither OFF nor ACCEPT is a choice: either could hit another file.
     */
    record Unchecked(Engine.Profile profile,String file,String renderers,String others,boolean identified,List<Answer> choices){
        /** Why this jar is a problem here. */
        private String risk(){
            return !renderers.isEmpty()?"This profile loads "+renderers+", and there may be a second renderer in "+file+". "
                :!others.isEmpty()?"Vesper could not check "+others+" completely either. One of these files may contain Sodium and another VulkanMod. "
                :"There may be a renderer in it. ";
        }
        String text(){
            if(!identified)return "Vesper could not read "+file+".\n\n"+risk()
                +NEVER_BOTH+" Minecraft does not start until Vesper can read this file.\n\n"
                +"Another program may be using it, or you may not have permission to open it. Close other programs and launch again, or open the folder and replace or remove the file. Vesper has not changed it.";
            boolean off=choices.contains(Answer.OFF);
            return "Vesper could not check everything inside "+file+".\n\n"+risk()+NEVER_BOTH
                +(renderers.isEmpty()&&others.isEmpty()?" Launch with it only if you know this file.":" Minecraft does not start until this is certain.")
                +"\n\n"+(off?"Switch this mod off to launch without it. Nothing is deleted: the file moves to disabled-mods, and you can switch it on again under Content."
                    :"A mod search or a setup test is running in this profile. Stop it before you switch mods off.")
                +" If the file is damaged, open the folder and replace it with a complete copy.";
        }
    }
    /**
     * Before every launch: jars that could not be read completely. Next to a renderer mod or to each other the launch is
     * refused until jars are switched off or replaced, because both renderers cannot be ruled out, also when each was
     * accepted before. A single one without a renderer mod may be accepted by the player.
     * Both answers are for the exact file that was scanned, so a jar without a digest gets neither.
     */
    static void unchecked(Engine.Profile p,Function<Unchecked,Answer> ask)throws IOException{
        while(true){
            var loads=loads(p,false);String renderers=renderers(loads);var unknown=unknown(loads);
            boolean refused=bothPossible(unknown,renderers);
            // Files the player has not accepted come first: switching off the new one is enough to keep the known one.
            var open=unknown.stream().filter(e->refused||!accepted(p,e)).sorted(Comparator.comparing(e->accepted(p,e))).toList();
            if(open.isEmpty())return;
            var jar=open.getFirst();boolean identified=jar.sha512()!=null;
            var choices=new ArrayList<Answer>();
            // A running mod search or backend test keeps its own list of what is on.
            if(identified&&!Bisect.running(p)&&!Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).containsKey(BackendTrial.REC_ORIGINAL))choices.add(Answer.OFF);
            choices.add(Answer.FOLDER);
            if(identified&&!refused)choices.add(Answer.ACCEPT);
            choices.add(Answer.CANCEL);
            String others=names(unknown.stream().filter(e->e!=jar).toList());
            var answer=ask.apply(new Unchecked(p,jar.file(),renderers,others,identified,List.copyOf(choices)));
            if(answer==null||!choices.contains(answer))answer=Answer.CANCEL;
            switch(answer){
                case OFF -> {
                    var done=ModActions.apply(p,List.of(new ConflictResolver.Action(ConflictResolver.ActionType.PARK,jar.file(),jar.id(),false,
                        "could not be checked completely",jar.sha512())),"Switched off: "+jar.file());
                    if(!done.skipped().isEmpty())throw new IOException("Minecraft was not started. The mod was not switched off: "+String.join("; ",done.skipped()));
                }
                case ACCEPT -> ACCEPTED.add(key(p,jar));
                case FOLDER -> throw new IOException("Launch cancelled. Replace or remove "+jar.file()+" in "+p.game().resolve("mods")+", then launch again.");
                case CANCEL -> throw new IOException("Launch cancelled. "+jar.file()+(identified?" could not be checked completely. Switch it off under Content, then launch again."
                    :" could not be read. Close programs that may be using it, or replace it, then launch again."));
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
        return switch(answer){case OFF -> "Switch this mod off";case FOLDER -> "Open folder";case ACCEPT -> "Launch with this mod";case CANCEL -> "Cancel launch";};
    }

    /** The last word before the game process starts: a mod may have been added while the game files were downloading. */
    static void neverBoth(Engine.Profile p)throws IOException{neverBoth(p,false);}
    static void neverBoth(Engine.Profile p,boolean official)throws IOException{
        var loads=loads(p,official);var unknown=unknown(loads);
        if(clash(loads)!=null)throw new IOException("Minecraft was not started. Both Sodium and VulkanMod are on. "+NEVER_BOTH+" Launch again to choose one.");
        if(unknown.isEmpty())return;
        String renderers=renderers(loads);
        // Nothing the player accepted counts next to a renderer mod or to another unchecked jar.
        if(bothPossible(unknown,renderers))throw new IOException("Minecraft was not started. "+(renderers.isEmpty()?"":"This profile loads "+renderers+", and ")+names(unknown)
            +" could not be checked completely. "+(renderers.isEmpty()?"One of these files may contain Sodium and another VulkanMod. ":"")+NEVER_BOTH
            +(unknown.size()>1?" Launch again to switch them off, or turn them off under Content.":" Launch again to switch it off, or turn it off under Content."));
        if(!unknown.stream().allMatch(e->accepted(p,e)))
            throw new IOException("Minecraft was not started. "+names(unknown)+" could not be checked completely. Launch again to decide about it.");
    }
    /** The question, on the UI thread. */
    static RenderBackend ask(Clash clash){
        var pick=new RenderBackend[1];
        try{
            SwingUtilities.invokeAndWait(()->{
                var text=new JTextArea(clash.text(),14,56);text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
                text.setFont(Look.font(13,false));text.setCaretPosition(0);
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
        var off=reasons(catalog);
        var result=new ArrayList<Engine.Mod>();
        for(var m:chosen)if(!off.containsKey(m.slug())&&!m.slug().equals("vulkanmod"))result.add(m);
        result.add(catalog.stream().filter(m->m.slug().equals("vulkanmod")).findFirst().orElseThrow());
        return result;
    }
    // Performance additions can also be installed separately. Preserve explicit Content switches.
    static boolean sync(Properties state,List<Engine.Mod> catalog,RenderBackend backend){
        boolean changed=state.values().removeIf("backend-off"::equals);
        if(backend==VULKAN){
            var off=reasons(catalog);
            for(var m:catalog)if(off.containsKey(m.slug())){
                state.putIfAbsent("mods/"+m.file(),"backend-off");
                state.putIfAbsent("mods/"+state.getProperty("file/mr/"+m.id(),m.file()),"backend-off");
                changed=true;
            }
        }
        return changed;
    }
}
