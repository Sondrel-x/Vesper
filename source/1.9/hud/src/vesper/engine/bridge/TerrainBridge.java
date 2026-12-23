package vesper.engine.bridge;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
 * resolved to visible section keys and region bounds (TerrainContract.Frame). The frame hook is ordered before the M16
 * planner (mixin priority), so the lists are vanilla's full lists, before M16 takes its sections out of them.
 * Nothing here draws or changes what vanilla or M16 draw: the on-screen submitter stays the one claimed at startup
 * ("vesperterrain" when that module is on, else "vanilla"), and no other submitter can claim the screen.
 *
 * Consumer: vkmeshreplay (VkMeshReplay), only with -Dvesper.engine.terraincontract.replay=true: every published mesh is
 * also copied into Vulkan-layout buffers on an offscreen device and every frame is replayed into indirect draw
 * commands, all verified by read-back. A translation mismatch stops the replay (the contract keeps running).
 *
 * Fail-open: any failure stops the module for the session and the report says it is not engaged. Render thread only;
 * failures may be recorded from any thread (reason only).
 */
public final class TerrainBridge {
    private TerrainBridge() {}
    public static final String ID="terraincontract";
    /** Replay switch on top of the module switch: vkmeshreplay only runs when this is exactly "true". */
    public static final String REPLAY_KEY="vesper.engine.terraincontract.replay";
    static final String REPLAY_MB_KEY="vesper.terraincontract.replayMb";
    static final String PRODUCER="m16-sections";
    static final String M16_SUBMITTER="vesperterrain", VANILLA_SUBMITTER="vanilla";
    static final int SWEEP_FRAMES=64;

    static final TerrainContract.Submitters SUBMITTERS=new TerrainContract.Submitters();
    static volatile String submitter;

    static boolean replayRequested() { return Boolean.getBoolean(REPLAY_KEY); }
    static long replayMb() { return Math.max(16,Math.min(1024,Long.getLong(REPLAY_MB_KEY,256L))); }

    /**
     * Mixin plugin load, from the frozen module decisions: the M16 path holds the screen when its module is on,
     * otherwise vanilla does. Called once; a later different claim is refused (and counted).
     */
    public static void startup(Map<String,Modules.State> states) {
        if (states==null) return;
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
    static void offThread() {
        OFF_THREAD.incrementAndGet();
        fail("section upload or frame off the render thread");
    }
    public static boolean active() { return FAILURE.get()==null; }
    static boolean replayRunning() { return replay!=null&&REPLAY_FAILURE.get()==null&&FAILURE.get()==null; }

    // ---- render-thread state ----
    private static MeshStore store;
    private static VkMeshReplay replay;
    private static VkMeshReplay.OffscreenDevice device;
    private static volatile Frame lastFrame;
    private static volatile TerrainContract.Visibility visibility;
    private static SectionMesh pending;
    private static Layer pendingLayer;
    private static long pendingKey, uploadSection, version;
    private static boolean uploadActive;
    private static ByteBuffer scratch;

    // ---- counters (vesper-engine.json) ----
    static long uploads, uploadsSkipped, keyed, unkeyed, removed, resortsSeen, resortsReplayed, resortsDropped, frames,
            sectionsResolved, unknownDraws, regionsBuilt, swept, replayUploadsRefused;
    static int lastSections, lastRegions, lastUnknown, peakMeshes;

    /** The last frame published (immutable), for later consumers (HiZ, adapters). Null before the first frame. */
    public static Frame lastFrame() { return lastFrame; }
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
                device=new VkMeshReplay.OffscreenDevice();
                long mb=replayMb();
                replay=new VkMeshReplay(device,mesh.format(),mb<<20,Math.max(4,mb/4)<<20);
            }
            if (!replay.upload(mesh,vertices,sortedInts)) {
                replayUploadsRefused++;
                if (replay.uploadMismatches>0) replayFail("uploaded mesh read back different from the source");
            }
        } catch (RuntimeException|OutOfMemoryError e) {
            replayFail("replay upload failed: "+e);
        }
    }

    /** RETURN of the producer's upload: ties the published mesh to the producer's token (vanilla's vertex buffer). */
    static void endUpload(Layer layer, Object token) {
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
        if (ints!=null&&replay.resort(e.mesh(),ints)) resortsReplayed++;
        else { replay.drop(e.mesh()); resortsDropped++; }
    }

    // ---- producer: frames ----
    /**
     * RETURN of renderBlockLayers (before the M16 planner): per layer, the producer's draw tokens in list order.
     * dead: whether a token was freed by the producer (vanilla closed that buffer); checked every SWEEP_FRAMES frames.
     */
    static void frame(Map<Layer,? extends List<?>> draws, Predicate<Object> dead) {
        if (!active()) return;
        MeshStore s=store();
        frames++;
        uploadActive=false; // uploads never span a frame's block-layer pass
        if (frames%SWEEP_FRAMES==0) swept+=s.sweep(dead);
        Frame f=s.frame(frames,PRODUCER,String.valueOf(submitter),draws);
        int sections=0, unknown=0, regions=0;
        for (LayerView v:f.layers()) { sections+=v.sections().length; unknown+=v.unknown(); regions+=v.regions().size(); }
        sectionsResolved+=sections;
        unknownDraws+=unknown;
        regionsBuilt+=regions;
        lastSections=sections;
        lastUnknown=unknown;
        lastRegions=regions;
        lastFrame=f;
        if (!replayRunning()) return;
        try {
            replay.replay(f,visibility);
            if (replay.commandMismatches>0) replayFail("indirect commands decoded to the wrong section");
        } catch (RuntimeException|OutOfMemoryError e) {
            replayFail("replay frame failed: "+e);
        }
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
        if (!requested) return "off (-D"+REPLAY_KEY+"=true to enable)";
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
        entry.addProperty("sectionsResolved",sectionsResolved);
        entry.addProperty("unknownDraws",unknownDraws);
        entry.addProperty("regionsBuilt",regionsBuilt);
        entry.addProperty("sectionsLastFrame",lastSections);
        entry.addProperty("regionsLastFrame",lastRegions);
        entry.addProperty("unknownLastFrame",lastUnknown);
        entry.addProperty("resortsSeen",resortsSeen);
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
            r.addProperty("verifiedFrames",rep.verifiedFrames);
            r.addProperty("commands",rep.commands);
            r.addProperty("indirectDraws",rep.draws);
            r.addProperty("missingSections",rep.missing);
            r.addProperty("culledRegions",rep.culledRegions);
            r.addProperty("commandMismatches",rep.commandMismatches);
            r.addProperty("decodedIndices",rep.decodedIndices);
            r.addProperty("resortsReplayed",resortsReplayed);
            r.addProperty("resortsDropped",resortsDropped+rep.resortsRefused);
            r.addProperty("vertexBytesUsed",rep.vertexBytesUsed());
            r.addProperty("vertexBytesPeak",rep.vertexBytesPeak());
            r.addProperty("vertexBytesCapacity",rep.vertexBytesCapacity());
            if (device!=null) r.addProperty("deviceBytes",device.bytes());
        }
        entry.add("vkmeshreplay",r);
        String f=FAILURE.get();
        if (f!=null) entry.addProperty("failure",f);
        return engagement(state,f,keyed,frames,sectionsResolved);
    }
}
