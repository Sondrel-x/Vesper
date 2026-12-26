package vesper.engine;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.util.function.Function;
import vesper.engine.bridge.SodiumBridge;
import vesper.engine.bridge.TerrainBridge;
import vesper.engine.bridge.TerrainContract;
import vesper.engine.bridge.TerrainHandover;
import vesper.engine.vulkan.GlfwHost;
import vesper.engine.vulkan.OutputMode;
import vesper.engine.vulkan.PresentState;
import vesper.engine.vulkan.RecoveringPresenter;
import vesper.engine.vulkan.TerrainFeed;
import vesper.engine.vulkan.TerrainScene;
import vesper.engine.vulkan.TestWindowHost;
import vesper.engine.vulkan.VkPresenter;

/**
 * vkterrain (M16 Vulkan V2): draws the game's terrain with a native Vulkan graphics pipeline into a separate test
 * window. The game's GL window stays the real output; nothing here changes what it draws, except with
 * vesper.vkterrain.replace (below). Off by default, test only.
 *
 * Lifecycle: the vkdevice machinery (VkDevice: GLFW test window without a client API, presenter thread, exit handling
 * with surface revoke) with VkPresenter hosting a TerrainScene, which adds a depth buffer, the terrain pipelines, the
 * block atlas and per-region vkCmdDrawIndexedIndirect draws (TerrainScene, TerrainPlan).
 *
 * Inputs (render thread, through TerrainFeed):
 *   meshes   the terrain contract (terraincontract module, TerrainBridge, M15.1) is the producer: while this module's
 *            presenter runs, SINK is registered as the bridge's MeshSink, which forwards every SOLID/CUTOUT/TRANSLUCENT
 *            section mesh it publishes (meshUploaded), every mesh that leaves it (meshDropped), translucent re-sorts
 *            (meshResorted) and each frame's per-layer visible sections in draw order (sectionsVisible, or
 *            sectionsRepeated when the lists did not change: only the camera is new then, nothing is copied).
 *            terraincontract is standalone-only; with Sodium the sodiumbridge module feeds the same sink instead. With
 *            neither on, the scene clears and the report says "awaiting terrain meshes" with the reason.
 *   camera   the game's culling frustum (WorldRenderer.updateCamera) and the camera position (renderBlockLayers), via
 *            this module's own mixins (VkTerrainGame).
 *   atlas    the block atlas, read back from GL with its mip chain at the first swapBuffers it exists, again when its GL
 *            texture changes (resource reload). Its animated parts are read again after the game has drawn new animation
 *            frames into it. Both are synchronous GL reads on the render thread; their cost has not been measured (test
 *            path only).
 *
 * vkterrain is a consumer only: it never owns the game's terrain submission (TerrainContract.Submitters).
 *
 * Shutdown: when the presenter ends for any reason (window closed, failure, game exit) or this module faults, the sink
 * is unregistered and the feed is closed, which releases everything queued; no producer call queues anything after.
 *
 * Lost device or surface: the presenter starts a new session with an empty scene (RecoveringPresenter). Nothing keeps a
 * second copy of the meshes, so once that scene is up the render thread empties the feed, reads the atlas again and has
 * the game rebuild its chunks (WorldRenderer.reload), which publishes every mesh again. Scene counters start over.
 *
 * Output: vesper.vkterrain.output = window (default, the test window) | inset | full | frame. inset and full show the picture in the
 * game's own window: SharedPresenter draws into images shared with OpenGL and GlShare copies the newest one over the
 * finished OpenGL frame right before the buffer swap (VkTerrainOutput). Windows only; when the driver or GPU cannot share
 * images, or anything fails later, the copy stops and the game's own frame is what stays on screen.
 *
 * Output frame (experimental): terrain inside the game's own frame. Every game frame, once its visible sections are
 * published (inside WorldRenderer.renderBlockLayers or, with Sodium, before its first layer; the sky is drawn, terrain and
 * entities are not), the render thread asks for a Vulkan frame with this frame's own projection and view, waits for it at
 * most vesper.vkterrain.waitMs (50), and draws it with depth into the game's framebuffer. OpenGL then sorts everything it
 * draws later against it. The game still draws its own terrain and all water. A late frame is simply left out. Light, fog and
 * the texture filtering setting are the game's own for that frame (VkTerrainGame.light, filter); every other output
 * approximates light, has no fog and uses the plain filter.
 *
 * vesper.vkterrain.replace=true (default false, only with output=frame): the game's own solid and cutout draw is skipped,
 * but only in a frame whose finished and complete picture has just been drawn in its place (TerrainHandover, drawTaken).
 * In every other frame the game draws its terrain and the Vulkan picture stays out of it.
 *
 * Properties: vesper.vkterrain.vertexMb (256), sortedMb (32), queueMb (64), cull (back | none), multiDraw (true); the
 * window/device options are vkdevice's (vesper.vkdevice.presentMode, validation, maxFps, gpu, closeTimeoutMs).
 *
 * Engaged only when the window hook ran, frames were presented, the scene started, meshes, a visible-section list and
 * the atlas arrived, and terrain was really drawn (vkDrawCalls > 0) with no failure.
 */
