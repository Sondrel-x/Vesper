package vesper.engine.bridge;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import vesper.engine.Modules;
import vesper.engine.bridge.TerrainContract.Frame;
import vesper.engine.bridge.TerrainContract.Layer;
import vesper.engine.bridge.TerrainContract.LayerView;
import vesper.engine.bridge.TerrainContract.SectionMesh;

/**
 * terraincontract module (M15.1), off by default, STANDALONE profile only (the M16 path's profile).
 *
 * Producer: the section meshes the M16 path draws from. Every SOLID/CUTOUT/TRANSLUCENT upload that reaches
 * ChunkRenderData.upload on the render thread is published as a SectionMesh keyed by vanilla's vertex buffer for that
 * section and layer; each frame, the layer lists of the SectionRenderState vanilla built in renderBlockLayers are
 * resolved to visible section keys and region bounds (TerrainContract.Frame). The capture never depends on mixin
 * order: the frame is armed at HEAD of renderBlockLayers and taken exactly once, by whichever runs first at RETURN -
 * the contract's own RETURN hook or the first line of the M16 planner (VesperTerrain.plan calls the hook before it
 * edits anything) - so the lists are vanilla's full lists, before M16 takes its sections out of them.
 * TRANSLUCENT is published in vanilla's real draw order (TranslucentOrder), learned from the draw calls.
 * Nothing here draws or changes what vanilla or M16 draw: the on-screen submitter stays the one claimed at startup
 * ("vesperterrain" when that module is on, else "vanilla"), and no other submitter can claim the screen.
 *
 * Consumer: vkmeshreplay (VkMeshReplay), a debug tool, only with -Dvesper.engine.terraincontract.replay=true: every
 * published mesh is also copied into Vulkan-layout buffers on an offscreen device and every changed frame is replayed
 * into indirect draw commands, all verified by read-back on the render thread. It costs frame time and up to
 * MAX_REPLAY_MB plus indices of RAM, so "true" is ignored in an automatic benchmark (vesper.bench.auto): a benchmark
 * that is about the replay must say =bench. A translation mismatch stops the replay (the contract keeps running).
 *
 * A frame whose draw lists and published meshes did not change is not rebuilt: the last Frame object is kept.
 *
 * Fail-open: any failure stops the module for the session and the report says it is not engaged. Render thread only;
 * failures may be recorded from any thread (reason only).
 */
public final class TerrainBridge {
    private TerrainBridge() {}
    public static final String ID="terraincontract";
    /** Replay switch on top of the module switch: "true" (never in an automatic benchmark) or "bench" (there too). */
    public static final String REPLAY_KEY="vesper.engine.terraincontract.replay";
    static final String BENCH_KEY="vesper.bench.auto";
    /** Largest (and default) replay vertex buffer; the sorted-index buffer is an eighth of it. */
    static final long MAX_REPLAY_MB=128;
    static final String REPLAY_MB_KEY="vesper.terraincontract.replayMb";
    static final String PRODUCER="m16-sections";
    static final String M16_SUBMITTER="vesperterrain", VANILLA_SUBMITTER="vanilla";
    static final int SWEEP_FRAMES=64;

    static final TerrainContract.Submitters SUBMITTERS=new TerrainContract.Submitters();
    static volatile String submitter;
    /** The module's frozen startup decision (its mixins are applied only then; the M16 planner asks this). */
    private static volatile boolean enabled;
    public static boolean enabled() { return enabled; }

    static boolean replayRequested() {
        return replayAllowed(System.getProperty(REPLAY_KEY),System.getProperty(BENCH_KEY)!=null);
    }
    static boolean replayAllowed(String mode, boolean benchmark) {
        return "bench".equals(mode)||"true".equals(mode)&&!benchmark;
    }
    static long replayMb() { return Math.max(16,Math.min(MAX_REPLAY_MB,Long.getLong(REPLAY_MB_KEY,MAX_REPLAY_MB))); }

