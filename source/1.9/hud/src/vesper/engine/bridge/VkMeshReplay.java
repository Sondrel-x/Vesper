package vesper.engine.bridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import vesper.engine.bridge.TerrainContract.Format;
import vesper.engine.bridge.TerrainContract.Frame;
import vesper.engine.bridge.TerrainContract.Indices;
import vesper.engine.bridge.TerrainContract.Layer;
import vesper.engine.bridge.TerrainContract.LayerView;
import vesper.engine.bridge.TerrainContract.RegionBounds;
import vesper.engine.bridge.TerrainContract.SectionMesh;
import vesper.engine.bridge.TerrainContract.Visibility;

/**
 * M15.1 vkmeshreplay prototype: replays contract meshes into Vulkan-layout buffers, offscreen, to prove the contract
 * translates to a Vulkan submitter without any GL state.
 *
 * Layout, as a Vulkan terrain submitter would bind it:
 *   vertex buffer   (VERTEX_BUFFER | TRANSFER_DST) every replayed section's vertices, sub-allocated, positions rebased
 *                   from section-local to region-local blocks (the M16 path's rule), so all sections of a region share
 *                   one region-origin push constant / uniform.
 *   index buffer    (INDEX_BUFFER | TRANSFER_DST) uint32: first the shared quad pattern (0,1,2,2,3,0)+4q for MAX_QUADS
 *                   quads, then each translucent section's own sorted indices (rewritten in place on every re-sort).
 *   indirect buffer (INDIRECT_BUFFER | TRANSFER_DST) one VkDrawIndexedIndirectCommand (20 bytes: indexCount,
 *                   instanceCount, firstIndex, vertexOffset, firstInstance) per visible section; firstInstance is the
 *                   section's region slot in its layer, so one vkCmdDrawIndexedIndirect per Draw covers a region.
 * SOLID/CUTOUT commands are grouped per region; TRANSLUCENT keeps the producer's draw order (blend order) and splits a
 * Draw wherever the region changes.
 *
 * Buffers come from a Device. OffscreenDevice keeps them in direct memory with the same layout (a host-visible,
 * persistently mapped VkBuffer); nothing is presented. Every upload is read back and checked; for the first
 * VERIFY_FRAMES frames every command is decoded back to its section (bounds, offsets, a full index walk of a sample).
 * Single-threaded (the render thread in the game). Never copied from Sodium or VulkanMod.
 */
public final class VkMeshReplay {
    /** VkBufferUsageFlagBits values (Vulkan specification). */
    public static final int USAGE_TRANSFER_DST=0x2, USAGE_INDEX=0x40, USAGE_VERTEX=0x80, USAGE_INDIRECT=0x100;
    /** sizeof(VkDrawIndexedIndirectCommand). */
    public static final int COMMAND_BYTES=20;
    /** Largest SHARED_QUADS mesh replayed (quads); larger ones are refused. */
    public static final int MAX_QUADS=1<<16;
    static final int SHARED_INDICES=MAX_QUADS*6;
    static final int VERIFY_FRAMES=240, SAMPLE_COMMANDS=64;
    /** Allowed difference between a replayed region-local position and the source position plus its offset. */
    static final double POSITION_TOLERANCE=1e-4;

    /** Where replay buffers live. map(): a native-order view of the whole buffer (persistently mapped memory). */
    public interface Device {
        long create(String label, long bytes, int usage);
        ByteBuffer map(long buffer);
        void destroy(long buffer);
    }

