import com.google.gson.JsonElement;
import java.util.*;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/**
 * Vesper 2.2 mod management, part 1: turns a {@link ModScanner.Scan} into findings and a reversible action plan.
 * Pure (no files, no network). Every finding is labelled CONFIRMED (Fabric will refuse to start, or the jar
 * cannot load), SUSPECTED (declared or likely trouble, the game may still start) or REDUNDANT (two mods do the
 * same job), with a reason a player can read. Actions marked safe lose nothing (a second copy of the same mod when
 * the kept one satisfies every other mod, a jar for another loader) and may be applied without asking; everything
 * else waits for the player.
 */
final class ConflictResolver {
    enum Label{CONFIRMED,SUSPECTED,REDUNDANT}
    enum Kind{DUPLICATE,BREAKS,CONFLICTS,WRONG_MINECRAFT,WRONG_LOADER,NOT_A_MOD,MISSING_DEPENDENCY,OUTDATED_DEPENDENCY,
        LOADER_TOO_OLD,JAVA_TOO_OLD,RENDER_BACKEND,SAME_JOB,ENGINE_MODULE}
    /**
     * PARK: move mods/&lt;file&gt; to disabled-mods/. KEEP_OFF: switch a Vesper-managed preset file off in content.properties
     * (moving it would only make the preset download it again). RESTORE: bring a parked or switched-off jar back.
     * INSTALL (target "id range") and ENGINE_AUTO (target module id) are advice: {@link ModActions} does not apply them.
     */
    enum ActionType{PARK,KEEP_OFF,RESTORE,INSTALL,ENGINE_AUTO}
    record Action(ActionType type,String file,String target,boolean safe,String reason,String digest,boolean duplicate){
        Action(ActionType type,String file,String target,boolean safe,String reason,String digest){this(type,file,target,safe,reason,digest,false);}
        Action(ActionType type,String file,String target,boolean safe,String reason){this(type,file,target,safe,reason,null);}
    }
    record Finding(Kind kind,Label label,String modId,List<String> files,String reason,List<Action> actions){
        /** Stable key, so the UI can remember a finding the player dismissed. */
        String key(){return kind+":"+modId+":"+String.join(",",files);}
    }
    /** kept: mod id -> the file kept where copies were found. */
    record Plan(List<Finding> findings,Map<String,String> kept){
        boolean clean(){return findings.isEmpty();}
        List<Finding> labelled(Label label){return findings.stream().filter(f->f.label()==label).toList();}
        /** Actions that may run without asking, one per file. */
        List<Action> safeActions(){
            var out=new LinkedHashMap<String,Action>();
            for(var f:findings)for(var a:f.actions())if(a.safe()&&a.file()!=null)out.putIfAbsent(a.type()+"/"+a.file(),a);
            return List.copyOf(out.values());
        }
    }

    /** Same-job groups by Fabric mod id, the preferred mod first (matches PerformanceWarnings / PerformanceChoices.ALTERNATIVE). */
    record Job(String label,List<String> ids){}
    static final List<Job> SAME_JOB=List.of(
        new Job("HUD caching",List.of("gnetum","exordium")),
        new Job("Block entity rendering",List.of("obe","betterblockentities","fastchestrevived")),
        new Job("Leaf rendering",List.of("cullleaves","cull-fewer-leaves","optileaves")),
        new Job("Language reload",List.of("lazy-language-loader","languagereload")),
        new Job("Adaptive particle limits",List.of("smart_particles","particull")),
        new Job("Sound scheduling",List.of("audiothrottle","audio_engine_tweaks","rsls")),
        new Job("Server list ping",List.of("fastserverpings","fastipping")),
        new Job("Thread scheduling",List.of("smoothboot","threadtweak")),
        new Job("Idle FPS controls",List.of("dynamic_fps","fpsreducer","idletweaks")),
        new Job("Entity detail",List.of("perceptiframe","fpsflow")));
    /** Mods that render through Sodium/OpenGL (RenderBackend.reasons lists the preset side of the same rule). */
    static final Set<String> OPENGL_ONLY=Set.of("sodium","iris","sodium-extra","reeses-sodium-options","nvidium","voxy","voxy-extra",
        "distanthorizons","embeddium","indium");
    static final Set<String> LOADER_IDS=Set.of("fabricloader","fabric-loader");

