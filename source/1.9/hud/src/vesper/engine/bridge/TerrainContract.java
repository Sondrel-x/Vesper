package vesper.engine.bridge;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M15.1 renderer-neutral terrain contract: what any terrain producer (Vesper's M16 path today; a read-only Sodium
 * adapter later) hands to any terrain submitter (vanilla/Blaze3D GL, Vesper's M16 region draws, the Vulkan replay).
 *
 * Four things cross the boundary, and nothing renderer-specific:
 *   SectionMesh  one section's quads for one layer: section coordinates, vertex layout (stride + float3 position
 *                offset, positions section-local in blocks), vertex and index counts, and how indices are formed
 *                (shared quad pattern 0,1,2,2,3,0 per quad, or the producer's own sorted int indices for translucent).
 *   RegionBounds block-space AABB of the visible sections of one 8x4x8-section region (the region shape the M16 path
 *                draws with, so a region test means the same thing on every submitter).
 *   Frame        per layer, the visible sections in the producer's draw order, and their regions.
 *   Fades        for one frame, how far its sections have faded in. Apart from Frame, because a Frame is kept for as long
 *                as its lists do not change, while a fade changes every frame.
 * A Visibility callback (frustum, HiZ) answers per region AABB; every submitter applies it the same way.
 *
 * Exactly one submitter puts terrain on screen: Submitters holds that claim. Offscreen consumers (the Vulkan replay
 * prototype) never claim it and never draw to the screen.
 *
 * Pure Java (no Minecraft, GL or Vulkan types): unit-checked by TerrainContractCheck.
 */
public final class TerrainContract {
    private TerrainContract() {}

    /** Region size in sections (128x64x128 blocks), the same as the M16 path's regions. */
    public static final int RX=8, RY=4, RZ=8;

    public enum Layer { SOLID, CUTOUT, TRANSLUCENT }

    /** SHARED_QUADS: quad q uses vertices 4q..4q+3 as (0,1,2,2,3,0). SORTED: the mesh carries its own int indices. */
    public enum Indices { SHARED_QUADS, SORTED }

    /** Vertex layout: bytes per vertex and where the float3 position sits in it. */
    public record Format(int stride, int positionOffset) {
        public Format {
            if (stride<=0||positionOffset<0||positionOffset+12>stride)
                throw new IllegalArgumentException("vertex format stride="+stride+" position="+positionOffset);
        }
    }

    /** One section's mesh for one layer. version: producer's upload counter (a newer upload replaces an older one). */
    public record SectionMesh(int sectionX, int sectionY, int sectionZ, Layer layer, Format format, int vertices,
                              int indexCount, Indices indices, long version) {
        public SectionMesh {
            Objects.requireNonNull(layer);
            Objects.requireNonNull(format);
            Objects.requireNonNull(indices);
            if (vertices<=0||vertices%4!=0) throw new IllegalArgumentException("vertices "+vertices);
            if (indexCount<=0||indexCount%6!=0||(long)indexCount/6*4>vertices)
                throw new IllegalArgumentException("indices "+indexCount+" for "+vertices+" vertices");
            if ((indices==Indices.SORTED)!=(layer==Layer.TRANSLUCENT))
                throw new IllegalArgumentException(layer+" with "+indices+" indices");
        }
        public long key() { return sectionKey(sectionX,sectionY,sectionZ); }
        public long region() { return regionKey(sectionX,sectionY,sectionZ); }
        /** Section origin minus region origin, in blocks (what a region submitter adds to every position). */
        public int dx() { return (sectionX-Math.floorDiv(sectionX,RX)*RX)*16; }
        public int dy() { return (sectionY-Math.floorDiv(sectionY,RY)*RY)*16; }
        public int dz() { return (sectionZ-Math.floorDiv(sectionZ,RZ)*RZ)*16; }
    }

    /** Block-space AABB of a region's visible sections; origin = the region's minimum corner in blocks. */
    public record RegionBounds(long key, int originX, int originY, int originZ, int minX, int minY, int minZ,
                               int maxX, int maxY, int maxZ, int sections) {}

    /**
     * One layer of a frame. sections: visible section keys in the producer's draw order (for TRANSLUCENT that order is
     * the blend order and must be kept: the order the submitter really draws them in, not the order of the producer's
     * list; a producer that does not yet know it leaves the layer out). regions: bounds of those sections, first-seen
     * order. unknown: draws the
     * producer issued for which no mesh was published (never silently treated as empty).
     */
    public record LayerView(Layer layer, long[] sections, List<RegionBounds> regions, int unknown) {}

    /** One frame from one producer, for the submitter that holds the on-screen claim. */
    public record Frame(long serial, String producer, String submitter, List<LayerView> layers) {
        public LayerView layer(Layer l) {
            for (LayerView v:layers) if (v.layer()==l) return v;
            return null;
        }
    }

    /**
     * How far sections have faded in, for exactly one frame. A producer lists every section that is not fully visible, each
     * once: visibility from 0 (all fog colour, still drawn and still solid) up to but not including 1. A section that is
     * not listed is fully visible. unknown: sections whose value the producer could not tell; they count as fully visible.
     * The values are the producer's own for the frame it is publishing, never computed by a submitter from a clock.
     */
    public record Fades(long[] sections, float[] visibility, int unknown) {
        public static final Fades NONE=new Fades(new long[0],new float[0],0);
        public Fades {
            if (sections.length!=visibility.length)
                throw new IllegalArgumentException(sections.length+" sections with "+visibility.length+" fade values");
            for (float v:visibility) if (!(v>=0&&v<1)) throw new IllegalArgumentException("fade value "+v);
        }
    }

    /** Collects one frame's Fades from a producer's per-section values. Reused every frame, one thread. */
    public static final class FadeCollector {
        private long[] sections=new long[64];
        private float[] visibility=new float[64];
        private int n, unknown;

        /** One section: its origin in blocks, and its visibility (1 or more = fully visible). */
        public void add(int blockX, int blockY, int blockZ, float v) {
            if (v>=1) return;
            if (!(v>=0)||((blockX|blockY|blockZ)&15)!=0) { unknown++; return; }
            if (n==sections.length) {
                sections=Arrays.copyOf(sections,n*2);
                visibility=Arrays.copyOf(visibility,n*2);
            }
            sections[n]=sectionKey(blockX>>4,blockY>>4,blockZ>>4);
            visibility[n++]=v;
        }
        /** What was added since the last call; the collector is empty again. */
        public Fades take() {
            Fades f=n==0&&unknown==0?Fades.NONE:new Fades(Arrays.copyOf(sections,n),Arrays.copyOf(visibility,n),unknown);
            n=unknown=0;
            return f;
        }
    }

    /** Region visibility (frustum, HiZ): false = no submitter draws that region this frame. Bounds in blocks. */
    @FunctionalInterface
    public interface Visibility { boolean visible(int minX, int minY, int minZ, int maxX, int maxY, int maxZ); }

    /** Both tests must pass; a null test is skipped (both null = everything visible). */
    public static Visibility both(Visibility a, Visibility b) {
        if (a==null) return b;
        if (b==null) return a;
        return (x0,y0,z0,x1,y1,z1)->a.visible(x0,y0,z0,x1,y1,z1)&&b.visible(x0,y0,z0,x1,y1,z1);
    }

    /** Section key in vanilla's packed layout (22 bits x, 22 bits z, 20 bits y), so a vanilla section long is a key. */
    public static long sectionKey(int x, int y, int z) {
        return (((long)x&0x3FFFFFL)<<42)|((long)y&0xFFFFFL)|(((long)z&0x3FFFFFL)<<20);
    }
    public static int keyX(long key) { return (int)(key>>42); }
    public static int keyY(long key) { return (int)(key<<44>>44); }
    public static int keyZ(long key) { return (int)(key<<22>>42); }
    /** Key of the region holding a section (region coordinates in the same packed layout). */
    public static long regionKey(int sx, int sy, int sz) {
        return sectionKey(Math.floorDiv(sx,RX),Math.floorDiv(sy,RY),Math.floorDiv(sz,RZ));
    }

    /** Region bounds of a list of section keys, in first-seen region order. */
    public static List<RegionBounds> regions(long[] sections) {
        LinkedHashMap<Long,int[]> acc=new LinkedHashMap<>();
        for (long k:sections) {
            int sx=keyX(k), sy=keyY(k), sz=keyZ(k);
            int[] b=acc.computeIfAbsent(regionKey(sx,sy,sz),r->new int[]{Integer.MAX_VALUE,Integer.MAX_VALUE,
                    Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE,0});
            b[0]=Math.min(b[0],sx*16); b[1]=Math.min(b[1],sy*16); b[2]=Math.min(b[2],sz*16);
            b[3]=Math.max(b[3],sx*16+16); b[4]=Math.max(b[4],sy*16+16); b[5]=Math.max(b[5],sz*16+16);
            b[6]++;
        }
        List<RegionBounds> out=new ArrayList<>(acc.size());
        for (Map.Entry<Long,int[]> e:acc.entrySet()) {
            long r=e.getKey();
            int[] b=e.getValue();
            out.add(new RegionBounds(r,keyX(r)*RX*16,keyY(r)*RY*16,keyZ(r)*RZ*16,b[0],b[1],b[2],b[3],b[4],b[5],b[6]));
        }
        return List.copyOf(out);
    }

    /**
     * The single on-screen submitter. claim() succeeds for the first id and again for that same id; every other id is
     * refused (and counted) until the holder releases. Thread-safe.
     */
    public static final class Submitters {
        private final AtomicReference<String> active=new AtomicReference<>();
        private final AtomicLong refused=new AtomicLong();
        public boolean claim(String id) {
            Objects.requireNonNull(id);
            if (active.compareAndSet(null,id)||id.equals(active.get())) return true;
            refused.incrementAndGet();
            return false;
        }
        public boolean release(String id) {
            String current=active.get();
            return current!=null&&current.equals(id)&&active.compareAndSet(current,null);
        }
        /** The holder `from` gives the screen to `to` in one step (never free in between). False = from is not the holder. */
        public boolean handOver(String from, String to) {
            Objects.requireNonNull(to);
            String current=active.get();
            return current!=null&&current.equals(from)&&active.compareAndSet(current,to);
        }
        public String active() { return active.get(); }
        public long refused() { return refused.get(); }
    }
}
