package vesper.engine.bridge;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import vesper.engine.Modules;
import vesper.engine.bridge.TerrainContract.Format;
import vesper.engine.bridge.TerrainContract.Frame;
import vesper.engine.bridge.TerrainContract.Indices;
import vesper.engine.bridge.TerrainContract.Layer;
import vesper.engine.bridge.TerrainContract.LayerView;
import vesper.engine.bridge.TerrainContract.RegionBounds;
import vesper.engine.bridge.TerrainContract.SectionMesh;

/**
 * terraincontract + vkmeshreplay without a game: contract keys, regions and validation; the single-submitter claim;
 * the mesh store; the span allocator; the replay end to end (every indirect command walked back to world positions
 * equal to the source's); and the module's upload/frame/report flow, with a mesh sink (vkterrain's seam) recording
 * what it is handed. Called from EngineCheck.main.
 */
public final class TerrainContractCheck {
    private TerrainContractCheck() {}
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("terraincontract: "+what); }
    private static boolean throwsIae(Runnable r) {
        try { r.run(); return false; } catch (IllegalArgumentException e) { return true; }
    }

    static final Format BLOCK=new Format(32,0);

    public static void run() {
        keys();
        meshes();
        regions();
        submitters();
        store();
        spans();
        replay(BLOCK);
        replay(new Format(28,8)); // position not at the start: catches offset mix-ups
        replayLimits();
        allocationFailure();
        indices();
        combinedCapture();
        translucentOrder();
        module();
        TerrainContractFadeCheck.run();
        System.out.println("Vesper engine terraincontract verified.");
    }

    private static void keys() {
        check(TerrainContract.sectionKey(1,2,3)==((1L<<42)|(3L<<20)|2L),"vanilla packed layout");
        int[][] samples={{0,0,0},{-1,-1,-1},{1875000,-4,-1875000},{-1875000,1000,1875000},{7,-64,-9}};
        for (int[] s:samples) {
            long k=TerrainContract.sectionKey(s[0],s[1],s[2]);
            check(TerrainContract.keyX(k)==s[0]&&TerrainContract.keyY(k)==s[1]&&TerrainContract.keyZ(k)==s[2],"round trip "+Arrays.toString(s));
        }
        check(TerrainContract.regionKey(7,3,7)==TerrainContract.sectionKey(0,0,0),"region 0");
        check(TerrainContract.regionKey(-1,-1,-1)==TerrainContract.sectionKey(-1,-1,-1),"negative region");
        check(TerrainContract.regionKey(8,4,8)==TerrainContract.sectionKey(1,1,1),"region 1");
    }

    private static void meshes() {
        var m=new SectionMesh(9,-1,-3,Layer.SOLID,BLOCK,8,12,Indices.SHARED_QUADS,1);
        check(m.dx()==16&&m.dy()==48&&m.dz()==80,"region offsets "+m.dx()+","+m.dy()+","+m.dz());
        check(m.region()==TerrainContract.sectionKey(1,-1,-1),"mesh region");
        check(throwsIae(()->new SectionMesh(0,0,0,Layer.SOLID,BLOCK,6,6,Indices.SHARED_QUADS,1)),"vertices not quads");
        check(throwsIae(()->new SectionMesh(0,0,0,Layer.SOLID,BLOCK,4,12,Indices.SHARED_QUADS,1)),"more quads than vertices");
        check(throwsIae(()->new SectionMesh(0,0,0,Layer.SOLID,BLOCK,4,6,Indices.SORTED,1)),"solid with sorted indices");
        check(throwsIae(()->new SectionMesh(0,0,0,Layer.TRANSLUCENT,BLOCK,4,6,Indices.SHARED_QUADS,1)),"translucent without sorted indices");
        check(throwsIae(()->new Format(12,4)),"position past the stride");
        check(TerrainBridge.meshShapeOk(8,12)&&!TerrainBridge.meshShapeOk(8,18)&&!TerrainBridge.meshShapeOk(0,0)
                &&!TerrainBridge.meshShapeOk(6,6),"shape pre-check matches the mesh rules");
    }

    private static void regions() {
        long a=TerrainContract.sectionKey(0,0,0), b=TerrainContract.sectionKey(1,2,0), c=TerrainContract.sectionKey(-1,0,0);
        List<RegionBounds> r=TerrainContract.regions(new long[]{a,c,b});
        check(r.size()==2,"two regions");
        RegionBounds r0=r.get(0), r1=r.get(1);
        check(r0.key()==TerrainContract.sectionKey(0,0,0)&&r0.sections()==2,"first-seen order and counts");
        check(r0.originX()==0&&r0.minX()==0&&r0.maxX()==32&&r0.minY()==0&&r0.maxY()==48&&r0.minZ()==0&&r0.maxZ()==16,"region bounds");
        check(r1.originX()==-128&&r1.originY()==0&&r1.originZ()==0&&r1.minX()==-16&&r1.maxX()==0,"negative region bounds");
        check(TerrainContract.regions(new long[0]).isEmpty(),"no sections, no regions");
        TerrainContract.Visibility west=(x0,y0,z0,x1,y1,z1)->x1<=0, low=(x0,y0,z0,x1,y1,z1)->y1<=16;
        check(TerrainContract.both(null,null)==null&&TerrainContract.both(west,null)==west&&TerrainContract.both(null,low)==low,"null tests skipped");
        var both=TerrainContract.both(west,low);
        check(both.visible(-16,0,0,0,16,16)&&!both.visible(0,0,0,16,16,16)&&!both.visible(-16,0,0,0,32,16),"both tests apply");
    }

    private static void submitters() {
        var s=new TerrainContract.Submitters();
        check(s.active()==null,"nobody holds the screen at first");
        check(s.claim("vanilla")&&s.claim(new String("vanilla")),"holder may claim again");
        check(!s.claim("vkmeshreplay")&&s.refused()==1,"second submitter refused");
        check(!s.release("vkmeshreplay")&&"vanilla".equals(s.active()),"only the holder releases");
        check(s.release(new String("vanilla"))&&s.active()==null,"release by equal id");
        check(s.claim("vkmeshreplay")&&!s.claim("vanilla")&&s.refused()==2,"exactly one at a time");
        // A failed holder hands over in one step; nobody else can give the screen away.
        var h=new TerrainContract.Submitters();
        check(!h.handOver("vesperterrain","vanilla")&&h.active()==null,"no holder, no hand-over");
        check(h.claim("vesperterrain")&&!h.handOver("vkterrain","vkterrain")&&"vesperterrain".equals(h.active()),"only the holder hands over");
        check(h.handOver(new String("vesperterrain"),"vanilla")&&"vanilla".equals(h.active()),"hand-over to vanilla");
        check(!h.handOver("vesperterrain","vanilla")&&!h.claim("vesperterrain"),"a failed submitter does not get the screen back");
        // Which decisions give whom the screen: the Vulkan consumers never get it, whatever else is on.
        var on=new Modules.State(true,"on");
        var off=new Modules.State(false,"off");
        check(TerrainBridge.screenFor(Map.of()).equals("vanilla"),"vanilla by default");
        check(TerrainBridge.screenFor(Map.of("vkterrain",on,"vkdevice",on,TerrainBridge.ID,on,"vesperterrain",off)).equals("vanilla"),
                "Vulkan consumers never hold the screen");
        check(TerrainBridge.screenFor(Map.of("vkterrain",on,TerrainBridge.ID,on,"vesperterrain",on)).equals("vesperterrain"),"M16 holds it when on");
        String holder=TerrainBridge.SUBMITTERS.active();
        TerrainBridge.screenToVanilla("vkterrain");
        check(Objects.equals(TerrainBridge.SUBMITTERS.active(),holder)&&!TerrainBridge.holdsScreen("vkterrain")
                &&!TerrainBridge.holdsScreen(null),"a consumer cannot move the live claim");
    }

    private static void store() {
        List<MeshStore.Entry> gone=new ArrayList<>();
        MeshStore s=new MeshStore(gone::add);
        Object t1=new Object(), t2=new Object(), t3=new Object();
        var a=new SectionMesh(0,0,0,Layer.SOLID,BLOCK,4,6,Indices.SHARED_QUADS,1);
        var a2=new SectionMesh(0,0,0,Layer.SOLID,BLOCK,8,12,Indices.SHARED_QUADS,2);
        var b=new SectionMesh(1,0,0,Layer.SOLID,BLOCK,4,6,Indices.SHARED_QUADS,3);
        var bc=new SectionMesh(1,0,0,Layer.CUTOUT,BLOCK,4,6,Indices.SHARED_QUADS,4);
        check(s.put(a,t1)==null&&s.get(Layer.SOLID,a.key()).mesh()==a&&s.byToken(t1).mesh()==a,"publish");
        // Same section re-uploaded into a new buffer: the old buffer no longer names it.
        check(s.put(a2,t2).mesh()==a&&s.byToken(t1)==null&&s.byToken(t2).mesh()==a2&&gone.isEmpty(),"replace by section");
        s.put(b,t3);
        // Producer reuses t3 for another layer of the same section: the older mesh is gone (and reported).
        s.put(bc,t3);
        check(s.get(Layer.SOLID,b.key())==null&&s.get(Layer.CUTOUT,bc.key()).mesh()==bc&&gone.size()==1&&gone.get(0).mesh()==b,"token reuse");
        check(s.size()==2&&s.size(Layer.SOLID)==1&&s.size(Layer.CUTOUT)==1,"sizes");
        Object stranger=new Object();
        EnumMap<Layer,List<Object>> draws=new EnumMap<>(Layer.class);
        draws.put(Layer.SOLID,Arrays.asList(t2,stranger,t3,null));
        draws.put(Layer.CUTOUT,List.of(t3));
        Frame f=s.frame(7,"test","vanilla",draws);
        check(f.serial()==7&&f.layers().size()==2&&f.layer(Layer.TRANSLUCENT)==null,"layers drawn this frame only");
        LayerView solid=f.layer(Layer.SOLID);
        // t3 is a CUTOUT mesh: in the SOLID list it is unknown, not a solid section.
        check(Arrays.equals(solid.sections(),new long[]{a2.key()})&&solid.unknown()==3&&solid.regions().size()==1,"solid view");
        check(Arrays.equals(f.layer(Layer.CUTOUT).sections(),new long[]{bc.key()})&&f.layer(Layer.CUTOUT).unknown()==0,"cutout view");
        check(s.sweep(t->t==t2)==1&&s.get(Layer.SOLID,a2.key())==null&&gone.size()==2,"sweep closed tokens");
        check(s.removeToken(t3)&&!s.removeToken(t3)&&s.size()==0,"remove");
        AtomicReference<Throwable> other=new AtomicReference<>();
        Thread t=new Thread(()->{ try { s.size(Layer.SOLID); s.put(a,new Object()); } catch (Throwable e) { other.set(e); } });
        t.start();
        try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        check(other.get() instanceof IllegalStateException&&s.size()==0,"other threads refused");
    }

    private static void spans() {
        SpanAllocator a=new SpanAllocator(100);
        long x=a.allocate(30), y=a.allocate(30), z=a.allocate(30);
        check(x==0&&y==30&&z==60&&a.allocate(11)==-1&&a.used()==90,"first fit");
        a.release(y,30);
        check(a.allocate(31)==-1&&a.allocate(20)==30,"reuse a hole");
        a.release(30,20);
        a.release(x,30);
        a.release(z,30);
        check(a.used()==0&&a.fragments()==1&&a.peak()==90&&a.allocate(100)==0,"coalesced back to one span");
        boolean doubled=false;
        try { a.release(10,5); a.release(10,5); } catch (IllegalStateException e) { doubled=true; }
        check(doubled,"double free refused");
        check(throwsIae(()->a.release(95,10))&&throwsIae(()->a.allocate(0)),"bad spans refused");
    }

    // ---- replay ----
    private static ByteBuffer vertices(int count, Format f, float seed) {
        ByteBuffer b=ByteBuffer.allocateDirect(count*f.stride()).order(ByteOrder.nativeOrder());
        for (int v=0; v<count; v++) {
            int at=v*f.stride();
            for (int i=0; i<f.stride(); i++) b.put(at+i,(byte)(v*31+i*7+(int)seed));
            b.putFloat(at+f.positionOffset(),seed+v*0.37f);
            b.putFloat(at+f.positionOffset()+4,15.9f-v*0.11f);
            b.putFloat(at+f.positionOffset()+8,v*0.0625f+0.001f);
        }
        return b;
    }
    private static ByteBuffer ints(int... values) {
        ByteBuffer b=ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder());
        for (int i=0; i<values.length; i++) b.putInt(i*4,values[i]);
        return b;
    }
    private static SectionMesh solid(int x, int y, int z, int quads, long version) {
        return new SectionMesh(x,y,z,Layer.SOLID,BLOCK,quads*4,quads*6,Indices.SHARED_QUADS,version);
    }

    private static void replay(Format format) {
        var device=new VkMeshReplay.OffscreenDevice();
        var r=new VkMeshReplay(device,format,1<<20,1<<16);
        check(device.buffers()==2,"vertex and index buffers created");
        check(device.usage(r.vertexBuffer())==(VkMeshReplay.USAGE_VERTEX|VkMeshReplay.USAGE_TRANSFER_DST)
                &&device.usage(r.indexBuffer())==(VkMeshReplay.USAGE_INDEX|VkMeshReplay.USAGE_TRANSFER_DST),"buffer usages");
        ByteBuffer ib=device.map(r.indexBuffer());
        check(ib.getInt(0)==0&&ib.getInt(4)==1&&ib.getInt(8)==2&&ib.getInt(12)==2&&ib.getInt(16)==3&&ib.getInt(20)==0
                &&ib.getInt(24)==4&&ib.getInt(44)==4,"shared quad pattern");

        // Sections: a1, a2 in region (0,0,0); b in region (1,0,0); one translucent per region and a second in region 0.
        Map<SectionMesh,ByteBuffer> sources=new HashMap<>();
        List<SectionMesh> meshes=new ArrayList<>();
        int[][] solids={{0,0,0,1},{1,0,0,2},{8,0,0,1}};
        for (int i=0; i<solids.length; i++) {
            int[] s=solids[i];
            var m=new SectionMesh(s[0],s[1],s[2],Layer.SOLID,format,s[3]*4,s[3]*6,Indices.SHARED_QUADS,i+1);
            ByteBuffer src=vertices(m.vertices(),format,i*3+0.5f);
            src.position(0);
            check(r.upload(m,src,null),"solid upload "+i);
            check(src.position()==0,"source buffer left untouched");
            sources.put(m,src);
            meshes.add(m);
        }
        int[][] translucent={{0,0,0},{8,0,0},{1,0,0}};
        for (int i=0; i<translucent.length; i++) {
            int[] s=translucent[i];
            var m=new SectionMesh(s[0],s[1],s[2],Layer.TRANSLUCENT,format,8,12,Indices.SORTED,10+i);
            ByteBuffer src=vertices(8,format,20+i);
            check(r.upload(m,src,ints(4,5,6,6,7,4,0,1,2,2,3,0)),"translucent upload "+i);
            sources.put(m,src);
            meshes.add(m);
        }
        check(r.uploads==6&&r.verifiedUploads==6&&r.uploadMismatches==0&&r.slots()==6,"uploads verified");
        check(r.maxError<=VkMeshReplay.POSITION_TOLERANCE,"position error");

        // Every byte but the position is copied; the position is rebased by the region offset.
        SectionMesh a2=meshes.get(1);
        ByteBuffer vb=device.map(r.vertexBuffer()), src2=sources.get(a2);
        int base=(int)r.baseVertex(a2)*format.stride();
        for (int v=0; v<a2.vertices(); v++) {
            int o=v*format.stride();
            for (int bt=0; bt<format.stride(); bt++) {
                if (bt>=format.positionOffset()&&bt<format.positionOffset()+12) continue;
                check(vb.get(base+o+bt)==src2.get(o+bt),"attribute bytes copied");
            }
            check(vb.getFloat(base+o+format.positionOffset())==src2.getFloat(o+format.positionOffset())+16f,"x rebased by 16");
            check(vb.getFloat(base+o+format.positionOffset()+4)==src2.getFloat(o+format.positionOffset()+4),"y unchanged at dy 0");
        }

        // A frame through the store: solid list a1, b, a2 (+1 unknown); translucent in blend order t0 (r0), t1 (r1), t2 (r0).
        MeshStore store=new MeshStore(e->r.drop(e.mesh()));
        Object[] tokens=new Object[meshes.size()];
        for (int i=0; i<meshes.size(); i++) { tokens[i]=new Object(); store.put(meshes.get(i),tokens[i]); }
        EnumMap<Layer,List<Object>> draws=new EnumMap<>(Layer.class);
        draws.put(Layer.SOLID,Arrays.asList(tokens[0],tokens[2],tokens[1],new Object()));
        draws.put(Layer.TRANSLUCENT,Arrays.asList(tokens[3],tokens[4],tokens[5]));
        Frame f=store.frame(1,"test","vanilla",draws);
        var out=r.replay(f,null);
        check(out.commands()==6&&out.missing()==0&&out.culledRegions()==0,"all visible sections replayed");
        List<VkMeshReplay.Draw> d=out.draws();
        check(d.size()==5,"2 solid region draws + 3 translucent runs, got "+d.size());
        check(d.get(0).layer()==Layer.SOLID&&d.get(0).drawCount()==2&&d.get(0).commandOffset()==0&&d.get(0).regionSlot()==0,"solid region 0 grouped");
        check(d.get(1).drawCount()==1&&d.get(1).commandOffset()==2*VkMeshReplay.COMMAND_BYTES&&d.get(1).regionSlot()==1,"solid region 1");
        check(d.get(2).layer()==Layer.TRANSLUCENT&&d.get(2).regionSlot()==0&&d.get(3).regionSlot()==1&&d.get(4).regionSlot()==0,"blend order kept");
        check(r.verifiedFrames==1&&r.commandMismatches==0&&r.decodedIndices==6+12+6+12*3,"commands decoded back");
        walk(r,device,f,d,sources,format);

        // Culling: region (1,0,0) hidden; the translucent runs either side of it merge (blend order unchanged).
        var culled=r.replay(f,(x0,y0,z0,x1,y1,z1)->x0<128);
        check(culled.culledRegions()==2&&culled.commands()==4&&culled.draws().size()==2,"culled region skipped");
        walk(r,device,f,culled.draws(),sources,format);

        // Re-sort: the translucent slot's indices are rewritten in place; a bad index drops the slot.
        SectionMesh t0=meshes.get(3);
        check(r.resort(t0,ints(0,1,2,2,3,0,4,5,6,6,7,4))&&r.resorts==1,"resort");
        check(r.replay(f,null).commands()==6&&r.commandMismatches==0,"resorted frame decodes");
        walk(r,device,f,r.replay(f,null).draws(),sources,format);
        check(!r.resort(t0,ints(0,1,2,2,3,0,4,5,6,6,7,8))&&r.resortsRefused==1&&!r.has(t0),"bad resort drops the slot");
        check(r.replay(f,null).missing()==1,"dropped slot is missing, not drawn wrong");

        // Removal through the store frees the slot; a stale drop never frees a newer upload.
        store.removeToken(tokens[0]);
        check(!r.has(meshes.get(0))&&r.slots()==4,"store removal frees the slot");
        var newer=new SectionMesh(1,0,0,Layer.SOLID,format,4,6,Indices.SHARED_QUADS,99);
        check(r.upload(newer,vertices(4,format,9),null)&&!r.drop(a2)&&r.has(newer),"stale drop ignored");
        r.close();
        check(device.buffers()==0&&device.bytes()==0,"close destroys every buffer");
    }

    /** Executes the draws on the CPU: every index of every command lands on a world position equal to the source's. */
    private static void walk(VkMeshReplay r, VkMeshReplay.OffscreenDevice device, Frame f, List<VkMeshReplay.Draw> draws,
                             Map<SectionMesh,ByteBuffer> sources, Format format) {
        ByteBuffer ind=device.map(r.indirectBuffer()), ib=device.map(r.indexBuffer()), vb=device.map(r.vertexBuffer());
        for (VkMeshReplay.Draw d:draws) {
            RegionBounds region=f.layer(d.layer()).regions().get(d.regionSlot());
            check(region.key()==d.region(),"draw names its region slot");
            for (int c=0; c<d.drawCount(); c++) {
                int at=(int)d.commandOffset()+c*VkMeshReplay.COMMAND_BYTES;
                int count=ind.getInt(at), first=ind.getInt(at+8), base=ind.getInt(at+12), slot=ind.getInt(at+16);
                check(ind.getInt(at+4)==1&&slot==d.regionSlot(),"instance count and region slot");
                SectionMesh mesh=null;
                for (SectionMesh m:sources.keySet()) if (m.layer()==d.layer()&&r.baseVertex(m)==base) mesh=m;
                check(mesh!=null&&mesh.indexCount()==count&&mesh.region()==d.region(),"command resolves to a section of its region");
                ByteBuffer src=sources.get(mesh);
                for (int k=0; k<count; k++) {
                    int idx=ib.getInt((first+k)*4);
                    check(idx>=0&&idx<mesh.vertices(),"index inside the section");
                    int p=(base+idx)*format.stride()+format.positionOffset(), s=idx*format.stride()+format.positionOffset();
                    double[] origin={region.originX(),region.originY(),region.originZ()};
                    double[] section={mesh.sectionX()*16,mesh.sectionY()*16,mesh.sectionZ()*16};
                    for (int a=0; a<3; a++) {
                        double world=origin[a]+vb.getFloat(p+a*4), want=section[a]+src.getFloat(s+a*4);
                        check(Math.abs(world-want)<=VkMeshReplay.POSITION_TOLERANCE,"world position "+world+" vs "+want);
                    }
                }
            }
        }
    }

    private static void replayLimits() {
        var device=new VkMeshReplay.OffscreenDevice();
        // Room for 12 vertices only.
        var r=new VkMeshReplay(device,BLOCK,12L*BLOCK.stride(),64);
        check(r.upload(solid(0,0,0,2,1),vertices(8,BLOCK,1),null),"fits");
        check(!r.upload(solid(1,0,0,2,2),vertices(8,BLOCK,1),null)&&r.full==1,"full buffer refused");
        check(!r.upload(new SectionMesh(2,0,0,Layer.SOLID,new Format(28,0),4,6,Indices.SHARED_QUADS,3),vertices(4,new Format(28,0),1),null)
                &&r.refusedFormat==1,"other vertex format refused");
        check(!r.upload(solid(3,0,0,1,4),vertices(2,BLOCK,1),null)&&r.refusedSize==1,"short vertex data refused");
        var t=new SectionMesh(0,0,0,Layer.TRANSLUCENT,BLOCK,4,6,Indices.SORTED,5);
        check(!r.upload(t,vertices(4,BLOCK,1),ints(0,1,2,2,3,4))&&r.refusedIndices==1,"index outside the section refused");
        check(!r.upload(t,vertices(4,BLOCK,1),ints(0,1,2))&&r.refusedIndices==2,"short index data refused");
        // The refused re-upload of section (0,0,0) TRANSLUCENT did not touch the SOLID slot.
        check(r.slots()==1&&r.vertexBytesUsed()==8L*BLOCK.stride(),"refusals leave nothing allocated");
        var big=new SectionMesh(4,0,0,Layer.SOLID,BLOCK,(VkMeshReplay.MAX_QUADS+1)*4,(VkMeshReplay.MAX_QUADS+1)*6,Indices.SHARED_QUADS,6);
        check(!r.upload(big,vertices(4,BLOCK,1),null)&&r.refusedSize==2,"too many quads for the shared pattern");
        check(throwsIae(()->new VkMeshReplay(device,BLOCK,8,64)),"vertex buffer below one vertex");
        r.close();
        boolean closed=false;
        try { r.upload(solid(0,0,0,1,7),vertices(4,BLOCK,1),null); } catch (IllegalStateException e) { closed=true; }
        check(closed&&device.buffers()==0,"closed replay refuses work");
    }

    /** A device that fails on request: the Nth create (as direct memory does, with OutOfMemoryError) or every map. */
    private static final class FaultyDevice implements VkMeshReplay.Device {
        final VkMeshReplay.OffscreenDevice inner=new VkMeshReplay.OffscreenDevice();
        int creates, failAt=-1;
        boolean failMap;
        public long create(String label, long bytes, int usage) {
            if (creates++==failAt) throw new OutOfMemoryError("Direct buffer memory (check)");
            return inner.create(label,bytes,usage);
        }
        public ByteBuffer map(long buffer) {
            if (failMap) throw new IllegalStateException("map failed (check)");
            return inner.map(buffer);
        }
        public void destroy(long buffer) { inner.destroy(buffer); }
    }

    /** A replay that fails to build keeps no buffer, whichever step failed, and the device builds one afterwards. */
    private static void allocationFailure() {
        for (int at=0; at<2; at++) {
            var d=new FaultyDevice();
            d.failAt=at;
            boolean oom=false;
            try { new VkMeshReplay(d,BLOCK,1<<20,1<<16); } catch (OutOfMemoryError e) { oom=true; }
            check(oom&&d.inner.buffers()==0&&d.inner.bytes()==0,"allocation failure at buffer "+at+" leaves nothing allocated");
        }
        var d=new FaultyDevice();
        d.failMap=true;
        boolean failed=false;
        try { new VkMeshReplay(d,BLOCK,1<<20,1<<16); } catch (IllegalStateException e) { failed=true; }
        check(failed&&d.inner.buffers()==0&&d.inner.bytes()==0,"failure after both buffers exist frees both");
        d.failMap=false;
        var r=new VkMeshReplay(d,BLOCK,1<<20,1<<16);
        check(d.inner.buffers()==2&&r.upload(solid(0,0,0,1,1),vertices(4,BLOCK,1),null),"recovers after a failed build");
        // A failed indirect-buffer growth keeps nothing new either.
        d.failAt=d.creates;
        EnumMap<Layer,List<Object>> draws=new EnumMap<>(Layer.class);
        Object token=new Object();
        MeshStore store=new MeshStore(null);
        store.put(solid(0,0,0,1,1),token);
        draws.put(Layer.SOLID,List.of(token));
        boolean grown=false;
        try { r.replay(store.frame(1,"test","vanilla",draws),null); } catch (OutOfMemoryError e) { grown=true; }
        check(grown&&d.inner.buffers()==2,"failed indirect allocation leaks nothing");
        r.close();
        check(d.inner.buffers()==0&&d.inner.bytes()==0,"closed after recovery");
    }

    /**
     * terraincontract with vesperterrain on: both RETURN handlers of renderBlockLayers call the capture, the M16 planner
     * then replaces the SOLID/CUTOUT lists. Whichever order Mixin placed them in, exactly one capture happens and it
     * sees vanilla's full lists.
     */
    private static void combinedCapture() {
        Object s1=new Object(), s2=new Object(), s3=new Object(), c1=new Object(), c2=new Object();
        for (boolean plannerFirst:new boolean[]{true,false}) {
            EnumMap<Layer,List<Object>> map=new EnumMap<>(Layer.class);
            map.put(Layer.SOLID,List.of(s1,s2,s3));
            map.put(Layer.CUTOUT,List.of(c1,c2));
            List<Map<Layer,List<Object>>> captured=new ArrayList<>();
            Runnable contract=()->{
                if (!TerrainBridge.takeFrame()) return;
                EnumMap<Layer,List<Object>> copy=new EnumMap<>(Layer.class);
                for (Map.Entry<Layer,List<Object>> e:map.entrySet()) copy.put(e.getKey(),new ArrayList<>(e.getValue()));
                captured.add(copy);
            };
            Runnable planner=()->{
                contract.run(); // VesperTerrain.plan's first line
                map.put(Layer.SOLID,List.of(s3)); // the M16 planner keeps only what vanilla still draws
                map.put(Layer.CUTOUT,List.of());
            };
            TerrainBridge.armFrame(); // HEAD
            if (plannerFirst) { planner.run(); contract.run(); } else { contract.run(); planner.run(); }
            String order=plannerFirst?"planner first":"contract first";
            check(captured.size()==1,order+": captured once, got "+captured.size());
            check(captured.get(0).get(Layer.SOLID).equals(List.of(s1,s2,s3))&&captured.get(0).get(Layer.CUTOUT).equals(List.of(c1,c2)),
                    order+": vanilla's full lists");
            check(!TerrainBridge.takeFrame(),order+": nothing more until the next HEAD");
        }
    }

    /** Vanilla drawing the translucent list in its own order or reversed: the contract publishes the draw order. */
    private static void translucentOrder() {
        Object a=new Object(), b=new Object(), c=new Object();
        var idx=TranslucentOrder.indexOf(List.of(a,b,c));
        check(TranslucentOrder.direction(List.of(a,b,c),idx)==TranslucentOrder.LIST,"whole list in order");
        check(TranslucentOrder.direction(List.of(c,b,a),idx)==TranslucentOrder.REVERSED,"whole list reversed");
        check(TranslucentOrder.direction(List.of(a,c),idx)==TranslucentOrder.LIST
                &&TranslucentOrder.direction(List.of(c,a),idx)==TranslucentOrder.REVERSED,"segments with taken sections between");
        check(TranslucentOrder.direction(List.of(a),idx)==TranslucentOrder.UNKNOWN,"one section has no direction");
        check(TranslucentOrder.direction(List.of(a,c,b),idx)==TranslucentOrder.UNKNOWN,"not monotonic");
        check(TranslucentOrder.direction(List.of(a,new Object()),idx)==TranslucentOrder.UNKNOWN,"another layer's draw");
        check(TranslucentOrder.direction(List.of(a,a),idx)==TranslucentOrder.UNKNOWN,"repeated section");
        check(TranslucentOrder.indexOf(Arrays.asList(a,a))==null&&TranslucentOrder.indexOf(List.of(a))==null
                &&TranslucentOrder.indexOf(Arrays.asList(a,null))==null,"no usable index");

        for (int vanilla:new int[]{TranslucentOrder.LIST,TranslucentOrder.REVERSED}) {
            String name=vanilla==TranslucentOrder.LIST?"list order":"reversed";
            var device=new VkMeshReplay.OffscreenDevice();
            var r=new VkMeshReplay(device,BLOCK,1<<20,1<<16);
            MeshStore store=new MeshStore(e->r.drop(e.mesh()));
            // Regions 0, 1, 0 in list order.
            int[][] at={{0,0,0},{8,0,0},{1,0,0}};
            SectionMesh[] meshes=new SectionMesh[3];
            Object[] tokens=new Object[3];
            for (int i=0; i<3; i++) {
                meshes[i]=new SectionMesh(at[i][0],at[i][1],at[i][2],Layer.TRANSLUCENT,BLOCK,8,12,Indices.SORTED,i+1);
                check(r.upload(meshes[i],vertices(8,BLOCK,i),ints(4,5,6,6,7,4,0,1,2,2,3,0)),name+": upload "+i);
                tokens[i]=new Object();
                store.put(meshes[i],tokens[i]);
            }
            List<Object> list=List.of(tokens);
            List<Object> drawn=new ArrayList<>(list);
            if (vanilla==TranslucentOrder.REVERSED) Collections.reverse(drawn);
            EnumMap<Layer,List<Object>> draws=new EnumMap<>(Layer.class);
            draws.put(Layer.TRANSLUCENT,list);
            var o=new TranslucentOrder();

            // Frame 1: the direction is unknown, so the translucent list is withheld, never replayed in a guessed order.
            Frame f1=store.frame(1,"test","vanilla",o.capture(draws));
            check(f1.layer(Layer.TRANSLUCENT)==null&&o.unordered==1&&o.watching(),name+": withheld until the order is seen");
            check(r.replay(f1,null).commands()==0,name+": nothing replayed");
            // Vanilla draws a segment (the M16 path), then the whole list: both show the direction.
            check(!o.drawn(drawn.subList(0,2),1)&&o.order()==vanilla&&!o.drawn(drawn,1)&&o.frames==1,name+": direction learned");

            // Frame 2: published, and replayed, in vanilla's draw order.
            Frame f2=store.frame(2,"test","vanilla",o.capture(draws));
            long[] want=new long[3];
            for (int i=0; i<3; i++) want[i]=store.byToken(drawn.get(i)).mesh().key();
            check(Arrays.equals(f2.layer(Layer.TRANSLUCENT).sections(),want),name+": sections in draw order");
            var out=r.replay(f2,null);
            check(out.commands()==3&&out.draws().size()==3&&r.commandMismatches==0,name+": three runs");
            ByteBuffer ind=device.map(r.indirectBuffer());
            for (int i=0; i<3; i++) {
                SectionMesh m=store.byToken(drawn.get(i)).mesh();
                check(ind.getInt(i*VkMeshReplay.COMMAND_BYTES+12)==r.baseVertex(m),name+": command "+i+" is draw position "+i);
            }
            check(!o.drawn(drawn,2)&&o.flips==0,name+": consistent draws are no flip");
            List<Object> against=new ArrayList<>(drawn);
            Collections.reverse(against);
            check(o.drawn(against.subList(1,3),2)&&o.flips==1&&o.frames==2,name+": a draw against the known order is a flip");
            r.close();

            // One section: no order to know, published even before any draw.
            var fresh=new TranslucentOrder();
            EnumMap<Layer,List<Object>> one=new EnumMap<>(Layer.class);
            one.put(Layer.TRANSLUCENT,List.of(tokens[0]));
            check(fresh.capture(one)==one&&fresh.unordered==0&&!fresh.watching(),name+": single section passes");
        }

        // Verification window: after VERIFY_FRAMES observed frames the list is no longer watched.
        var v=new TranslucentOrder();
        EnumMap<Layer,List<Object>> draws=new EnumMap<>(Layer.class);
        draws.put(Layer.TRANSLUCENT,List.of(a,b,c));
        for (int i=0; i<TranslucentOrder.VERIFY_FRAMES; i++) { v.capture(draws); v.drawn(List.of(a,b),i); v.drawn(List.of(b,c),i); }
        check(v.frames==TranslucentOrder.VERIFY_FRAMES,"one observed frame per frame, however many segments");
        v.capture(draws);
        check(!v.watching()&&v.order()==TranslucentOrder.LIST,"verification window ends");
    }

    private static void indices() {
        check(TerrainBridge.indexSize(12,6,2)==2&&TerrainBridge.indexSize(24,6,2)==4&&TerrainBridge.indexSize(24,6,4)==4
                &&TerrainBridge.indexSize(12,6,4)==2&&TerrainBridge.indexSize(10,6,2)==2,"index size");
        ByteBuffer shorts=ByteBuffer.allocateDirect(14).order(ByteOrder.nativeOrder());
        shorts.putShort(0,(short)99);
        int[] want={0,1,2,2,3,65535};
        for (int i=0; i<6; i++) shorts.putShort(2+i*2,(short)want[i]);
        shorts.position(2);
        ByteBuffer w=TerrainBridge.widen(shorts,6,2);
        check(w!=null&&w.remaining()==24&&w.order()==ByteOrder.nativeOrder(),"widened");
        for (int i=0; i<6; i++) check(w.getInt(i*4)==want[i],"widened value "+i);
        check(shorts.position()==2,"source untouched");
        check(TerrainBridge.widen(shorts,7,2)==null&&TerrainBridge.widen(shorts,6,3)==null&&TerrainBridge.widen(null,6,2)==null,"widen refusals");
    }

    /** Records what the contract hands a mesh sink (vkterrain's seam), reading the buffers during the call only. */
    static class RecordingSink implements TerrainBridge.MeshSink {
        final List<long[]> uploads=new ArrayList<>(), drops=new ArrayList<>();
        final List<int[]> resorts=new ArrayList<>();
        final List<long[][]> frames=new ArrayList<>();
        int repeats;
        boolean holdsLists=true;
        String stopped;
        public void uploaded(long key, int layer, int stride, int positionOffset, int vertices, int indexCount,
                             ByteBuffer vertexBytes, ByteBuffer sortedInts) {
            uploads.add(new long[]{key,layer,stride,positionOffset,vertices,indexCount,vertexBytes.remaining(),
                    sortedInts==null?-1:sortedInts.getInt(sortedInts.position())});
        }
        public void resorted(long key, int indexCount, ByteBuffer sortedInts) {
            resorts.add(new int[]{(int)key,indexCount,sortedInts.getInt(sortedInts.position()),
                    sortedInts.getInt(sortedInts.position()+(indexCount-1)*4)});
        }
        public void dropped(long key, int layer) { drops.add(new long[]{key,layer}); }
        public void visible(long serial, long[] solid, long[] cutout, long[] translucent) {
            frames.add(new long[][]{{serial},solid,cutout,translucent});
        }
        public boolean repeated(long serial) {
            if (holdsLists) repeats++;
            return holdsLists;
        }
        public void producerStopped(String why) { stopped=why; }
        boolean dropped(long key, Layer layer) {
            for (long[] d:drops) if (d[0]==key&&d[1]==layer.ordinal()) return true;
            return false;
        }
    }

    /** The module flow with the game's own entry points (offscreen replay on, a mesh sink registered), then its engagement rules. */
    private static void module() {
        var on=new Modules.State(true,"explicit on");
        var off=new Modules.State(false,"explicit off");
        check(TerrainBridge.engagement(off,null,0,0,0)==off,"off passes through");
        check(TerrainBridge.engagement(on,null,0,0,0).reason().equals("awaiting section uploads"),"needs uploads");
        check(TerrainBridge.engagement(on,null,1,0,0).reason().equals("awaiting frame visibility lists"),"needs frames");
        check(!TerrainBridge.engagement(on,null,1,1,0).on(),"needs resolved sections");
        check(TerrainBridge.engagement(on,null,1,1,1)==on,"engaged");
        check(TerrainBridge.engagement(on,"x",1,1,1).equals(new Modules.State(false,"stopped: x")),"failure is not engaged");
        check(TerrainBridge.replayState(false,null,null).startsWith("off"),"replay off by default");
        check(!TerrainBridge.replayAllowed(null,false)&&!TerrainBridge.replayAllowed("false",false)
                &&TerrainBridge.replayAllowed("true",false),"replay needs its switch");
        check(!TerrainBridge.replayAllowed("true",true)&&TerrainBridge.replayAllowed("bench",true),"a benchmark must name the replay");
        String capMb=System.getProperty(TerrainBridge.REPLAY_MB_KEY);
        try {
            System.setProperty(TerrainBridge.REPLAY_MB_KEY,"4096");
            check(TerrainBridge.replayMb()==TerrainBridge.MAX_REPLAY_MB,"replay memory capped");
        } finally {
            if (capMb==null) System.clearProperty(TerrainBridge.REPLAY_MB_KEY); else System.setProperty(TerrainBridge.REPLAY_MB_KEY,capMb);
        }

        if (!TerrainBridge.active()||TerrainBridge.uploads!=0) return; // only on a fresh JVM
        String key=TerrainBridge.REPLAY_KEY, mb=TerrainBridge.REPLAY_MB_KEY;
        String extras="vesper.bench.requireExtras";
        String oldKey=System.getProperty(key), oldMb=System.getProperty(mb), oldExtras=System.getProperty(extras);
        System.clearProperty(extras);
        System.setProperty(key,"true");
        System.setProperty(mb,"16");
        TerrainBridge.MeshSink oldSink=TerrainBridge.sink();
        RecordingSink sink=new RecordingSink();
        TerrainBridge.sink(sink);
        try {
            check(!TerrainBridge.unsink(new RecordingSink())&&TerrainBridge.sink()==sink,"only the registered sink unregisters");
            check(TerrainBridge.replayState(true,null,null).equals("awaiting first mesh"),"replay awaits a mesh");
            Object ta=new Object(), tb=new Object(), tt=new Object();
            var a=new SectionMesh(0,0,0,Layer.SOLID,BLOCK,4,6,Indices.SHARED_QUADS,TerrainBridge.nextVersion());
            TerrainBridge.beginUpload(Layer.SOLID,a.key(),a,vertices(4,BLOCK,1),null);
            TerrainBridge.endUpload(Layer.SOLID,ta);
            // An unpublishable upload (unsupported shape) drops whatever that section had for the layer.
            long bk=TerrainContract.sectionKey(1,0,0);
            var b=new SectionMesh(1,0,0,Layer.SOLID,BLOCK,4,6,Indices.SHARED_QUADS,TerrainBridge.nextVersion());
            TerrainBridge.beginUpload(Layer.SOLID,bk,b,vertices(4,BLOCK,2),null);
            TerrainBridge.endUpload(Layer.SOLID,tb);
            TerrainBridge.beginUpload(Layer.SOLID,bk,null,null,null);
            TerrainBridge.endUpload(Layer.SOLID,tb);
            var t=new SectionMesh(0,0,0,Layer.TRANSLUCENT,BLOCK,8,12,Indices.SORTED,TerrainBridge.nextVersion());
            TerrainBridge.beginUpload(Layer.TRANSLUCENT,t.key(),t,vertices(8,BLOCK,3),ints(0,1,2,2,3,0,4,5,6,6,7,4));
            // The index upload nested in upload() is not a re-sort.
            TerrainBridge.resorted(tt,t.key(),ints(0,1,2,2,3,0,4,5,6,6,7,4),4);
            TerrainBridge.endUpload(Layer.TRANSLUCENT,tt);
            check(TerrainBridge.uploads==3&&TerrainBridge.uploadsSkipped==1&&TerrainBridge.keyed==3&&TerrainBridge.resortsSeen==0,"uploads published");
            // The sink got every published upload with its bytes, and the unpublishable one as a drop.
            check(sink.uploads.size()==3&&sink.uploads.get(0)[0]==a.key()&&sink.uploads.get(0)[1]==0&&sink.uploads.get(0)[2]==32
                    &&sink.uploads.get(0)[4]==4&&sink.uploads.get(0)[6]==4L*32&&sink.uploads.get(1)[0]==bk
                    &&sink.uploads.get(2)[1]==2&&sink.uploads.get(2)[5]==12&&sink.uploads.get(2)[7]==0,"sink uploads");
            check(sink.dropped(bk,Layer.SOLID)&&!sink.dropped(a.key(),Layer.SOLID)&&sink.resorts.isEmpty(),"sink drop of the unpublishable upload");
            ByteBuffer shortsResort=ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder());
            int[] order={4,5,6,6,7,4,0,1,2,2,3,0};
            for (int i=0; i<12; i++) shortsResort.putShort(i*2,(short)order[i]);
            TerrainBridge.resorted(tt,t.key(),shortsResort,2);
            check(TerrainBridge.resortsSeen==1&&TerrainBridge.resortsReplayed==1,"re-sort replayed");
            check(sink.resorts.size()==1&&sink.resorts.get(0)[1]==12&&sink.resorts.get(0)[2]==4&&sink.resorts.get(0)[3]==0,
                    "sink re-sort widened to ints");
            EnumMap<Layer,List<Object>> draws=new EnumMap<>(Layer.class);
            draws.put(Layer.SOLID,Arrays.asList(ta,tb));
            draws.put(Layer.TRANSLUCENT,List.of(tt));
            for (int i=0; i<TerrainBridge.SWEEP_FRAMES; i++) TerrainBridge.frame(draws,token->token==ta&&false);
            Frame last=TerrainBridge.lastFrame();
            // Identical frames keep the first Frame object and the replay's commands; the counters still count every frame.
            check(last!=null&&last.serial()==1&&last.submitter()!=null,"frames published");
            check(TerrainBridge.frames==TerrainBridge.SWEEP_FRAMES&&TerrainBridge.framesReused==TerrainBridge.SWEEP_FRAMES-1,"unchanged frames reused");
            check(TerrainBridge.lastSections==2&&TerrainBridge.lastUnknown==1&&TerrainBridge.lastRegions==2,"b dropped: unknown draw, not a stale mesh");
            // The sink gets the lists once; unchanged frames are only announced (no per-frame copies).
            check(sink.frames.size()==1&&sink.repeats==TerrainBridge.SWEEP_FRAMES-1,"sink lists sent once, then repeated");
            long[][] sf=sink.frames.get(0);
            check(sf[0][0]==1&&Arrays.equals(sf[1],new long[]{a.key()})&&sf[2]==null&&Arrays.equals(sf[3],new long[]{t.key()}),
                    "sink visible keys per layer (null = not drawn)");
            JsonObject entry=new JsonObject();
            var state=TerrainBridge.report(entry,on);
            check(state==on,"module engaged: "+state.reason());
            JsonObject replay=entry.getAsJsonObject("vkmeshreplay");
            check(replay.get("state").getAsString().equals("engaged"),"replay engaged: "+replay.get("state").getAsString());
            check(replay.get("commands").getAsLong()==2L*TerrainBridge.SWEEP_FRAMES&&replay.get("commandMismatches").getAsLong()==0
                    &&replay.get("verifiedUploads").getAsLong()==3
                    &&replay.get("framesRepeated").getAsLong()==TerrainBridge.SWEEP_FRAMES-1,"replay counters");
            // Another draw order, and a list that lost a layer, are new frames.
            var swapped=new EnumMap<Layer,List<Object>>(draws);
            swapped.put(Layer.SOLID,Arrays.asList(tb,ta));
            check(TerrainBridge.unchangedForCheck(draws)&&!TerrainBridge.unchangedForCheck(swapped),"draw order change seen");
            swapped.remove(Layer.SOLID);
            check(!TerrainBridge.unchangedForCheck(swapped),"missing layer seen");
            check(entry.get("sectionsResolved").getAsLong()==2L*TerrainBridge.SWEEP_FRAMES&&entry.get("unknownDraws").getAsLong()==TerrainBridge.SWEEP_FRAMES,"contract counters");
            JsonObject ms=entry.getAsJsonObject("meshSink");
            check(ms.get("registered").getAsBoolean()&&ms.get("uploads").getAsLong()==3&&ms.get("frames").getAsLong()==1
                    &&ms.get("framesRepeated").getAsLong()==TerrainBridge.SWEEP_FRAMES-1&&!ms.has("failure"),"sink counters "+ms);
            // Unchanged frame, but the sink no longer holds the lists, or it is another sink: the full lists again.
            sink.holdsLists=false;
            TerrainBridge.frame(draws,token->false);
            sink.holdsLists=true;
            check(sink.frames.size()==2&&Arrays.equals(sink.frames.get(1)[1],sf[1]),"a sink without the lists gets them again");
            RecordingSink late=new RecordingSink();
            TerrainBridge.sink(late);
            TerrainBridge.frame(draws,token->false);
            check(late.frames.size()==1&&late.repeats==0&&Arrays.equals(late.frames.get(0)[1],sf[1]),"a new sink starts with full lists");
            TerrainBridge.sink(sink);
            TerrainBridge.frame(draws,token->false);
            check(sink.frames.size()==3,"a returning sink starts with full lists");
            // A sweep of closed tokens drops their meshes and replay slots.
            TerrainBridge.frame(draws,token->token==ta);
            check(TerrainBridge.lastSections==2,"sweeps only run every SWEEP_FRAMES frames");
            for (int i=1; i<TerrainBridge.SWEEP_FRAMES; i++) TerrainBridge.frame(draws,token->token==ta);
            check(TerrainBridge.swept==1&&TerrainBridge.lastSections==1&&TerrainBridge.lastUnknown==2,"closed buffer swept");
            check(sink.dropped(a.key(),Layer.SOLID)&&sink.frames.size()==4&&sink.frames.get(3)[1].length==0,
                    "a swept mesh is dropped from the sink and its lists");
            check(entry.get("translucentOrder").getAsString().equals("unknown")&&entry.get("translucentWithheld").getAsLong()==0,
                    "a one-section translucent list needs no order");

            // A re-sort the replay refuses (index outside the section) is dropped and counted once, by the replay.
            TerrainBridge.resorted(tt,t.key(),ints(0,1,2,2,3,0,4,5,6,6,7,9),4);
            JsonObject refused=new JsonObject();
            TerrainBridge.report(refused,on);
            JsonObject rr=refused.getAsJsonObject("vkmeshreplay");
            check(rr.get("resortsDropped").getAsLong()==1&&rr.get("resortsReplayed").getAsLong()==1,"refused re-sort counted once: "+rr.get("resortsDropped"));
            check(sink.resorts.size()==2&&sink.resorts.get(1)[3]==9,"the sink gets the re-sort as published (it validates its own)");

            // A stopped replay frees its buffers at the next render-thread entry; the contract keeps running.
            check(TerrainBridge.deviceBytes()>0,"replay holds its buffers while running");
            TerrainBridge.replayFail("check: forced stop");
            TerrainBridge.frame(draws,token->false);
            check(TerrainBridge.deviceBytes()==0,"stopped replay released its buffers");
            check(TerrainBridge.sink()==sink&&sink.stopped==null,"a stopped replay leaves the sink registered");
            JsonObject stopped=new JsonObject();
            var after=TerrainBridge.report(stopped,on);
            JsonObject sr=stopped.getAsJsonObject("vkmeshreplay");
            check(after==on&&sr.get("state").getAsString().startsWith("stopped: check")&&sr.get("released").getAsBoolean()
                    &&sr.get("deviceBytes").getAsLong()==0,"stopped replay reported and released");
            // The replay verified frames before it stopped: only requireExtras makes that partial run not engaged.
            check(sr.get("verifiedFrames").getAsLong()>0,"stopped after verified frames");
            System.setProperty(extras,"true");
            var partial=TerrainBridge.report(new JsonObject(),on);
            check(!partial.on()&&partial.reason().startsWith("replay: stopped: check"),"partial replay rejected: "+partial.reason());
            System.clearProperty(extras);
            long uploadsBefore=TerrainBridge.uploads;
            TerrainBridge.beginUpload(Layer.SOLID,a.key(),a,vertices(4,BLOCK,1),null);
            TerrainBridge.endUpload(Layer.SOLID,new Object());
            check(TerrainBridge.uploads==uploadsBefore+1&&TerrainBridge.deviceBytes()==0,"contract publishes on, replay stays released");
            check(sink.uploads.size()==4&&TerrainBridge.resortsWanted(),"the sink keeps receiving after the replay stopped");

            // A sink that throws is unregistered; the contract keeps running.
            TerrainBridge.sink(new RecordingSink(){
                @Override public void visible(long serial, long[] s, long[] c, long[] tr) { throw new IllegalStateException("check: sink fault"); }
            });
            TerrainBridge.frame(draws,token->false);
            check(TerrainBridge.sink()==null&&TerrainBridge.active(),"a throwing sink is removed, the contract keeps running");
            check(!TerrainBridge.resortsWanted(),"no replay, no sink: re-sorts not captured");
        } finally {
            TerrainBridge.sink(oldSink);
            if (oldKey==null) System.clearProperty(key); else System.setProperty(key,oldKey);
            if (oldMb==null) System.clearProperty(mb); else System.setProperty(mb,oldMb);
            if (oldExtras==null) System.clearProperty(extras); else System.setProperty(extras,oldExtras);
        }
    }
}