    record Provider(String version,ModScanner.Entry entry){}
    /** Which ids are available, at which versions: top-level mods, what they provide, their nested jars, and the game's builtins. */
    static final class Index{
        final Map<String,List<Provider>> ids=new HashMap<>();
        void put(String id,String version,ModScanner.Entry from){if(id!=null&&!id.isEmpty())ids.computeIfAbsent(id,k->new ArrayList<>()).add(new Provider(version,from));}
        /** A preset mod is not downloaded yet, so the libraries inside it (Fabric API's modules) are not known. */
        boolean incomplete;
        void add(ModScanner.ModInfo m,ModScanner.Entry from){
            if(from.source()==ModScanner.Source.PENDING)incomplete=true;
            put(m.id(),m.version(),from);
            for(String alias:m.provides())put(alias,m.version(),from);
            for(var n:m.nested())if(n.clientSide())add(n,from);
        }
        List<Provider> get(String id){return ids.getOrDefault(id,List.of());}
    }
    enum Need{OK,MISSING,OUTDATED,UNKNOWN}

    static Plan analyze(ModScanner.Scan scan,ModScanner.Context ctx){
        var findings=new ArrayList<Finding>();var kept=new LinkedHashMap<String,String>();
        var active=scan.active();
        if(!"Fabric".equals(ctx.loader)){
            for(var e:active)if(e.path()!=null)findings.add(new Finding(Kind.WRONG_LOADER,Label.CONFIRMED,e.id(),List.of(e.file()),
                e.file()+" is a mod, but this profile runs "+ctx.loader+" Minecraft, which loads no mods.",List.of(drop(e,false,"not loaded by "+ctx.loader))));
            return new Plan(List.copyOf(findings),kept);
        }
        // Jars Fabric cannot read.
        var live=new ArrayList<ModScanner.Entry>();
        for(var e:active){
            if(e.mod()!=null){if(e.mod().clientSide())live.add(e);continue;}
            if(e.path()==null)continue;
            if(e.loader()==ModScanner.Loader.UNKNOWN)findings.add(new Finding(Kind.NOT_A_MOD,Label.SUSPECTED,null,List.of(e.file()),
                e.file()+" has no fabric.mod.json, so Fabric ignores it. It may be a library or a file that belongs elsewhere.",List.of(drop(e,false,"not a Fabric mod"))));
            else findings.add(new Finding(Kind.WRONG_LOADER,Label.CONFIRMED,null,List.of(e.file()),
                e.file()+" is a "+loaderName(e.loader())+" mod; this profile uses Fabric, which cannot load it.",List.of(drop(e,true,"made for "+loaderName(e.loader())))));
        }
        // 1. Duplicates: identical files first (any name), then the same mod id among top-level jars.
        var byHash=new LinkedHashMap<String,List<ModScanner.Entry>>();
        for(var e:active)if(e.path()!=null&&e.sha512()!=null)byHash.computeIfAbsent(e.sha512(),k->new ArrayList<>()).add(e);
        var dropped=new HashSet<String>();
        for(var copies:byHash.values()){
            if(copies.size()<2)continue;
            var sorted=new ArrayList<>(copies);
            sorted.sort(Comparator.comparingInt((ModScanner.Entry e)->e.source()==ModScanner.Source.VESPER?0:e.vesperManaged()?1:2)
                .thenComparing(e->e.id()!=null&&e.file().equals(ctx.choices.getProperty("keep."+e.id()))?0:1)
                .thenComparing(e->copyName(e.file())?1:0).thenComparing(ModScanner.Entry::file));
            var keep=sorted.getFirst();var actions=new ArrayList<Action>();var files=new ArrayList<String>();files.add(keep.file());
            for(var e:sorted.subList(1,sorted.size())){
                files.add(e.file());dropped.add(e.file());
                actions.add(dropDuplicate(e,true,"identical copy of "+keep.file()));
            }
            if(keep.id()!=null)kept.put(keep.id(),keep.file());
            findings.add(new Finding(Kind.DUPLICATE,Label.CONFIRMED,keep.id(),List.copyOf(files),
                String.join(", ",files)+" are the same file (identical SHA-512). Vesper keeps "+keep.file()+".",List.copyOf(actions)));
        }
        live.removeIf(e->dropped.contains(e.file()));
        var all=index(live,ctx);
        var byId=new LinkedHashMap<String,List<ModScanner.Entry>>();
        for(var e:live)byId.computeIfAbsent(e.id(),k->new ArrayList<>()).add(e);
        var groups=new LinkedHashMap<String,List<Ranked>>();
        for(var group:byId.entrySet()){
            if(group.getValue().size()<2)continue;
            var ranked=rank(group.getValue(),ctx,all,live);
            groups.put(group.getKey(),ranked);
            for(var r:ranked.subList(1,ranked.size()))dropped.add(r.entry().file());
        }
        live.removeIf(e->dropped.contains(e.file()));
        var idx=index(live,ctx);
        // Only now is the resulting set known. An extra copy goes without asking only if the kept copy is proven to
        // work in that set, and never when that would switch off the preset's own copy unless the player chose so.
        for(var group:groups.entrySet()){
            var ranked=group.getValue();var keep=ranked.getFirst().entry();
            boolean chosen=ranked.getFirst().score()[0]==1;
            var groupFiles=new HashSet<String>();for(var r:ranked)groupFiles.add(r.entry().file());
            var fit=fit(keep,groupFiles,all,idx,live,true);
            var blockers=new ArrayList<String>(fit.others());blockers.addAll(fit.own());
            var actions=new ArrayList<Action>();var files=new ArrayList<String>();var versions=new ArrayList<String>();
            for(var r:ranked){files.add(r.entry().file());versions.add(r.entry().version());}
            for(var r:ranked.subList(1,ranked.size())){
                var e=r.entry();
                if(e.source()==ModScanner.Source.VESPER)continue;
                if(e.vesperManaged()&&!chosen)blockers.add("it replaces the preset's "+e.file());
                actions.add(dropDuplicate(e,blockers.isEmpty(),"another copy of "+group.getKey()+" ("+keep.version()+" is kept)"));
            }
            kept.put(group.getKey(),keep.file());
            findings.add(new Finding(Kind.DUPLICATE,Label.CONFIRMED,group.getKey(),List.copyOf(files),
                files.size()+" copies of "+group.getKey()+" ("+String.join(", ",versions)+"): Fabric will not start with more than one. Vesper "
                    +(blockers.isEmpty()?"keeps ":"suggests keeping ")+keep.version()+" ("+keep.file()+") because "+why(ranked,ctx)+"."
                    +(blockers.isEmpty()?"":" It asks first: "+String.join("; ",blockers)+"."),List.copyOf(actions)));
        }
        // A fork that provides another mod's id is also a second copy of it, but forks differ: suspected only.
        var reportedPairs=new HashSet<String>();
        for(var e:live)for(String alias:e.mod().provides()){
            for(var other:live){
                if(other==e||!alias.equals(other.id()))continue;
                if(!reportedPairs.add("provides|"+pair(e.file(),other.file())))continue;
                var ranked=rank(List.of(e,other),ctx,idx,live);
                var lose=ranked.get(1).entry();
                findings.add(new Finding(Kind.DUPLICATE,Label.SUSPECTED,alias,List.of(e.file(),other.file()),
                    e.file()+" ("+e.id()+") says it provides "+alias+", which "+other.file()+" also is. Keep one of them.",
                    lose.source()==ModScanner.Source.VESPER?List.of():List.of(drop(lose,false,"provided by "+ranked.getFirst().entry().file()))));
            }
        }
        // 2. Rendering backend: Sodium-family mods and VulkanMod cannot load together without a verified bridge.
        var covered=new HashSet<String>();
        if(!ctx.vulkanBridge){
            var vulkan=live.stream().filter(e->"vulkanmod".equals(e.id())).findFirst().orElse(null);
            var opengl=new ArrayList<ModScanner.Entry>();
            for(var e:live)if(!"vulkanmod".equals(e.id())&&openGlOnly(e,vulkan))opengl.add(e);
            if(vulkan!=null)for(var e:opengl)covered.add(pair(vulkan.id(),e.id()));
            if(ctx.backend==RenderBackend.ENGINE_VULKAN){
                for(var e:live){
                    String reason=RenderBackend.reason(e.mod());
                    if(reason!=null)findings.add(new Finding(Kind.RENDER_BACKEND,Label.CONFIRMED,e.id(),List.of(e.file()),
                        e.file()+" is off with the engine on Vulkan. "+reason,List.of(drop(e,false,reason))));
                }
            }else if(ctx.backend==RenderBackend.VULKAN){
                for(var e:opengl)findings.add(new Finding(Kind.RENDER_BACKEND,Label.CONFIRMED,e.id(),List.of(e.file()),
                    e.file()+" ("+e.id()+") renders through Sodium/OpenGL; this profile uses the setup "+RenderBackend.VULKAN.setup+". Turn it off, or choose "+RenderBackend.OPENGL.setup+" in Preset options.",
                    List.of(drop(e,false,"needs OpenGL (Sodium)"))));
            }else if(vulkan!=null&&!opengl.isEmpty()){
                var names=opengl.stream().map(ModScanner.Entry::file).toList();
                var files=new ArrayList<String>();files.add(vulkan.file());files.addAll(names);
                findings.add(new Finding(Kind.RENDER_BACKEND,Label.CONFIRMED,"vulkanmod",List.copyOf(files),
                    "VulkanMod cannot run with "+String.join(", ",names)+" (Sodium family). "+(ctx.preset?"This profile uses the setup "+RenderBackend.OPENGL.setup+", so VulkanMod should go; to use VulkanMod, choose "+RenderBackend.VULKAN.setup+" in Preset options instead."
                        :"Keep one of them; Vesper asks which one before the game starts."),
                    vulkan.source()==ModScanner.Source.VESPER?List.of():List.of(drop(vulkan,false,"profile renders with OpenGL"))));
            }else if(vulkan!=null&&ctx.preset){
                findings.add(new Finding(Kind.RENDER_BACKEND,Label.SUSPECTED,"vulkanmod",List.of(vulkan.file()),
                    "VulkanMod was added by hand to a profile that renders with OpenGL. Choose "+RenderBackend.VULKAN.setup+" in Preset options instead.",
                    List.of(drop(vulkan,false,"choose the setup in Preset options"))));
            }
        }
        // 3. Dependencies, Minecraft/Loader/Java requirements, breaks and conflicts (Fabric's own rules).
        for(var e:live){
            var m=e.mod();
            for(var dep:m.depends().entrySet()){
                String id=dep.getKey();var spec=dep.getValue();
                Need need=need(idx,id,spec,Set.of());
                if(need==Need.OK||need==Need.UNKNOWN)continue;
                String range=spec(spec);
                if(id.equals("minecraft")){
                    findings.add(new Finding(Kind.WRONG_MINECRAFT,Label.CONFIRMED,m.id(),List.of(e.file()),
                        e.file()+" ("+m.id()+" "+m.version()+") is made for Minecraft "+range+"; this profile is Minecraft "+ctx.minecraft+".",
                        List.of(drop(e,false,"made for Minecraft "+range))));
                }else if(LOADER_IDS.contains(id)){
                    findings.add(new Finding(Kind.LOADER_TOO_OLD,Label.CONFIRMED,m.id(),List.of(e.file()),
                        e.file()+" ("+m.id()+" "+m.version()+") needs Fabric Loader "+range+"; this profile has "+ctx.loaderVersion+".",
                        List.of(drop(e,false,"needs Fabric Loader "+range))));
                }else if(id.equals("java")){
                    findings.add(new Finding(Kind.JAVA_TOO_OLD,Label.CONFIRMED,m.id(),List.of(e.file()),
                        e.file()+" ("+m.id()+" "+m.version()+") needs Java "+range+"; this profile runs Java "+ctx.java+".",
                        List.of(drop(e,false,"needs Java "+range))));
                }else if(need==Need.MISSING){
                    var off=inactiveProviders(scan,id);
                    var actions=new ArrayList<Action>();
                    for(var o:off)actions.add(new Action(ActionType.RESTORE,o.file(),id,false,"needed by "+m.id()));
                    actions.add(new Action(ActionType.INSTALL,null,id+" "+range,false,"needed by "+m.id()));
                    findings.add(new Finding(Kind.MISSING_DEPENDENCY,Label.CONFIRMED,m.id(),List.of(e.file()),
                        e.file()+" ("+m.id()+") needs "+id+" "+range+", which "+(off.isEmpty()?"is not installed."
                            :"is turned off ("+String.join(", ",off.stream().map(ModScanner.Entry::file).toList())+")."),List.copyOf(actions)));
                }else{
                    var found=idx.get(id).stream().map(p->p.version()+(p.entry()==null?"":" in "+p.entry().file())).distinct().toList();
                    findings.add(new Finding(Kind.OUTDATED_DEPENDENCY,Label.CONFIRMED,m.id(),List.of(e.file()),
                        e.file()+" ("+m.id()+" "+m.version()+") needs "+id+" "+range+"; installed: "+String.join(", ",found)+".",
                        List.of(new Action(ActionType.INSTALL,null,id+" "+range,false,"needed by "+m.id()))));
                }
            }
            for(String rule:List.of("breaks","conflicts")){
                boolean breaks=rule.equals("breaks");
                for(var r:(breaks?m.breaks():m.conflicts()).entrySet()){
                    String id=r.getKey();
                    for(var p:idx.get(id)){
                        if(p.entry()==null||p.entry()==e||!Boolean.TRUE.equals(matches(p.version(),r.getValue())))continue;
                        var other=p.entry();
                        if(covered.contains(pair(m.id(),id))||!reportedPairs.add(rule+"|"+pair(e.file(),other.file())))continue;
                        String where=id.equals(other.id())?other.file():id+" (inside "+other.file()+")";
                        var actions=new ArrayList<Action>();
                        // Offer to turn off the player's own addition before a preset mod.
                        var sides=new ArrayList<>(List.of(e,other));
                        sides.sort(Comparator.comparingInt((ModScanner.Entry x)->x.source()==ModScanner.Source.USER?0:1));
                        for(var s:sides)if(s.source()!=ModScanner.Source.VESPER)actions.add(drop(s,false,(breaks?"breaks ":"conflicts with ")+(s==e?where:e.file())));
                        findings.add(new Finding(breaks?Kind.BREAKS:Kind.CONFLICTS,breaks?Label.CONFIRMED:Label.SUSPECTED,m.id(),List.of(e.file(),other.file()),
                            breaks?e.file()+" ("+m.id()+" "+m.version()+") refuses to run with "+id+" "+spec(r.getValue())+" (installed: "+p.version()+" in "+where+"). Fabric will not start."
                                  :e.file()+" ("+m.id()+") declares a conflict with "+id+" "+spec(r.getValue())+" (installed: "+p.version()+" in "+where+"). The game may start but misbehave.",
                            List.copyOf(actions)));
                    }
                }
            }
        }
        // 4. Mods that do the same job.
        for(var job:SAME_JOB){
            var hits=new ArrayList<ModScanner.Entry>();
            for(String id:job.ids())for(var e:live)if(id.equals(e.id()))hits.add(e);
            if(hits.size()<2)continue;
            String choice=ctx.choices.getProperty("keep.job."+job.label());
            var keep=hits.stream().filter(e->e.file().equals(choice)).findFirst()
                .or(()->hits.stream().filter(ModScanner.Entry::vesperManaged).findFirst()).orElse(hits.getFirst());
            String why=keep.file().equals(choice)?"you chose it":keep.vesperManaged()?"it is the preset's pick":"it is Vesper's preferred mod for this job";
            var actions=new ArrayList<Action>();
            for(var e:hits)if(e!=keep&&e.source()!=ModScanner.Source.VESPER)actions.add(drop(e,false,job.label()+" is done by "+keep.file()));
            findings.add(new Finding(Kind.SAME_JOB,Label.REDUNDANT,keep.id(),hits.stream().map(ModScanner.Entry::file).toList(),
                job.label()+": "+String.join(" + ",hits.stream().map(ModScanner.Entry::id).toList())+" do the same job and can fight. Keep one (suggested: "+keep.id()+", because "+why+").",
                List.copyOf(actions)));
        }
        // 5. Vesper Engine modules step aside when a mod that does their job is loaded; forcing one on anyway conflicts.
        for(var module:ctx.engineModules){
            var by=live.stream().filter(e->module.providedBy().contains(e.id())).toList();
            if(by.isEmpty())continue;
            var names=by.stream().map(ModScanner.Entry::id).toList();var files=by.stream().map(ModScanner.Entry::file).toList();
            if(module.forcedOn())findings.add(new Finding(Kind.ENGINE_MODULE,Label.CONFIRMED,module.id(),files,
                "Vesper Engine module "+module.name()+" is forced on, but "+String.join(", ",names)+" does the same job. Set the module back to automatic.",
                List.of(new Action(ActionType.ENGINE_AUTO,null,module.id(),false,"provided by "+String.join(", ",names)))));
            else findings.add(new Finding(Kind.ENGINE_MODULE,Label.REDUNDANT,module.id(),files,
                "Vesper Engine module "+module.name()+" steps aside because "+String.join(", ",names)+" does the same job.",List.of()));
        }
        return new Plan(List.copyOf(findings),Collections.unmodifiableMap(kept));
    }