    /** Offscreen device: buffers in direct memory, laid out as the Vulkan buffers would be. */
    public static final class OffscreenDevice implements Device {
        private final HashMap<Long,ByteBuffer> buffers=new HashMap<>();
        private final HashMap<Long,Integer> usages=new HashMap<>();
        private long next=1, bytes;
        public long create(String label, long size, int usage) {
            if (size<=0||size>Integer.MAX_VALUE) throw new IllegalArgumentException(label+": "+size+" bytes");
            buffers.put(next,ByteBuffer.allocateDirect((int)size).order(ByteOrder.nativeOrder()));
            usages.put(next,usage);
            bytes+=size;
            return next++;
        }
        public ByteBuffer map(long buffer) {
            ByteBuffer b=buffers.get(buffer);
            if (b==null) throw new IllegalStateException("no buffer "+buffer);
            return b.duplicate().order(ByteOrder.nativeOrder());
        }
        public void destroy(long buffer) {
            ByteBuffer b=buffers.remove(buffer);
            usages.remove(buffer);
            if (b!=null) bytes-=b.capacity();
        }
        public long bytes() { return bytes; }
        public int buffers() { return buffers.size(); }
        public int usage(long buffer) { return usages.getOrDefault(buffer,0); }
    }

    /** One replayed section: where its vertices (in vertices) and sorted indices (in indices, -1 = shared) start. */
    record Slot(SectionMesh mesh, long baseVertex, long firstIndex) {}
    /** One vkCmdDrawIndexedIndirect: drawCount commands from commandOffset bytes, all of one region of one layer. */
    public record Draw(Layer layer, long region, int regionSlot, long commandOffset, int drawCount) {}
    /** A replayed frame. missing: visible sections without a replayed mesh (left to the on-screen submitter). */
    public record Replayed(long serial, List<Draw> draws, int commands, int missing, int culledRegions) {}

    private final Device device;
    private final Format format;
    private final long vertexBuffer, indexBuffer;
    private final SpanAllocator vertexSpans, indexSpans;
    private long indirectBuffer;
    private int indirectCommands;
    private final EnumMap<Layer,HashMap<Long,Slot>> slots=new EnumMap<>(Layer.class);
    private int sampleCursor;
    private boolean closed;
    // Reused between frames; revision changes with every slot or index change, so an unchanged frame is not redone.
    private final List<Slot> order=new ArrayList<>();
    private final List<Integer> slotOf=new ArrayList<>();
    private long revision, lastRevision;
    private Frame lastFrame;
    private Replayed lastReplayed;

    // ---- counters ----
    long uploads, uploadBytes, refusedFormat, refusedSize, refusedIndices, full, dropped, resorts, resortsRefused,
            verifiedUploads, verifiedVertices, uploadMismatches, frames, verifiedFrames, commands, draws, missing,
            culledRegions, commandMismatches, decodedIndices, repeated;
    double maxError;

    /**
     * vertexBytes: vertex buffer size (rounded down to whole vertices); sortedIndexBytes: room for translucent sorted
     * indices after the shared quad pattern.
     */
    public VkMeshReplay(Device device, Format format, long vertexBytes, long sortedIndexBytes) {
        this.device=Objects.requireNonNull(device);
        this.format=Objects.requireNonNull(format);
        long vertices=vertexBytes/format.stride();
        long sorted=sortedIndexBytes/4;
        if (vertices<=0||vertices*format.stride()>Integer.MAX_VALUE) throw new IllegalArgumentException("vertex bytes "+vertexBytes);
        if (sorted<=0||(SHARED_INDICES+sorted)*4>Integer.MAX_VALUE) throw new IllegalArgumentException("index bytes "+sortedIndexBytes);
        for (Layer l:Layer.values()) slots.put(l,new HashMap<>());
        // Any failure here (an allocation error included: direct memory throws OutOfMemoryError) destroys whatever was
        // already created, so a refused replay holds no memory.
        long vb=0, ib=0;
        boolean haveVb=false, haveIb=false, ok=false;
        try {
            vb=device.create("Vesper replay vertices",vertices*format.stride(),USAGE_VERTEX|USAGE_TRANSFER_DST);
            haveVb=true;
            ib=device.create("Vesper replay indices",(SHARED_INDICES+sorted)*4,USAGE_INDEX|USAGE_TRANSFER_DST);
            haveIb=true;
            ByteBuffer indices=device.map(ib);
            for (int q=0, at=0; q<MAX_QUADS; q++) {
                int v=q*4;
                indices.putInt(at,v); indices.putInt(at+4,v+1); indices.putInt(at+8,v+2);
                indices.putInt(at+12,v+2); indices.putInt(at+16,v+3); indices.putInt(at+20,v);
                at+=24;
            }
            ok=true;
        } finally {
            if (!ok) {
                if (haveIb) destroyQuietly(device,ib);
                if (haveVb) destroyQuietly(device,vb);
            }
        }
        vertexBuffer=vb;
        indexBuffer=ib;
        vertexSpans=new SpanAllocator(vertices);
        indexSpans=new SpanAllocator(sorted);
    }