public final class VkTerrain{
    private VkTerrain(){}
    public static final String ID="vkterrain";
    static final String WINDOW_MIXIN="vesper.engine.mixin.vkterrain.WindowMixin";
    static final String FRAME_MIXIN="vesper.engine.mixin.vkterrain.FrameMixin";
    static final String CAMERA_MIXIN="vesper.engine.mixin.vkterrain.CameraMixin";
    static final String DRAW_MIXIN="vesper.engine.mixin.vkterrain.DrawMixin";
    static final String ANIMATION_MIXIN="vesper.engine.mixin.vkterrain.AnimationMixin";
    static final int WIDTH=854, HEIGHT=480;
    static final String TITLE="Vesper engine Vulkan terrain test window (vkterrain)";

    static final VkDevice DEVICE=new VkDevice(Long.getLong("vesper.vkdevice.closeTimeoutMs",3000L));
    static final TerrainFeed FEED=new TerrainFeed(mb("vesper.vkterrain.queueMb",64,8,1024));
    static volatile TerrainScene scene;
    static final OutputMode OUTPUT=OutputMode.of(System.getProperty("vesper.vkterrain.output"));
    /** Set once the game-window output has been opened (OUTPUT inset, full or frame). */
    static volatile VkTerrainOutput output;
    /** Output frame only, off by default: skip the game's solid and cutout draw in frames that have the Vulkan picture. */
    static final String REPLACE_KEY="vesper.vkterrain.replace";
    static final boolean REPLACE=replaces(OUTPUT,System.getProperty(REPLACE_KEY));
    static boolean replaces(OutputMode output,String value){return output==OutputMode.FRAME&&value!=null&&value.trim().equalsIgnoreCase("true");}
    static final TerrainHandover HANDOVER=new TerrainHandover();
    static final String VANILLA="vanilla", SODIUM="sodium";
    /** Replacing: frames in which no picture was offered, by reason. */
    static volatile long framesUnlisted, framesOldAtlas, framesOtherRenderer;
    static volatile String failure;
    static volatile String cameraStatus="no frustum yet", atlasStatus="not read";
    static volatile boolean frameHooked, cameraHooked;
    /** Set by a recovered session: its scene is empty and needs every mesh and the atlas again. */
    private static volatile boolean resupply;
    static volatile long resupplies;

    static long mb(String key,long dflt,long min,long max){return Math.max(min,Math.min(max,Long.getLong(key,dflt)))<<20;}

    static TerrainScene.Options sceneOptions(){
        return new TerrainScene.Options(mb("vesper.vkterrain.vertexMb",256,16,1024),mb("vesper.vkterrain.sortedMb",32,1,256),
                !"none".equalsIgnoreCase(System.getProperty("vesper.vkterrain.cull","back").trim()),
                !"false".equalsIgnoreCase(System.getProperty("vesper.vkterrain.multiDraw","true").trim()),OUTPUT==OutputMode.FRAME);
    }
    /** How long the render thread waits for one Vulkan frame (output frame). */
    static long waitNs(){return Math.max(1,Math.min(1000,Long.getLong("vesper.vkterrain.waitMs",50L)))*1_000_000L;}

    /** The module's frozen startup decision (its mixins are applied only then); the producer asks this before copying. */
    private static volatile Boolean enabled;
    public static boolean enabled(){
        Boolean e=enabled;
        if(e==null){
            try{
                Modules.State s=Modules.STARTUP.get(ID);
                e=s!=null&&s.on();
            }catch(RuntimeException|LinkageError x){
                e=false;
            }
            enabled=e;
        }
        return e&&failure==null&&!FEED.closed();
    }