    /** Turn an entry off the way that sticks: Vesper-managed preset files are switched off, other jars are parked. */
    static Action dropDuplicate(ModScanner.Entry e,boolean safe,String reason){
        var a=drop(e,safe,reason);
        return new Action(a.type(),a.file(),a.target(),safe,reason,a.digest(),true);
    }
    static Action drop(ModScanner.Entry e,boolean safe,String reason){
        return new Action(e.vesperManaged()?ActionType.KEEP_OFF:ActionType.PARK,e.file(),e.id(),safe,reason,e.sha512());
    }
    static Index index(List<ModScanner.Entry> live,ModScanner.Context ctx){
        var idx=new Index();
        idx.put("minecraft",ctx.minecraft,null);idx.put("java",ctx.java,null);
        for(String id:LOADER_IDS)idx.put(id,ctx.loaderVersion,null);
        // Fabric Loader 0.15+ bundles MixinExtras; its exact version is only known when the loader jar is read.
        if(!ctx.builtins.containsKey("mixinextras"))idx.put("mixinextras",null,null);
        ctx.builtins.forEach((id,v)->idx.put(id,v,null));
        for(var e:live)idx.add(e.mod(),e);
        return idx;
    }
    static Need need(Index idx,String id,JsonElement spec,Set<String> ignoreFiles){
        boolean any=false,unknown=false;
        for(var p:idx.get(id)){
            if(p.entry()!=null&&ignoreFiles.contains(p.entry().file()))continue;
            any=true;
            Boolean ok=matches(p.version(),spec);
            if(ok==null)unknown=true;else if(ok)return Need.OK;
        }
        if(!any)return idx.incomplete?Need.UNKNOWN:Need.MISSING;
        return unknown?Need.UNKNOWN:Need.OUTDATED;
    }
    /** Fabric's version predicate test. Null when the version or the predicate cannot be parsed (never reported as broken). */
    static Boolean matches(String version,JsonElement spec){
        if(version==null||spec==null)return null;
        try{
            if(spec.isJsonArray()){
                if(spec.getAsJsonArray().isEmpty())return true;
                Boolean any=false;
                for(var alt:spec.getAsJsonArray()){Boolean m=matches(version,alt);if(m==null)any=null;else if(m)return true;}
                return any;
            }
            return VersionPredicate.parse(spec.getAsString()).test(Version.parse(version));
        }catch(Exception ex){return null;}
    }
    static String spec(JsonElement spec){
        if(spec==null)return "*";
        if(spec.isJsonArray()){var parts=new ArrayList<String>();for(var el:spec.getAsJsonArray())parts.add(el.getAsString());return String.join(" or ",parts);}
        return spec.getAsString();
    }
    static int compareVersions(String a,String b){
        if(a==null||b==null)return a==null?(b==null?0:-1):1;
        try{return Version.parse(a).compareTo(Version.parse(b));}
        catch(Exception ex){return a.compareTo(b);}
    }

