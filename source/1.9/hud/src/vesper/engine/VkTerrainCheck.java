package vesper.engine;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import vesper.engine.bridge.TerrainBridge;
import vesper.engine.vulkan.PresentState;
import vesper.engine.vulkan.Spirv;
import vesper.engine.vulkan.TerrainCalls;
import vesper.engine.vulkan.TerrainFeed;
import vesper.engine.vulkan.TerrainLayout;
import vesper.engine.vulkan.TerrainPlan;
import vesper.engine.vulkan.TerrainScene;
import vesper.engine.vulkan.TestWindowHost;
import vesper.engine.vulkan.VkCalls;

/**
 * vkterrain without a game, a window or a Vulkan driver: module decisions and mixins; every struct offset; every JNI
 * stub against the LWJGL jar; both SPIR-V shaders' structure; the feed (copies, caps, refusals, snapshots); the plan
 * (deferred frees, region rebasing, per-region and translucent-run commands, culling, missing sections); the full vertex
 * transform chain compared between the GL path and the Vulkan path; and the engagement rules. A screenshot comparison
 * of the two windows needs a GPU and the game: it is laptop work (see the module report's counters).
 */
final class VkTerrainCheck{
    private VkTerrainCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkterrain: "+what);}

    /** Each case runs in a fresh JVM because the live feed closes permanently. No GPU needed. */
    public static void main(String[] args){
        EngineConfig.offlineCheck=true;
        System.setProperty("vesper.engine.vkterrain","on");
        System.setProperty("vesper.vkterrain.queueMb","8");
        PresentState state=new PresentState(0,0);
        VkTerrain.DEVICE.state=state;
        TerrainBridge.sink(VkTerrain.SINK);
        TerrainFeed f=VkTerrain.FEED;
        f.layout(new TerrainFeed.Layout(28,0,12,16,24));
        switch(args[0]){
            case "minimized"->{
                feed();
                check(VkTerrain.enabled(),"test producer enabled");
                ByteBuffer mesh=ByteBuffer.allocate(28*4096);
                for(int i=0;i<100000;i++)VkTerrain.meshUploaded(i,0,28,0,4096,6144,mesh,null);
                check(f.refusedQueueFull.get()>0&&f.drops.get()+f.uploads.get()==65536,"bounded rejected uploads without draining");
                check(VkTerrain.deferMesh()&&!state.stop.get()&&!f.closed()&&f.queuedBytes()==0
                        &&VkTerrain.failure==null,"overflow waits for restore without faulting");
                return;
            }
            case "producer"->{
                f.drop(1,0);
                VkTerrain.SINK.producerStopped("test");
            }
            case "atlas"->{
                check(!VkTerrainGame.withinBudget((128L<<18)+1)&&VkTerrain.atlasStatus.contains("skipped")
                        &&VkTerrain.failure==null,"oversize is recoverable");
                VkTerrainGame.atlasRead(7);
                check(!VkTerrainGame.needsAtlas(7),"unchanged atlas");
                VkTerrain.atlasReloaded();
                check(VkTerrainGame.needsAtlas(7),"reload with reused GL name");
                try{
                    VkTerrainGame.atlasBytes((128L<<18)+1);
                    throw new AssertionError("oversized atlas accepted");
                }catch(IllegalArgumentException expected){}
                VkTerrain.readAtlas(()->{throw new OutOfMemoryError("simulated direct allocation failure");});
            }
            case "output"->{
                VkTerrain.refuseOutput(new IllegalStateException("the OpenGL driver has no GL_EXT_semaphore"));
                check(VkTerrain.failure.contains("GL_EXT_semaphore")&&VkTerrain.output==null,"refusal says why");
            }
            default->throw new IllegalArgumentException(args[0]);
        }
        check(state.stop.get()&&f.closed()&&f.drain().isEmpty()&&f.queuedBytes()==0
                &&TerrainBridge.sink()==null&&VkTerrain.failure!=null,"terminal failure shuts down presenter and feed");
    }

    static void run(EngineMixinPlugin plugin){
        String key="vesper.engine."+VkTerrain.ID;
        String saved=System.getProperty(key), master=System.getProperty("vesper.engine");
        System.clearProperty("vesper.engine");
        try{
            decisions(plugin,key);
        }finally{
            if(saved==null)System.clearProperty(key);else System.setProperty(key,saved);
            if(master!=null)System.setProperty("vesper.engine",master);
        }
        check(TerrainLayout.ok(),"struct offsets: "+TerrainLayout.problem());
        jniStubs();
        shaders();
        feed();
        spans();
        rebase();
        commands();
        transform();
        options();
        producerInertWhenOff();
        engagement();
        VkTerrainOutputCheck.run();
        System.out.println("Vesper engine vkterrain verified.");
    }

    static void decisions(EngineMixinPlugin plugin,String key){
        Module m=Modules.module(VkTerrain.ID).orElseThrow();
        check(!m.defaultOn(),"off by default");
        System.clearProperty(key);
        check(!Modules.state(m,id->false).on(),"off with no property");
        System.setProperty(key,"auto");
        var auto=Modules.state(m,id->false);
        check(!auto.on()&&auto.reason().startsWith("auto "+VkTerrain.ID)&&auto.reason().contains("experimental"),"auto stays off: "+auto);
        System.setProperty(key,"on");
        var on=Modules.state(m,id->false);
        check(on.on(),"explicit on");
        check(Modules.state(m,Set.of("sodium","iris")::contains).on(),"own window: on next to other OpenGL renderers");
        // The atlas and camera come from the OpenGL renderer, which VulkanMod removes.
        check(Modules.state(m,"vulkanmod"::equals).equals(new Modules.State(false,"conflicts with vulkanmod")),"refused under VulkanMod");
        System.setProperty(key,"off");
        check(!Modules.state(m,id->false).on(),"explicit off");
        for(String mixin:List.of(VkTerrain.WINDOW_MIXIN,VkTerrain.FRAME_MIXIN,VkTerrain.CAMERA_MIXIN,VkTerrain.DRAW_MIXIN,VkTerrain.ANIMATION_MIXIN)){
            check(plugin.applies(mixin,Map.of(VkTerrain.ID,on)),mixin+" applies when on");
            check(!plugin.applies(mixin,Map.of(VkTerrain.ID,new Modules.State(false,"off"))),mixin+" skipped when off");
        }
        check(plugin.shouldApplyMixin("net.minecraft.class_3682",VkTerrain.WINDOW_MIXIN)==Modules.STARTUP.get(VkTerrain.ID).on(),"startup decision");
    }