    static void fault(String where,Throwable e){
        stopIngest();
        if(failure==null){
            failure="vkterrain "+where+" fault: "+e;
            System.err.println("Vesper engine: "+failure);
        }
    }

    /** No consumer any more: stop receiving meshes and release whatever is queued. Any thread; idempotent. */
    static void stopIngest(){
        PresentState state=DEVICE.state;
        if(state!=null)state.stop.set(true);
        TerrainBridge.unsink(SINK);
        FEED.close();
    }

    /** The bridge's mesh sink: forwards to the producer API below (which copies into the feed). */
    static final TerrainBridge.MeshSink SINK=new TerrainBridge.MeshSink(){
        @Override public void uploaded(long key,int layer,int stride,int positionOffset,int vertices,int indexCount,
                                       ByteBuffer vertexBytes,ByteBuffer sortedInts){
            meshUploaded(key,layer,stride,positionOffset,vertices,indexCount,vertexBytes,sortedInts);
        }
        @Override public void resorted(long key,int indexCount,ByteBuffer sortedInts){meshResorted(key,indexCount,sortedInts);}
        @Override public void dropped(long key,int layer){meshDropped(key,layer);}
        @Override public void visible(long serial,long[] solid,long[] cutout,long[] translucent){sectionsVisible(serial,solid,cutout,translucent);}
        @Override public boolean repeated(long serial){return sectionsRepeated(serial);}
        @Override public void fades(long serial,TerrainContract.Fades fades){sectionsFading(serial,fades);}
        @Override public void complete(long serial){if(enabled())FEED.complete(serial);}
        @Override public void producerStopped(String why){
            if(failure==null){
                failure="the mesh producer stopped: "+why;
                System.err.println("Vesper engine: vkterrain: "+failure);
            }
            stopIngest();
        }
    };

    // ---- mixin entry points (main/render thread); never throw into Minecraft ----
    public static void afterWindow(){
        if(OUTPUT.inGame()){DEVICE.hooked=true;return;}   // needs the game's OpenGL context: opened at the first frame
        try{DEVICE.start(new Window(new GlfwHost()),VkTerrain::presenter);}catch(RuntimeException|LinkageError e){fault("start",e);}
    }
    public static void frame(){
        frameHooked=true;
        HANDOVER.clear();
        if(OUTPUT.inGame()&&output==null&&failure==null){
            try{VkTerrainGame.openOutput(OUTPUT);}catch(RuntimeException|LinkageError e){refuseOutput(e);}
        }
        try{DEVICE.tick();}catch(RuntimeException|LinkageError e){fault("frame",e);}
        PresentState ps=DEVICE.state;
        // The presenter never started (window creation failed) or has ended: nothing will drain the feed.
        if(DEVICE.failure!=null||ps!=null&&ps.done){stopIngest();return;}
        if(failure!=null||ps==null)return;
        TerrainScene s=scene;
        if(resupply&&s!=null&&s.started&&ps.windowWidth>0&&ps.windowHeight>0){
            resupply=false;
            resupplies++;
            FEED.restart();
            try{VkTerrainGame.resupply();}catch(RuntimeException|LinkageError e){fault("resupply",e);return;}
        }
        readAtlas(()->{
            VkTerrainGame.atlas(FEED);
            if(OUTPUT!=OutputMode.FRAME)VkTerrainGame.animation(FEED);
        });
        VkTerrainOutput o=output;
        if(o!=null&&failure==null)try{o.show();}catch(RuntimeException|LinkageError e){fault("game-window output",e);}
    }