    /** A copy made by a browser or file manager: "name (1).jar", "name - Copy.jar", "name_copy.jar". */
    static boolean copyName(String file){return file.matches("(?i).*(\\s\\(\\d+\\)|[\\s_-]+copy(\\s*\\(?\\d+\\)?)?)\\.jar");}
    static String pair(String a,String b){return a.compareTo(b)<=0?a+"|"+b:b+"|"+a;}
    static String loaderName(ModScanner.Loader l){
        return switch(l){case QUILT->"Quilt";case FORGE->"Forge";case NEOFORGE->"NeoForge";case FABRIC->"Fabric";default->"unknown";};
    }
    static boolean openGlOnly(ModScanner.Entry e,ModScanner.Entry vulkan){
        var m=e.mod();
        if(OPENGL_ONLY.contains(m.id()))return true;
        for(String id:List.of("sodium","iris","embeddium"))if(m.depends().containsKey(id))return true;
        if(m.breaks().containsKey("vulkanmod"))return true;
        return vulkan!=null&&vulkan.mod().breaks().containsKey(m.id());
    }
    static List<ModScanner.Entry> inactiveProviders(ModScanner.Scan scan,String id){
        var out=new ArrayList<ModScanner.Entry>();
        for(var e:scan.entries())if(!e.active()&&e.mod()!=null&&(id.equals(e.id())||e.mod().provides().contains(id)))out.add(e);
        return out;
    }

