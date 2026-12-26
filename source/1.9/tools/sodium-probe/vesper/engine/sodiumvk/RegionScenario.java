package vesper.engine.sodiumvk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.gl.arena.GlBufferArena;
import net.caffeinemc.mods.sodium.client.gl.arena.GlBufferSegment;
import net.caffeinemc.mods.sodium.client.gl.arena.PendingUpload;
import net.caffeinemc.mods.sodium.client.gl.arena.staging.FallbackStagingBuffer;
import net.caffeinemc.mods.sodium.client.gl.arena.staging.MappedStagingBuffer;
import net.caffeinemc.mods.sodium.client.gl.arena.staging.StagingBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapping;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferStorageFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferTarget;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferUsage;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.sync.GlFence;
import net.caffeinemc.mods.sodium.client.gl.util.EnumBitField;
import net.caffeinemc.mods.sodium.client.gui.SodiumOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.SharedQuadIndexBuffer;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.util.NativeBuffer;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;
import vesper.engine.vulkan.GpuProgress;
import vesper.engine.vulkan.TerrainLimits;
import vesper.engine.vulkan.VkLost;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Sodium's own buffer code, driven the same way on whatever device its RenderDevice constant holds. SodiumLayerProbe loads
 * this once next to Sodium on OpenGL and once next to Sodium on Vulkan, and compares what run() returns. Every buffer is also
 * checked here against the bytes that were handed to Sodium, so two devices that are wrong in the same way do not pass.
 */
public final class RegionScenario{
    private RegionScenario(){}

    private static final int VERTEX=20, INDEX=4, SECTIONS=RenderRegion.REGION_SIZE;
    private static Random chance;
    /** In place of Math.random in GlBufferArena, which decides by it whether a replaced buffer is kept: the same on both sides. */
    public static double random(){return chance.nextDouble();}