    /** Builds one presenter session for a scene. */
    interface SessionFor{RecoveringPresenter.Session create(PresentState state,TerrainScene scene);}
    static void startOutput(VkTerrainOutput o,SessionFor sessions){
        output=o;
        DEVICE.start(o,(window,host,state)->feeding(state,s->sessions.create(state,s)));
    }
    /** The game keeps its own picture; no test window opens instead, because that is not what was asked for. */
    static void refuseOutput(Throwable e){
        stopIngest();
        failure="output "+OUTPUT.id()+" is not possible here: "+(e.getMessage()!=null?e.getMessage():e.toString());
        System.err.println("Vesper engine: vkterrain: "+failure);
    }
    static void readAtlas(Runnable read){
        try{read.run();}catch(RuntimeException|LinkageError|OutOfMemoryError e){atlasStatus="readback failed: "+e;fault("atlas",e);}
    }
    public static void atlasReloaded(){VkTerrainGame.invalidateAtlas();}
    /** SpriteAtlasTexture.uploadAnimations RETURN, any atlas. */
    public static void atlasAnimated(Object atlas){
        if(failure!=null)return;
        try{VkTerrainGame.animated(atlas);}catch(RuntimeException|LinkageError e){fault("atlas animation",e);}
    }
    public static void close(){
        try{DEVICE.stop();}catch(RuntimeException|LinkageError e){fault("close",e);}
        stopIngest();
    }
    /** WorldRenderer.updateCamera HEAD (the argument is the game's Frustum). */
    public static void frustum(Object frustum){
        if(failure!=null)return;
        try{VkTerrainGame.frustum(frustum);}catch(RuntimeException|LinkageError e){fault("frustum",e);}
    }
    /** WorldRenderer.renderBlockLayers HEAD: camera position. */
    public static void camera(double x,double y,double z){
        HANDOVER.clear();
        if(failure!=null)return;
        frameCamera=false;
        try{frameCamera=VkTerrainGame.camera(x,y,z);}catch(RuntimeException|LinkageError e){fault("camera",e);}
        SodiumBridge.armFrame();   // Sodium's lists for this frame go out after its camera
    }

    /** The feed's camera is the one the game is drawing this frame with, and no Vulkan frame has used it yet. */
    private static boolean frameCamera;
    /** Output frame: this frame's visible sections are published; draw them into the world (render thread). */
    private static void intoFrame(){
        VkTerrainOutput o=output;
        if(OUTPUT!=OutputMode.FRAME||o==null||failure!=null||!frameCamera)return;
        frameCamera=false;
        if(!REPLACE){draw(o,false);return;}
        // Replacing: the picture waits for the renderer's own draw and goes in only instead of it, never next to it.
        TerrainFeed.View v=FEED.latestView();
        String renderer=SodiumBridge.enabled()?SODIUM:TerrainBridge.holdsScreen(VANILLA)?VANILLA:null;
        if(renderer==null)framesOtherRenderer++;
        else if(v==null||!v.complete())framesUnlisted++;
        else if(!VkTerrainGame.atlasCurrent())framesOldAtlas++;
        else HANDOVER.offer(renderer,()->draw(o,true));
    }
    private static boolean draw(VkTerrainOutput o,boolean alone){
        if(failure!=null)return false;
        try{return VkTerrainGame.compose(o,alone);}
        catch(RuntimeException|LinkageError e){fault("terrain in the game's frame",e);return false;}
    }

    /**
     * For a renderer's hook, on the render thread, right before it draws these terrain layers (TerrainHandover bits) into
     * the game's main framebuffer: true = skip exactly this draw, the picture is in the frame. Anything but plain solid and
     * cutout into that framebuffer has to be passed as OTHER, or not at all if it is a separate draw. renderer: "vanilla" or
     * "sodium". Always false without vesper.vkterrain.replace=true. Never throws.
     */
    public static boolean drawTaken(String renderer,int layers){return REPLACE&&HANDOVER.taken(renderer,layers);}
    /** SectionRenderState.renderSection HEAD (the argument is the game's BlockRenderLayerGroup). */
    public static boolean vanillaDrawTaken(Object group){
        if(!REPLACE||SodiumBridge.enabled())return false;
        int layers;
        try{layers=VkTerrainGame.layers(group);}
        catch(RuntimeException|LinkageError e){fault("terrain draw hook",e);return false;}
        return drawTaken(VANILLA,layers);
    }

    /** The test window: vkdevice's GLFW host with this module's title and a larger default size. */
    static final class Window implements TestWindowHost{
        private final TestWindowHost host;
        Window(TestWindowHost host){this.host=host;}
        @Override public long create(int width,int height,String title){return host.create(WIDTH,HEIGHT,TITLE);}
        @Override public void destroy(long window){host.destroy(window);}
        @Override public boolean closeRequested(long window){return host.closeRequested(window);}
        @Override public void framebufferSize(long window,int[] w,int[] h){host.framebufferSize(window,w,h);}
        @Override public long function(String name){return host.function(name);}
    }