    /** Cleanup after a failure: a second failure must not hide the first. */
    private static void destroyQuietly(Device device, long buffer) {
        try { device.destroy(buffer); } catch (RuntimeException e) { /* the original failure propagates */ }
    }

    public Format format() { return format; }

    // ---- uploads ----
    /**
     * Copies a section mesh into the vertex buffer (rebased to its region) and, for SORTED meshes, its int indices
     * (native order, from sortedIndices.position()). vertices: the producer's bytes from vertices.position(). Replaces
     * any earlier slot of that section and layer. Read back and checked before it counts. false = not replayed.
     */
    public boolean upload(SectionMesh mesh, ByteBuffer vertices, ByteBuffer sortedIndices) {
        open();
        drop(mesh.layer(),mesh.key());
        if (!mesh.format().equals(format)) { refusedFormat++; return false; }
        long bytes=(long)mesh.vertices()*format.stride();
        boolean sorted=mesh.indices()==Indices.SORTED;
        if (vertices==null||vertices.remaining()<bytes||!sorted&&mesh.indexCount()/6>MAX_QUADS) { refusedSize++; return false; }
        if (sorted&&!validIndices(sortedIndices,mesh.indexCount(),mesh.vertices())) { refusedIndices++; return false; }
        long base=vertexSpans.allocate(mesh.vertices());
        if (base<0) { full++; return false; }
        long first=-1;
        if (sorted) {
            first=indexSpans.allocate(mesh.indexCount());
            if (first<0) { vertexSpans.release(base,mesh.vertices()); full++; return false; }
        }
        ByteBuffer src=vertices.duplicate().order(ByteOrder.nativeOrder());
        ByteBuffer vb=device.map(vertexBuffer);
        int stride=format.stride(), pos=format.positionOffset(), at=(int)(base*stride), from=src.position();
        vb.put(at,src,from,(int)bytes);
        float dx=mesh.dx(), dy=mesh.dy(), dz=mesh.dz();
        if (dx!=0||dy!=0||dz!=0) {
            for (int v=0, p=at+pos; v<mesh.vertices(); v++, p+=stride) {
                vb.putFloat(p,vb.getFloat(p)+dx);
                vb.putFloat(p+4,vb.getFloat(p+4)+dy);
                vb.putFloat(p+8,vb.getFloat(p+8)+dz);
            }
        }
        if (sorted) writeSorted(first,sortedIndices,mesh.indexCount());
        Slot slot=new Slot(mesh,base,first);
        if (!verifyUpload(slot,src,from,sortedIndices)) {
            uploadMismatches++;
            release(slot);
            return false;
        }
        slots.get(mesh.layer()).put(mesh.key(),slot);
        revision++;
        uploads++;
        uploadBytes+=bytes+(sorted?(long)mesh.indexCount()*4:0);
        return true;
    }

