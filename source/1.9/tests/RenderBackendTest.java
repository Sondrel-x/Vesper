import java.nio.file.*;
import java.util.*;

class RenderBackendTest {
    public static void main(String[] args)throws Exception{
        var dir=Files.createTempDirectory("backend");
        var engine=new Engine(dir);
        var p=new Engine.Profile(dir,"Test","FPS Boost",Engine.MC,"Fabric");
        var report=Files.createDirectories(p.game()).resolve("vesper-engine.json");
        assert RenderBackend.lastRenderer(p)==null;
        for(var pair:Map.of("engine_vulkan","Vesper Vulkan","vulkanmod","VulkanMod","opengl","OpenGL (driver refused)").entrySet()){
            Files.writeString(report,"""
                {"backend":{"activeRenderer":"%s","fallbackReason":"driver refused"}}
                """.formatted(pair.getKey()));
            assert pair.getValue().equals(RenderBackend.lastRenderer(p));
        }
        Files.delete(report);
        var custom=new Engine.Profile(dir,"Custom","Custom",Engine.MC,"Fabric");
        Files.writeString(dir.resolve("vesper.properties"),"name=Test\nkind=FPS Boost\n");
        assert RenderBackend.read(p)==RenderBackend.OPENGL;
        assert engine.chosen(p,Set.of()).stream().anyMatch(m->m.slug().equals("sodium"));
        RenderBackend.write(p,RenderBackend.VULKAN);
        assert RenderBackend.read(p)==RenderBackend.VULKAN;
        assert engine.chosen(custom,Set.of("core")).isEmpty();
        RenderBackend.write(custom,RenderBackend.OPENGL);
        var mods=engine.chosen(p,Set.of("oneclient","terrain","iris","perf-alt","perf-visual","voxy-extra"));
        var slugs=mods.stream().map(Engine.Mod::slug).toList();
        assert slugs.containsAll(List.of("vulkanmod","lithium"));
        assert Collections.disjoint(slugs,List.of("sodium","sodium-extra","sspb","iris","voxy","voxy-extra","nvidium","fastershadowmapper"));
        // Shared libraries filed under an OpenGL-side group stay: Cloth Config (voxy-extra group) is needed by MoreCulling/FastQuit.
        var fps=engine.chosen(p,Set.of("fps-defaults","krypton","optional-performance")).stream().map(Engine.Mod::slug).toList();
        assert fps.containsAll(List.of("moreculling","fastquit","9s6osm5g","sodium-relief")):fps;
        var catalog=new ArrayList<>(engine.catalog);
        catalog.add(new Engine.Mod("test","dependent","test","","","",List.of("EIa1eiMm")));
        assert RenderBackend.apply(catalog,catalog,RenderBackend.VULKAN).stream().noneMatch(m->m.slug().equals("dependent"));
        RenderBackend.write(p,RenderBackend.OPENGL);
        assert RenderBackend.read(p)==RenderBackend.OPENGL;
        setups();
        engineDrawing();
        bothRenderers();
        presetWithBoth();
        engineSwitch();
        lineEndings();
        deepRenderer();
        oneUnchecked();
        presetFileStaysOff();
        twoUnchecked();
        normalLoading();
        exactFile();
        officialLauncher();
        nothingLost();
        System.out.println("RenderBackendTest passed");
    }
    interface Attempt{void run()throws Exception;}
    static String stopped(Attempt a){try{a.run();return "";}catch(Exception ex){return String.valueOf(ex.getMessage());}}