    static Runnable presenter(long window,TestWindowHost host,PresentState state){
        long extensions=host.function("glfwGetRequiredInstanceExtensions"), surface=host.function("glfwCreateWindowSurface");
        if(extensions==0||surface==0)return ()->{
            stopIngest();
            state.fail("GLFW library has no Vulkan surface functions");
            state.teardown="nothing created";
            state.done=true;
        };
        return feeding(state,s->new VkPresenter(window,extensions,surface,VkDevice.options(),state,s)::session);
    }

    /** Presenter sessions, each with a fresh scene, that the mesh producer feeds until the last one ends. */
    private static Runnable feeding(PresentState state,Function<TerrainScene,RecoveringPresenter.Session> sessions){
        Runnable presenter=RecoveringPresenter.live(state,attempt->{
            TerrainScene s=new TerrainScene(FEED,sceneOptions());
            resupply=false;
            scene=s;
            if(attempt>0)resupply=true;
            return sessions.apply(s);
        });
        // Meshes flow only while the presenter can consume them.
        TerrainBridge.sink(SINK);
        return ()->{
            try{presenter.run();}finally{stopIngest();}
        };
    }

    // Normally idle() drains the feed. A burst can fill it before the fences signal.
    static boolean deferMesh(){
        if(resupply)return true;
        PresentState ps=DEVICE.state;
        if(ps==null||ps.windowWidth>0&&ps.windowHeight>0||!FEED.full())return false;
        resupply=true;
        FEED.restart();
        return true;
    }

    // ---- producer API: terraincontract's section meshes (render thread) ----
    /**
     * One section layer's mesh, as the terrain contract publishes it: section key in vanilla's packed layout, layer
     * 0 solid / 1 cutout / 2 translucent, the vertex format's stride and float3 position offset, positions section-local,
     * vertices from vertexBytes.position(), native int sorted indices for translucent (else null). Copied; never kept.
     */
    public static void meshUploaded(long sectionKey,int layer,int stride,int positionOffset,int vertices,int indexCount,
                                    ByteBuffer vertexBytes,ByteBuffer sortedInts){
        if(!enabled())return;
        try{
            if(deferMesh())return;
            if(FEED.layout()==null){
                TerrainFeed.Layout l=VkTerrainGame.layout(stride,positionOffset);
                if(l!=null)FEED.layout(l);
            }
            FEED.upload(sectionKey,layer,stride,positionOffset,vertices,indexCount,vertexBytes,sortedInts);
        }catch(RuntimeException|LinkageError|OutOfMemoryError e){
            fault("mesh upload",e);
        }
    }
    /** A translucent section's re-sort outside an upload: its new native int indices (same count as its mesh). */
    public static void meshResorted(long sectionKey,int indexCount,ByteBuffer sortedInts){
        if(!enabled()||deferMesh())return;
        try{FEED.resort(sectionKey,indexCount,sortedInts);}catch(RuntimeException|LinkageError|OutOfMemoryError e){fault("mesh resort",e);}
    }
    /** The producer freed (or could not publish) a section layer's mesh. */
    public static void meshDropped(long sectionKey,int layer){
        if(!enabled()||deferMesh())return;
        try{FEED.drop(sectionKey,layer);}catch(RuntimeException|LinkageError|OutOfMemoryError e){fault("mesh drop",e);}
    }
    /** How far the sections of the frame published next (same serial) have faded in. */
    public static void sectionsFading(long serial,TerrainContract.Fades fades){
        if(!enabled())return;
        try{FEED.fades(serial,fades.sections(),fades.visibility(),fades.unknown());}
        catch(RuntimeException|LinkageError|OutOfMemoryError e){fault("section fades",e);}
    }
    /** One frame's visible sections per layer, in the producer's draw order (translucent: blend order; null = withheld). */
    public static void sectionsVisible(long serial,long[] solid,long[] cutout,long[] translucent){
        if(!enabled())return;
        try{
            if(!FEED.view(serial,solid,cutout,translucent))return;
        }catch(RuntimeException|LinkageError|OutOfMemoryError e){fault("visible sections",e);return;}
        intoFrame();
    }
    /** A frame with the previous frame's lists and a new camera. False = the lists must be sent again (none held yet). */
    public static boolean sectionsRepeated(long serial){
        if(!enabled())return false;
        try{
            if(!FEED.viewAgain(serial))return false;
        }catch(RuntimeException|LinkageError|OutOfMemoryError e){fault("repeated sections",e);return false;}
        intoFrame();
        return true;
    }

