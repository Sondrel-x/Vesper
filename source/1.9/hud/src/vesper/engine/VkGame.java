package vesper.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import vesper.engine.vulkan.ProbeResult;
import vesper.engine.vulkan.VkLost;
import vesper.engine.vulkan.VkNative;
import vesper.engine.vulkan.WindowPlan;

/**
 * vkgame: the game itself on Vesper's Vulkan device, without OpenGL (VULKAN-BACKEND.md, "Falling back"). Off by default and
 * experimental. The one switch for all of it: while it is off none of its mixins is applied.
 *
 * This class decides and keeps the record, and loads without the game's classes (VkGameCheck). VkGameHost has the parts that
 * touch the window and the game. Whatever is not certain before the window opens means OpenGL, with the reason in
 * vesper-engine.json.
 */
public final class VkGame{
    static void filterShaders(Set<String> found,boolean supportedSodium){
        found.remove("vanilla");
        if(supportedSodium)found.remove(VkSodium.MOD);
    }
    public static final String ID="vkgame", MARKER="vesper-vulkan-running";
    static final String PACKAGE="vesper.engine.mixin.vkgame.";
    /**
     * Mods next to which no hook is applied at all. The first group draws the game or its terrain itself. The second was never
     * looked into, so whether it calls OpenGL is not known. Sodium: unless VkSodium says otherwise, which it does in no released build.
     */
    static final Set<String> CONFLICTS=Set.of("sodium","vulkanmod","iris","nvidium","canvas","optifabric",
            "essential","essential-container","polydium","hotwire");
    /**
     * Mods that the search for OpenGL calls leaves out: the loader, and the two jars Vesper's engine comes in (build-hud.sh,
     * build-engine.sh). Its OpenGL parts are asked for by name instead; HookCheck keeps their list complete.
     */
    static final Set<String> NOT_SCANNED=Set.of("fabricloader","vesperhud","vesper_engine");
    /** Vesper's own modules that draw with OpenGL, read from it, or make a second Vulkan device. */
    static final List<String> NEED_OPENGL=List.of(VesperTerrainPlan.ID,VesperHizCull.ID,VkTerrain.ID,VkDevice.ID,VkGpu.ID,BackendPlan.BRIDGE);

    /** A handler of ours, and the method of the game that has to call it. */
    record Hook(String mixin,String method,String handler){}
    /** The one that decides everything: without it start() is never called. */
    static final Hook WINDOW=new Hook("WindowMixin","<init>","vesperWindow");
    static final List<Hook> HOOKS=List.of(
        WINDOW,
        new Hook("WindowMixin","method_4497","vesperVsync"),
        new Hook("DeviceMixin","initRenderer","vesperDevice"),
        new Hook("DeviceMixin","flipFrame","vesperFlip"),
        new Hook("DeviceMixin","flipFrame","vesperSwap"),
        new Hook("ShaderMixin","method_62942","vesperPacks"),
        new Hook("ShaderMixin","method_62941","vesperEffect"),
        new Hook("ClientMixin","close","vesperClosed"),
        new Hook("ClientMixin","method_54580","vesperCrash"),
        new Hook("ClientMixin","method_1565","vesperCrashed"));

    static final VkGame LIVE=new VkGame(VkSodium.here());

    /** Next to Sodium the places in VkSodiumHooks have to be changed as well. */
    private final boolean sodium;
    private final Set<VkSodiumHooks.Place> changed=ConcurrentHashMap.newKeySet();
    VkGame(){this(false);}
    VkGame(boolean sodium){this.sodium=sodium;}

    private final Set<Hook> landed=ConcurrentHashMap.newKeySet();
    private volatile boolean decided, drawing, ended;
    private volatile List<String> reasons=List.of();
    private volatile String device="", lost, trouble, waiting, slow;
    /** Written by the render thread only. */
    private volatile long frames, shown;
    private final Set<String> latePacks=ConcurrentHashMap.newKeySet();
    /** The post effects left out, each with the first reason. */
    private final Map<String,String> effects=new ConcurrentHashMap<>();

    // ---------------------------------------------------------------- hooks