    /** A translucent re-sort: rewrites the slot's sorted indices in place (same count), or drops the slot. */
    public boolean resort(SectionMesh mesh, ByteBuffer sortedIndices) {
        open();
        Slot s=slots.get(mesh.layer()).get(mesh.key());
        if (s==null||s.mesh()!=mesh) return false;
        if (s.firstIndex()<0||!validIndices(sortedIndices,mesh.indexCount(),mesh.vertices())) {
            resortsRefused++;
            drop(mesh.layer(),mesh.key());
            return false;
        }
        writeSorted(s.firstIndex(),sortedIndices,mesh.indexCount());
        revision++;
        resorts++;
        return true;
    }

    /** Frees the slot of a section and layer, whatever mesh it holds. */
    public boolean drop(Layer layer, long key) {
        Slot s=slots.get(layer).remove(key);
        if (s==null) return false;
        release(s);
        revision++;
        dropped++;
        return true;
    }

    /** Frees the slot only if it still holds exactly this mesh (a newer upload is kept). */
    public boolean drop(SectionMesh mesh) {
        Slot s=slots.get(mesh.layer()).get(mesh.key());
        return s!=null&&s.mesh()==mesh&&drop(mesh.layer(),mesh.key());
    }

    public boolean has(SectionMesh mesh) {
        Slot s=slots.get(mesh.layer()).get(mesh.key());
        return s!=null&&s.mesh()==mesh;
    }

    private void release(Slot s) {
        vertexSpans.release(s.baseVertex(),s.mesh().vertices());
        if (s.firstIndex()>=0) indexSpans.release(s.firstIndex(),s.mesh().indexCount());
    }