    /**
     * Mixin plugin load, from the frozen module decisions: the M16 path holds the screen when its module is on,
     * otherwise vanilla does. Called once; a later different claim is refused (and counted).
     */
    public static void startup(Map<String,Modules.State> states) {
        if (states==null) return;
        Modules.State self=states.get(ID);
        enabled=self!=null&&self.on();
        Modules.State m16=states.get(M16_SUBMITTER);
        String id=m16!=null&&m16.on()?M16_SUBMITTER:VANILLA_SUBMITTER;
        submitter=SUBMITTERS.claim(id)?id:SUBMITTERS.active();
    }

    // ---- failure ----
    private static final AtomicReference<String> FAILURE=new AtomicReference<>(), REPLAY_FAILURE=new AtomicReference<>();
    private static final AtomicLong OFF_THREAD=new AtomicLong();
    static void fail(String why) {
        if (FAILURE.compareAndSet(null,why==null?"unknown":why)) System.err.println("Vesper engine: terraincontract stopped: "+why);
    }
    static void replayFail(String why) {
        if (REPLAY_FAILURE.compareAndSet(null,why==null?"unknown":why)) System.err.println("Vesper engine: vkmeshreplay stopped: "+why);
    }
    /** Stops the module from outside the package (the M16 planner's call into the hook failed). */
    public static void stop(String why) { fail(why); }
    static void offThread() {
        OFF_THREAD.incrementAndGet();
        fail("section upload or frame off the render thread");
    }
    public static boolean active() { return FAILURE.get()==null; }
    static boolean replayRunning() { return replay!=null&&REPLAY_FAILURE.get()==null&&FAILURE.get()==null; }

    /**
     * Render thread: once the module or the replay has stopped, the replay's buffers and the index scratch are freed
     * (a stopped replay must not keep its vertex buffer). Failures may be recorded off the render thread, so this runs
     * at the next render-thread entry point. The replay object stays for its counters.
     */
    static void releaseIfStopped() {
        if (FAILURE.get()==null&&REPLAY_FAILURE.get()==null) return;
        if (replay!=null&&!replay.closed()) {
            try { replay.close(); } catch (RuntimeException e) { System.err.println("Vesper engine: vkmeshreplay close failed: "+e); }
        }
        if (FAILURE.get()!=null) {
            scratch=null;
            Arrays.fill(lastTokens,null); // no vanilla buffer stays referenced
            Arrays.fill(lastCounts,-1);
        }
    }

    // ---- frame capture (exactly once per renderBlockLayers, whatever the mixin order) ----
    private static boolean armed;
    /** HEAD of renderBlockLayers. */
    static void armFrame() { armed=true; }
    /** At RETURN: true for the first caller of this renderBlockLayers call only. */
    static boolean takeFrame() {
        if (!armed) return false;
        armed=false;
        return true;
    }

    // ---- render-thread state ----
    static final TranslucentOrder ORDER=new TranslucentOrder();
    private static MeshStore store;
    private static VkMeshReplay replay;
    private static VkMeshReplay.Device device;
    private static volatile Frame lastFrame;
    private static volatile TerrainContract.Visibility visibility;
    private static SectionMesh pending;
    private static Layer pendingLayer;
    private static long pendingKey, uploadSection, version;
    private static boolean uploadActive;
    private static ByteBuffer scratch;

    // ---- counters (vesper-engine.json) ----
    static long uploads, uploadsSkipped, keyed, unkeyed, removed, resortsSeen, resortsReplayed, resortsDropped, frames,
            framesReused, sectionsResolved, unknownDraws, regionsBuilt, swept, replayUploadsRefused;
    static int lastSections, lastRegions, lastUnknown, peakMeshes;

    /** Bytes the replay's device still holds (0 once released or never built). */
    static long deviceBytes() { return device instanceof VkMeshReplay.OffscreenDevice d?d.bytes():0; }

