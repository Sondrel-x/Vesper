package vesper.engine;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import vesper.engine.vulkan.VkLost;
import vesper.engine.vulkan.WindowPlan;

/**
 * vkgame without a game: one switch, off by default, with no hook applied while it is off or next to a renderer mod; the start
 * with its marker file, every way back to OpenGL, the end, and the report. The reasons one by one are in WindowCheck. The hooks
 * against the game's own classes (HookCheck) and in action with a window (StartProbe) are in tools/start-probe.
 */
final class VkGameCheck{
    private VkGameCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkgame: "+what);}
    private static final Modules.State ON=new Modules.State(true,"explicit on"), OFF=new Modules.State(false,"explicit off");

    static void run(EngineMixinPlugin plugin) throws IOException{
        String key="vesper.engine."+VkGame.ID, saved=System.getProperty(key), master=System.getProperty("vesper.engine");
        System.clearProperty("vesper.engine");
        try{
            String prior=System.setProperty("vesper.engine.validateVulkan","true");
            try{decisions(plugin,key);}finally{
                if(prior==null)System.clearProperty("vesper.engine.validateVulkan");
                else System.setProperty("vesper.engine.validateVulkan",prior);
            }
        }finally{
            if(saved==null)System.clearProperty(key);else System.setProperty(key,saved);
            if(master!=null)System.setProperty("vesper.engine",master);
        }
        Path dir=Files.createTempDirectory("vesper-vkgame");
        try{
            starts(dir);
            unhooked(dir);
            ends(dir);
        }finally{
            Files.deleteIfExists(dir.resolve(VkGame.MARKER));
            Files.delete(dir);
        }
        check(new VkGame().missingHooks().split(", ").length==VkGame.HOOKS.size(),"no hook has landed yet");
        wiring();
        System.out.println("Vesper engine vkgame verified (its hooks: tools/start-probe).");
    }