    private static boolean validIndices(ByteBuffer src, int count, int vertices) {
        if (src==null||(long)count*4>src.remaining()) return false;
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder());
        int at=s.position();
        for (int i=0; i<count; i++) {
            int v=s.getInt(at+i*4);
            if (v<0||v>=vertices) return false;
        }
        return true;
    }

    private void writeSorted(long first, ByteBuffer src, int count) {
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder());
        device.map(indexBuffer).put((int)((SHARED_INDICES+first)*4),s,s.position(),count*4);
    }

    /** Reads the slot back: every position equals source + region offset (within tolerance); indices are the source's. */
    private boolean verifyUpload(Slot slot, ByteBuffer src, int from, ByteBuffer sortedIndices) {
        SectionMesh m=slot.mesh();
        ByteBuffer vb=device.map(vertexBuffer);
        int stride=format.stride(), pos=format.positionOffset();
        int at=(int)(slot.baseVertex()*stride);
        double[] d={m.dx(),m.dy(),m.dz()};
        for (int v=0; v<m.vertices(); v++) {
            int o=v*stride;
            for (int c=0; c<3; c++) {
                double got=vb.getFloat(at+o+pos+c*4), want=(double)src.getFloat(from+o+pos+c*4)+d[c];
                double err=Math.abs(got-want);
                if (!(err<=POSITION_TOLERANCE)) return false; // NaN fails too
                if (err>maxError) maxError=err;
            }
            // Everything that is not the position is copied unchanged.
            for (int b=0; b<stride; b++) {
                if (b>=pos&&b<pos+12) continue;
                if (vb.get(at+o+b)!=src.get(from+o+b)) return false;
            }
        }
        if (slot.firstIndex()>=0) {
            ByteBuffer ib=device.map(indexBuffer), s=sortedIndices.duplicate().order(ByteOrder.nativeOrder());
            int iat=(int)((SHARED_INDICES+slot.firstIndex())*4), sat=s.position();
            for (int i=0; i<m.indexCount(); i++) if (ib.getInt(iat+i*4)!=s.getInt(sat+i*4)) return false;
        }
        verifiedUploads++;
        verifiedVertices+=m.vertices();
        return true;
    }

    // ---- frames ----
    /**
     * Writes one frame's indirect commands. Regions failing the visibility test are not replayed. Sections without a
     * replayed mesh are counted as missing (the on-screen submitter still draws them; the replay only proves layout).
     */
    public Replayed replay(Frame frame, Visibility visibility) {
        open();
        if (visibility==null&&frame==lastFrame&&lastRevision==revision) {
            // Same frame object and same slots: the indirect buffer already holds exactly these commands.
            Replayed r=lastReplayed;
            repeated++;
            count(r);
            return r;
        }
        lastFrame=null;
        List<Draw> out=new ArrayList<>();
        List<Slot> order=this.order;
        List<Integer> slotOf=this.slotOf;
        order.clear();
        slotOf.clear();
        int miss=0, culled=0;
        for (LayerView view:frame.layers()) {
            HashMap<Long,Slot> live=slots.get(view.layer());
            HashMap<Long,Integer> regionSlot=new HashMap<>();
            Set<Long> hidden=new HashSet<>();
            List<RegionBounds> regions=view.regions();
            for (int r=0; r<regions.size(); r++) {
                RegionBounds b=regions.get(r);
                regionSlot.put(b.key(),r);
                if (visibility!=null&&!visibility.visible(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ())) {
                    hidden.add(b.key());
                    culled++;
                }
            }
            if (view.layer()==Layer.TRANSLUCENT) {
                // Producer order is blend order: one Draw per run of consecutive same-region sections.
                long runRegion=0;
                int runStart=-1;
                for (long key:view.sections()) {
                    long region=TerrainContract.regionKey(TerrainContract.keyX(key),TerrainContract.keyY(key),TerrainContract.keyZ(key));
                    if (hidden.contains(region)) continue;
                    Slot s=live.get(key);
                    if (s==null) { miss++; continue; }
                    if (runStart<0||region!=runRegion) {
                        if (runStart>=0) out.add(draw(view.layer(),runRegion,regionSlot.get(runRegion),runStart,order.size()));
                        runRegion=region;
                        runStart=order.size();
                    }
                    order.add(s);
                    slotOf.add(regionSlot.get(region));
                }
                if (runStart>=0) out.add(draw(view.layer(),runRegion,regionSlot.get(runRegion),runStart,order.size()));
            } else {
                LinkedHashMap<Long,List<Slot>> groups=new LinkedHashMap<>();
                for (long key:view.sections()) {
                    long region=TerrainContract.regionKey(TerrainContract.keyX(key),TerrainContract.keyY(key),TerrainContract.keyZ(key));
                    if (hidden.contains(region)) continue;
                    Slot s=live.get(key);
                    if (s==null) { miss++; continue; }
                    groups.computeIfAbsent(region,k->new ArrayList<>()).add(s);
                }
                for (Map.Entry<Long,List<Slot>> g:groups.entrySet()) {
                    int start=order.size();
                    int rs=regionSlot.get(g.getKey());
                    for (Slot s:g.getValue()) { order.add(s); slotOf.add(rs); }
                    out.add(draw(view.layer(),g.getKey(),rs,start,order.size()));
                }
            }
        }
        ensureIndirect(order.size());
        if (!order.isEmpty()) {
            ByteBuffer ind=device.map(indirectBuffer);
            for (int i=0; i<order.size(); i++) {
                Slot s=order.get(i);
                int at=i*COMMAND_BYTES;
                ind.putInt(at,s.mesh().indexCount());
                ind.putInt(at+4,1);
                ind.putInt(at+8,(int)firstIndex(s));
                ind.putInt(at+12,(int)s.baseVertex());
                ind.putInt(at+16,slotOf.get(i));
            }
        }
        Replayed r=new Replayed(frame.serial(),List.copyOf(out),order.size(),miss,culled);
        count(r);
        if (verifiedFrames<VERIFY_FRAMES&&!order.isEmpty()) {
            verifyCommands(order,slotOf);
            verifiedFrames++;
        }
        if (visibility==null) { lastFrame=frame; lastRevision=revision; lastReplayed=r; }
        return r;
    }

    private void count(Replayed r) {
        frames++;
        commands+=r.commands();
        draws+=r.draws().size();
        missing+=r.missing();
        culledRegions+=r.culledRegions();
    }

    private static Draw draw(Layer layer, long region, int regionSlot, int first, int end) {
        return new Draw(layer,region,regionSlot,(long)first*COMMAND_BYTES,end-first);
    }

    private static long firstIndex(Slot s) { return s.firstIndex()<0?0:SHARED_INDICES+s.firstIndex(); }

    private void ensureIndirect(int needed) {
        if (needed<=indirectCommands&&indirectBuffer!=0) return;
        int cap=Math.max(1024,Integer.highestOneBit(Math.max(1,needed-1))<<1);
        if ((long)cap*COMMAND_BYTES>Integer.MAX_VALUE) throw new IllegalStateException("too many commands: "+needed);
        long fresh=device.create("Vesper replay indirect",(long)cap*COMMAND_BYTES,USAGE_INDIRECT|USAGE_TRANSFER_DST);
        if (indirectBuffer!=0) device.destroy(indirectBuffer);
        indirectBuffer=fresh;
        indirectCommands=cap;
    }

    /**
     * Decodes the written commands back to their sections: header fields, index range inside the index buffer, and for
     * a rotating sample a full walk of every index (each vertex it names must be one of that section's own vertices).
     */
    private void verifyCommands(List<Slot> order, List<Integer> slotOf) {
        ByteBuffer ind=device.map(indirectBuffer), ib=device.map(indexBuffer);
        long indexTotal=ib.capacity()/4;
        int n=order.size(), sample=Math.min(SAMPLE_COMMANDS,n);
        int start=Math.floorMod(sampleCursor,n);
        sampleCursor+=sample;
        for (int i=0; i<n; i++) {
            Slot s=order.get(i);
            int at=i*COMMAND_BYTES;
            int count=ind.getInt(at), instances=ind.getInt(at+4), first=ind.getInt(at+8), base=ind.getInt(at+12), slot=ind.getInt(at+16);
            boolean ok=count==s.mesh().indexCount()&&instances==1&&first==firstIndex(s)&&base==s.baseVertex()
                    &&slot==slotOf.get(i)&&first>=0&&(long)first+count<=indexTotal;
            if (ok&&Math.floorMod(i-start,n)<sample) {
                for (int k=0; k<count; k++) {
                    long v=(long)base+ib.getInt((first+k)*4);
                    if (v<s.baseVertex()||v>=s.baseVertex()+s.mesh().vertices()) { ok=false; break; }
                }
                decodedIndices+=count;
            }
            if (!ok) commandMismatches++;
        }
    }

    private void open() { if (closed) throw new IllegalStateException("replay closed"); }
    public boolean closed() { return closed; }

    public void close() {
        if (closed) return;
        closed=true;
        for (HashMap<Long,Slot> m:slots.values()) m.clear();
        order.clear();
        slotOf.clear();
        lastFrame=null;
        lastReplayed=null;
        device.destroy(vertexBuffer);
        device.destroy(indexBuffer);
        if (indirectBuffer!=0) device.destroy(indirectBuffer);
        indirectBuffer=0;
    }

    public int slots() { int n=0; for (HashMap<Long,Slot> m:slots.values()) n+=m.size(); return n; }
    long vertexBuffer() { return vertexBuffer; }
    long indexBuffer() { return indexBuffer; }
    long indirectBuffer() { return indirectBuffer; }
    /** First vertex of the slot holding this mesh, or -1. */
    long baseVertex(SectionMesh mesh) {
        Slot s=slots.get(mesh.layer()).get(mesh.key());
        return s!=null&&s.mesh()==mesh?s.baseVertex():-1;
    }
    long vertexBytesUsed() { return vertexSpans.used()*format.stride(); }
    long vertexBytesPeak() { return vertexSpans.peak()*format.stride(); }
    long vertexBytesCapacity() { return vertexSpans.capacity()*format.stride(); }
}