    /** Every stub the scene calls resolves against the game's LWJGL jar by LWJGL 3.3 name and exact Java type. */
    static void jniStubs(){
        check(VkCalls.jniName("PJJIIV").equals("PJJV")&&VkCalls.jniName("PIIIIPIPIPV").equals("PPPPV")
                &&VkCalls.jniName("PJJJIPI").equals("PJJJPI")&&VkCalls.jniName("PIJIIPIPV").equals("PJPPV")
                &&VkCalls.jniName("PJIPPPI").equals("PJPPPI")&&VkCalls.jniName("PIPV").equals("PPV"),"LWJGL 3.3 stub names");
        check(new HashSet<>(TerrainCalls.SIGNATURES).size()==TerrainCalls.SIGNATURES.size(),"signature list has no duplicates");
        String problem=TerrainCalls.resolveProblem();
        check(problem==null,"JNI stubs against the LWJGL jar: "+problem);
    }

    static void shaders(){
        int[] vs=Spirv.terrainVertex(), fs=Spirv.terrainFragment();
        check(Spirv.problem(vs)==null,"vertex shader: "+Spirv.problem(vs));
        check(Spirv.problem(fs)==null,"fragment shader: "+Spirv.problem(fs));
        check(vs[0]==Spirv.MAGIC&&vs[1]==Spirv.VERSION_1_0&&fs[0]==Spirv.MAGIC,"SPIR-V header");
        check(Arrays.equals(Spirv.string("main"),new int[]{0x6E69616D,0}),"literal string packing");
        check(contains(vs,Spirv.string("main"))&&contains(fs,Spirv.string("main"))&&contains(vs,Spirv.string("GLSL.std.450")),"entry name and import");
        check(Spirv.PUSH_REGION_OFFSET==64&&Spirv.PUSH_FOG_OFFSET==80&&Spirv.PUSH_FILTER_OFFSET==80+4*TerrainFeed.Light.FOG
                &&Spirv.PUSH_BYTES==Spirv.PUSH_FILTER_OFFSET+16&&Spirv.PUSH_BYTES<=128,
                "push constant layout (mat4 + region + fog + filter, within the 128-byte minimum)");
        // The checker itself rejects broken modules.
        int[] bad=vs.clone();
        bad[5]=(0xFFFF<<16)|(bad[5]&0xFFFF);
        check(Spirv.problem(bad)!=null,"oversized word count rejected");
        int[] lowBound=vs.clone();
        lowBound[3]=2;
        check(Spirv.problem(lowBound)!=null,"ids past the bound rejected");
        int[] magic=fs.clone();
        magic[0]=0;
        check(Spirv.problem(magic)!=null,"bad magic rejected");
        check(Spirv.problem(Arrays.copyOf(fs,fs.length-1))!=null,"truncated function rejected");
    }
    private static boolean contains(int[] hay,int[] needle){
        outer:
        for(int i=0;i+needle.length<=hay.length;i++){
            for(int j=0;j<needle.length;j++)if(hay[i+j]!=needle[j])continue outer;
            return true;
        }
        return false;
    }

    static final TerrainFeed.Layout LAYOUT=new TerrainFeed.Layout(28,0,12,16,24);