    // ---- report ----
    static Modules.State report(JsonObject entry,Modules.State state){
        entry.addProperty("output",OUTPUT.id());
        entry.addProperty("chunkFade",OUTPUT==OutputMode.FRAME?"the producer's value per section, fully visible without one":"off, sections appear at once");
        entry.addProperty("light",OUTPUT==OutputMode.FRAME?"the game's lightmap and fog":"approximated, no fog");
        VkTerrainOutput o=output;
        if(o!=null)o.json(entry);
        entry.add("replaceGameTerrain",replacing(REPLACE,HANDOVER));
        return shown(o,snapshot(entry,state,DEVICE,scene,FEED,failure));
    }
    static JsonObject replacing(boolean on,TerrainHandover h){
        JsonObject r=new JsonObject();
        r.addProperty("on",on);
        if(!on)return r;
        r.addProperty("framesReplaced",h.replaced);
        r.addProperty("drawsSkipped",h.drawsSkipped);
        r.addProperty("framesOriginal",h.original);
        r.addProperty("lastReasonOriginal",h.lastReason);
        // Offered, but the renderer never asked before drawing: its hook is missing (or it drew no solid or cutout terrain).
        r.addProperty("framesNeverAsked",h.neverAsked);
        // Not offered, so drawn by the game alone.
        r.addProperty("framesListIncomplete",framesUnlisted);
        r.addProperty("framesAtlasNotRead",framesOldAtlas);
        r.addProperty("framesOtherRenderer",framesOtherRenderer);
        return r;
    }
    /** With output in the game's window, terrain counts as drawn only once OpenGL has shown it there. */
    static Modules.State shown(VkTerrainOutput o,Modules.State state){
        return o!=null&&state.on()&&o.framesShown==0?new Modules.State(false,"nothing shown in the game's window yet"):state;
    }