    /** The two setups, in the player's words, for new profiles and profiles from before the choice existed. */
    static void engineDrawing()throws Exception{
        var e=new Engine(Files.createTempDirectory("engine-drawing"));
        var vk=RenderBackend.ENGINE_VULKAN;
        var p=e.create("Drawing","FPS Boost",vk);
        assert RenderBackend.option(p).isEmpty();
        RenderBackend.internalVulkan=true;
        try{
            assert RenderBackend.picker(vk).getItemCount()==3;
            assert RenderBackend.read(p)==RenderBackend.OPENGL;
            Files.createDirectories(p.game());
            var report=p.game().resolve("vesper-vulkan.json");
            Files.writeString(report,"{hooked:true,status:'ok',timedOut:false,devices:0}");
            assert !RenderBackend.supported(p);
            Files.writeString(report,"{hooked:true,status:'ok',timedOut:false,devices:1}");
            assert RenderBackend.read(p)==vk;
            assert e.chosen(p,e.extras(p)).stream().map(Engine.Mod::slug).toList().equals(List.of("fabric-api","sodium","lithium"));
            var reasons=RenderBackend.engineOff(e.catalog);
            assert reasons.get("exordium").contains("TRender");
            assert reasons.get("modmenu").equals(RenderBackend.UNKNOWN);
            var entry=new com.google.gson.JsonObject();
            entry.addProperty("javaArgs","-Xmx2G \"-Dvesper.engine.vkgame=off\"");
            for(int i=0;i<2;i++)RenderBackend.officialArgs(entry,p);
            assert Net.str(entry,"javaArgs").equals("-Xmx2G "+RenderBackend.OPTION+"=on");
            EngineSwitch.set(p,false);
            assert RenderBackend.read(p)==RenderBackend.OPENGL;
            entry.addProperty("javaArgs","-Xmx2G \"-Dvesper.engine.vkgame=on\" -Dvesper.engine.vkgame=\"on\"");
            RenderBackend.officialArgs(entry,p);
            assert Net.str(entry,"javaArgs").equals("-Xmx2G");
            String other="-Dnote=\"keep -Dvesper.engine.vkgame=on here\" -Dvesper.engine.vkgameExtra=yes";
            entry.addProperty("javaArgs",other+" \"-Dvesper.engine.vkgame=on\"");
            RenderBackend.officialArgs(entry,p);
            assert Net.str(entry,"javaArgs").equals(other);
            EngineSwitch.set(p,true);
            assert BackendTrial.name(vk).equals(vk.setup);
            assert !BackendTrial.available(null,p);
            var marker=Files.createFile(p.game().resolve("vesper-vulkan-running"));
            long start=Files.getLastModifiedTime(marker).toMillis();
            assert CrashRepair.failedVulkanStart(p,start,List.of());
            assert !CrashRepair.failedVulkanStart(p,start+1,List.of());
            assert !CrashRepair.failedVulkanStart(p,start,List.of("Vesper engine: vkgame shows the game with Vulkan","unrelated crash"));
            Files.delete(marker);
            assert !CrashRepair.failedVulkanStart(p,start,List.of());
            var prior=new Properties();
            for(var m:e.chosen(p,e.extras(p)))prior.setProperty("mods/"+m.file(),m.slug().equals("lithium")?"removed":"disabled");
            Engine.save(Content.stateFile(p),prior);
            RenderBackend.choose(e,p,vk);
            for(String key:prior.stringPropertyNames())assert !Engine.read(Content.stateFile(p)).containsKey(key);
            RenderBackend.choose(e,p,RenderBackend.OPENGL);
            assert Engine.read(Content.stateFile(p)).equals(prior);
            RenderBackend.choose(e,p,vk);
            CrashRepair.afterVulkanFailure(p,false);
            assert Engine.read(Content.stateFile(p)).equals(prior);
            assert RenderBackend.option(p).isEmpty()&&!RenderBackend.requested(p);
            CrashRepair.afterVulkanFailure(p,true);
            assert RenderBackend.read(p)==vk;
            var context=new PresetOptions.Context(e.catalog,vk,RenderBackend.reasons(e.catalog),null);
            assert PresetOptions.blocked(context,"modmenu",Set.of()).toString().contains(RenderBackend.UNKNOWN);
            assert context.core().equals(Set.of("fabric-api","sodium","lithium"));
            Files.write(mods(p).resolve("renamed.jar"),mod("iris",""));
            Files.write(mods(p).resolve("unknown.jar"),mod("othergl",""));
            var controls=new Properties();
            RenderBackend.excludeAdded(p,controls);
            assert "backend-off".equals(controls.getProperty("mods/unknown.jar"));
            assert "backend-off".equals(controls.getProperty("mods/renamed.jar"));
            RenderBackend.sync(controls,e.catalog,RenderBackend.OPENGL);
            assert controls.isEmpty()&&Files.exists(mods(p).resolve("renamed.jar"));
            Files.delete(mods(p).resolve("renamed.jar"));
            assert stopped(()->RenderBackend.neverBoth(p,true)).contains("unknown.jar");
            Files.write(mods(p).resolve("renamed.jar"),mod("iris",""));
            Files.delete(mods(p).resolve("unknown.jar"));
            assert stopped(()->RenderBackend.neverBoth(p,true)).contains("renamed.jar");
        }finally{RenderBackend.internalVulkan=false;}
    }
    static void setups()throws Exception{
        var e=new Engine(Files.createTempDirectory("setups"));
        assert Arrays.stream(RenderBackend.choices()).map(b->b.setup).toList().equals(List.of("Sodium + Vesper engine (OpenGL)","VulkanMod + Vesper engine"));
        for(var b:RenderBackend.choices()){
            String said=(b.setup+" "+b.about).toLowerCase(Locale.ROOT);
            assert !said.contains("fps")&&!said.contains("fast"):said;
        }
        var box=RenderBackend.picker(RenderBackend.VULKAN);
        assert box.getItemCount()==2&&box.getSelectedIndex()==1&&box.getItemAt(0).equals("Sodium + Vesper engine (OpenGL) (default)"):box.getItemAt(0);
        assert RenderBackend.read(e.create("Default","FPS Boost"))==RenderBackend.OPENGL;
        var vulkan=e.create("Vulkan","FPS + QoL",RenderBackend.VULKAN);
        assert RenderBackend.read(vulkan)==RenderBackend.VULKAN&&RenderBackend.read(e.duplicate(vulkan,"Vulkan copy"))==RenderBackend.VULKAN;
        for(var b:RenderBackend.choices()){
            var p=e.create("Either "+b,"FPS Boost",b);var slugs=e.chosen(p,e.extras(p)).stream().map(Engine.Mod::slug).toList();
            assert slugs.contains("sodium")!=slugs.contains("vulkanmod")&&slugs.contains("vulkanmod")==(b==RenderBackend.VULKAN):slugs;
        }
        // A renderer switched off by hand comes back when its setup is chosen.
        var off=e.create("Off","FPS Boost");
        Files.writeString(Content.stateFile(off),"mods/"+file(e,"vulkanmod")+"=disabled\nmods/other.jar=disabled\n");
        RenderBackend.choose(e,off,RenderBackend.VULKAN);
        assert RenderBackend.read(off)==RenderBackend.VULKAN&&Engine.read(Content.stateFile(off)).stringPropertyNames().equals(Set.of("mods/other.jar"));
    }
    static String file(Engine e,String slug){return e.catalog.stream().filter(m->m.slug().equals(slug)).findFirst().orElseThrow().file();}
    static byte[] jar(String meta,Map<String,byte[]> inside)throws Exception{
        var out=new java.io.ByteArrayOutputStream();
        try(var z=new java.util.zip.ZipOutputStream(out)){
            z.putNextEntry(new java.util.zip.ZipEntry("fabric.mod.json"));z.write(meta.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for(var f:inside.entrySet()){z.putNextEntry(new java.util.zip.ZipEntry(f.getKey()));z.write(f.getValue());}
        }
        return out.toByteArray();
    }
    static byte[] mod(String id,String more)throws Exception{return jar("{\"schemaVersion\":1,\"id\":\""+id+"\",\"version\":\"1.0\""+more+"}",Map.of());}
    static Path mods(Engine.Profile p)throws Exception{return Files.createDirectories(p.game().resolve("mods"));}
    static Set<String> names(Path dir)throws Exception{
        if(!Files.isDirectory(dir))return Set.of();
        try(var s=Files.list(dir)){return s.filter(Files::isRegularFile).map(f->f.getFileName().toString()).collect(java.util.stream.Collectors.toCollection(TreeSet::new));}
    }
    static RenderBackend never(RenderBackend.Clash c){throw new AssertionError("asked without need: "+c.text());}

    /** The player's own mods, in Vesper's own kind of profile and in one Fabric loads by itself, whatever the files are called. */
    static void bothRenderers()throws Exception{
        var e=new Engine(Files.createTempDirectory("both"));
        byte[] sodium=mod("sodium",""),vulkan=mod("vulkanmod",""),fork=mod("sodium-fork",",\"provides\":[\"sodium\"]"),
            nested=jar("{\"schemaVersion\":1,\"id\":\"bundle\",\"version\":\"1\",\"jars\":[{\"file\":\"META-INF/jars/s.jar\"}]}",Map.of("META-INF/jars/s.jar",sodium)),
            iris=mod("iris",",\"depends\":{\"sodium\":\"*\"}"),addon=mod("vk-addon",",\"depends\":{\"vulkanmod\":\"*\"}"),server=mod("sodium",",\"environment\":\"server\"");
        int n=0;
        for(String version:List.of(Engine.MC,"1.21.8"))for(byte[] gl:List.of(sodium,fork,nested))for(var pick:RenderBackend.choices()){
            var p=e.create("Both "+n++,"Custom",version,"Fabric");
            Files.write(mods(p).resolve("renamed-a.jar"),gl);
            assert !RenderBackend.settle(e,p,RenderBackendTest::never);
            Files.write(mods(p).resolve("innocent.jar"),vulkan);Files.write(mods(p).resolve("shaders.jar"),iris);
            Files.write(mods(p).resolve("vk-addon.jar"),addon);Files.write(mods(p).resolve("map.jar"),mod("map",""));
            var all=names(mods(p));
            // Not answering changes nothing, and the game process is refused as well.
            assert stopped(()->RenderBackend.settle(e,p,c->null)).startsWith("Launch cancelled.")&&names(mods(p)).equals(all);
            assert stopped(()->Game.startProcess(p,List.of("never-started"))).contains("Both Sodium and VulkanMod are on.");
            assert RenderBackend.settle(e,p,c->{
                assert c.text().contains("renamed-a.jar")&&c.text().contains("innocent.jar")&&c.text().contains(RenderBackend.OPENGL.setup)&&c.text().contains(RenderBackend.VULKAN.setup):c.text();
                return pick;
            });
            var left=pick==RenderBackend.VULKAN?Set.of("innocent.jar","vk-addon.jar","map.jar"):Set.of("renamed-a.jar","shaders.jar","map.jar");
            assert names(mods(p)).equals(left):pick+" "+names(mods(p));
            assert names(p.dir().resolve("disabled-mods")).size()==2&&RenderBackend.clash(p)==null;
            assert !RenderBackend.settle(e,p,RenderBackendTest::never);
            ModActions.undo(p,ModActions.history(p).getFirst().manifest());
            assert names(mods(p)).equals(all)&&RenderBackend.clash(p)!=null;
        }
        // Not both: a jar that is switched off, or one for servers only. In a folder Fabric reads itself, the switch does not count.
        var p=e.create("Switched off","Custom");Files.write(mods(p).resolve("s.jar"),sodium);Files.write(mods(p).resolve("v.jar"),vulkan);
        Files.writeString(Content.stateFile(p),"mods/v.jar=disabled\n");assert RenderBackend.clash(p)==null;
        // The official launcher reads the whole folder, so the switched-off one leaves it, also when a copy is parked already.
        Content.parkForOfficialLauncher(p);assert names(mods(p)).equals(Set.of("s.jar"));
        Files.write(mods(p).resolve("v.jar"),vulkan);Content.parkForOfficialLauncher(p);assert names(mods(p)).equals(Set.of("s.jar"));
        var plain=e.create("Plain","Custom","1.21.8","Fabric");Files.write(mods(plain).resolve("s.jar"),sodium);Files.write(mods(plain).resolve("v.jar"),vulkan);
        Files.writeString(Content.stateFile(plain),"mods/v.jar=disabled\n");assert RenderBackend.clash(plain)!=null;
        var srv=e.create("Server","Custom");Files.write(mods(srv).resolve("s.jar"),server);Files.write(mods(srv).resolve("v.jar"),vulkan);assert RenderBackend.clash(srv)==null;
        // One jar with both inside has no right answer.
        var one=e.create("One","Custom");
        Files.write(mods(one).resolve("all.jar"),jar("{\"schemaVersion\":1,\"id\":\"all\",\"version\":\"1\",\"jars\":[{\"file\":\"s.jar\"},{\"file\":\"v.jar\"}]}",Map.of("s.jar",sodium,"v.jar",vulkan)));
        assert stopped(()->RenderBackend.settle(e,one,RenderBackendTest::never)).contains("all.jar contains both");
    }

    /** The player's own copy of the other renderer in a preset profile: choosing changes the setup, and the next launch follows it. */
    static void presetWithBoth()throws Exception{
        var e=new Engine(Files.createTempDirectory("preset"));int n=0;
        for(var from:RenderBackend.choices())for(var pick:RenderBackend.choices()){
            var p=e.create("Preset "+n++,"FPS Boost",from);local(e,p);e.prepare(p,s->{});
            assert RenderBackend.clash(p)==null;
            boolean toVulkan=pick==RenderBackend.VULKAN;
            Files.write(mods(p).resolve("own.jar"),mod(from==RenderBackend.VULKAN?"sodium":"vulkanmod",""));
            // During a backend test nobody is asked: the test decides the setup.
            BackendTrial.begin(p,"abcd1",from);
            assert stopped(()->RenderBackend.settle(e,p,RenderBackendTest::never)).contains("before testing");
            BackendTrial.recover(p);
            assert RenderBackend.settle(e,p,c->pick)&&RenderBackend.read(p)==pick;
            local(e,p);e.prepare(p,s->{});
            assert RenderBackend.clash(p)==null:from+" to "+pick;
            var state=Engine.read(Content.stateFile(p));
            assert Content.active(state,file(e,"vulkanmod"))&&Files.exists(mods(p).resolve(file(e,"vulkanmod")))==toVulkan:from+" to "+pick;
            assert (Content.active(state,file(e,"sodium"))&&Files.exists(mods(p).resolve(file(e,"sodium"))))!=toVulkan:from+" to "+pick;
            assert Files.exists(mods(p).resolve("own.jar"))==(from!=pick):from+" to "+pick;
        }
    }
    /** The preset's mods as local files, so prepare() needs no network. VulkanMod's pinned file is recorded as already checked. */
    static void local(Engine e,Engine.Profile p)throws Exception{
        var state=Engine.read(Content.stateFile(p));
        for(var m:e.chosenForOpenGL(p,e.extras(p))){
            byte[] data=mod(m.slug(),"");
            Path made=Files.write(e.cache.resolve("made.tmp"),data);
            String hash=Engine.hash(made);Files.move(made,e.cache.resolve(hash+".jar"),StandardCopyOption.REPLACE_EXISTING);
            state.setProperty("override/"+m.id(),Net.JSON.toJson(new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps())));
        }
        Engine.save(Content.stateFile(p),state);
        if(RenderBackend.read(p)!=RenderBackend.VULKAN)return;
        var vk=e.catalog.stream().filter(m->m.slug().equals("vulkanmod")).findFirst().orElseThrow();
        Path jar=mods(p).resolve(vk.file()),verified=p.dir().resolve("verified-mods.properties");
        if(!Files.exists(jar))Files.write(jar,mod("vulkanmod",""));
        var seen=Engine.read(verified);seen.setProperty(vk.file(),Engine.stamp(vk,jar));Engine.save(verified,seen);
    }