    /**
     * The last frame published (immutable), for later consumers (HiZ, adapters). Null before the first frame. The same
     * object is returned for as long as nothing in it changed; its serial is the frame it was built in.
     */
    public static Frame lastFrame() { return lastFrame; }

    /** What lastFrame was built from: the draw tokens per layer (count -1 = layer not drawn) and the store version. */
    private static final Object[][] lastTokens=new Object[Layer.values().length][];
    private static final int[] lastCounts=new int[lastTokens.length];
    static { Arrays.fill(lastCounts,-1); }
    private static final Layer[] LAYERS=Layer.values();
    private static long lastVersion;

    /** Same tokens in the same order, same published meshes, and a translucent order that needs no more watching. */
    private static boolean unchanged(Map<Layer,? extends List<?>> draws, MeshStore s) {
        if (lastFrame==null||s.version()!=lastVersion||!ORDER.settled(draws.get(Layer.TRANSLUCENT))) return false;
        for (int l=0; l<LAYERS.length; l++) {
            List<?> d=draws.get(LAYERS[l]);
            int n=d==null?-1:d.size();
            if (n!=lastCounts[l]) return false;
            for (int i=0; i<n; i++) if (d.get(i)!=lastTokens[l][i]) return false;
        }
        return true;
    }
    /** Test seam (TerrainContractCheck only). */
    static boolean unchangedForCheck(Map<Layer,? extends List<?>> draws) { return unchanged(draws,store()); }
    private static void remember(Map<Layer,? extends List<?>> draws, MeshStore s) {
        lastVersion=s.version();
        for (int l=0; l<LAYERS.length; l++) {
            List<?> d=draws.get(LAYERS[l]);
            int n=d==null?-1:d.size();
            if (n>0&&(lastTokens[l]==null||lastTokens[l].length<n)) lastTokens[l]=new Object[Integer.highestOneBit(n)<<1];
            for (int i=0; i<n; i++) lastTokens[l][i]=d.get(i);
            if (lastTokens[l]!=null) Arrays.fill(lastTokens[l],Math.max(n,0),lastTokens[l].length,null);
            lastCounts[l]=n;
        }
    }
    /** Region visibility the replay applies (the on-screen submitter applies its own). */
    public static void setVisibility(TerrainContract.Visibility v) { visibility=v; }

    private static MeshStore store() {
        if (store==null) store=new MeshStore(e->{ removed++; if (replay!=null) replay.drop(e.mesh()); });
        return store;
    }

    static long nextVersion() { return ++version; }

    /** The same shape rules SectionMesh enforces, checked first so a malformed upload is skipped, not thrown. */
    static boolean meshShapeOk(int vertices, int indexCount) {
        return vertices>0&&vertices%4==0&&indexCount>0&&indexCount%6==0&&(long)indexCount/6*4<=vertices;
    }

    // ---- producer: uploads ----
    /**
     * HEAD of the producer's upload of one section layer. mesh null = this upload cannot be published (unsupported
     * format or shape): the section's earlier mesh for the layer is dropped at endUpload. vertices: the producer's
     * vertex bytes (valid only during this call); sortedInts: native int indices for TRANSLUCENT.
     */
    static void beginUpload(Layer layer, long sectionKey, SectionMesh mesh, ByteBuffer vertices, ByteBuffer sortedInts) {
        releaseIfStopped();
        if (!active()) return;
        if (pendingLayer!=null) unkeyed++; // the previous upload never reached its RETURN
        if (pending!=null&&replay!=null) replay.drop(pending);
        uploadActive=true;
        uploadSection=sectionKey;
        pendingLayer=layer;
        pendingKey=sectionKey;
        pending=mesh;
        if (mesh==null) { uploadsSkipped++; return; }
        uploads++;
        if (!replayRequested()||REPLAY_FAILURE.get()!=null) return;
        try {
            if (replay==null) {
                long mb=replayMb();
                VkMeshReplay.Device d=new VkMeshReplay.OffscreenDevice();
                // The constructor frees its own partial allocations when it throws; only a built replay is kept.
                replay=new VkMeshReplay(d,mesh.format(),mb<<20,Math.max(4,mb/8)<<20);
                device=d;
            }
            if (!replay.upload(mesh,vertices,sortedInts)) {
                replayUploadsRefused++;
                if (replay.uploadMismatches>0) replayFail("uploaded mesh read back different from the source");
            }
        } catch (RuntimeException|OutOfMemoryError e) {
            replayFail("replay upload failed: "+e);
        }
        releaseIfStopped();
    }