    /** After a mixin was applied: which of its handlers the game really calls. Another mod may have taken the place. */
    void applied(String mixin,ClassNode target){
        if(!mixin.startsWith(PACKAGE)||target==null)return;
        String name=mixin.substring(PACKAGE.length());
        for(Hook h:HOOKS)if(h.mixin().equals(name)&&calls(target,h))landed.add(h);
        if(sodium)changed.addAll(VkSodiumHooks.edit(name,target));   // before windowLoaded(): one of the places is the window's
        if(name.equals(WINDOW.mixin()))windowLoaded();
    }
    /** Sodium takes the call that makes the window. Then the same is done inside of what Sodium put there. */
    private boolean there(Hook h){return landed.contains(h)||h==WINDOW&&changed.contains(VkSodiumHooks.Place.WINDOW);}
    /** The window's class is as it will be. Without the hook that decides, the decision is OpenGL already. */
    void windowLoaded(){
        if(!there(WINDOW)&&!decided)
            reasons=List.of("vkgame's window hook is not in the game's window: another mod has taken its place, or the game is another version");
    }
    /**
     * The game is past the place where the window hook decides. If it did not, nothing will any more: the report then gives the
     * reason instead of waiting. True if it did not.
     */
    boolean past(String when){
        if(decided)return false;
        if(reasons.isEmpty())reasons=List.of("vkgame's window hook "+(there(WINDOW)?"is there but had not been called ":"was never put into the game and had not been called ")+when);
        return true;
    }
    static boolean calls(ClassNode target,Hook h){
        for(MethodNode m:target.methods){
            if(!m.name.equals(h.method())||m.instructions==null)continue;
            for(AbstractInsnNode i:m.instructions)
                if(i instanceof MethodInsnNode c&&c.owner.equals(target.name)&&(c.name.equals(h.handler())||c.name.endsWith("$"+h.handler())))return true;
        }
        return false;
    }
    /** Null when the game calls every hook. */
    String missingHooks(){
        List<String> out=new ArrayList<>();
        for(Hook h:HOOKS)if(!there(h))out.add(h.mixin()+"."+h.handler());
        if(sodium)for(var p:VkSodiumHooks.Place.values())if(!changed.contains(p))out.add("Sodium's "+p.name().toLowerCase(java.util.Locale.ROOT));
        return out.isEmpty()?null:String.join(", ",out);
    }

    // ---------------------------------------------------------------- the window

    /**
     * Decides, and opens the one window. gather: everything but the GPU. gpu: asks the driver, only when nothing else is in the
     * way and the marker is written, because that is already the first thing a broken driver can crash on.
     */
    <D> WindowPlan.Opened<D> start(Supplier<WindowPlan.Facts> gather,Supplier<String> gpu,WindowPlan.Marker marker,WindowPlan.Host<D> host){
        List<String> no;
        try{
            no=WindowPlan.refusals(gather.get());
        }catch(RuntimeException|LinkageError e){
            no=List.of("the checks before the window failed: "+e);
        }
        boolean written=false;
        if(no.isEmpty()){
            String why=marker.begin();
            written=why==null;
            if(why==null)try{
                why=gpu.get();
            }catch(RuntimeException|LinkageError e){
                why="the driver could not be asked for its GPUs: "+e;
            }
            if(why!=null)no=List.of(why);
        }
        WindowPlan.Opened<D> o=null;
        try{
            o=WindowPlan.open(no.isEmpty()?null:no.getFirst(),host);
        }finally{
            // Only a marker of this start: one that was left over stays until the player asks for Vulkan again.
            if(written&&(o==null||o.device()==null))marker.end();
        }
        drawing=o.device()!=null;
        reasons=drawing?List.of():no.isEmpty()?List.of(o.reason()):List.copyOf(no);
        decided=true;
        System.out.println("Vesper engine: vkgame "+(drawing?"the window is made for Vulkan":"the game uses OpenGL: "+String.join("; ",reasons)));
        return o;
    }
    /** Why no GPU can be used, null = there is one. A driver that hangs here costs the probe's time limit; then the window is made for OpenGL. */
    static String gpus(VkProbe probe,Supplier<ProbeResult> ask){
        probe.run(ask);
        if(probe.hung!=null)return "the graphics driver hangs: "+probe.hung;
        return probe.result==null&&probe.failure!=null?probe.failure:WindowPlan.gpu(probe.result);
    }
    /** gpus() with the real driver, for VkGameHost. The first Vulkan calls of the process, so who hears of a hang is there before them. */
    static String askDriver(){
        VkProbe probe=new VkProbe(3000,VkGame::hanging);
        return gpus(probe,()->VkNative.probe(VkNative.defaultLibraries(),probe::step));
    }
    /**
     * Hears of a hang from the first Vulkan call on: asking for the GPUs (above), and all of the device (VkGameHost). On any thread; null = it
     * has come back. The report is written at once, because nothing may come after it.
     */
    static void hanging(String what){
        LIVE.waiting(what);
        System.err.println("Vesper engine: vkgame: "+(what==null?"the graphics driver has come back":what));
        EngineReport.refresh();
    }
    void device(String what){device=what;}

    /** The game runs on Vulkan. False as long as nothing is decided, and always without the module. */
    public static boolean drawing(){return LIVE.drawing;}
    /** The game has its window, whichever it is. */
    static boolean decided(){return LIVE.decided;}
    /** Vulkan has put a frame of the game on the screen. */
    static boolean presents(){return LIVE.drawing&&LIVE.shown>0;}

