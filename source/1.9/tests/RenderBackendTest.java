import java.nio.file.*;
import java.util.*;

class RenderBackendTest {
    public static void main(String[] args)throws Exception{
        var dir=Files.createTempDirectory("backend");
        var engine=new Engine(dir);
        var p=new Engine.Profile(dir,"Test","FPS Boost",Engine.MC,"Fabric");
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
        bothRenderers();
        presetWithBoth();
        engineSwitch();
        System.out.println("RenderBackendTest passed");
    }
    interface Attempt{void run()throws Exception;}
    static String stopped(Attempt a){try{a.run();return "";}catch(Exception ex){return String.valueOf(ex.getMessage());}}

    /** The two setups, in the player's words, for new profiles and profiles from before the choice existed. */
    static void setups()throws Exception{
        var e=new Engine(Files.createTempDirectory("setups"));
        assert Arrays.stream(RenderBackend.values()).map(b->b.setup).toList().equals(List.of("Sodium + Vesper engine","VulkanMod + Vesper engine"));
        for(var b:RenderBackend.values()){
            String said=(b.setup+" "+b.about).toLowerCase(Locale.ROOT);
            assert !said.contains("fps")&&!said.contains("fast"):said;
        }
        var box=RenderBackend.picker(RenderBackend.VULKAN);
        assert box.getItemCount()==2&&box.getSelectedIndex()==1&&box.getItemAt(0).equals("Sodium + Vesper engine (default)"):box.getItemAt(0);
        assert RenderBackend.read(e.create("Default","FPS Boost"))==RenderBackend.OPENGL;
        var vulkan=e.create("Vulkan","FPS + QoL",RenderBackend.VULKAN);
        assert RenderBackend.read(vulkan)==RenderBackend.VULKAN&&RenderBackend.read(e.duplicate(vulkan,"Vulkan copy"))==RenderBackend.VULKAN;
        for(var b:RenderBackend.values()){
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
        for(String version:List.of(Engine.MC,"1.21.8"))for(byte[] gl:List.of(sodium,fork,nested))for(var pick:RenderBackend.values()){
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
        for(var from:RenderBackend.values())for(var pick:RenderBackend.values()){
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
    static Engine.Profile off(Engine.Profile p)throws Exception{EngineSwitch.set(p,false);return p;}
}