    private static final Map<String,String> out=new LinkedHashMap<>();
    private static Runnable send;
    private static CommandList c;

    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static ByteBuffer noise(Random r,int bytes){
        byte[] b=new byte[bytes];
        r.nextBytes(b);
        return direct(b);
    }
    private static ByteBuffer direct(byte[] b){return ByteBuffer.allocateDirect(b.length).order(ByteOrder.nativeOrder()).put(b).flip();}
    private static byte[] bytes(ByteBuffer b){
        byte[] a=new byte[b.remaining()];
        b.duplicate().get(a);
        return a;
    }
    private static String hash(byte[]... all) throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        for(byte[] b:all)d.update(b);
        return HexFormat.of().formatHex(d.digest(),0,12);
    }

    private static byte[] read(GlBuffer b,long offset,int bytes){
        ByteBuffer to=MemoryUtil.memAlloc(bytes);
        try{
            if(c instanceof SodiumCommands v)v.read(b,offset,to);
            else{
                c.bindBuffer(GlBufferTarget.COPY_READ_BUFFER,b);
                GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER,offset,to);
            }
            return bytes(to);
        }finally{
            MemoryUtil.memFree(to);
        }
    }
    private static void same(String what,byte[] is,byte[] wanted) throws Exception{
        int at=Arrays.mismatch(is,wanted);
        check(at<0,what+": byte "+at+" of "+wanted.length+" is wrong");
        out.put(what,wanted.length+" bytes "+hash(is));
    }

    /**
     * frame: sends off the recorded work, as the end of a frame does. mapped: Sodium's staging buffer in persistently mapped
     * memory instead of the simple one. fault: one byte in a finished arena is changed, which has to be found.
     */
    public static Map<String,String> run(Runnable frame,boolean mapped,boolean fault) throws Exception{
        send=frame;
        out.clear();
        chance=new Random(7);
        // The in-memory defaults; nothing is read from disk.
        var options=SodiumClientMod.class.getDeclaredField("OPTIONS");
        options.setAccessible(true);
        options.set(null,SodiumOptions.defaults());
        RenderDevice.enterManagedCode();
        try{
            c=RenderDevice.INSTANCE.createCommandList();
            if(!fault){
                order();
                mappings();
                persistent();
                remapped();
                fences();
                quads();
                fades();
            }
            regions(mapped,fault);
        }finally{
            RenderDevice.exitManagedCode();
        }
        return new LinkedHashMap<>(out);
    }

    /** Copies see what was in a buffer at their place in the order, whatever happens to it afterwards. */
    private static void order() throws Exception{
        Random r=new Random(1);
        ByteBuffer a=noise(r,4096), b=noise(r,4096), d=noise(r,4096), part=noise(r,300);
        GlMutableBuffer from=c.createMutableBuffer(), to=c.createMutableBuffer();
        c.uploadData(to,d,GlBufferUsage.STATIC_DRAW);
        for(GlBufferUsage usage:new GlBufferUsage[]{GlBufferUsage.STREAM_COPY,GlBufferUsage.STATIC_DRAW}){
            c.uploadData(from,a,usage);
            c.copyBufferSubData(from,to,100,0,1000);
            c.uploadDataToOffset(from,120,MemoryUtil.memAddress(part),300);
            c.copyBufferSubData(from,to,100,1001,1000);
            c.uploadData(from,b,usage);
            c.copyBufferSubData(from,to,96,2500,1000);
            check(from.getSize()==4096,"size after an upload");
            byte[] want=bytes(d), changed=bytes(a);
            System.arraycopy(changed,100,want,0,1000);
            System.arraycopy(bytes(part),0,changed,120,300);
            System.arraycopy(changed,100,want,1001,1000);
            System.arraycopy(bytes(b),96,want,2500,1000);
            same("order of copies, "+usage,read(to,0,4096),want);
        }
        // A deleted source still reaches its copy; a copy inside one buffer.
        c.copyBufferSubData(from,to,0,0,512);
        c.deleteBuffer(from);
        c.copyBufferSubData(to,to,0,3000,512);
        send.run();
        same("copy from a deleted buffer",read(to,0,512),Arrays.copyOf(bytes(b),512));
        same("copy inside a buffer",read(to,3000,512),Arrays.copyOf(bytes(b),512));
        c.allocateStorage(to,0,GlBufferUsage.STREAM_COPY);
        check(to.getSize()==0,"size of an empty buffer");
        c.deleteBuffer(to);
        boolean refused=false;
        try{to.handle();}catch(IllegalStateException e){refused=true;}
        check(refused,"a deleted buffer has no handle");
    }

    private static void mappings() throws Exception{
        Random r=new Random(2);
        ByteBuffer a=noise(r,2048), part=noise(r,128);
        GlMutableBuffer b=c.createMutableBuffer();
        c.uploadData(b,a,GlBufferUsage.STATIC_DRAW);
        byte[] want=bytes(a);
        GlBufferMapping m=c.mapBuffer(b,256,512,EnumBitField.of(GlBufferMapFlags.WRITE));
        m.write(part,64);
        c.unmap(m);
        System.arraycopy(bytes(part),0,want,256+64,128);
        same("a mapping keeps what is not written",read(b,0,2048),want);
        m=c.mapBuffer(b,1024,512,EnumBitField.of(GlBufferMapFlags.WRITE,GlBufferMapFlags.EXPLICIT_FLUSH));
        m.write(part,100);
        c.flushMappedRange(m,100,128);
        c.unmap(m);
        System.arraycopy(bytes(part),0,want,1024+100,128);
        same("a mapping flushed by hand",read(b,0,2048),want);
        m=c.mapBuffer(b,8,1000,EnumBitField.of(GlBufferMapFlags.READ));
        same("a mapping for reading",bytes(m.getMemoryBuffer()),Arrays.copyOfRange(want,8,1008));
        // Deleting ends the mapping.
        c.deleteBuffer(b);
        check(m.isDisposed(),"the mapping of a deleted buffer is closed");
    }

    private static void finished(GlFence f) throws Exception{
        send.run();
        for(long end=System.nanoTime()+5_000_000_000L;!f.isCompleted();Thread.sleep(0,100_000))check(System.nanoTime()<end,"a fence was not reached within 5 s");
        f.delete();
    }
    /** Memory that stays mapped while the GPU copies from it, reused after a fence. */
    private static void persistent() throws Exception{
        Random r=new Random(3);
        int n=1<<16;
        var b=c.createImmutableBuffer(n,EnumBitField.of(GlBufferStorageFlags.PERSISTENT,GlBufferStorageFlags.CLIENT_STORAGE,GlBufferStorageFlags.MAP_WRITE));
        GlBufferMapping m=c.mapBuffer(b,0,n,EnumBitField.of(GlBufferMapFlags.PERSISTENT,GlBufferMapFlags.WRITE,GlBufferMapFlags.EXPLICIT_FLUSH,GlBufferMapFlags.INVALIDATE_BUFFER));
        GlMutableBuffer to=c.createMutableBuffer();
        c.allocateStorage(to,40L*n,GlBufferUsage.STATIC_DRAW);
        List<byte[]> all=new ArrayList<>();
        for(int i=0;i<40;i++){
            ByteBuffer x=noise(r,n);
            all.add(bytes(x));
            m.write(x,0);
            c.flushMappedRange(m,0,n);
            c.copyBufferSubData(b,to,0,(long)i*n,n);
            GlFence f=c.createFence();
            if(i%2==0)finished(f);
            else{f.sync();f.delete();}
        }
        ByteBuffer want=ByteBuffer.allocate(40*n);
        all.forEach(want::put);
        same("persistent memory reused 40 times",read(to,0,40*n),want.array());
        c.unmap(m);
        c.deleteBuffer(b);
        c.deleteBuffer(to);
    }

    /**
     * Persistent memory mapped again, without a fence, while copies from it and into it are still to come: not sent off yet, or
     * just sent off. The copies must not see what is written through the new mapping, nor overwrite it.
     */
    private static void remapped() throws Exception{
        Random r=new Random(5);
        int n=1<<20;
        for(boolean sent:new boolean[]{false,true})for(boolean discards:new boolean[]{false,true}){
            String when=(sent?"sent":"recorded")+(discards?", contents given up":"");
            var flags=discards?EnumBitField.of(GlBufferMapFlags.PERSISTENT,GlBufferMapFlags.WRITE,GlBufferMapFlags.EXPLICIT_FLUSH,GlBufferMapFlags.INVALIDATE_BUFFER)
                    :EnumBitField.of(GlBufferMapFlags.PERSISTENT,GlBufferMapFlags.WRITE,GlBufferMapFlags.EXPLICIT_FLUSH);
            var b=c.createImmutableBuffer(n,EnumBitField.of(GlBufferStorageFlags.PERSISTENT,GlBufferStorageFlags.MAP_WRITE));
            GlMutableBuffer to=c.createMutableBuffer(), other=c.createMutableBuffer();
            ByteBuffer first=noise(r,n), second=noise(r,n), third=noise(r,n), last=noise(r,n);
            c.allocateStorage(to,8L*n,GlBufferUsage.STATIC_DRAW);
            c.uploadData(other,third,GlBufferUsage.STATIC_DRAW);
            GlBufferMapping m=c.mapBuffer(b,0,n,flags);
            m.write(first,0);
            c.flushMappedRange(m,0,n);
            c.unmap(m);
            for(int i=0;i<8;i++)c.copyBufferSubData(b,to,0,(long)i*n,n);
            if(sent)send.run();
            m=c.mapBuffer(b,0,n,flags);
            m.write(second,0);
            c.flushMappedRange(m,0,n);
            c.unmap(m);
            ByteBuffer want=ByteBuffer.allocate(8*n);
            for(int i=0;i<8;i++)want.put(bytes(first));
            same("mapped again while read, "+when,read(to,0,8*n),want.array());
            same("written after mapping again, "+when,read(b,0,n),bytes(second));
            c.copyBufferSubData(other,b,0,0,n);
            if(sent)send.run();
            m=c.mapBuffer(b,0,n,flags);
            m.write(last,0);
            c.flushMappedRange(m,0,n);
            c.unmap(m);
            same("mapped again while written, "+when,read(b,0,n),bytes(last));
            c.deleteBuffer(b);
            c.deleteBuffer(to);
            c.deleteBuffer(other);
        }
    }

    /**
     * Fences made while nothing is recorded: they are behind the last batch, and nothing more has to be sent off for them. Only
     * Vulkan promises that here; an OpenGL fence nobody flushes may stay open.
     */
    private static void fences() throws Exception{
        if(c instanceof SodiumCommands){
            GlMutableBuffer b=c.createMutableBuffer();
            c.uploadData(b,noise(new Random(6),4096),GlBufferUsage.STATIC_DRAW);
            read(b,0,4096);   // sends off everything and waits for it
            GlFence idle=c.createFence();
            check(idle.isCompleted(),"a fence made while the GPU is idle is reached at once");
            idle.sync();
            check(idle.isCompleted(),"an idle fence is reached after waiting for it");
            c.copyBufferSubData(b,b,0,2048,2048);
            GlFence recorded=c.createFence();
            check(!recorded.isCompleted(),"a fence is not reached before its work is sent off");
            check(idle.isCompleted(),"an idle fence does not wait for later work");
            send.run();
            GlFence behind=c.createFence();
            for(long end=System.nanoTime()+5_000_000_000L;!behind.isCompleted();Thread.sleep(0,100_000))
                check(System.nanoTime()<end,"a fence made after sending was not reached within 5 s, though nothing else is recorded");
            check(recorded.isCompleted(),"a fence is reached with its batch");
            c.copyBufferSubData(b,b,0,2048,2048);
            GlFence waited=c.createFence();
            waited.sync();
            check(waited.isCompleted(),"a fence is reached after waiting for it");
            c.deleteBuffer(b);
            // A wait that is too short for so much copying. It tells nobody, so it must not end before the GPU is done.
            GlMutableBuffer big=c.createMutableBuffer(), other=c.createMutableBuffer();
            int n=32<<20;
            c.allocateStorage(big,n,GlBufferUsage.STATIC_DRAW);
            c.allocateStorage(other,n,GlBufferUsage.STATIC_DRAW);
            for(long ns:new long[]{0,1,1000,-1}){
                for(int i=0;i<8;i++)c.copyBufferSubData(i%2==0?big:other,i%2==0?other:big,0,0,n);
                GlFence soon=c.createFence();
                soon.sync(ns);
                check(soon.isCompleted(),"a wait of "+ns+" ns ended before the GPU was done");
                soon.delete();
            }
            c.deleteBuffer(big);
            c.deleteBuffer(other);
        }
        out.put("fences without recorded work","checked on Vulkan");
    }

    /**
     * On Vulkan only: a fence whose first wait runs out, whatever the GPU's speed, because that wait is pretended. sync() must not return
     * before the batch is known to be done: a second wait has to see to that, or the loss it reports has to reach the caller. `doomed` is
     * another device, which is lost here.
     */
    public static void waits(VulkanGpu gpu,VulkanGpu doomed){
        for(long ns:new long[]{0,1000,1_000_000_000}){
            SodiumCommands commands=new SodiumCommands(gpu);
            GlMutableBuffer b=copying(gpu,commands);
            GlFence f=commands.createFence();
            TerrainLimits.nextWaitRunsOut(gpu,false);
            f.sync(ns);
            check(TerrainLimits.waitsLeft(gpu)==0,"the first wait of "+ns+" ns was not made");
            // Asking again would be told "not yet": only what the second wait has found out can say yes.
            TerrainLimits.nextWaitRunsOut(gpu,false);
            check(f.isCompleted(),"a wait of "+ns+" ns that ran out was not followed by one that lasts until the GPU is done");
            check(TerrainLimits.waitsLeft(gpu)==1,"a fence that was reached asks the GPU again");
            f.delete();
            commands.deleteBuffer(b);
        }
        SodiumCommands commands=new SodiumCommands(doomed);
        GlMutableBuffer b=copying(doomed,commands);
        GlFence f=commands.createFence();
        TerrainLimits.nextWaitRunsOut(doomed,true);
        VkLost lost=null;
        try{f.sync(0);}catch(VkLost e){lost=e;}
        check(TerrainLimits.waitsLeft(doomed)==0,"the second wait was not made");
        check(lost!=null&&!TerrainLimits.alive(doomed),"a device lost in the second wait does not reach who waits for the fence");
        commands.deleteBuffer(b);
    }
    /** A buffer with one copy recorded, and nothing else left at the GPU. */
    private static GlMutableBuffer copying(VulkanGpu gpu,SodiumCommands commands){
        GlMutableBuffer b=commands.createMutableBuffer();
        commands.uploadData(b,noise(new Random(8),4096),GlBufferUsage.STATIC_DRAW);
        check(GpuProgress.await(gpu,GpuProgress.mark(gpu),Long.MAX_VALUE),"the GPU is idle");
        commands.copyBufferSubData(b,b,0,2048,2048);
        return b;
    }

    /** The shared index pattern, growing. */
    private static void quads() throws Exception{
        for(var type:SharedQuadIndexBuffer.IndexType.values()){
            var q=new SharedQuadIndexBuffer(c,type);
            for(int elements:new int[]{6,60_000,type.getMaxElementCount()>100_000?1_200_000:type.getMaxElementCount()}){
                elements=elements/6*6;   // whole quads
                q.ensureCapacity(c,elements);
                int bytes=elements*type.getBytesPerElement();
                ByteBuffer want=ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
                type.createIndexBuffer(want,elements/6);
                same("shared indices "+type+" for "+elements,read(q.getBufferObject(),0,bytes),bytes(want.clear()));
            }
            q.delete(c);
        }
    }

    /** The fade times of a region's sections, which Sodium keeps in a buffer of its own. */
    private static void fades() throws Exception{
        StagingBuffer staging=new FallbackStagingBuffer(c);
        RenderRegion region=new RenderRegion(1,0,1,staging);
        var res=region.createResources(c);
        int[] times=new int[SECTIONS];
        for(int round=0;round<3;round++){
            for(int i=round;i<SECTIONS;i+=3)res.writeMeshTimes(i,times[i]=1000*round+i);
            ByteBuffer want=ByteBuffer.allocate(4*SECTIONS).order(ByteOrder.nativeOrder());
            for(int t:times)want.putInt(t);
            GlBuffer b=res.prepareChunkData(c);
            byte[] is=read(b,0,4*SECTIONS);
            // Untouched sections have a value of Sodium's own choice: compared between the devices only.
            for(int i=0;i<SECTIONS;i++)if(i%3<=round)check(Arrays.equals(is,4*i,4*i+4,want.array(),4*i,4*i+4),"fade time "+i);
            out.put("fade times "+round,hash(is));
        }
        region.delete(c);
        staging.delete(c);
    }

    // ---------------------------------------------------------------- regions

    /** What has to be in a piece of an arena. */
    private record Piece(GlBufferSegment at,byte[] bytes){}
    private static final class Pass{
        final TerrainRenderPass pass;
        final SectionRenderDataStorage storage;
        final TreeMap<Integer,Piece> vertices=new TreeMap<>(), indices=new TreeMap<>();
        Pass(RenderRegion r,TerrainRenderPass pass){
            this.pass=pass;
            storage=r.createStorage(pass);
        }
    }

    /** Uploads through an arena the way Sodium's region manager does; true if its buffer was replaced. */
    private static boolean upload(GlBufferArena arena,List<ByteBuffer> data,List<GlBufferSegment> at){
        List<NativeBuffer> held=new ArrayList<>();
        List<PendingUpload> uploads=new ArrayList<>();
        for(ByteBuffer b:data){
            held.add(NativeBuffer.copy(b));
            uploads.add(new PendingUpload(held.getLast()));
        }
        boolean replaced=arena.upload(c,uploads.stream(),2f);
        held.forEach(NativeBuffer::free);   // Sodium frees them right away too
        uploads.forEach(u->at.add(u.getResult()));
        return replaced;
    }

    /** Seven pairs, as a section's build result has them: how many vertices, and which way they face. */
    private static int[] facings(Random r,int vertices){
        int[] f=new int[14];
        int left=vertices/4;
        for(int i=0;i<7;i++){
            int quads=i==6?left:r.nextInt(left+1);
            f[2*i]=4*quads;
            f[2*i+1]=i;
            left-=quads;
        }
        return f;
    }

    private static void regions(boolean mapped,boolean fault) throws Exception{
        String kind=mapped?"mapped staging":"simple staging";
        Random r=new Random(4);
        // Small on purpose: it has to go round many times, and to fall back for what does not fit.
        StagingBuffer staging=mapped?new MappedStagingBuffer(c,1<<20):new FallbackStagingBuffer(c);
        RenderRegion region=new RenderRegion(2,-1,3,staging);
        int grown=0, uploads=0, removals=0, moved=0, bufferChanges=0;
        long total=0;
        for(int life=0;life<2;life++){
            var res=region.createResources(c);
            GlBufferArena geometry=res.getGeometryArena(), index=res.getIndexArena();
            List<Pass> passes=new ArrayList<>();
            for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)passes.add(new Pass(region,p));
            for(int round=0;round<45;round++){
                // Few sections, then many, then few: free pieces, neighbours merged, holes that growing has to close.
                boolean filling=round<30;
                for(Pass p:passes)for(int s:List.copyOf(p.vertices.keySet()))if(r.nextInt(100)<(filling?12:45)){
                    p.storage.removeData(s);
                    p.vertices.remove(s);
                    p.indices.remove(s);
                    removals++;
                }
                List<Pass> to=new ArrayList<>();
                List<Integer> sections=new ArrayList<>();
                List<ByteBuffer> data=new ArrayList<>();
                for(int i=0,n=filling?4+r.nextInt(12):r.nextInt(3);i<n;i++){
                    Pass p=passes.get(r.nextInt(passes.size()));
                    int s=r.nextInt(SECTIONS), quads=r.nextInt(12)==0?4000+r.nextInt(16_000):1+r.nextInt(1500);
                    boolean twice=false;
                    for(int k=0;k<to.size();k++)twice|=to.get(k)==p&&sections.get(k)==s;
                    if(twice)continue;
                    to.add(p);
                    sections.add(s);
                    data.add(noise(r,quads*4*VERTEX));
                }
                for(int i=0;i<to.size();i++)if(to.get(i).vertices.remove(sections.get(i))!=null){
                    to.get(i).storage.removeVertexData(sections.get(i));
                    removals++;
                }
                Map<GlBufferSegment,Long> before=new java.util.IdentityHashMap<>();
                for(Pass p:passes)for(Piece x:p.vertices.values())before.put(x.at(),x.at().getOffset());
                GlBuffer old=geometry.getBufferObject();
                if(!data.isEmpty()){
                    List<GlBufferSegment> at=new ArrayList<>();
                    if(upload(geometry,data,at)){
                        grown++;
                        region.refreshTesselation(c);
                        for(var e:before.entrySet())if(e.getKey().getOffset()!=e.getValue())moved++;
                    }
                    if(old!=geometry.getBufferObject())bufferChanges++;
                    for(int i=0;i<at.size();i++){
                        byte[] b=bytes(data.get(i));
                        to.get(i).vertices.put(sections.get(i),new Piece(at.get(i),b));
                        to.get(i).storage.setVertexData(sections.get(i),at.get(i),facings(r,b.length/VERTEX));
                        total+=b.length;
                        uploads++;
                    }
                }
                // Sorted indices of translucent sections, some with the shared pattern instead.
                List<Integer> sorted=new ArrayList<>();
                List<ByteBuffer> order=new ArrayList<>();
                Pass water=passes.stream().filter(p->p.pass.isTranslucent()).findFirst().orElseThrow();
                for(int i=0;i<to.size();i++)if(to.get(i)==water){
                    int s=sections.get(i), quads=water.vertices.get(s).bytes().length/VERTEX/4;
                    water.storage.removeIndexData(s);
                    water.indices.remove(s);
                    if(r.nextInt(3)==0){
                        water.storage.setSharedIndexUsage(s,quads);
                        continue;
                    }
                    water.storage.setSharedIndexUsage(s,0);
                    sorted.add(s);
                    order.add(noise(r,quads*6*INDEX));
                }
                boolean changed=false;
                if(!sorted.isEmpty()){
                    List<GlBufferSegment> at=new ArrayList<>();
                    changed=upload(index,order,at);
                    for(int i=0;i<at.size();i++){
                        byte[] b=bytes(order.get(i));
                        water.indices.put(sorted.get(i),new Piece(at.get(i),b));
                        water.storage.setIndexData(sorted.get(i),at.get(i));
                        total+=b.length;
                        uploads++;
                    }
                }
                if(water.storage.needsSharedIndexUpdate())changed|=water.storage.updateSharedIndexData(c,index,2f);
                if(changed){
                    grown++;
                    region.refreshIndexedTesselation(c);
                }
                send.run();
                staging.flip();
                if(fault&&round==20){
                    Piece x=passes.getFirst().vertices.firstEntry().getValue();
                    ByteBuffer wrong=direct(new byte[]{(byte)~x.bytes()[77]});
                    c.uploadDataToOffset((GlMutableBuffer)geometry.getBufferObject(),Math.toIntExact(x.at().getOffset()*VERTEX+77),MemoryUtil.memAddress(wrong),1);
                }
                if(round%5==0||round==44)verify(kind+", life "+life+", round "+round,geometry,index,passes);
            }
            // Everything goes; Sodium then gives the region's buffers back by itself.
            for(Pass p:passes)for(int s:List.copyOf(p.vertices.keySet()))p.storage.removeData(s);
            for(int s=0;s<SECTIONS;s++)for(Pass p:passes)p.storage.removeData(s);
            check(geometry.isEmpty(),"every vertex piece was freed");
            // The shared pattern belongs to its storage and is freed with it.
            out.put(kind+", life "+life+", after removal",geometry.getDeviceUsedMemory()+" / "+index.getDeviceUsedMemory());
            region.delete(c);
            region=new RenderRegion(2,-1,3,staging);
        }
        region.delete(c);
        staging.delete(c);
        check(grown>=6&&moved>=20&&removals>=200&&bufferChanges>=3&&total>30L<<20,"the scenario did too little: "+grown+" grown, "+moved+" moved, "+removals+" removed, "+bufferChanges+" buffers replaced, "+total+" bytes");
        out.put(kind+", work",uploads+" uploads of "+(total>>20)+" MiB, "+removals+" removals, "+grown+" times grown, "+moved+" pieces moved while growing, "+bufferChanges+" vertex buffers replaced");
    }

    /** Every live piece holds its bytes, and Sodium's tables point to it. */
    private static void verify(String when,GlBufferArena geometry,GlBufferArena index,List<Pass> passes) throws Exception{
        MessageDigest layout=MessageDigest.getInstance("SHA-256"), contents=MessageDigest.getInstance("SHA-256");
        int pieces=0;
        byte[] v=read(geometry.getBufferObject(),0,Math.toIntExact(((GlMutableBuffer)geometry.getBufferObject()).getSize()));
        byte[] x=read(index.getBufferObject(),0,Math.toIntExact(((GlMutableBuffer)index.getBufferObject()).getSize()));
        for(Pass p:passes){
            for(boolean isIndex:new boolean[]{false,true})for(var e:(isIndex?p.indices:p.vertices).entrySet()){
                byte[] all=isIndex?x:v, want=e.getValue().bytes();
                long at=e.getValue().at().getOffset()*(isIndex?INDEX:VERTEX);
                check(e.getValue().at().getLength()*(isIndex?INDEX:VERTEX)==want.length,when+": length of a piece");
                int from=Math.toIntExact(at), bad=Arrays.mismatch(all,from,from+want.length,want,0,want.length);
                check(bad<0,when+": section "+e.getKey()+(isIndex?" indices":" vertices")+" at "+at+", byte "+bad+" of "+want.length+" is wrong");
                contents.update(want);
                layout.update((e.getKey()+":"+at+":"+want.length+";").getBytes());
                pieces++;
            }
            for(int s=0;s<SECTIONS;s++)layout.update(MemoryUtil.memByteBuffer(p.storage.getDataPointer(s),48));
        }
        out.put(when,pieces+" pieces, buffers of "+v.length+" and "+x.length+" bytes, used "+geometry.getDeviceUsedMemory()+" and "+index.getDeviceUsedMemory()
                +", layout "+HexFormat.of().formatHex(layout.digest(),0,12)+", contents "+HexFormat.of().formatHex(contents.digest(),0,12));
    }

    /** How many replaced buffers Sodium's arenas keep to use again. Nothing else may be left open after run(). */
    public static int kept() throws ReflectiveOperationException{
        var f=GlBufferArena.class.getDeclaredField("freeBufferCount");
        f.setAccessible(true);
        return f.getInt(null);
    }
}