    /** One line in the engine's own file, and nothing else. */
    static void engineSwitch()throws Exception{
        var e=new Engine(Files.createTempDirectory("switch"));
        var p=e.create("Engine","FPS Boost");Path file=EngineSwitch.file(p);
        assert EngineSwitch.on(p)&&Files.notExists(file);                      // on by default
        EngineSwitch.set(p,true);assert Files.notExists(file);                 // already on: nothing is written
        EngineSwitch.set(p,false);
        assert !EngineSwitch.on(p)&&Files.readString(file).equals("engine=off\n"):Files.readString(file);
        EngineSwitch.set(p,true);assert EngineSwitch.on(p)&&Files.readString(file).equals("engine=auto\n");
        assert !EngineSwitch.on(e.duplicate(off(p),"Engine copy"));            // a copy keeps the choice
        // Written by the game or an older Vesper, or by hand: that choice shows and stays, other lines are untouched.
        for(String[] c:new String[][]{
                {"# engine=off\nengine=auto\nlight=off\n","# engine=off\nengine=off\nlight=off\n"},
                {"engine=on\r\nlight=on\r\n","engine=off\r\nlight=on\r\n"},
                {"engine=off\nEngine : ON\n","engine=off\nengine=off\n"},
                {"light=off","light=off\nengine=off\n"},
                {"engine=maybe\n","engine=maybe\nengine=off\n"}}){
            Files.writeString(file,c[0]);assert EngineSwitch.on(p):c[0];
            EngineSwitch.set(p,true);assert Files.readString(file).equals(c[0]);
            EngineSwitch.set(p,false);assert !EngineSwitch.on(p)&&Files.readString(file).equals(c[1]):Files.readString(file);
        }
        Files.writeString(file,"\u00ef\u00bb\u00bfengine = OFF\nx=on\n",java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] was=Files.readAllBytes(file);assert !EngineSwitch.on(p);
        EngineSwitch.set(p,false);RenderBackend.choose(e,p,RenderBackend.VULKAN);
        assert !EngineSwitch.on(p)&&Arrays.equals(was,Files.readAllBytes(file)); // changing the setup does not switch it back on
    }
    /** Lines end where the engine's own parser (String.lines) ends them, and keep their endings when the switch is used. */
    static void lineEndings()throws Exception{
        var e=new Engine(Files.createTempDirectory("endings"));var p=e.create("Endings","FPS Boost");Path file=EngineSwitch.file(p);
        Files.createDirectories(file.getParent());
        var latin=java.nio.charset.StandardCharsets.ISO_8859_1;
        for(String end:List.of("\n","\r\n","\r")){
            Files.writeString(file,"engine=off"+end+"module=auto"+end);assert !EngineSwitch.on(p);
            EngineSwitch.set(p,true);assert EngineSwitch.on(p)&&Files.readString(file).equals("engine=auto"+end+"module=auto"+end);
            Files.writeString(file,"# note"+end+end+"module=auto");assert EngineSwitch.on(p);
            EngineSwitch.set(p,false);assert !EngineSwitch.on(p)&&Files.readString(file).equals("# note"+end+end+"module=auto"+end+"engine=off"+end);
            Files.writeString(file,"\u00ef\u00bb\u00bfengine=on"+end+"x=on",latin);
            EngineSwitch.set(p,false);assert !EngineSwitch.on(p)&&Files.readString(file,latin).equals("\u00ef\u00bb\u00bfengine=off"+end+"x=on");
        }
        Files.writeString(file,"a=on\rengine=on\r\nb=on\n\rengine=auto\rc=on");
        EngineSwitch.set(p,false);assert Files.readString(file).equals("a=on\rengine=on\r\nb=on\n\rengine=off\rc=on"):Files.readString(file);
        // A comment that ends in CR does not hide the next line.
        Files.writeString(file,"# engine\rengine=off\r");assert !EngineSwitch.on(p);
    }
    static byte[] wrapped(byte[] inner,int times)throws Exception{
        for(int i=times;i>0;i--)inner=jar("{\"schemaVersion\":1,\"id\":\"w"+i+"\",\"version\":\"1\",\"jars\":[{\"file\":\"in.jar\"}]}",Map.of("in.jar",inner));
        return inner;
    }
    /** A renderer deep inside another mod is found; a jar that cannot be read to the end is unknown, never clean. */
    static void deepRenderer()throws Exception{
        var e=new Engine(Files.createTempDirectory("deep"));byte[] sodium=mod("sodium",""),vulkan=mod("vulkanmod","");
        for(int depth:new int[]{3,4,5,ModScanner.MAX_DEPTH}){
            var p=e.create("Deep "+depth,"Custom");
            Files.write(mods(p).resolve("s.jar"),sodium);Files.write(mods(p).resolve("w.jar"),wrapped(vulkan,depth));
            assert RenderBackend.clash(p)!=null:depth;
            RenderBackend.unchecked(p,q->{throw new AssertionError(q);});
        }
        String declares="{\"schemaVersion\":1,\"id\":\"odd\",\"version\":\"1\",\"jars\":[{\"file\":\"in.jar\"}]%s}";
        byte[] broken=mod("vulkanmod","");broken=Arrays.copyOf(broken,40);
        var unknown=new LinkedHashMap<String,byte[]>();
        unknown.put("deeper",wrapped(vulkan,ModScanner.MAX_DEPTH+1));
        unknown.put("broken inside",jar(declares.formatted(""),Map.of("in.jar",broken)));
        unknown.put("not a jar inside",jar(declares.formatted(""),Map.of("in.jar",new byte[]{1,2,3})));
        unknown.put("huge metadata",mod("vulkanmod",",\"description\":\""+"x".repeat(ModScanner.META_LIMIT)+"\""));
        unknown.put("huge metadata inside",wrapped(unknown.get("huge metadata"),1));
        unknown.put("not a jar",new byte[]{1,2,3});
        for(var c:unknown.entrySet())for(boolean official:new boolean[]{false,true}){
            var p=e.create(c.getKey()+official,"Custom");Path odd=mods(p).resolve("odd.jar");
            Files.write(mods(p).resolve("s.jar"),sodium);Files.write(odd,c.getValue());
            // Next to a renderer mod it is refused on both launch paths, whatever is answered: accepting is not offered and does not count.
            Attempt start=official?()->OfficialLauncher.open(p,()->{throw new AssertionError("opened: "+c.getKey());}):()->Game.startProcess(p,List.of("never-started"));
            for(var answer:RenderBackend.Answer.values())if(answer!=RenderBackend.Answer.OFF){
                assert stopped(()->RenderBackend.unchecked(p,q->{
                    assert q.file().equals("odd.jar")&&q.text().contains("odd.jar")&&q.text().contains("Sodium (s.jar)"):q.text();
                    assert q.choices().equals(List.of(RenderBackend.Answer.OFF,RenderBackend.Answer.FOLDER,RenderBackend.Answer.CANCEL)):q.choices();
                    return answer;
                })).startsWith("Launch cancelled. "):c.getKey()+" "+answer;
                assert stopped(start).contains("odd.jar could not be checked completely"):c.getKey()+" "+answer;
            }
            // Switching it off is the way on. The file is kept, and undo brings it and the refusal back.
            String hash=Engine.hash(odd);
            RenderBackend.unchecked(p,q->RenderBackend.Answer.OFF);RenderBackend.neverBoth(p,official);
            assert Files.notExists(odd)&&Engine.hash(Content.parked(p,"odd.jar")).equals(hash):c.getKey();
            ModActions.undo(p,ModActions.history(p).getFirst().manifest());
            assert Engine.hash(odd).equals(hash)&&!stopped(start).isEmpty():c.getKey();
            // The same next to VulkanMod.
            Files.delete(mods(p).resolve("s.jar"));Files.write(mods(p).resolve("v.jar"),vulkan);
            assert stopped(start).contains("VulkanMod (v.jar)")&&stopped(()->RenderBackend.unchecked(p,q->RenderBackend.Answer.CANCEL)).startsWith("Launch cancelled."):c.getKey();
        }
        // The dialog: one file at a time, never "Launch anyway", and no switching off while a mod search keeps its own list.
        for(var answer:RenderBackend.Answer.values())assert !RenderBackend.label(answer).contains("anyway");
        var two=e.create("Two","Custom");Files.write(mods(two).resolve("s.jar"),sodium);
        for(String name:List.of("a.jar","b.jar"))Files.write(mods(two).resolve(name),new byte[]{1,2,(byte)name.charAt(0)});
        Files.writeString(Bisect.file(two),"round=1\n");
        // Cancelling says what to stop first, for a mod search and for a setup test.
        for(boolean search:new boolean[]{true,false}){
            if(!search){Files.delete(Bisect.file(two));Files.writeString(two.dir().resolve("vesper.properties"),BackendTrial.REC_ORIGINAL+"=opengl\n",StandardOpenOption.APPEND);}
            String said=stopped(()->RenderBackend.unchecked(two,q->{
                assert !q.choices().contains(RenderBackend.Answer.OFF)&&q.text().contains("Stop it"):q;return RenderBackend.Answer.OFF;
            }));
            assert said.startsWith("Launch cancelled. a.jar")&&said.contains("Stop \""+(search?"Find a broken mod":"Find the fastest setup")+"\"")&&said.indexOf("Stop")<said.indexOf("under Content"):said;
            assert names(mods(two)).equals(Set.of("a.jar","b.jar","s.jar"));
        }
        var settings=Engine.read(two.dir().resolve("vesper.properties"));settings.remove(BackendTrial.REC_ORIGINAL);Engine.save(two.dir().resolve("vesper.properties"),settings);
        String free=stopped(()->RenderBackend.unchecked(two,q->RenderBackend.Answer.CANCEL));assert free.endsWith("completely. Switch it off under Content, then launch again."):free;
        var asked=new ArrayList<String>();
        RenderBackend.unchecked(two,q->{asked.add(q.file());return RenderBackend.Answer.OFF;});
        assert asked.equals(List.of("a.jar","b.jar"))&&names(mods(two)).equals(Set.of("s.jar")):asked;
        RenderBackend.neverBoth(two);
        // Complete: a named jar that is missing, a library that is no mod, a server-only mod, and a jar without Fabric metadata.
        var clean=e.create("Clean","Custom");
        Files.write(mods(clean).resolve("missing.jar"),jar(declares.formatted(""),Map.of()));
        var plain=new java.io.ByteArrayOutputStream();try(var z=new java.util.zip.ZipOutputStream(plain)){z.putNextEntry(new java.util.zip.ZipEntry("A.class"));z.write(1);}
        Files.write(mods(clean).resolve("library.jar"),jar(declares.formatted(""),Map.of("in.jar",plain.toByteArray())));
        Files.write(mods(clean).resolve("server.jar"),jar(declares.formatted(",\"environment\":\"server\""),Map.of("in.jar",broken)));
        Files.write(mods(clean).resolve("plain.jar"),plain.toByteArray());
        RenderBackend.unchecked(clean,q->{throw new AssertionError(q);});RenderBackend.neverBoth(clean);
    }
    /** One jar can bundle both renderers where the scan does not reach. Alone in the profile it is refused on both launch paths, whatever is answered. */
    static void oneUnchecked()throws Exception{
        var e=new Engine(Files.createTempDirectory("single"));byte[] sodium=mod("sodium",""),vulkan=mod("vulkanmod","");
        byte[] both=jar("{\"schemaVersion\":1,\"id\":\"all\",\"version\":\"1\",\"jars\":[{\"file\":\"s.jar\"},{\"file\":\"v.jar\"}]}",Map.of("s.jar",sodium,"v.jar",vulkan));
        String declares="{\"schemaVersion\":1,\"id\":\"odd\",\"version\":\"1\",\"jars\":[{\"file\":\"in.jar\"}]}";
        var cases=new LinkedHashMap<String,byte[]>();
        cases.put("both too deep",wrapped(both,ModScanner.MAX_DEPTH));
        cases.put("both much too deep",wrapped(both,ModScanner.MAX_DEPTH+5));
        cases.put("damaged inside",jar(declares,Map.of("in.jar",Arrays.copyOf(both,40))));
        cases.put("damaged",Arrays.copyOf(both,40));
        for(String version:List.of(Engine.MC,"1.21.8"))for(var c:cases.entrySet())for(boolean official:new boolean[]{false,true}){
            String what=c.getKey()+" "+version+" "+official;
            var p=e.create("One "+what,"Custom",version,"Fabric");Path odd=mods(p).resolve("odd.jar");
            Files.write(odd,c.getValue());Files.write(mods(p).resolve("map.jar"),mod("map",""));
            Attempt start=official?()->OfficialLauncher.open(p,()->{throw new AssertionError("opened: "+what);}):()->Game.startProcess(p,List.of("never-started"));
            assert RenderBackend.clash(p)==null:what; // the scan sees neither renderer
            for(var answer:RenderBackend.Answer.values())if(answer!=RenderBackend.Answer.OFF){
                assert stopped(()->RenderBackend.unchecked(p,q->{
                    assert q.choices().equals(List.of(RenderBackend.Answer.OFF,RenderBackend.Answer.FOLDER,RenderBackend.Answer.CANCEL))&&q.renderers().isEmpty()&&q.others().isEmpty():q;
                    assert q.text().contains("may contain both Sodium and VulkanMod")&&q.text().contains("does not start"):q.text();
                    return answer;
                })).startsWith("Launch cancelled. "):what+" "+answer;
                String said=stopped(start);
                assert said.startsWith("Minecraft was not started. odd.jar could not be checked completely.")&&said.contains(RenderBackend.NEVER_BOTH):what+" "+said;
            }
            // Switching it off is the way on, and the file is kept.
            String hash=Engine.hash(odd);
            RenderBackend.unchecked(p,q->RenderBackend.Answer.OFF);RenderBackend.neverBoth(p,official);
            assert names(mods(p)).equals(Set.of("map.jar"))&&Engine.hash(Content.parked(p,"odd.jar")).equals(hash):what;
        }
        // Within the limit the same bundle is seen, and refused as both renderers.
        var seen=e.create("Seen","Custom");Files.write(mods(seen).resolve("odd.jar"),wrapped(both,ModScanner.MAX_DEPTH-1));
        assert stopped(()->RenderBackend.settle(e,seen,RenderBackendTest::never)).contains("odd.jar contains both");
        assert stopped(()->RenderBackend.neverBoth(seen)).contains("Both Sodium and VulkanMod are on.");
    }
    /** The preset installs its own files at every launch, so one that is switched off here has to stay off: one question, not one per launch. */
    static void presetFileStaysOff()throws Exception{
        var e=new Engine(Files.createTempDirectory("preset-off"));
        byte[] bad=jar("{\"schemaVersion\":1,\"id\":\"lithium\",\"version\":\"1\",\"jars\":[{\"file\":\"in.jar\"}]}",Map.of("in.jar",new byte[]{1,2,3}));
        Path made=Files.write(e.cache.resolve("bad.tmp"),bad);String hash=Engine.hash(made);Files.move(made,e.cache.resolve(hash+".jar"));
        var m=e.catalog.stream().filter(x->x.slug().equals("lithium")).findFirst().orElseThrow();
        for(var setup:RenderBackend.choices())for(boolean official:new boolean[]{false,true}){
            String what=setup+" "+official;
            var p=e.create("Stays off "+what,"FPS Boost",setup);local(e,p);
            var state=Engine.read(Content.stateFile(p));
            state.setProperty("override/"+m.id(),Net.JSON.toJson(new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps())));
            Engine.save(Content.stateFile(p),state);
            e.prepare(p,s->{});
            var asked=new ArrayList<String>();
            RenderBackend.unchecked(p,q->{asked.add(q.file());return RenderBackend.Answer.OFF;});
            assert asked.equals(List.of(m.file())):what+asked;
            for(int launch=0;launch<2;launch++){
                if(official){var opened=new int[1];OfficialLauncher.open(p,()->opened[0]++);assert opened[0]==1:what;}
                e.prepare(p,s->{});
                assert loaded(p,m.file())==null:what+": the preset switched it on again";
                RenderBackend.unchecked(p,q->{throw new AssertionError("asked again: "+q.file());});RenderBackend.neverBoth(p);
            }
            assert kept(p).contains(hash):what;
            // Switched on again under Content, it is back, and so is the question.
            Content.change(p,new Content.Item("mods",m.file(),true,false,true),true,false);e.prepare(p,s->{});
            assert hash.equals(loaded(p,m.file())):what;
            assert stopped(()->RenderBackend.unchecked(p,q->RenderBackend.Answer.CANCEL)).startsWith("Launch cancelled. "+m.file()):what;
            // "Undo mod changes" does the same.
            RenderBackend.unchecked(p,q->RenderBackend.Answer.OFF);
            ModActions.undo(p,ModActions.history(p).getFirst().manifest());e.prepare(p,s->{});
            assert hash.equals(loaded(p,m.file())):what;
        }
        // A preset profile whose folder Fabric reads by itself: there the file has to leave the folder as well.
        var created=e.create("Whole folder","FPS Boost");local(e,created);
        var p=new Engine.Profile(created.dir(),created.name(),created.kind(),"1.21.8","Fabric");
        var state=Engine.read(Content.stateFile(p));
        state.setProperty("override/"+m.id(),Net.JSON.toJson(new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps())));
        Engine.save(Content.stateFile(p),state);
        e.prepare(p,s->{});var asked=new ArrayList<String>();
        RenderBackend.unchecked(p,q->{asked.add(q.file());assert asked.size()<3:asked;return RenderBackend.Answer.OFF;});
        assert asked.equals(List.of(m.file())):asked;
        for(int launch=0;launch<2;launch++){e.prepare(p,s->{});RenderBackend.unchecked(p,q->{throw new AssertionError("asked again: "+q.file());});}
        assert Files.notExists(mods(p).resolve(m.file()))&&kept(p).contains(hash);
        ModActions.undo(p,ModActions.history(p).getFirst().manifest());e.prepare(p,s->{});
        assert Engine.hash(mods(p).resolve(m.file())).equals(hash);
        // Already switched off, but still in the folder Fabric reads: it only has to leave, and that is a success.
        state=Engine.read(Content.stateFile(p));state.setProperty("mods/"+m.file(),"disabled");Engine.save(Content.stateFile(p),state);
        assert Engine.read(p.dir().resolve("verified-mods.properties")).containsKey(m.file());
        asked.clear();RenderBackend.unchecked(p,q->{asked.add(q.file());return RenderBackend.Answer.OFF;});
        assert asked.equals(List.of(m.file()))&&Files.notExists(mods(p).resolve(m.file()))&&kept(p).contains(hash):asked;
        assert "disabled".equals(Engine.read(Content.stateFile(p)).getProperty("mods/"+m.file()));
        e.prepare(p,s->{});RenderBackend.unchecked(p,q->{throw new AssertionError("asked again: "+q.file());});RenderBackend.neverBoth(p);
    }
    /** The hash of a jar that is in mods and switched on, or null. */
    static String loaded(Engine.Profile p,String file)throws Exception{
        Path jar=mods(p).resolve(file);
        return Files.exists(jar)&&Content.active(Engine.read(Content.stateFile(p)),file)?Engine.hash(jar):null;
    }
    /** Two jars that cannot be read completely may bring one renderer each. */
    static void twoUnchecked()throws Exception{
        var e=new Engine(Files.createTempDirectory("two"));byte[] sodium=mod("sodium",""),vulkan=mod("vulkanmod","");
        String declares="{\"schemaVersion\":1,\"id\":\"%s\",\"version\":\"1\",\"jars\":[{\"file\":\"in.jar\"}]}";
        // Really one renderer each: too deep to see, readable metadata around a damaged jar, and nothing readable at all.
        var pairs=new LinkedHashMap<String,byte[][]>();
        pairs.put("deep",new byte[][]{wrapped(sodium,ModScanner.MAX_DEPTH+1),wrapped(vulkan,ModScanner.MAX_DEPTH+1)});
        pairs.put("partial",new byte[][]{jar(declares.formatted("one"),Map.of("in.jar",Arrays.copyOf(sodium,40))),jar(declares.formatted("two"),Map.of("in.jar",Arrays.copyOf(vulkan,40)))});
        pairs.put("damaged",new byte[][]{Arrays.copyOf(sodium,40),Arrays.copyOf(vulkan,40)});
        pairs.put("mixed",new byte[][]{jar(declares.formatted("one"),Map.of("in.jar",Arrays.copyOf(sodium,40))),Arrays.copyOf(vulkan,40)});
        var refusal=List.of(RenderBackend.Answer.OFF,RenderBackend.Answer.FOLDER,RenderBackend.Answer.CANCEL);
        // Both launch paths, in Vesper's own kind of profile and in one Fabric loads by itself.
        for(String version:List.of(Engine.MC,"1.21.8"))for(var c:pairs.entrySet())for(boolean official:new boolean[]{false,true}){
            String what=c.getKey()+" "+version+" "+official;
            var p=e.create("Two "+what,"Custom",version,"Fabric");Path a=mods(p).resolve("a.jar"),b=mods(p).resolve("b.jar");
            Attempt start=official?()->OfficialLauncher.open(p,()->{throw new AssertionError("opened: "+what);}):()->Game.startProcess(p,List.of("never-started"));
            Files.write(a,c.getValue()[0]);Files.write(b,c.getValue()[1]);Files.write(mods(p).resolve("map.jar"),mod("map",""));
            assert RenderBackend.clash(p)==null:what;
            for(var answer:RenderBackend.Answer.values())if(answer!=RenderBackend.Answer.OFF){
                assert stopped(()->RenderBackend.unchecked(p,q->{
                    assert q.choices().equals(refusal)&&q.renderers().isEmpty()&&q.file().equals("a.jar")&&q.others().equals("b.jar"):q;
                    assert q.text().contains("b.jar")&&q.text().contains("does not start"):q.text();
                    return answer;
                })).startsWith("Launch cancelled. "+(answer==RenderBackend.Answer.FOLDER?"Replace or remove a.jar":"a.jar")):what+" "+answer;
                String said=stopped(start);
                assert said.startsWith("Minecraft was not started. a.jar, b.jar could not be checked completely.")&&said.contains(RenderBackend.NEVER_BOTH):what+" "+said;
            }
            // Switching one off is not enough: the other one alone is refused too.
            var asked=new ArrayList<String>();
            assert stopped(()->RenderBackend.unchecked(p,q->{asked.add(q.file());return asked.size()==1?RenderBackend.Answer.OFF:RenderBackend.Answer.CANCEL;})).startsWith("Launch cancelled. b.jar"):what;
            assert asked.equals(List.of("a.jar","b.jar"))&&names(mods(p)).equals(Set.of("b.jar","map.jar"))&&Files.exists(Content.parked(p,"a.jar")):what+asked;
            assert stopped(start).contains("b.jar could not be checked"):what;
            // The renderer itself next to an unchecked one.
            Files.write(b,vulkan);Files.write(mods(p).resolve("late.jar"),c.getValue()[0]);
            assert stopped(start).contains("VulkanMod (b.jar), and late.jar could not be checked"):what;
            RenderBackend.unchecked(p,q->RenderBackend.Answer.OFF);RenderBackend.neverBoth(p,official);
            assert names(mods(p)).equals(Set.of("b.jar","map.jar")):what;
        }
        // One that cannot even be read counts as well, on both sides.
        for(boolean official:new boolean[]{false,true}){
            var p=e.create("Two unreadable "+official,"Custom");Files.write(mods(p).resolve("a.jar"),new byte[]{1,2,3});
            unreadable(mods(p).resolve("b.jar"),sodium);
            assert stopped(()->RenderBackend.neverBoth(p,official)).contains("a.jar, b.jar could not be checked");
            assert stopped(()->RenderBackend.unchecked(p,q->{
                if(q.file().equals("a.jar"))return RenderBackend.Answer.OFF;
                assert q.file().equals("b.jar")&&q.others().isEmpty()&&q.choices().equals(List.of(RenderBackend.Answer.FOLDER,RenderBackend.Answer.CANCEL)):q;
                return RenderBackend.Answer.OFF; // not a choice here, so it cancels
            })).startsWith("Launch cancelled. b.jar");
        }
        // Switched off is not loaded, so it does not count; the official launcher ignores the switch until the file is parked.
        var p=e.create("Two switched","Custom");Files.write(mods(p).resolve("a.jar"),sodium);Files.write(mods(p).resolve("b.jar"),new byte[]{4,5,6});
        Files.writeString(Content.stateFile(p),"mods/b.jar=disabled\n");
        RenderBackend.unchecked(p,q->{throw new AssertionError(q);});RenderBackend.neverBoth(p);
        assert stopped(()->RenderBackend.neverBoth(p,true)).contains("Sodium (a.jar), and b.jar could not be checked");
        var opened=new int[1];OfficialLauncher.open(p,()->opened[0]++);assert opened[0]==1&&Files.exists(Content.parked(p,"b.jar"));
    }
    /** Sodium with Lithium starts without a question. Vesper's own mod with its internal Vulkan classes is not VulkanMod. */
    static void normalLoading()throws Exception{
        var e=new Engine(Files.createTempDirectory("normal"));
        byte[] vesper=jar("{\"schemaVersion\":1,\"id\":\"vesperhud\",\"version\":\"2.2\",\"name\":\"Vesper Engine Vulkan\",\"provides\":[\"sonderhud\"]}",Map.of("vesper/engine/VkTerrain.class",new byte[]{1}));
        for(String version:List.of(Engine.MC,"1.21.8")){
            var p=e.create("Normal "+version,"Custom",version,"Fabric");
            Files.write(mods(p).resolve("sodium.jar"),mod("sodium",""));Files.write(mods(p).resolve("lithium.jar"),mod("lithium",""));
            Files.write(mods(p).resolve("Vesper-HUD.jar"),vesper);Files.write(mods(p).resolve("map.jar"),mod("map",""));
            var all=names(mods(p));
            assert !RenderBackend.settle(e,p,RenderBackendTest::never);
            RenderBackend.unchecked(p,q->{throw new AssertionError(q);});
            // Past the renderer check: only the missing program stops this start.
            String said=stopped(()->Game.startProcess(p,List.of("vesper-no-such-program")));
            assert said.contains("vesper-no-such-program"):said;
            var opened=new int[1];OfficialLauncher.open(p,()->opened[0]++);
            assert opened[0]==1&&names(mods(p)).equals(all);
        }
    }
    /** Puts a file there that exists but cannot be opened for reading, so hashing it really fails. Replaces what was there. */
    static void unreadable(Path file,byte[] data)throws Exception{
        Files.deleteIfExists(file);Files.write(file,data);
        var acl=Files.getFileAttributeView(file,java.nio.file.attribute.AclFileAttributeView.class);
        if(acl==null)Files.setPosixFilePermissions(file,Set.of());
        else{
            var rules=new ArrayList<>(acl.getAcl());
            rules.addFirst(java.nio.file.attribute.AclEntry.newBuilder().setType(java.nio.file.attribute.AclEntryType.DENY)
                .setPrincipal(acl.getOwner()).setPermissions(java.nio.file.attribute.AclEntryPermission.READ_DATA).build());
            // The owner may be the Administrators group: deny the user who runs this as well.
            rules.addFirst(java.nio.file.attribute.AclEntry.newBuilder(rules.getFirst())
                .setPrincipal(file.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"))).build());
            acl.setAcl(rules);
        }
        assert !stopped(()->ModScanner.sha512(file)).isEmpty():"this test needs a user who can be denied reading a file (not root)";
    }
    /** Switching off is for the file that was scanned. One that cannot be hashed does not get that answer. */
    static void exactFile()throws Exception{
        var e=new Engine(Files.createTempDirectory("exact"));byte[] sodium=mod("sodium",""),bad={1,2,3},other={4,5,6};
        for(boolean renderer:new boolean[]{false,true})for(boolean official:new boolean[]{false,true})for(var answer:RenderBackend.Answer.values()){
            var p=e.create("Unhashed "+renderer+official+answer,"Custom");Path odd=mods(p).resolve("odd.jar");
            if(renderer)Files.write(mods(p).resolve("s.jar"),sodium);
            unreadable(odd,bad);var all=names(mods(p));
            // Replaced during the dialog, by a file that can be read or by another that cannot: it stays, and the launch is refused.
            for(boolean readable:new boolean[]{false,true}){
                assert stopped(()->RenderBackend.unchecked(p,q->{
                    assert !q.identified()&&q.choices().equals(List.of(RenderBackend.Answer.FOLDER,RenderBackend.Answer.CANCEL)):q.choices();
                    assert q.text().contains("could not read odd.jar")&&q.text().contains("Sodium (s.jar)")==renderer&&!q.text().contains("Switch this mod off"):q.text();
                    try{if(readable){Files.delete(odd);Files.write(odd,other);}else unreadable(odd,other);}catch(Exception ex){throw new AssertionError(ex);}
                    return answer;
                })).startsWith("Launch cancelled. "):answer;
                assert names(mods(p)).equals(all)&&names(p.dir().resolve("disabled-mods")).isEmpty()&&ModActions.history(p).isEmpty():answer;
                assert stopped(()->RenderBackend.neverBoth(p,official)).contains("odd.jar could not be checked completely"):answer;
                unreadable(odd,bad);
            }
        }
        // A file with a digest, replaced during the dialog: switching off leaves the new one alone.
        for(boolean hashed:new boolean[]{true,false}){
            var p=e.create("Swapped "+hashed,"Custom");Path odd=mods(p).resolve("odd.jar");Files.write(odd,bad);
            Attempt swap=()->{if(hashed)Files.write(odd,other);else unreadable(odd,other);};
            Files.write(mods(p).resolve("s.jar"),sodium);
            assert !stopped(()->RenderBackend.unchecked(p,q->{assert stopped(swap).isEmpty();return RenderBackend.Answer.OFF;})).isEmpty();
            assert names(mods(p)).equals(Set.of("odd.jar","s.jar"))&&names(p.dir().resolve("disabled-mods")).isEmpty()&&ModActions.history(p).isEmpty();
        }
    }
    /** The official launcher opens only after one more look at the folder, and the message does not promise more than that. */
    static void officialLauncher()throws Exception{
        var e=new Engine(Files.createTempDirectory("official"));byte[] sodium=mod("sodium",""),vulkan=mod("vulkanmod","");
        for(String version:List.of(Engine.MC,"1.21.8")){
            var p=e.create("Official "+version,"Custom",version,"Fabric");var opened=new int[1];
            Files.write(mods(p).resolve("s.jar"),sodium);
            String said=OfficialLauncher.open(p,()->opened[0]++);
            assert opened[0]==1&&said.contains("cannot check changes you make after this")&&!said.contains("never"):said;
            Files.write(mods(p).resolve("v.jar"),vulkan); // added after the compatibility check
            assert stopped(()->OfficialLauncher.open(p,()->opened[0]++)).contains("Both Sodium and VulkanMod are on.")&&opened[0]==1;
            // Switched off: that launcher ignores the switch, so the file has to be out of the folder before it opens.
            Files.writeString(Content.stateFile(p),"mods/v.jar=disabled\n");
            if(p.hud()){
                assert !stopped(()->RenderBackend.neverBoth(p,true)).isEmpty();
                Path v=mods(p).resolve("v.jar");
                OfficialLauncher.open(p,()->{opened[0]++;assert Files.notExists(v);});
                assert opened[0]==2&&Files.exists(Content.parked(p,"v.jar"));
            }else assert !stopped(()->OfficialLauncher.open(p,()->opened[0]++)).isEmpty()&&opened[0]==1;
        }
    }
    /** Every jar's contents in the profile, wherever it lies. */
    static Set<String> kept(Engine.Profile p)throws Exception{
        var out=new HashSet<String>();
        try(var walk=Files.walk(p.dir())){for(Path f:walk.filter(f->f.toString().endsWith(".jar")).toList())out.add(Engine.hash(f));}
        return out;
    }
    /** Changing the setup, both ways and more than once, keeps every jar in the profile folder. */
    static void nothingLost()throws Exception{
        var e=new Engine(Files.createTempDirectory("kept"));
        var p=e.create("Kept","FPS Boost");
        // VulkanMod with the hash the catalog pins cannot be made here, so a stand-in catalog entry pins the test's own jar.
        byte[] vulkan=mod("vulkanmod","");Path made=Files.write(e.cache.resolve("vk.tmp"),vulkan);String hash=Engine.hash(made);
        Files.move(made,e.cache.resolve(hash+".jar"));
        var catalog=new ArrayList<>(e.catalog);
        catalog.replaceAll(m->m.slug().equals("vulkanmod")?new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps()):m);
        var field=Engine.class.getDeclaredField("catalog");field.setAccessible(true);field.set(e,List.copyOf(catalog));
        assert e.catalog.equals(catalog);
        local(e,p);e.prepare(p,s->{});
        Path sodium=mods(p).resolve(file(e,"sodium")),vk=mods(p).resolve(file(e,"vulkanmod"));
        var before=kept(p);assert Files.exists(sodium)&&!before.contains(hash);
        for(int round=0;round<2;round++){
            RenderBackend.choose(e,p,RenderBackend.VULKAN);e.prepare(p,s->{});
            // The preset's Sodium stays in place, switched off.
            assert Files.exists(sodium)&&!Content.active(Engine.read(Content.stateFile(p)),sodium.getFileName().toString())&&Files.exists(vk);
            var all=kept(p);assert all.containsAll(before)&&all.contains(hash);
            RenderBackend.choose(e,p,RenderBackend.OPENGL);e.prepare(p,s->{});
            assert Files.notExists(vk)&&kept(p).equals(all):"a jar was lost going back to OpenGL";
            assert names(p.dir().resolve("retired-mods")).equals(Set.of(vk.getFileName().toString())):names(p.dir().resolve("retired-mods"));
            assert RenderBackend.clash(p)==null;
        }
        // The player's own build under the preset's file name is kept as well when the preset's file comes back.
        RenderBackend.choose(e,p,RenderBackend.VULKAN);e.prepare(p,s->{});
        byte[] own=mod("sodium",",\"description\":\"my build\"");Files.write(sodium,own);String mine=Engine.hash(sodium);
        RenderBackend.choose(e,p,RenderBackend.OPENGL);e.prepare(p,s->{});
        assert !Engine.hash(sodium).equals(mine)&&kept(p).contains(mine);
        var asked=new String[1];Files.write(mods(p).resolve("own.jar"),mod("vulkanmod",",\"description\":\"mine\""));
        String extra=Engine.hash(mods(p).resolve("own.jar"));
        assert RenderBackend.settle(e,p,c->{asked[0]=c.text();return RenderBackend.OPENGL;});e.prepare(p,s->{});
        assert asked[0].contains("disabled-mods or retired-mods")&&kept(p).containsAll(Set.of(mine,extra,hash));
    }
    static Engine.Profile off(Engine.Profile p)throws Exception{EngineSwitch.set(p,false);return p;}
}