    /** Counters (vesper-engine.json) and the engagement decision; see the class comment for what "engaged" means. */
    static Modules.State snapshot(JsonObject e,Modules.State st,VkDevice device,TerrainScene s,TerrainFeed feed,String fault){
        device.json(e);
        e.addProperty("frameHook",frameHooked);
        e.addProperty("cameraHook",cameraHooked);
        e.addProperty("camera",cameraStatus);
        e.addProperty("atlasReadback",atlasStatus);
        e.addProperty("resupplies",resupplies);
        JsonObject f=new JsonObject();
        boolean producer=TerrainBridge.enabled()||SodiumBridge.enabled();
        f.addProperty("source",SodiumBridge.enabled()?SodiumBridge.ID:TerrainBridge.ID);
        f.addProperty("producerOn",producer);
        f.addProperty("sinkRegistered",TerrainBridge.sink()==SINK);
        f.addProperty("closed",feed.closed());
        TerrainFeed.Layout l=feed.layout();
        f.addProperty("vertexLayout",l==null?"none":"stride "+l.stride()+", position "+l.position()+", color "+l.color()
                +", uv0 "+l.uv0()+", uv2 "+l.uv2());
        f.addProperty("uploads",feed.uploads.get());
        f.addProperty("uploadBytes",feed.uploadBytes.get());
        f.addProperty("drops",feed.drops.get());
        f.addProperty("resorts",feed.resorts.get());
        f.addProperty("refusedFormat",feed.refusedFormat.get());
        f.addProperty("refusedShape",feed.refusedShape.get());
        f.addProperty("refusedQueueFull",feed.refusedQueueFull.get());
        f.addProperty("refusedClosed",feed.refusedClosed.get());
        f.addProperty("visibleLists",feed.views.get());
        f.addProperty("visibleListsRepeated",feed.viewsRepeated.get());
        // Sections without a value are drawn fully visible: no values for the frame, values of another frame, unknown ones.
        f.addProperty("framesWithFades",feed.fadeFrames.get());
        f.addProperty("framesWithoutFades",feed.fadesMissing.get());
        f.addProperty("framesWithStaleFades",feed.fadesStale.get());
        f.addProperty("sectionFadesUnknown",feed.fadesUnknown.get());
        f.addProperty("cameras",feed.cameras.get());
        f.addProperty("atlasReadbacks",feed.atlases.get());
        f.addProperty("atlasAnimationReadbacks",feed.animations.get());
        f.addProperty("completeLists",feed.viewsComplete.get());
        f.addProperty("queuedBytes",feed.queuedBytes());
        e.add("feed",f);
        if(s!=null){
            e.addProperty("vkDrawCalls",s.drawCalls);
            e.addProperty("vkDrawCallsLastFrame",s.lastDrawCalls);
            e.addProperty("vkFrameMs",s.frameMsAverage());
            e.addProperty("vkFrameMsMax",s.frameNsMax/1e6);
            e.addProperty("vkFrameIntervalMs",s.intervalMsAverage());
            e.addProperty("regionsDrawn",s.regionsDrawn);
            e.addProperty("regionsDrawnLastFrame",s.lastRegions);
            e.addProperty("regionsCulled",s.regionsCulled);
            e.addProperty("regionsCulledLastFrame",s.lastCulled);
            e.addProperty("sectionsDrawn",s.sectionsDrawn);
            e.addProperty("sectionsLastFrame",s.lastSections);
            e.addProperty("sectionsFaded",s.sectionsFaded);
            e.addProperty("sectionsFadingLastFrame",s.lastFading);
            e.addProperty("missingSections",s.missingSections);
            e.addProperty("missingLastFrame",s.lastMissing);
            e.addProperty("framesDrawn",s.framesDrawn);
            e.addProperty("framesEmpty",s.framesEmpty);
            e.addProperty("multiDrawIndirect",s.multiDrawIndirect);
            e.addProperty("depthFormat",s.depthFormatName);
            e.addProperty("vertexMemory",s.memoryKind);
            e.addProperty("slots",s.slots);
            e.addProperty("uploadsApplied",s.uploadsApplied);
            e.addProperty("uploadsNoSlot",s.uploadsNoSlot);
            e.addProperty("uploadsRefusedIndices",s.uploadsRefusedIndices);
            e.addProperty("dropsApplied",s.dropsApplied);
            e.addProperty("resortsApplied",s.resortsApplied);
            e.addProperty("vertexBytesUsed",s.vertexBytesUsed);
            e.addProperty("vertexBytesPeak",s.vertexBytesPeak);
            e.addProperty("vertexBytesCapacity",s.vertexBytesCapacity);
            e.addProperty("atlas",s.atlasWidth+"x"+s.atlasHeight+", "+s.atlasLevels+" level(s)");
            e.addProperty("atlasUploads",s.atlasUploads);
            e.addProperty("atlasBytes",s.atlasBytes);
            e.addProperty("atlasAnimationUploads",s.animationUploads);
            e.addProperty("framesWhole",s.framesWhole);
            e.addProperty("lightmapUploads",s.lightUploads);
            if(s.failure!=null)e.addProperty("sceneTeardown",s.failure);
        }else{
            e.addProperty("vkDrawCalls",0);
            e.addProperty("vkFrameMs",0);
            e.addProperty("regionsDrawn",0);
        }
        if(fault!=null)e.addProperty("failure",fault);
        if(!st.on())return st;
        if(!device.hooked)return new Modules.State(false,"awaiting window creation hook ("+WINDOW_MIXIN+")");
        if(fault!=null)return new Modules.State(false,fault);
        if(device.failure!=null)return new Modules.State(false,device.failure);
        PresentState ps=device.state;
        if(ps==null)return new Modules.State(false,"presenter not started");
        if(ps.failure!=null)return new Modules.State(false,ps.failure);
        if(PresentState.RECOVERING.equals(ps.status))return new Modules.State(false,"recovering: "+ps.lastLoss);
        if(ps.framesPresented.get()==0)return new Modules.State(false,"no frame presented yet (status "+ps.status+")");
        if(s==null||!s.started)return new Modules.State(false,"terrain scene not started");
        if(l==null||feed.uploads.get()==0)
            return new Modules.State(false,"awaiting terrain meshes ("+(producer
                    ?"the producer is on, no section mesh published yet"
                    :"no mesh producer is on: terraincontract without Sodium, sodiumbridge with it")+")");
        if(feed.views.get()==0)return new Modules.State(false,"awaiting visible-section lists (VkTerrain.sectionsVisible)");
        if(s.atlasUploads==0)return new Modules.State(false,"awaiting the block atlas ("+atlasStatus+")");
        if(s.drawCalls==0)return new Modules.State(false,"no terrain drawn yet ("+s.missingSections+" visible sections without a mesh)");
        return st;
    }
}