    private static void decisions(EngineMixinPlugin plugin,String key) throws IOException{
        Module m=Modules.module(VkGame.ID).orElseThrow();
        System.clearProperty(key);
        check(!m.defaultOn()&&!Modules.state(m,id->false).on(),"off by default");
        System.setProperty(key,"auto");
        check(!Modules.state(m,id->false).on(),"auto stays off");
        System.setProperty(key,"on");
        check(Modules.state(m,id->false).on()&&Modules.state(m,Set.of("lithium","fabric-api")::contains).on(),"on by name");
        for(String mod:VkGame.CONFLICTS)check(!Modules.state(m,mod::equals).on(),"no hook next to "+mod);
        for(String id:VkGame.NEED_OPENGL)check(Modules.module(id).isPresent(),"unknown module "+id);

        // The switch is all there is: each mixin of the package follows it, and the package has no others.
        Set<String> listed=new TreeSet<>(), used=new TreeSet<>();
        try(InputStream in=VkGameCheck.class.getResourceAsStream("/vesper-engine.mixins.json")){
            check(in!=null,"vesper-engine.mixins.json");
            for(var e:com.google.gson.JsonParser.parseString(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("client"))
                if(e.getAsString().startsWith("vkgame."))listed.add(e.getAsString().substring("vkgame.".length()));
        }
        VkGame.HOOKS.forEach(h->used.add(h.mixin()));
        var anchors=VkSodiumHooks.Place.ANCHORS;
        check(anchors.size()==3&&Collections.disjoint(used,anchors),"mixins for Sodium's classes "+anchors);
        for(String mixin:anchors){
            check(listed.remove(mixin),mixin+" is not listed");
            check(!plugin.applies(VkGame.PACKAGE+mixin,Map.of(VkGame.ID,ON)),mixin+" without Vesper's part for Sodium");
        }
        check(listed.equals(used),"mixins listed "+listed+", hooks in "+used);
        for(var p:VkSodiumHooks.Place.values())check(used.contains(p.by)||anchors.contains(p.by),"nothing brings "+p);
        sodium();
        for(String mixin:listed)
            check(plugin.applies(VkGame.PACKAGE+mixin,Map.of(VkGame.ID,ON))&&!plugin.applies(VkGame.PACKAGE+mixin,Map.of(VkGame.ID,OFF)),mixin+" follows the switch");
        check(!VkGame.drawing()&&!VkGame.presents(),"nothing draws here");
    }

    private static void sodium(){
        Set<String> packs=new TreeSet<>(List.of("vanilla","sodium","other"));
        VkGameHost.filterShaders(packs,false);
        check(packs.equals(Set.of("sodium","other")),"unsupported shaders");
        VkGameHost.filterShaders(packs,true);
        check(packs.equals(Set.of("other")),"only supported Sodium is replaced");
        Map<String,Modules.State> states=new HashMap<>();
        for(String id:Modules.INCOMPATIBLE)states.put(id,ON);
        states.put(VkGame.ID,OFF);
        Modules.compatibility(states,false);
        states.put(VkGame.ID,ON);
        Modules.compatibility(states,true);
        check(states.values().stream().allMatch(Modules.State::on),"OpenGL keeps defaults");
        Modules.compatibility(states,false);
        check(Modules.INCOMPATIBLE.stream().noneMatch(id->states.get(id).on()),"Vulkan exclusions");
        check(VkSodium.conflict(id->false,"",true)==null&&VkSodium.conflict(id->false,"",false)==null,"no Sodium, no conflict");
        java.util.function.Predicate<String> there=VkSodium.MOD::equals;
        check("conflicts with sodium".equals(VkSodium.conflict(there,VkSodium.VERSION,false)),"no part");
        check(VkSodium.conflict(there,VkSodium.VERSION,true)==null,"the one Sodium");
        for(String other:List.of("","0.8.12","0.8.12+mc1.21.10","0.8.13+mc1.21.11","0.8.12+mc1.21.11-local"))
            check(String.valueOf(VkSodium.conflict(there,other,true)).startsWith("requires Sodium "+VkSodium.VERSION),"another Sodium: "+other);
        // Next to Sodium each place that was not changed keeps Vulkan off.
        String missing=new VkGame(true).missingHooks();
        for(var p:VkSodiumHooks.Place.values())check(missing.contains("Sodium's "+p.name().toLowerCase(Locale.ROOT)),p+" in "+missing);
        check(!new VkGame().missingHooks().contains("Sodium"),"without Sodium none is asked for");
    }

    // ---------------------------------------------------------------- the start and the end

    /** Windows are 1, 2...; `what` says how the Vulkan one goes. */
    private static class Fake implements WindowPlan.Host<String>{
        final String what;
        final List<String> log=new ArrayList<>();
        int windows;
        Fake(String what){this.what=what;}
        @Override public long window(boolean vulkan){
            log.add(vulkan?"vulkan":"opengl");
            if(!vulkan&&what.equals("nothing opens"))throw new IllegalStateException("no window at all");
            return vulkan&&what.equals("no window")?0:++windows;
        }
        @Override public void destroy(long window){log.add("destroy "+window);}
        @Override public WindowPlan.Attempt<String> device(long window){
            if(what.equals("works"))return new WindowPlan.Attempt<>("device",null);
            if(what.equals("throws"))throw new IllegalStateException("boom");
            return new WindowPlan.Attempt<>(null,"too old");
        }
    }
    private static WindowPlan.Facts facts(WindowPlan.Marker marker,String renderer){
        return new WindowPlan.Facts(true,marker.left(),null,renderer,List.of(),List.of(),List.of(),null);
    }
    private static JsonObject entry(VkGame g){
        JsonObject e=new JsonObject();
        g.snapshot(e,ON);
        return e;
    }

    private static void starts(Path dir) throws IOException{
        var marker=VkGame.marker(dir);
        check(new VkGame().snapshot(new JsonObject(),OFF).equals(OFF),"off keeps its reason");
        check(new VkGame().snapshot(new JsonObject(),ON).reason().contains("awaiting"),"before the window");

        // Refused before the window: the driver is not touched, no marker, one window for OpenGL.
        var refused=new VkGame();
        var host=new Fake("works");
        var o=refused.start(()->facts(marker,"Sodium"),()->{throw new AssertionError("the driver was asked");},marker,host);
        check(o.device()==null&&host.log.equals(List.of("opengl"))&&marker.left()==null,"refused by a fact: "+host.log);
        var state=refused.snapshot(new JsonObject(),ON);
        check(!state.on()&&state.reason().startsWith("OpenGL is used: Sodium draws the game")&&entry(refused).getAsJsonArray("reasonsForOpenGl").size()==1
                &&!entry(refused).get("drawsTheGame").getAsBoolean()&&!entry(refused).has("frames"),"the reason is reported: "+state);

        // Something that cannot be found out is a no.
        var unknown=new VkGame();
        host=new Fake("works");
        check(unknown.start(()->{throw new IllegalStateException("options.txt");},()->null,marker,host).device()==null&&host.log.equals(List.of("opengl"))
                &&unknown.snapshot(new JsonObject(),ON).reason().contains("options.txt"),"checks that fail");

        // The driver: asked with the marker there, because it may crash; the marker is gone again after a no.
        for(String how:List.of("says no","throws")){
            var g=new VkGame();
            host=new Fake("works");
            o=g.start(()->facts(marker,null),()->{
                check(marker.left()!=null,"the marker is written before the driver is asked");
                if(how.equals("throws"))throw new UnsatisfiedLinkError("vulkan-1");
                return "no Vulkan loader library";
            },marker,host);
            check(o.device()==null&&host.log.equals(List.of("opengl"))&&marker.left()==null,"driver "+how+": "+host.log);
        }

        hangs(marker);

        // Vulkan refused at the window: a second window for OpenGL, no marker.
        for(var way:Map.of("no window",List.of("vulkan","opengl"),"refuses",List.of("vulkan","destroy 1","opengl"),"throws",List.of("vulkan","destroy 1","opengl")).entrySet()){
            var g=new VkGame();
            host=new Fake(way.getKey());
            o=g.start(()->facts(marker,null),()->null,marker,host);
            check(o.device()==null&&o.window()==host.windows&&host.log.equals(way.getValue())&&marker.left()==null&&!g.snapshot(new JsonObject(),ON).on(),way.getKey()+": "+host.log);
        }
        // The device hangs while it is made: said while it does, before anything is decided, and still known with OpenGL.
        var slow=new VkGame();
        o=slow.start(()->facts(marker,null),()->null,marker,new Fake("refuses"){
            @Override public WindowPlan.Attempt<String> device(long window){
                slow.waiting("vkCreateDevice has not come back");
                var now=slow.snapshot(new JsonObject(),ON);
                check(!now.on()&&now.reason().equals("the graphics driver hangs: vkCreateDevice has not come back")&&marker.left()!=null,"a hang while the device is made: "+now);
                slow.waiting(null);
                check(slow.snapshot(new JsonObject(),ON).reason().contains("awaiting"),"and its end");
                return super.device(window);
            }
        });
        check(o.device()==null&&slow.snapshot(new JsonObject(),ON).reason().startsWith("OpenGL is used: ")&&entry(slow).get("lastCallThatHung").getAsString().startsWith("vkCreateDevice"),"remembered with OpenGL");
        // No window at all is the game's own error; it must not look like a crash of Vulkan next time.
        try{
            new VkGame().start(()->facts(marker,null),()->"no GPU",marker,new Fake("nothing opens"));
            throw new AssertionError("vkgame: the game's own error is swallowed");
        }catch(IllegalStateException e){
            check(e.getMessage().equals("no window at all")&&marker.left()==null,"no window at all: "+e);
        }
        // Without a marker a crash would go unnoticed.
        var nowhere=VkGame.marker(dir.resolve("missing"));
        host=new Fake("works");
        check(new VkGame().start(()->facts(nowhere,null),()->null,nowhere,host).device()==null&&host.log.equals(List.of("opengl")),"no marker, no Vulkan");
    }

    /**
     * The very first Vulkan calls hang (injected where VkNative names each one): told by name before the game goes on, with the marker still
     * there while the window for OpenGL is made, because that could hang as well.
     */
    private static void hangs(WindowPlan.Marker marker){
        for(String call:List.of("loading the Vulkan library","vkCreateInstance")){
            var g=new VkGame();
            var back=new java.util.concurrent.CountDownLatch(1);
            List<String> told=Collections.synchronizedList(new ArrayList<>());
            String says=call+" has not come back for 50 ms";
            var probe=new VkProbe(50,what->{
                g.waiting(what);
                if(what!=null)check(g.snapshot(new JsonObject(),ON).reason().equals("the graphics driver hangs: "+says)&&marker.left()!=null,"reported while it hangs: "+what);
                told.add(String.valueOf(what));
            });
            var host=new Fake("works"){
                @Override public long window(boolean vulkan){
                    check(!vulkan&&told.equals(List.of(says))&&marker.left()!=null,"told before the window for OpenGL, with the marker: "+told);
                    return super.window(vulkan);
                }
            };
            VkProbe.pretend=step->{
                if(step.equals(call))try{back.await(30,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException e){throw new IllegalStateException(e);}
            };
            try{
                var o=g.start(()->facts(marker,null),()->VkGame.gpus(probe,()->{
                    probe.step("loading the Vulkan library");
                    probe.step("vkCreateInstance");
                    return VkProbeCheck.result(vesper.engine.vulkan.ProbeResult.OK,List.of());
                }),marker,host);
                check(o.device()==null&&host.log.equals(List.of("opengl"))&&marker.left()==null,"a driver that hangs at once: "+host.log);
                String reason="OpenGL is used: the graphics driver hangs: "+says;
                check(g.snapshot(new JsonObject(),ON).reason().equals(reason)&&entry(g).get("lastCallThatHung").getAsString().equals(says),"named while the game runs with OpenGL");
                back.countDown();
                for(long end=System.nanoTime()+30_000_000_000L;told.size()<2&&System.nanoTime()<end;)java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                check(told.equals(List.of(says,"null"))&&g.snapshot(new JsonObject(),ON).reason().equals(reason),"it came back later, which changes nothing: "+told);
            }finally{
                back.countDown();
                VkProbe.pretend=step->{};
            }
        }
    }

    /**
     * The same with what the game itself uses, not with a listener of this check: VkGame.askDriver, which has to have the report written while
     * the first call hangs and again when it comes back. The driver is not touched. VkGameHost needs the game's classes and cannot be loaded
     * here, so its compiled class is searched for the names: it asks the driver through askDriver only, and gives the device the same listener.
     */
    private static void wiring() throws IOException{
        var back=new java.util.concurrent.CountDownLatch(1);
        List<String> written=Collections.synchronizedList(new ArrayList<>());
        String says="loading the Vulkan library has not come back for 3000 ms", hangs="the graphics driver hangs: "+says;
        VkProbe.pretend=step->{
            try{back.await(30,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException e){throw new IllegalStateException(e);}
            throw new IllegalStateException("not a real driver");
        };
        try{
            var again=EngineReport.class.getDeclaredField("again");
            again.setAccessible(true);
            Object before=again.get(null);
            again.set(null,(Runnable)()->written.add(VkGame.LIVE.snapshot(new JsonObject(),ON).reason()));
            try{
                check(hangs.equals(VkGame.askDriver()),"what the game asks the driver with does not notice a hang");
                check(written.equals(List.of(hangs)),"no report was written while the driver hangs: "+written);
                back.countDown();
                for(long end=System.nanoTime()+30_000_000_000L;written.size()<2&&System.nanoTime()<end;)java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                check(written.size()==2&&written.getLast().startsWith("awaiting"),"nor when it came back: "+written);
            }finally{
                again.set(null,before);
            }
        }catch(ReflectiveOperationException e){
            throw new AssertionError("vkgame: "+e,e);
        }finally{
            back.countDown();
            VkProbe.pretend=step->{};
        }
        String host;
        try(InputStream in=VkGameCheck.class.getResourceAsStream("VkGameHost.class")){
            check(in!=null,"VkGameHost.class");
            host=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.ISO_8859_1);
        }
        for(String name:List.of("askDriver","hanging"))check(host.contains(constant(name)),"VkGameHost does not use VkGame."+name+": a hang would not be reported");
        for(String name:List.of("vesper/engine/VkProbe","vesper/engine/vulkan/VkNative"))check(!host.contains(constant(name)),"VkGameHost asks the driver past VkGame.askDriver: "+name);
    }
    /** A name as a class file stores it: a tag, its length, the letters. */
    private static String constant(String name){return "\1\0"+(char)name.length()+name;}

    /** The window hook never runs: the report must not wait for it for ever, but say why. */
    private static void unhooked(Path dir){
        // Which hooks are in a class is HookCheck's part: it needs a library this check does not have.
        var taken=new VkGame();
        taken.windowLoaded();
        String why=taken.snapshot(new JsonObject(),ON).reason();
        check(why.startsWith("OpenGL is used: ")&&why.contains("not in the game's window")&&entry(taken).getAsJsonArray("reasonsForOpenGl").size()==1&&!entry(taken).get("decided").getAsBoolean(),
                "a taken window hook is named as soon as the window's class is there: "+why);
        check(taken.past("later")&&taken.snapshot(new JsonObject(),ON).reason().equals(why),"and stays the reason");

        var never=new VkGame();
        check(never.past("when the game ended"),"no mixin of the window at all");
        why=never.snapshot(new JsonObject(),ON).reason();
        check(why.contains("never put into the game")&&why.endsWith("when the game ended"),"that is said: "+why);

        var decided=new VkGame();
        decided.start(()->facts(VkGame.marker(dir),"Sodium"),()->null,VkGame.marker(dir),new Fake("works"));
        String reason=decided.snapshot(new JsonObject(),ON).reason();
        check(!decided.past("later")&&decided.snapshot(new JsonObject(),ON).reason().equals(reason),"a decision is not touched");
    }

    private static VkGame started(WindowPlan.Marker marker){
        var g=new VkGame();
        var o=g.start(()->facts(marker,null),()->null,marker,new Fake("works"));
        check("device".equals(o.device())&&o.window()==1&&marker.left()!=null,"Vulkan, and the marker stays while the game runs");
        g.device("a GPU");
        return g;
    }
    private static void ends(Path dir) throws IOException{
        var marker=VkGame.marker(dir);
        var g=started(marker);
        check(g.snapshot(new JsonObject(),ON).reason().equals("no frame was shown yet"),"a window is not yet a game");
        check(!g.frame(false)&&g.frame(true)&&!g.frame(true),"the first picture is announced once");
        check(g.snapshot(new JsonObject(),ON).equals(ON)&&entry(g).get("frames").getAsLong()==3&&entry(g).get("framesShown").getAsLong()==2
                &&entry(g).get("device").getAsString().equals("a GPU"),"engaged with frames");
        check(!g.late(Set.of())&&g.late(Set.of("file/a.zip"))&&!g.late(Set.of("file/a.zip"))&&g.late(Set.of("file/a.zip","server"))
                &&entry(g).getAsJsonArray("packsWithShadersSwitchedOnLater").size()==2,"packs that come later, each told once");
        check(entry(g).getAsJsonArray("postEffectsLeftOut").isEmpty()&&g.skipped("a:b","why")&&!g.skipped("a:b","another reason")
                &&entry(g).getAsJsonArray("postEffectsLeftOut").toString().equals("[\"a:b: why\"]"),"post effects left out, each once with its name and reason");
        g.waiting("vkSomething has not come back");
        check(g.snapshot(new JsonObject(),ON).reason().equals("the graphics driver hangs: vkSomething has not come back")&&marker.left()!=null,"a driver call that hangs is reported while it does");
        g.waiting(null);
        check(g.snapshot(new JsonObject(),ON).equals(ON)&&entry(g).get("lastCallThatHung").getAsString().startsWith("vkSomething"),"and remembered when it comes back");

        // A lost device: told in words the message box takes, the marker stays, and the next start uses OpenGL.
        Throwable cause=new RuntimeException("Rendering",new IllegalStateException(lost()));
        for(boolean world:new boolean[]{false,true}){
            String text=g.crashed(cause,world);
            // Nothing proves that the world was saved, so it is not said; without a world nothing is said about one.
            check(text!=null&&!text.matches("(?s).*[\"'`].*")&&text.contains("OpenGL")&&text.contains("It is not known whether")==world
                    &&text.contains("world")==world&&!text.contains("was saved")&&!text.contains("autosave"),"what the player is told, world "+world+": "+text);
        }
        check(g.snapshot(new JsonObject(),ON).reason().startsWith("the Vulkan device was lost: "),"a loss is reported");
        check(marker.left()!=null,"the marker stays after a loss");
        var next=new VkGame();
        var host=new Fake("works");
        var o=next.start(()->facts(marker,null),()->{throw new AssertionError("the driver was asked");},marker,host);
        check(o.device()==null&&host.log.equals(List.of("opengl"))&&marker.left()!=null&&next.snapshot(new JsonObject(),ON).reason().contains(VkGame.MARKER),"OpenGL next time, and the time after that");
        next.ended(marker);
        check(marker.left()!=null,"a good end with OpenGL says nothing about Vulkan");
        check(next.crashed(cause,true)==null,"with OpenGL no message of ours");
        VkGame.switched("off",dir);
        VkGame.switched("auto",dir);
        check(marker.left()!=null,"switched off");
        VkGame.switched("on",dir);
        check(marker.left()==null,"switched on again: Vulkan is tried again");

        // Any other crash: the game's own report is enough, but Vulkan may have been the reason.
        g=started(marker);
        g.frame(true);
        check(g.crashed(new NullPointerException("x"),true)==null&&g.snapshot(new JsonObject(),ON).reason().contains("NullPointerException")&&marker.left()!=null,"another crash");
        marker.end();

        g=started(marker);
        g.frame(true);
        g.ended(marker);
        check(marker.left()==null&&entry(g).get("closedProperly").getAsBoolean()&&g.snapshot(new JsonObject(),ON).equals(ON),"a proper end");
    }
    private static Throwable lost(){
        // Its constructors are for the renderer only.
        try{
            for(var c:VkLost.class.getDeclaredConstructors()){
                c.setAccessible(true);
                Object[] args=Arrays.stream(c.getParameterTypes()).map(t->t==String.class?"VK_ERROR_DEVICE_LOST":t==boolean.class?(Object)false:t==int.class?(Object)(-4):null).toArray();
                return (Throwable)c.newInstance(args);
            }
            throw new AssertionError("vkgame: VkLost has no constructor");
        }catch(ReflectiveOperationException e){
            throw new AssertionError("vkgame: "+e,e);
        }
    }

}