    /** RETURN of the producer's upload: ties the published mesh to the producer's token (vanilla's vertex buffer). */
    static void endUpload(Layer layer, Object token) {
        releaseIfStopped();
        if (!active()) return;
        uploadActive=false;
        if (pendingLayer==null||pendingLayer!=layer) return;
        SectionMesh mesh=pending;
        long key=pendingKey;
        pending=null;
        pendingLayer=null;
        MeshStore s=store();
        if (mesh==null||token==null) {
            // Not publishable: whatever the section had for this layer is stale now.
            if (token!=null) s.removeToken(token);
            MeshStore.Entry old=s.get(layer,key);
            if (old!=null) s.removeToken(old.token());
            if (mesh!=null&&replay!=null) replay.drop(mesh);
            return;
        }
        s.put(mesh,token);
        keyed++;
        peakMeshes=Math.max(peakMeshes,s.size());
    }

    /**
     * HEAD of the producer's translucent re-sort (vanilla's uploadIndexBuffer outside an upload): the replay rewrites
     * that section's sorted indices in place. src: the producer's indices (2- or 4-byte, native order).
     */
    static void resorted(Object token, long sectionKey, ByteBuffer src, int declaredSize) {
        if (!active()||token==null) return;
        if (uploadActive&&uploadSection==sectionKey) return; // part of upload(): already in the published mesh
        MeshStore.Entry e=store().byToken(token);
        if (e==null||e.mesh().layer()!=Layer.TRANSLUCENT) return;
        resortsSeen++;
        if (!replayRunning()||!replay.has(e.mesh())) return;
        int count=e.mesh().indexCount();
        ByteBuffer ints=src==null?null:widen(src,count,indexSize(src.remaining(),count,declaredSize));
        if (ints==null) { replay.drop(e.mesh()); resortsDropped++; } // unreadable here: the replay never saw it
        else if (replay.resort(e.mesh(),ints)) resortsReplayed++;
        // else the replay refused it: it dropped the slot and counted it (resortsRefused) itself.
    }

    // ---- producer: frames ----
    /**
     * RETURN of renderBlockLayers (before the M16 planner): per layer, the producer's draw tokens in list order.
     * TRANSLUCENT is published in vanilla's draw order (reversed if vanilla draws the list reversed; withheld while that
     * order is unknown). dead: whether a token was freed by the producer (vanilla closed that buffer); checked every
     * SWEEP_FRAMES frames.
     */
    static void frame(Map<Layer,? extends List<?>> draws, Predicate<Object> dead) {
        releaseIfStopped();
        if (!active()) return;
        MeshStore s=store();
        frames++;
        uploadActive=false; // uploads never span a frame's block-layer pass
        if (frames%SWEEP_FRAMES==0) swept+=s.sweep(dead);
        Frame f=lastFrame;
        if (unchanged(draws,s)) framesReused++;
        else {
            f=s.frame(frames,PRODUCER,String.valueOf(submitter),ORDER.capture(draws));
            int sections=0, unknown=0, regions=0;
            for (LayerView v:f.layers()) { sections+=v.sections().length; unknown+=v.unknown(); regions+=v.regions().size(); }
            regionsBuilt+=regions;
            lastSections=sections;
            lastUnknown=unknown;
            lastRegions=regions;
            lastFrame=f;
            remember(draws,s);
        }
        sectionsResolved+=lastSections;
        unknownDraws+=lastUnknown;
        if (!replayRunning()) return;
        try {
            replay.replay(f,visibility);
            if (replay.commandMismatches>0) replayFail("indirect commands decoded to the wrong section");
        } catch (RuntimeException|OutOfMemoryError e) {
            replayFail("replay frame failed: "+e);
        }
        releaseIfStopped();
    }