    /**
     * Which copy of a mod to keep. Not simply the newest: in order, the player's per-profile choice, Vesper's own
     * HUD, a copy that fits this Minecraft / Fabric Loader / Java, the copy that satisfies the other mods'
     * dependency ranges (and that none of them breaks), the copy whose own requirements are met, the version the
     * preset pins, then the newest version and the original (not "(1)") file name. The pin comes after the
     * requirements: a pinned copy another mod refuses would only stop Fabric from starting.
     */
    record Ranked(ModScanner.Entry entry,int[] score){}
    static final String[] WHY={"you chose it for this profile","it is Vesper's own","it is made for this Minecraft, Fabric Loader and Java",
        "it is what the other mods require","its own requirements are met","it is the version Vesper's preset pins"};
    static List<Ranked> rank(List<ModScanner.Entry> group,ModScanner.Context ctx,Index idx,List<ModScanner.Entry> live){
        var groupFiles=new HashSet<String>();for(var e:group)groupFiles.add(e.file());
        // A mod that cannot load here (made for another Minecraft) has no say in which copy is right.
        var voters=live.stream().filter(d->fitsGame(d.mod(),idx)).toList();
        var out=new ArrayList<Ranked>();
        for(var c:group){
            var m=c.mod();int[] s=new int[6];
            var fit=fit(c,groupFiles,idx,idx,voters,false);
            String pin=ctx.presetPins.get(m.id());
            s[0]=c.file().equals(ctx.choices.getProperty("keep."+m.id()))?1:0;
            s[1]=c.source()==ModScanner.Source.VESPER?1:0;
            s[2]=fitsGame(m,idx)?1:0;
            s[3]=-fit.others().size();
            s[4]=-fit.own().size();
            s[5]=(pin!=null&&pin.equals(m.version()))||c.vesperManaged()?1:0;
            out.add(new Ranked(c,s));
        }
        out.sort((a,b)->{
            for(int i=0;i<a.score().length;i++)if(a.score()[i]!=b.score()[i])return Integer.compare(b.score()[i],a.score()[i]);
            int v=compareVersions(b.entry().version(),a.entry().version());
            if(v!=0)return v;
            int copy=Boolean.compare(copyName(a.entry().file()),copyName(b.entry().file()));
            return copy!=0?copy:a.entry().file().compareTo(b.entry().file());
        });
        return out;
    }
    static boolean fitsGame(ModScanner.ModInfo m,Index idx){
        for(var dep:m.depends().entrySet())if(dep.getKey().equals("minecraft")||dep.getKey().equals("java")||LOADER_IDS.contains(dep.getKey()))
            if(need(idx,dep.getKey(),dep.getValue(),Set.of())==Need.OUTDATED)return false;
        return true;
    }
    /** What would stop Fabric from starting if c were the only copy left: what other mods demand, and c's own demands. */
    record Fit(List<String> others,List<String> own){}
    /**
     * groupFiles: all copies of the mod. all: an index that still includes them. idx/live: the set to test against.
     * strict: a demand on this mod that cannot be checked counts as a problem too.
     */
    static Fit fit(ModScanner.Entry c,Set<String> groupFiles,Index all,Index idx,List<ModScanner.Entry> live,boolean strict){
        var others=new ArrayList<String>();var own=new ArrayList<String>();
        var gone=new HashSet<>(groupFiles);gone.remove(c.file());
        for(var d:live){
            if(groupFiles.contains(d.file()))continue;
            for(var dep:d.mod().depends().entrySet()){
                // Only demands one of the copies can meet (by id, alias or bundled library) depend on this choice.
                if(all.get(dep.getKey()).stream().noneMatch(p->p.entry()!=null&&groupFiles.contains(p.entry().file())))continue;
                Need n=need(idx,dep.getKey(),dep.getValue(),gone);
                if(n==Need.MISSING||n==Need.OUTDATED||strict&&n==Need.UNKNOWN)others.add(d.id()+" needs "+dep.getKey()+" "+spec(dep.getValue()));
            }
            for(var br:d.mod().breaks().entrySet())
                if(idx.get(br.getKey()).stream().anyMatch(p->p.entry()==c&&Boolean.TRUE.equals(matches(p.version(),br.getValue()))))
                    others.add(d.id()+" refuses to run with "+br.getKey()+" "+spec(br.getValue()));
        }
        for(var dep:c.mod().depends().entrySet()){
            Need n=need(idx,dep.getKey(),dep.getValue(),gone);
            if(n==Need.MISSING||n==Need.OUTDATED)own.add(c.file()+" needs "+dep.getKey()+" "+spec(dep.getValue()));
        }
        for(var br:c.mod().breaks().entrySet())
            if(idx.get(br.getKey()).stream().anyMatch(p->p.entry()!=c&&(p.entry()==null||!groupFiles.contains(p.entry().file()))&&Boolean.TRUE.equals(matches(p.version(),br.getValue()))))
                own.add(c.file()+" refuses to run with "+br.getKey()+" "+spec(br.getValue()));
        return new Fit(others,own);
    }
    static String why(List<Ranked> ranked,ModScanner.Context ctx){
        var a=ranked.get(0);var b=ranked.get(1);
        for(int i=0;i<a.score().length;i++)if(a.score()[i]!=b.score()[i])
            return i==2?"it is made for Minecraft "+ctx.minecraft+" and Fabric Loader "+ctx.loaderVersion:WHY[i];
        if(compareVersions(a.entry().version(),b.entry().version())!=0)return "it is the newest compatible version";
        if(copyName(b.entry().file())&&!copyName(a.entry().file()))return "it has the original file name";
        return "the copies are the same version";
    }
}