    /** picture: false when there was nothing new to show. True for the first picture. */
    boolean frame(boolean picture){
        frames++;
        if(picture)shown++;
        return picture&&shown==1;
    }

    /**
     * A driver call that does not come back, null when it did. The game stands still in it; if the player ends the process, the marker
     * is still there and the next start uses OpenGL. This may also come while the window is being made, before anything is decided.
     */
    void waiting(String call){
        waiting=call;
        if(call!=null)slow=call;
    }

    // ---------------------------------------------------------------- later

    /** Packs with shaders that came after the window. True if one is new. */
    boolean late(Set<String> packs){return latePacks.addAll(packs);}
    /** True the first time an effect is left out. */
    boolean skipped(String effect,String why){return effects.putIfAbsent(effect,why)==null;}

    /**
     * The game ended with this. Null = Vulkan had nothing to do with it, else what the player is told. world: one of this computer was
     * open. Nothing in the game proves that it was saved (VkGameHost.crashed), so that is never said.
     */
    String crashed(Throwable cause,boolean world){
        if(!drawing)return null;
        VkLost v=VkLost.in(cause);
        if(v==null){
            trouble="the game crashed on Vulkan: "+cause;
            return null;
        }
        lost=v.getMessage()!=null?v.getMessage():v.toString();
        // Plain words without quotes: the message box refuses them.
        return "The graphics device stopped working, so Minecraft has to close.\n\n"
                +(world?"It is not known whether your latest changes to the world were saved. Please check the world after the next start.\n":"")
                +"The next start uses OpenGL. To try Vulkan again, switch vkgame off and on in the Vesper settings.";
    }
    /** The game has closed everything in the normal way. */
    void ended(WindowPlan.Marker marker){
        if(!drawing)return;
        ended=true;
        marker.end();
    }

    static WindowPlan.Marker marker(Path gameDir){return new WindowPlan.Marker(gameDir.resolve(MARKER));}
    /** The player has set the switch to `value`: "on" also means to try again after a start that ended badly. Not while Vulkan runs. */
    public static void switched(String value,Path gameDir){
        if("on".equals(value)&&!drawing())marker(gameDir).end();
    }

    /** Shows the player a message and waits; replaced in checks. */
    static Consumer<String> tell=text->{
        try{
            Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs").getMethod("tinyfd_messageBox",CharSequence.class,CharSequence.class,CharSequence.class,CharSequence.class,boolean.class)
                    .invoke(null,"Minecraft",text,"ok","error",false);
        }catch(ReflectiveOperationException|LinkageError e){
            System.err.println("Vesper engine: vkgame cannot show a message: "+e);
        }
    };

    // ---------------------------------------------------------------- report

    static Modules.State report(JsonObject entry,Modules.State state){return LIVE.snapshot(entry,state);}

    /** What keeps "on" from being true, or null. */
    private String problem(){
        if(lost!=null)return "the Vulkan device was lost: "+lost;
        if(trouble!=null)return trouble;
        // Once OpenGL is chosen the game does not wait for that call any more; the reason below names it.
        if(waiting!=null&&(drawing||!decided))return "the graphics driver hangs: "+waiting;
        if(!drawing)return reasons.isEmpty()?"awaiting the game's window":"OpenGL is used: "+reasons.getFirst();
        return shown==0?"no frame was shown yet":null;
    }
    /** Engaged only when the game's own frames were shown with Vulkan and nothing went wrong up to now. */
    Modules.State snapshot(JsonObject e,Modules.State state){
        e.addProperty("decided",decided);
        e.addProperty("drawsTheGame",drawing);
        e.add("reasonsForOpenGl",list(reasons));
        if(drawing){
            e.addProperty("device",device);
            e.addProperty("frames",frames);
            e.addProperty("framesShown",shown);
            // Their shaders are not used: Vulkan has Vesper's version of the game's own.
            e.add("packsWithShadersSwitchedOnLater",list(latePacks));
            e.add("postEffectsLeftOut",list(effects.entrySet().stream().map(x->x.getKey()+": "+x.getValue()).sorted().toList()));
            e.addProperty("closedProperly",ended);
        }
        // Also with OpenGL: the call may have been one of those that make the device.
        if(slow!=null)e.addProperty("lastCallThatHung",slow);
        String p=problem();
        return !state.on()||p==null?state:new Modules.State(false,p);
    }
    private static JsonArray list(java.util.Collection<String> all){
        JsonArray out=new JsonArray();
        (all instanceof Set<String>?new TreeSet<>(all):all).forEach(out::add);
        return out;
    }
}