    // ---- producer: translucent draw order ----
    /** Cheap gate for the draw hook: is this frame's translucent list watched, and is token one of its sections? */
    static boolean watchesTranslucent(Object firstToken) { return active()&&ORDER.watches(firstToken); }
    static boolean watchingTranslucent() { return active()&&ORDER.watching(); }

    /** One drawMultipleIndexed call over (part of) the translucent list: tokens in the order it draws them. */
    static void translucentDrawn(List<?> tokens) {
        if (!active()) return;
        if (ORDER.drawn(tokens,frames)) replayFail("translucent draw order changed: the replayed blend order was not vanilla's");
    }

    // ---- indices ----
    /** 2 or 4 bytes per index: the declared size if `bytes` holds exactly count of it, else the other if that fits. */
    static int indexSize(long bytes, int count, int declared) {
        if ((long)count*declared==bytes) return declared;
        int other=declared==2?4:declared==4?2:-1;
        if (other>0&&(long)count*other==bytes) return other;
        return declared;
    }

    /** count indices (size 2 or 4, native order, from src.position()) as native ints in a shared scratch; null if short. */
    static ByteBuffer widen(ByteBuffer src, int count, int size) {
        if (src==null||count<=0||(size!=2&&size!=4)||(long)count*size>src.remaining()||(long)count*4>Integer.MAX_VALUE) return null;
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder());
        int at=s.position();
        if (scratch==null||scratch.capacity()<count*4)
            scratch=ByteBuffer.allocateDirect(Math.max(count*4,1<<18)).order(ByteOrder.nativeOrder());
        ByteBuffer dst=scratch;
        dst.clear();
        for (int i=0; i<count; i++) dst.putInt(i*4,size==2?(s.getShort(at+i*2)&0xFFFF):s.getInt(at+i*4));
        dst.limit(count*4).position(0);
        return dst;
    }

    // ---- report ----
    /** Engaged only once uploads were published, frames were built and visible sections resolved to published meshes. */
    static Modules.State engagement(Modules.State state, String failure, long uploads, long frames, long resolved) {
        if (!state.on()) return state;
        if (failure!=null) return new Modules.State(false,"stopped: "+failure);
        if (uploads==0) return new Modules.State(false,"awaiting section uploads");
        if (frames==0) return new Modules.State(false,"awaiting frame visibility lists");
        if (resolved==0) return new Modules.State(false,"no visible section resolved to a published mesh");
        return state;
    }

    /** The replay's own state; "engaged" only after verified uploads and replayed frames with no mismatch. */
    static String replayState(boolean requested, String failure, VkMeshReplay r) {
        if (!requested) return "off (debug only: -D"+REPLAY_KEY+"=true, or =bench in a benchmark)";
        if (failure!=null) return "stopped: "+failure;
        if (r==null) return "awaiting first mesh";
        if (r.verifiedUploads==0) return "no verified uploads";
        if (r.frames==0||r.commands==0) return "no frames replayed";
        if (r.verifiedFrames==0) return "no frames verified";
        if (r.uploadMismatches>0||r.commandMismatches>0) return "translation mismatches";
        return "engaged";
    }

    public static Modules.State report(JsonObject entry, Modules.State state) {
        entry.addProperty("producer",PRODUCER);
        entry.addProperty("submitter",String.valueOf(submitter));
        entry.addProperty("submitterClaimsRefused",SUBMITTERS.refused());
        entry.addProperty("uploads",uploads);
        entry.addProperty("uploadsSkipped",uploadsSkipped);
        entry.addProperty("meshesKeyed",keyed);
        entry.addProperty("uploadsUnkeyed",unkeyed);
        entry.addProperty("meshesRemoved",removed);
        entry.addProperty("meshesSwept",swept);
        entry.addProperty("peakMeshes",peakMeshes);
        entry.addProperty("frames",frames);
        entry.addProperty("framesReused",framesReused);
        entry.addProperty("sectionsResolved",sectionsResolved);
        entry.addProperty("unknownDraws",unknownDraws);
        entry.addProperty("regionsBuilt",regionsBuilt);
        entry.addProperty("sectionsLastFrame",lastSections);
        entry.addProperty("regionsLastFrame",lastRegions);
        entry.addProperty("unknownLastFrame",lastUnknown);
        entry.addProperty("resortsSeen",resortsSeen);
        entry.addProperty("translucentOrder",ORDER.name());
        entry.addProperty("translucentOrderFrames",ORDER.frames);
        entry.addProperty("translucentOrderFlips",ORDER.flips);
        entry.addProperty("translucentWithheld",ORDER.unordered);
        entry.addProperty("offThread",OFF_THREAD.get());
        JsonObject r=new JsonObject();
        VkMeshReplay rep=replay;
        r.addProperty("state",replayState(replayRequested(),REPLAY_FAILURE.get(),rep));
        if (rep!=null) {
            r.addProperty("uploads",rep.uploads);
            r.addProperty("uploadBytes",rep.uploadBytes);
            r.addProperty("uploadsRefused",replayUploadsRefused);
            r.addProperty("refusedFormat",rep.refusedFormat);
            r.addProperty("refusedSize",rep.refusedSize);
            r.addProperty("refusedIndices",rep.refusedIndices);
            r.addProperty("bufferFull",rep.full);
            r.addProperty("slots",rep.slots());
            r.addProperty("slotsDropped",rep.dropped);
            r.addProperty("verifiedUploads",rep.verifiedUploads);
            r.addProperty("verifiedVertices",rep.verifiedVertices);
            r.addProperty("uploadMismatches",rep.uploadMismatches);
            r.addProperty("maxPositionError",rep.maxError);
            r.addProperty("frames",rep.frames);
            r.addProperty("framesRepeated",rep.repeated);
            r.addProperty("verifiedFrames",rep.verifiedFrames);
            r.addProperty("commands",rep.commands);
            r.addProperty("indirectDraws",rep.draws);
            r.addProperty("missingSections",rep.missing);
            r.addProperty("culledRegions",rep.culledRegions);
            r.addProperty("commandMismatches",rep.commandMismatches);
            r.addProperty("decodedIndices",rep.decodedIndices);
            r.addProperty("resortsReplayed",resortsReplayed);
            // Each dropped re-sort is counted once: here when unreadable, in the replay when it refused the indices.
            r.addProperty("resortsDropped",resortsDropped+rep.resortsRefused);
            r.addProperty("released",rep.closed());
            r.addProperty("vertexBytesUsed",rep.vertexBytesUsed());
            r.addProperty("vertexBytesPeak",rep.vertexBytesPeak());
            r.addProperty("vertexBytesCapacity",rep.vertexBytesCapacity());
            r.addProperty("deviceBytes",deviceBytes());
        }
        entry.add("vkmeshreplay",r);
        String f=FAILURE.get();
        if (f!=null) entry.addProperty("failure",f);
        if (Boolean.getBoolean("vesper.bench.requireExtras") && replayRequested() && !"engaged".equals(r.get("state").getAsString()))
            return new Modules.State(false,"replay: "+r.get("state").getAsString());
        return engagement(state,f,keyed,frames,sectionsResolved);
    }
}