    static ByteBuffer vertices(int count,int stride,float base){
        ByteBuffer b=ByteBuffer.allocateDirect(count*stride).order(ByteOrder.nativeOrder());
        for(int v=0;v<count;v++){
            for(int i=0;i<stride;i++)b.put(v*stride+i,(byte)(v*31+i));
            b.putFloat(v*stride,base+v);
            b.putFloat(v*stride+4,base+2*v);
            b.putFloat(v*stride+8,base+3*v);
        }
        return b;
    }
    static ByteBuffer ints(int... values){
        ByteBuffer b=ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder());
        for(int i=0;i<values.length;i++)b.putInt(i*4,values[i]);
        return b;
    }

    static void feed(){
        boolean threw=false;
        try{new TerrainFeed.Layout(28,0,12,16,26);}catch(IllegalArgumentException e){threw=true;}
        check(threw,"misaligned uv2 refused");
        threw=false;
        try{new TerrainFeed.Layout(28,20,12,16,24);}catch(IllegalArgumentException e){threw=true;}
        check(threw,"position past the stride refused");
        check(TerrainFeed.shapeOk(4,6)&&!TerrainFeed.shapeOk(5,6)&&!TerrainFeed.shapeOk(4,12)&&!TerrainFeed.shapeOk(8,7),"mesh shape rules");

        TerrainFeed f=new TerrainFeed(1<<20);
        long a=TerrainPlan.sectionKey(1,2,3);
        check(!f.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null)&&f.refusedFormat.get()==1,"no layout: refused");
        f.layout(LAYOUT);
        check(!f.upload(a,TerrainFeed.SOLID,32,0,4,6,vertices(4,32,0),null)&&f.refusedFormat.get()==2,"other stride refused");
        check(!f.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(3,28,0),null)&&f.refusedShape.get()==1,"short vertex bytes refused");
        check(!f.upload(a,TerrainFeed.TRANSLUCENT,28,0,4,6,vertices(4,28,0),null)&&f.refusedShape.get()==2,"translucent without indices refused");
        f.drain();
        ByteBuffer src=vertices(4,28,5);
        check(f.upload(a,TerrainFeed.SOLID,28,0,4,6,src,null),"valid upload queued");
        src.putFloat(0,-999f);   // the producer's buffer is only valid during the call
        f.drop(a,TerrainFeed.CUTOUT);
        List<Object> ops=f.drain();
        check(ops.size()==2&&ops.get(0) instanceof TerrainFeed.Upload u&&u.vertexBytes().getFloat(0)==5f&&u.vertices()==4
                &&ops.get(1) instanceof TerrainFeed.Drop d&&d.layer()==TerrainFeed.CUTOUT,"order kept, bytes copied: "+ops);
        check(f.queuedBytes()==0,"queue accounting returns to zero");
        // Re-sorts: indices copied; a malformed one drops the translucent mesh instead.
        ByteBuffer order=ints(2,3,0,0,1,2);
        check(f.resort(a,6,order),"re-sort queued");
        order.putInt(0,99);
        check(!f.resort(a,5,ints(0,1,2,2,3)),"re-sort of a partial quad refused");
        List<Object> sortOps=f.drain();
        check(sortOps.size()==2&&sortOps.get(0) instanceof TerrainFeed.Resort rs&&rs.sortedIndices().getInt(0)==2
                &&sortOps.get(1) instanceof TerrainFeed.Drop dr&&dr.layer()==TerrainFeed.TRANSLUCENT&&f.queuedBytes()==0,"re-sort ops: "+sortOps);
        // Cap: an upload past it is refused and becomes a drop (the old mesh must not stay drawable).
        TerrainFeed small=new TerrainFeed(200);
        small.layout(LAYOUT);
        check(small.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null),"112 bytes fit");
        check(!small.upload(a,TerrainFeed.CUTOUT,28,0,4,6,vertices(4,28,0),null)&&small.refusedQueueFull.get()==1,"over the cap refused");
        List<Object> capped=small.drain();
        check(capped.size()==2&&capped.get(1) instanceof TerrainFeed.Drop,"refusal queued a drop");
        // Views need a camera; the camera matrix is copied.
        check(!f.view(1,new long[]{a},null,null),"no camera: no view");
        float[] m=new float[16];
        m[0]=m[5]=m[10]=m[15]=1f;
        f.camera(new TerrainFeed.Camera(m,1,2,3));
        m[0]=7f;
        check(f.camera().clip()[0]==1f,"camera matrix copied");
        check(!f.viewAgain(8)&&f.latestView()==null,"nothing to repeat before the first lists");
        long[] solid={a};
        check(f.view(9,solid,null,null)&&f.latestView().serial()==9&&f.latestView().layers()[1]==null,"view published");
        solid[0]=0;
        check(f.latestView().layers()[0][0]==a,"view lists copied");
        // An unchanged frame: same lists (not copied again) with the new camera.
        long[][] held=f.latestView().layers();
        f.camera(new TerrainFeed.Camera(m,4,5,6));
        check(f.viewAgain(10)&&f.latestView().serial()==10&&f.latestView().layers()==held&&f.latestView().camera()==f.camera()
                &&f.views.get()==1&&f.viewsRepeated.get()==1,"repeated view keeps the lists and takes the latest camera");
        light(f,m,a);
        // Atlas: mip offsets, newer-than, and release after upload.
        ByteBuffer px=ByteBuffer.allocateDirect((16*8+8*4+4*2)*4);
        f.atlas(new int[]{16,8,4},new int[]{8,4,2},px);
        TerrainFeed.Atlas at=f.atlasNewerThan(0);
        check(at!=null&&Arrays.equals(at.offsets(),new long[]{0,128,160})&&at.levels()==3,"atlas mip offsets");
        check(f.atlasNewerThan(at.version())==null,"same atlas is not newer");
        f.atlasTaken(at.version());
        check(f.atlasNewerThan(0).pixels().capacity()==0,"pixels released once taken");
        threw=false;
        try{f.atlas(new int[]{16},new int[]{8},ByteBuffer.allocateDirect(16));}catch(IllegalArgumentException e){threw=true;}
        check(threw,"short atlas refused");
        // Taking an older version never touches a newer readback.
        ByteBuffer px2=ByteBuffer.allocateDirect(16*8*4);
        f.atlas(new int[]{16},new int[]{8},px2);
        TerrainFeed.Atlas newer=f.atlasNewerThan(at.version());
        f.atlasTaken(at.version());
        check(newer!=null&&f.atlasNewerThan(at.version())==newer&&newer.pixels().capacity()>0,"stale take leaves the newer atlas");

        // Before any layout: refused uploads, drops and re-sorts queue nothing (no upload can be waiting).
        TerrainFeed early=new TerrainFeed(1<<20);
        early.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null);
        early.drop(a,TerrainFeed.CUTOUT);
        check(!early.resort(a,6,ints(0,1,2,2,3,0)),"re-sort before a layout refused");
        check(early.drain().isEmpty()&&early.drops.get()==0,"nothing queued before the layout");
        // Queued operations wait for the consumer (the scene leaves them queued until its plan exists).
        early.layout(LAYOUT);
        check(early.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null),"upload after the layout");
        check(early.queuedBytes()==112,"waits in the queue");
        check(early.drain().size()==1&&early.queuedBytes()==0,"handed over intact");

        closing();
        atlasRace();
        animation();
        complete();
    }

    /** Animated parts: which texels on which level, tied to one atlas readback, newest wins, nothing kept once closed. */
    static void animation(){
        int[] widths={64,32,16}, heights={32,16,8};
        check(Arrays.equals(TerrainFeed.animationRects(List.of(new int[]{16,8,16,16}),widths,heights),
                new int[]{0,16,8,16,16, 1,8,4,8,8, 2,4,2,4,4}),"a sprite on every level");
        // Odd edges: every smaller texel with a share of the sprite. Outside the atlas: cut off, or left out.
        check(Arrays.equals(TerrainFeed.animationRects(List.of(new int[]{3,1,6,5},new int[]{60,30,9,9},new int[]{64,0,4,4},new int[]{0,0,0,4}),widths,heights),
                new int[]{0,3,1,6,5, 1,1,0,4,3, 2,0,0,3,2, 0,60,30,4,2, 1,30,15,2,1, 2,15,7,1,1}),"odd edges and the atlas border");
        TerrainFeed f=new TerrainFeed(1<<20);
        ByteBuffer px=ByteBuffer.allocateDirect(64*32*4);
        long first=f.atlas(new int[]{64},new int[]{32},px), second=f.atlas(new int[]{64},new int[]{32},px);
        int[] rects={0,1,2,3,4};
        f.animation(second,rects,ByteBuffer.allocateDirect(48));
        TerrainFeed.Animation a=f.animationNewerThan(0,second);
        check(a!=null&&a.count()==1&&TerrainFeed.texels(a.rects())==12&&f.animationNewerThan(a.version(),second)==null,"sent once");
        check(f.animationNewerThan(0,first)==null,"never into another atlas");
        rects[1]=9;
        check(a.rects()[1]==1,"rects copied");
        f.animation(second,rects,ByteBuffer.allocateDirect(48));
        check(f.animationNewerThan(a.version(),second).rects()[1]==9,"the newest state alone");
        boolean refused=false;
        try{f.animation(second,rects,ByteBuffer.allocateDirect(47));}catch(IllegalArgumentException e){refused=true;}
        check(refused,"too few texels refused");
        f.restart();
        check(f.animationNewerThan(0,second)==null,"a restarted consumer gets none of the old ones");
        f.animation(second,rects,ByteBuffer.allocateDirect(48));
        f.close();
        f.animation(second,rects,ByteBuffer.allocateDirect(48));
        check(f.animationNewerThan(0,second)==null&&f.atlas(new int[]{64},new int[]{32},px)==0,"nothing once closed");
        var wild=new TerrainFeed.Filter(true,99);
        check(wild.anisotropy()==16&&new TerrainFeed.Filter(false,0).equals(TerrainFeed.Filter.PLAIN)
                &&new TerrainFeed.Camera(ortho(1),0,0,0).filter()==TerrainFeed.Filter.PLAIN,"filter setting limited, plain by default");
    }

    /** A producer's word that its lists are complete counts for the frame it was given for, and no other. */
    static void complete(){
        TerrainFeed f=new TerrainFeed(1<<20);
        long[] none={};
        f.camera(new TerrainFeed.Camera(ortho(1),0,0,0));
        f.view(1,none,none,none);
        check(!f.latestView().complete(),"not complete unless said");
        f.complete(2);
        f.view(2,none,none,none);
        check(f.latestView().complete()&&TerrainScene.opaque(f.latestView()).complete(),"complete, also without its water");
        f.viewAgain(3);
        check(!f.latestView().complete(),"not carried into a repeated frame");
        f.complete(4);
        f.viewAgain(4);
        check(f.latestView().complete(),"a repeated frame can be complete");
        f.complete(5);
        f.viewAgain(6);
        check(!f.latestView().complete(),"another frame's word refused");
        f.viewAgain(5);
        check(!f.latestView().complete()&&f.viewsComplete.get()==2,"and gone");
        f.complete(7);
        f.restart();
        f.view(7,none,none,none);
        check(!f.latestView().complete(),"restart forgets it");
    }

    private static boolean refusedLight(int bytes,float... fog){
        try{new TerrainFeed.Light(new byte[bytes],fog);return false;}catch(IllegalArgumentException e){return true;}
    }
    /** Light and fog travel with the camera of their frame, copied; without them there is a usable approximation. */
    static void light(TerrainFeed f,float[] clip,long section){
        byte[] map=new byte[TerrainFeed.Light.BYTES];
        float[] fog={1,2,3,4,5,6,7,8};
        map[5]=9;
        f.camera(new TerrainFeed.Camera(clip,0,0,0,new TerrainFeed.Light(map,fog)));
        check(f.view(11,new long[]{section},null,null),"view with light");
        map[5]=0;
        fog[0]=0;
        TerrainFeed.Light held=TerrainScene.opaque(f.latestView()).camera().light();
        check(held.lightmap()[5]==9&&held.fog()[0]==1,"light and fog copied and kept with their view");
        check(refusedLight(1023,fog)&&refusedLight(1024,1,2,3)&&refusedLight(1024,1,2,3,4,5,Float.NaN,7,8)&&!refusedLight(1024,fog),"bad light refused");
        TerrainFeed.Light plain=new TerrainFeed.Camera(clip,0,0,0).light();
        byte[] p=plain.lightmap();
        check((p[0]&255)==26&&(p[4*15]&255)==255&&(p[4*15*16]&255)==255&&p[3]==-1&&plain.fog()[3]==0&&plain.fog()[4]==Float.MAX_VALUE,
                "approximation: dark without light, full with either light, no fog");
    }

    /** The consumer is gone: close() releases what is queued and every later producer call queues nothing. */
    static void closing(){
        TerrainFeed f=new TerrainFeed(1<<20);
        f.layout(LAYOUT);
        long a=TerrainPlan.sectionKey(1,2,3);
        f.camera(new TerrainFeed.Camera(ortho(10),0,0,0));
        check(f.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null)&&f.resort(a,6,ints(0,1,2,2,3,0)),"queued before close");
        f.view(1,new long[]{a},null,null);
        f.atlas(new int[]{4},new int[]{4},ByteBuffer.allocateDirect(64));
        check(f.queuedBytes()>0&&f.latestView()!=null&&f.atlasNewerThan(0)!=null,"state before close");
        f.close();
        check(f.closed()&&f.queuedBytes()==0&&f.drain().isEmpty(),"close released the queue");
        check(f.latestView()==null&&f.atlasNewerThan(0)==null,"close released the view and the atlas pixels");
        long drops=f.drops.get();
        // A full queue used to turn every refused upload into a queued drop; closed, nothing is queued at all.
        for(int i=0;i<10_000;i++){
            check(!f.upload(a,TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null),"upload after close refused");
            f.drop(a,TerrainFeed.SOLID);
            f.resort(a,6,ints(0,1,2,2,3,0));
        }
        check(!f.view(2,new long[]{a},null,null)&&!f.viewAgain(3),"view after close refused");
        f.atlas(new int[]{4},new int[]{4},ByteBuffer.allocateDirect(64));
        check(f.drain().isEmpty()&&f.queuedBytes()==0&&f.drops.get()==drops&&f.refusedClosed.get()==20_000,"nothing queued after close");
        check(f.atlasNewerThan(0)==null&&f.latestView()==null,"no snapshot after close");
        f.close();
        check(f.closed(),"close is idempotent");
    }

    /**
     * Atlas handoff under contention: the producer publishes readbacks while the consumer takes and releases them. The
     * newest readback must always survive (a release only ever replaces the exact atlas it took), so the consumer ends
     * on the last version with its pixels. With a read-then-write release, a readback published in between was
     * overwritten by the older, emptied one and the consumer never saw it.
     */
    static void atlasRace(){
        final int rounds=20_000;
        TerrainFeed f=new TerrainFeed(1<<20);
        ByteBuffer px=ByteBuffer.allocateDirect(64);
        Thread producer=new Thread(()->{for(int i=0;i<rounds;i++)f.atlas(new int[]{4},new int[]{4},px);},"vkterrain atlas producer (check)");
        long[] have={0};
        Runnable takeOne=()->{
            TerrainFeed.Atlas a=f.atlasNewerThan(have[0]);
            if(a!=null&&a.pixels().capacity()>0){have[0]=a.version();f.atlasTaken(a.version());}
        };
        producer.start();
        while(producer.isAlive())takeOne.run();
        try{producer.join();}catch(InterruptedException e){Thread.currentThread().interrupt();}
        takeOne.run();
        check(have[0]==rounds,"consumer ends on the newest atlas: took "+have[0]+" of "+rounds);
        TerrainFeed.Atlas last=f.atlasNewerThan(0);
        check(last!=null&&last.version()==rounds&&last.pixels().capacity()==0,"newest atlas released only after it was taken");
    }

    /** Deferred frees: a dropped span is reused only FRAMES frames later; adjacent frees coalesce. */
    static void spans(){
        TerrainPlan p=new TerrainPlan(16,64);
        p.beginFrame(1);
        long s1=TerrainPlan.sectionKey(0,0,0), s2=TerrainPlan.sectionKey(1,0,0), s3=TerrainPlan.sectionKey(2,0,0);
        check(p.place(s1,TerrainFeed.SOLID,8,12)!=null&&p.place(s2,TerrainFeed.SOLID,8,12)!=null,"two meshes fill the arena");
        check(p.place(s3,TerrainFeed.SOLID,4,6)==null&&p.uploadsFull==1,"full arena refuses");
        check(p.drop(s1,TerrainFeed.SOLID)&&!p.drop(s1,TerrainFeed.SOLID),"drop once");
        p.beginFrame(2);
        check(p.place(s3,TerrainFeed.SOLID,8,12)==null,"freed span still quarantined one frame later");
        p.beginFrame(1+TerrainPlan.FRAMES);
        TerrainPlan.Slot r=p.place(s3,TerrainFeed.SOLID,8,12);
        check(r!=null&&r.baseVertex()==0,"reused after FRAMES frames: "+r);
        // Re-placing a section replaces its slot (the old one is released, not leaked).
        p.drop(s2,TerrainFeed.SOLID);
        p.drop(s3,TerrainFeed.SOLID);
        p.beginFrame(10);
        check(p.vertexUnitsUsed()==0,"all released");
        TerrainPlan.Slot whole=p.place(s1,TerrainFeed.SOLID,16,24);
        check(whole!=null&&whole.baseVertex()==0,"freed spans coalesced into one");
        long full=p.uploadsFull;
        TerrainPlan.Slot t=p.place(s2,TerrainFeed.TRANSLUCENT,4,6);
        check(t==null&&p.uploadsFull==full+1,"translucent needs vertex room too");
        p.drop(s1,TerrainFeed.SOLID);
        p.beginFrame(20);
        t=p.place(s2,TerrainFeed.TRANSLUCENT,4,6);
        check(t!=null&&t.sortedFirst()==0&&t.firstIndex()==TerrainPlan.SHARED_INDICES,"sorted indices after the shared pattern");
        // A re-sort takes a fresh index span (the GPU may still read the old one) and keeps the vertices.
        TerrainPlan.Slot rs=p.resort(s2,6);
        check(rs!=null&&rs.sortedFirst()!=t.sortedFirst()&&rs.baseVertex()==t.baseVertex()&&p.slot(s2,TerrainFeed.TRANSLUCENT)==rs,
                "re-sort moved the indices only: "+rs);
        check(p.sortedUnitsUsed()==12,"old index span still held until its frame retires");
        p.beginFrame(20+TerrainPlan.FRAMES);
        check(p.sortedUnitsUsed()==6,"old index span released after FRAMES frames");
        check(p.resort(s2,12)==null&&p.slot(s2,TerrainFeed.TRANSLUCENT)==null&&p.resortsRefused==1,"re-sort with another count drops the mesh");
        check(p.resort(s3,6)==null,"re-sort of an unknown section is ignored");
        TerrainPlan big=new TerrainPlan(1<<20,64);
        check(big.place(s1,TerrainFeed.SOLID,(TerrainPlan.MAX_QUADS+1)*4,(TerrainPlan.MAX_QUADS+1)*6)==null&&big.uploadsTooBig==1,
                "mesh past the shared quad pattern refused");
    }

    static void rebase(){
        long k=TerrainPlan.sectionKey(9,-1,-9);
        check(TerrainPlan.keyX(k)==9&&TerrainPlan.keyY(k)==-1&&TerrainPlan.keyZ(k)==-9,"key round trip with negatives");
        check(TerrainPlan.dx(k)==16&&TerrainPlan.dy(k)==48&&TerrainPlan.dz(k)==112,"section offset inside its region");
        check(TerrainPlan.regionOf(k)==TerrainPlan.sectionKey(1,-1,-2),"region of a negative section");
        check(TerrainPlan.regionOf(TerrainPlan.sectionKey(-1,-1,-1))==TerrainPlan.sectionKey(-1,-1,-1),"region of (-1,-1,-1)");
        ByteBuffer src=vertices(2,28,0.5f);
        ByteBuffer dst=ByteBuffer.allocateDirect(28*4).order(ByteOrder.nativeOrder());
        TerrainPlan.copyRebased(src,dst,28,2,LAYOUT,16,48,112);
        boolean ok=true;
        for(int v=0;v<2;v++){
            int s=v*28, d=28+v*28;
            ok&=dst.getFloat(d)==src.getFloat(s)+16&&dst.getFloat(d+4)==src.getFloat(s+4)+48&&dst.getFloat(d+8)==src.getFloat(s+8)+112;
            for(int i=12;i<28;i++)ok&=dst.get(d+i)==src.get(s+i);
        }
        check(ok,"positions rebased, every other byte copied unchanged");
        check(dst.getInt(0)==0&&dst.getInt(84)==0,"nothing written outside the slot");
        // Sorted indices must stay inside their mesh.
        check(TerrainScene.indicesInRange(ints(0,1,2,2,3,0),6,4),"in-range indices accepted");
        check(!TerrainScene.indicesInRange(ints(0,1,2,2,4,0),6,4)&&!TerrainScene.indicesInRange(ints(0,1,-1,2,3,0),6,4)
                &&!TerrainScene.indicesInRange(ints(0,1,2),6,4)&&!TerrainScene.indicesInRange(null,6,4),"out-of-range or short indices refused");
    }

    static float[] ortho(float halfSize){
        float[] m=new float[16];
        m[0]=m[5]=m[10]=1f/halfSize;
        m[15]=1f;
        return m;
    }

    static void commands(){
        TerrainPlan p=new TerrainPlan(1<<16,1<<12);
        p.beginFrame(1);
        long a=TerrainPlan.sectionKey(0,0,0), b=TerrainPlan.sectionKey(8,0,0), c=TerrainPlan.sectionKey(1,0,0),
                missing=TerrainPlan.sectionKey(2,0,0), far=TerrainPlan.sectionKey(1000,0,0);
        TerrainPlan.Slot sa=p.place(a,TerrainFeed.SOLID,4,6), sb=p.place(b,TerrainFeed.SOLID,8,12), sc=p.place(c,TerrainFeed.SOLID,4,6);
        p.place(far,TerrainFeed.SOLID,4,6);
        TerrainPlan.Slot t1=p.place(a,TerrainFeed.TRANSLUCENT,4,6), t2=p.place(b,TerrainFeed.TRANSLUCENT,4,6),
                t3=p.place(c,TerrainFeed.TRANSLUCENT,4,6);
        TerrainFeed.Camera cam=new TerrainFeed.Camera(ortho(1000),4,5,6);
        TerrainFeed.View view=new TerrainFeed.View(3,new long[][]{{a,b,c,missing,far},null,{a,b,c}},cam);
        TerrainPlan.Built built=p.build(view,null);
        List<TerrainPlan.Draw> d=built.draws();
        // Solid: region (0,0,0) first with a and c (first-seen order), then region (1,0,0) with b; the far region culled.
        check(d.size()==5,"draw count "+d);
        TerrainPlan.Draw r0=d.get(0), r1=d.get(1);
        check(r0.layer()==TerrainFeed.SOLID&&r0.region()==TerrainPlan.sectionKey(0,0,0)&&r0.first()==0&&r0.count()==2,"solid region 0: "+r0);
        check(r1.region()==TerrainPlan.sectionKey(1,0,0)&&r1.first()==2&&r1.count()==1,"solid region 1: "+r1);
        check(r0.offsetX()==-4f&&r0.offsetY()==-5f&&r0.offsetZ()==-6f&&r1.offsetX()==128f-4f,"region origin minus camera");
        // Translucent keeps the producer's order and splits where the region changes: a | b | c.
        TerrainPlan.Draw x=d.get(2), y=d.get(3), z=d.get(4);
        check(x.layer()==TerrainFeed.TRANSLUCENT&&x.count()==1&&y.count()==1&&z.count()==1&&x.region()==z.region()&&y.region()!=x.region()
                &&x.first()==3&&y.first()==4&&z.first()==5,"translucent runs in blend order: "+x+" "+y+" "+z);
        int[] cmd=built.commands();
        check(built.commandCount()==6,"one command per visible section with a mesh");
        check(cmd[0]==6&&cmd[1]==1&&cmd[2]==0&&cmd[3]==(int)sa.baseVertex()&&cmd[4]==0,"solid command a");
        check(cmd[5]==6&&cmd[8]==(int)sc.baseVertex(),"solid command c (grouped with a)");
        check(cmd[10]==12&&cmd[13]==(int)sb.baseVertex(),"solid command b");
        check(cmd[15]==6&&cmd[17]==(int)t1.firstIndex()&&cmd[18]==(int)t1.baseVertex()&&cmd[17]>=TerrainPlan.SHARED_INDICES,"translucent command uses its sorted indices");
        check(cmd[22]==(int)t2.firstIndex()&&cmd[27]==(int)t3.firstIndex(),"translucent order a, b, c");
        check(p.lastMissing==1&&p.lastCulled==1&&p.lastRegions==5&&p.lastDraws==5&&p.lastCommands==6,
                "counters: missing "+p.lastMissing+", culled "+p.lastCulled+", region draws "+p.lastRegions);
        // Layers draw in the order solid, cutout, translucent, whatever was uploaded first.
        TerrainPlan layered=new TerrainPlan(1<<12,1<<10);
        layered.beginFrame(1);
        layered.place(a,TerrainFeed.TRANSLUCENT,4,6);
        layered.place(a,TerrainFeed.CUTOUT,4,6);
        layered.place(a,TerrainFeed.SOLID,4,6);
        List<Integer> order=new ArrayList<>();
        for(TerrainPlan.Draw l:layered.build(new TerrainFeed.View(1,new long[][]{{a},{a},{a}},cam),null).draws())order.add(l.layer());
        check(order.equals(List.of(TerrainFeed.SOLID,TerrainFeed.CUTOUT,TerrainFeed.TRANSLUCENT)),"layer order "+order);
        // Scratch is grown, not overflowed.
        TerrainPlan many=new TerrainPlan(1<<20,64);
        many.beginFrame(1);
        long[] keys=new long[300];
        for(int i=0;i<keys.length;i++){keys[i]=TerrainPlan.sectionKey(i%8,i/64,(i/8)%8);many.place(keys[i],TerrainFeed.SOLID,4,6);}
        TerrainPlan.Built grown=many.build(new TerrainFeed.View(1,new long[][]{keys,null,null},cam),new int[10]);
        check(grown.commandCount()==300&&grown.commands().length>=300*TerrainPlan.INTS_PER_COMMAND,"scratch grows");
        int sum=0;
        for(TerrainPlan.Draw g:grown.draws())sum+=g.count();
        check(sum==300,"every command in exactly one draw");
    }

    /** GL perspective (column-major): what the game's frustum matrix looks like. */
    static float[] perspective(float fovDeg,float aspect,float near,float far){
        float f=(float)(1/Math.tan(Math.toRadians(fovDeg)/2));
        float[] m=new float[16];
        m[0]=f/aspect;
        m[5]=f;
        m[10]=(far+near)/(near-far);
        m[11]=-1f;
        m[14]=2*far*near/(near-far);
        return m;
    }
    static double[] mul(float[] m,double x,double y,double z){
        double[] r=new double[4];
        for(int row=0;row<4;row++)r[row]=m[row]*x+m[4+row]*y+m[8+row]*z+m[12+row];
        return r;
    }

    /**
     * The offline frame comparison: a vertex through the GL path (world position minus camera, the frustum matrix)
     * against the Vulkan path (section-local position rebased into its region, plus the region-origin-minus-camera push
     * constant, the converted matrix). Same pixel position (x equal, y flipped for Vulkan's y-down), depth remapped to
     * [0,1], inside/outside unchanged.
     */
    static void transform(){
        float[] gl=perspective(70,16f/9f,0.05f,512f);
        float[] vk=TerrainPlan.vulkanClip(gl);
        double camX=100.5, camY=64.2, camZ=-10.3;   // the vertex ends up ~12.7 blocks in front (the camera looks down -z)
        long key=TerrainPlan.sectionKey(6,4,-2);
        float lx=3.25f, ly=7.5f, lz=9f;
        // GL path: world = section origin + local.
        double wx=TerrainPlan.keyX(key)*16+lx, wy=TerrainPlan.keyY(key)*16+ly, wz=TerrainPlan.keyZ(key)*16+lz;
        double[] g=mul(gl,wx-camX,wy-camY,wz-camZ);
        // Vulkan path: region-local position + (region origin - camera).
        long region=TerrainPlan.regionOf(key);
        float rx=lx+TerrainPlan.dx(key), ry=ly+TerrainPlan.dy(key), rz=lz+TerrainPlan.dz(key);
        float ox=(float)(TerrainPlan.keyX(region)*TerrainPlan.RX*16-camX), oy=(float)(TerrainPlan.keyY(region)*TerrainPlan.RY*16-camY),
                oz=(float)(TerrainPlan.keyZ(region)*TerrainPlan.RZ*16-camZ);
        double[] v=mul(vk,rx+ox,ry+oy,rz+oz);
        double gx=g[0]/g[3], gy=g[1]/g[3], gz=g[2]/g[3], vx=v[0]/v[3], vy=v[1]/v[3], vz=v[2]/v[3];
        check(g[3]>0,"test vertex in front of the camera");
        check(Math.abs(v[3]-g[3])<1e-3,"same w");
        check(Math.abs(vx-gx)<1e-3,"same x: GL "+gx+" Vulkan "+vx);
        check(Math.abs(vy+gy)<1e-3,"y flipped: GL "+gy+" Vulkan "+vy);
        boolean glInside=gz>=-1&&gz<=1, vkInside=vz>=0&&vz<=1;
        check(Math.abs(vz-(gz+1)/2)<1e-3&&glInside&&vkInside,"depth remapped to [0,1]: GL "+gz+" Vulkan "+vz);
        // Culling agrees with the projection: in front visible, behind the camera culled (camera looks down -z).
        float[][] planes=TerrainPlan.planes(gl);
        check(TerrainPlan.visible(planes,-1,-1,-20,1,1,-10),"box in front visible");
        check(!TerrainPlan.visible(planes,-1,-1,10,1,1,20),"box behind culled");
        check(!TerrainPlan.visible(planes,-1,-1,-900,1,1,-800),"box past the far plane culled");
        check(TerrainPlan.visible(planes,-1000,-1000,-1000,1000,1000,1000),"box around the camera visible");

        // A turned view: the picture's shape and the view rotation must still be readable from the combined matrix.
        float[] view=new org.joml.Matrix4f().rotateX(0.4f).rotateY(1.1f).get(new float[16]);
        float[] turned=TerrainPlan.mul(gl,view), jomlTurned=new org.joml.Matrix4f().set(gl).mul(new org.joml.Matrix4f().set(view)).get(new float[16]);
        boolean same=true;
        for(int i=0;i<16;i++)same&=Math.abs(turned[i]-jomlTurned[i])<1e-5;
        check(same,"projection * view");
        check(Math.abs(TerrainPlan.aspect(turned,1f)-16f/9f)<1e-4&&TerrainPlan.aspect(new float[16],1.5f)==1.5f,
                "aspect ratio does not depend on where the camera looks: "+TerrainPlan.aspect(turned,1f));
        float[] other=new org.joml.Matrix4f().rotateX(0.4f).rotateY(1.2f).get(new float[16]);
        float[] nan=view.clone();
        nan[2]=Float.NaN;
        check(TerrainPlan.sameView(turned,view)&&TerrainPlan.sameView(TerrainPlan.mul(perspective(110,1f,0.05f,900f),view),view)
                &&!TerrainPlan.sameView(turned,other)&&!TerrainPlan.sameView(turned,nan),"a frustum's view, whatever its field of view");
        // In the game's frame OpenGL keeps drawing the water.
        long[][] lists={{1},{2},{3}};
        TerrainFeed.View all=new TerrainFeed.View(5,lists,new TerrainFeed.Camera(gl,0,0,0)), solid=TerrainScene.opaque(all);
        check(solid.layers()[TerrainFeed.TRANSLUCENT]==null&&solid.layers()[0]==lists[0]&&solid.layers()[1]==lists[1]
                &&lists[2]!=null&&solid.serial()==5,"translucent sections left out, the published lists untouched");
    }

    static void options(){
        String[] keys={"vesper.vkterrain.vertexMb","vesper.vkterrain.sortedMb","vesper.vkterrain.cull","vesper.vkterrain.multiDraw"};
        Map<String,String> saved=new HashMap<>();
        for(String k:keys){String v=System.getProperty(k);if(v!=null)saved.put(k,v);System.clearProperty(k);}
        try{
            var d=VkTerrain.sceneOptions();
            check(d.vertexBytes()==256L<<20&&d.sortedBytes()==32L<<20&&d.cullBack()&&d.multiDraw()&&!d.inFrame(),"defaults "+d);
            System.setProperty(keys[0],"99999");
            System.setProperty(keys[1],"0");
            System.setProperty(keys[2],"NONE");
            System.setProperty(keys[3],"false");
            var o=VkTerrain.sceneOptions();
            check(o.vertexBytes()==1024L<<20&&o.sortedBytes()==1L<<20&&!o.cullBack()&&!o.multiDraw(),"clamped properties "+o);
        }finally{
            for(String k:keys){System.clearProperty(k);if(saved.containsKey(k))System.setProperty(k,saved.get(k));}
        }
    }

    /** With the module off (the check's startup decision) the producer API copies nothing. */
    static void producerInertWhenOff(){
        if(Modules.STARTUP.get(VkTerrain.ID).on())return;
        long before=VkTerrain.FEED.uploads.get()+VkTerrain.FEED.drops.get()+VkTerrain.FEED.views.get()+VkTerrain.FEED.viewsRepeated.get();
        VkTerrain.meshUploaded(1,0,28,0,4,6,vertices(4,28,0),null);
        VkTerrain.meshDropped(1,0);
        VkTerrain.sectionsVisible(1,new long[]{1},null,null);
        check(!VkTerrain.sectionsRepeated(2),"no repeated lists when off");
        check(VkTerrain.FEED.uploads.get()+VkTerrain.FEED.drops.get()+VkTerrain.FEED.views.get()+VkTerrain.FEED.viewsRepeated.get()==before,"inert when off");
    }

    /** Records the title and size the test window is created with. */
    static final class RecordingHost implements TestWindowHost{
        String title;
        int w, h;
        final VkDeviceCheck.FakeHost inner=new VkDeviceCheck.FakeHost();
        @Override public long create(int width,int height,String t){title=t;w=width;h=height;return inner.create(width,height,t);}
        @Override public void destroy(long window){inner.destroy(window);}
        @Override public boolean closeRequested(long window){return inner.closeRequested(window);}
        @Override public void framebufferSize(long window,int[] fw,int[] fh){fw[0]=w;fh[0]=h;}
        @Override public long function(String name){return 0;}
    }

    static void engagement(){
        var on=new Modules.State(true,"explicit on");
        var off=new Modules.State(false,"explicit off");
        TerrainFeed feed=new TerrainFeed(1<<20);
        check(VkTerrain.snapshot(new JsonObject(),off,new VkDevice(100),null,feed,null).equals(off),"off stays off");
        JsonObject idle=new JsonObject();
        var none=VkTerrain.snapshot(idle,on,new VkDevice(100),null,feed,null);
        check(!none.on()&&none.reason().contains(VkTerrain.WINDOW_MIXIN),"not hooked: "+none);
        check(idle.get("vkDrawCalls").getAsLong()==0&&idle.get("regionsDrawn").getAsLong()==0&&idle.has("feed"),"idle counters "+idle);

        // The window wrapper: own title and size.
        RecordingHost rec=new RecordingHost();
        new VkTerrain.Window(rec).create(1,1,"ignored");
        check(VkTerrain.TITLE.equals(rec.title)&&rec.w==VkTerrain.WIDTH&&rec.h==VkTerrain.HEIGHT,"test window title and size");
        // The live presenter factory fails cleanly when GLFW has no Vulkan functions (no Vulkan loaded).
        PresentState bare=new PresentState(1,1);
        VkTerrain.presenter(0x1000,rec,bare).run();
        check(bare.done&&bare.failure!=null&&bare.failure.contains("Vulkan surface functions"),"no GLFW Vulkan: "+bare.failure);
        // A presenter that ended stops mesh ingestion: the sink is not registered, the feed is closed and empty.
        check(VkTerrain.FEED.closed()&&VkTerrain.FEED.queuedBytes()==0&&vesper.engine.bridge.TerrainBridge.sink()!=VkTerrain.SINK
                &&!VkTerrain.enabled(),"ended presenter stops ingestion");
        long refused=VkTerrain.FEED.refusedClosed.get()+VkTerrain.FEED.drops.get()+VkTerrain.FEED.uploads.get();
        VkTerrain.SINK.uploaded(1,0,28,0,4,6,vertices(4,28,0),null);
        VkTerrain.SINK.dropped(1,0);
        check(!VkTerrain.SINK.repeated(1),"an ended consumer holds no lists");
        check(VkTerrain.FEED.refusedClosed.get()+VkTerrain.FEED.drops.get()+VkTerrain.FEED.uploads.get()==refused
                &&VkTerrain.FEED.drain().isEmpty(),"a late sink call after the presenter ended queues nothing");

        VkDevice dev=new VkDevice(2000);
        dev.start(new VkDeviceCheck.FakeHost(),(w,h,s)->VkDeviceCheck.presenting(s,3));
        VkDeviceCheck.await(()->dev.state.framesPresented.get()==3,"frames");
        TerrainScene scene=new TerrainScene(feed,new TerrainScene.Options(16L<<20,1L<<20,true,true));
        var noScene=VkTerrain.snapshot(new JsonObject(),on,dev,null,feed,null);
        check(!noScene.on()&&noScene.reason().contains("scene not started"),"no scene: "+noScene);
        var notStarted=VkTerrain.snapshot(new JsonObject(),on,dev,scene,feed,null);
        check(!notStarted.on()&&notStarted.reason().contains("scene not started"),"scene not started: "+notStarted);
        scene.started=true;
        var noMeshes=VkTerrain.snapshot(new JsonObject(),on,dev,scene,feed,null);
        check(!noMeshes.on()&&noMeshes.reason().startsWith("awaiting terrain meshes"),"no meshes: "+noMeshes);
        feed.layout(LAYOUT);
        feed.upload(TerrainPlan.sectionKey(0,0,0),TerrainFeed.SOLID,28,0,4,6,vertices(4,28,0),null);
        var noView=VkTerrain.snapshot(new JsonObject(),on,dev,scene,feed,null);
        check(!noView.on()&&noView.reason().startsWith("awaiting visible-section lists"),"no view: "+noView);
        feed.camera(new TerrainFeed.Camera(ortho(100),0,0,0));
        feed.view(1,new long[]{TerrainPlan.sectionKey(0,0,0)},null,null);
        var noAtlas=VkTerrain.snapshot(new JsonObject(),on,dev,scene,feed,null);
        check(!noAtlas.on()&&noAtlas.reason().startsWith("awaiting the block atlas"),"no atlas: "+noAtlas);
        scene.atlasUploads=1;
        var noDraws=VkTerrain.snapshot(new JsonObject(),on,dev,scene,feed,null);
        check(!noDraws.on()&&noDraws.reason().startsWith("no terrain drawn yet"),"no draws: "+noDraws);
        scene.drawCalls=12;
        scene.regionsDrawn=4;
        scene.framesDrawn=2;
        JsonObject e=new JsonObject();
        var engaged=VkTerrain.snapshot(e,on,dev,scene,feed,null);
        check(engaged.equals(on),"engaged: "+engaged);
        check(e.get("vkDrawCalls").getAsLong()==12&&e.get("regionsDrawn").getAsLong()==4&&e.has("vkFrameMs")
                &&e.get("framesPresented").getAsLong()==3&&e.getAsJsonObject("feed").get("uploads").getAsLong()==1,"counters "+e);
        var faulted=VkTerrain.snapshot(new JsonObject(),on,dev,scene,feed,"vkterrain frame fault: boom");
        check(!faulted.on()&&faulted.reason().contains("boom"),"a fault is never engaged: "+faulted);
        dev.stop();
    }
}
