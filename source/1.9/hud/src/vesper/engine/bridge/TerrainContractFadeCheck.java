package vesper.engine.bridge;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import vesper.engine.bridge.TerrainContract.Fades;
import vesper.engine.bridge.TerrainContract.Layer;
import vesper.engine.bridge.TerrainContract.SectionMesh;
import vesper.engine.vulkan.TerrainFeed;
import vesper.engine.vulkan.TerrainPlan;
import vesper.engine.vulkan.TerrainScene;

/**
 * Chunk fade without a game or a GPU: from the game's per-section values through the contract and the feed to the value
 * next to each indirect draw command. Sections that are missing from the values, stale, at 0, half way and fully visible;
 * draw order and draw list unchanged by any of it; nothing kept past its frame. That the shader turns those values into the
 * game's picture is checked by vesper.engine.vulkan.SharedProbe, on a real driver. Called from TerrainContractCheck.
 */
final class TerrainContractFadeCheck {
    private TerrainContractFadeCheck() {}
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("chunk fade: "+what); }
    private static boolean throwsIae(Runnable r) {
        try { r.run(); return false; } catch (IllegalArgumentException e) { return true; }
    }

    static void run() {
        collector();
        feed();
        commands();
        module();
        hookTarget();
    }

    private static void collector() {
        var c=new TerrainContract.FadeCollector();
        check(c.take()==Fades.NONE,"nothing added");
        c.add(0,0,0,1f);
        c.add(16,0,0,1.5f);
        check(c.take()==Fades.NONE,"fully visible sections are not listed");
        c.add(-16,-64,160,0f);
        c.add(32,16,-16,0.5f);
        c.add(48,0,0,Float.NaN);
        c.add(48,0,0,-0.1f);
        c.add(5,0,0,0.5f); // not a section origin: no telling which section is meant
        Fades f=c.take();
        check(Arrays.equals(f.sections(),new long[]{TerrainContract.sectionKey(-1,-4,10),TerrainContract.sectionKey(2,1,-1)})
                &&Arrays.equals(f.visibility(),new float[]{0f,0.5f})&&f.unknown()==3,"collected "+f);
        check(c.take()==Fades.NONE&&f.sections().length==2,"nothing carried into the next frame");
        for (int i=0; i<1000; i++) c.add(i*16,0,0,0.25f);
        check(c.take().sections().length==1000,"grows");
        check(throwsIae(()->new Fades(new long[1],new float[0],0))&&throwsIae(()->new Fades(new long[1],new float[]{1f},0))
                &&throwsIae(()->new Fades(new long[1],new float[]{Float.NaN},0)),"malformed fades refused");
    }

    private static final long A=TerrainContract.sectionKey(0,0,0), B=TerrainContract.sectionKey(8,0,0),
            C=TerrainContract.sectionKey(1,0,0), D=TerrainContract.sectionKey(2,0,0);

    private static TerrainFeed.Camera camera() {
        float[] m=new float[16];
        m[0]=m[5]=m[10]=1e-5f; // sees every section used here
        m[15]=1f;
        return new TerrainFeed.Camera(m,0,0,0);
    }

    /** Values belong to the one frame they were sent for. */
    private static void feed() {
        TerrainFeed f=new TerrainFeed(1<<20);
        long[] list={A,B,C};
        f.camera(camera());
        check(f.view(1,list,null,null)&&f.latestView().fades()==TerrainFeed.Fades.NONE&&f.fadesMissing.get()==1,"no values: fully visible, counted");

        long[] keys={A,B};
        float[] values={0f,0.5f};
        f.fades(2,keys,values,0);
        keys[0]=D;
        values[1]=0.9f;
        check(f.view(2,list,null,null),"view");
        TerrainFeed.View second=f.latestView();
        check(second.fades().of(A)==0f&&second.fades().of(B)==0.5f&&second.fades().of(C)==1f&&second.fades().of(D)==1f,
                "at 0, half way, not listed; the producer's arrays are copied");
        check(TerrainScene.opaque(second).fades()==second.fades()&&TerrainScene.unfaded(second).fades().of(A)==1f
                &&TerrainScene.unfaded(second).layers()==second.layers(),"kept in the game's frame, left out elsewhere");

        // Unchanged lists: the fade goes on without them being sent again.
        f.fades(3,new long[]{A},new float[]{0.25f},0);
        check(f.viewAgain(3)&&f.latestView().layers()==second.layers()&&f.latestView().fades().of(A)==0.25f
                &&f.latestView().fades().of(B)==1f&&second.fades().of(A)==0f,"a repeated frame has its own values, the older view keeps its own");
        check(f.viewAgain(4)&&f.latestView().fades().of(A)==1f&&f.fadesMissing.get()==2,"values are not used for a second frame");

        // Stale: sent for a frame that never came.
        f.fades(5,new long[]{A},new float[]{0f},0);
        check(f.viewAgain(6)&&f.latestView().fades().of(A)==1f&&f.fadesStale.get()==1,"another frame's values refused");
        check(f.viewAgain(5)&&f.latestView().fades().of(A)==1f,"and gone");

        f.fades(7,new long[]{A,B,C,D},new float[]{Float.NaN,-1f,1f,0.5f},2);
        check(f.viewAgain(7)&&f.latestView().fades().sections().equals(Map.of(D,0.5f))&&f.fadesUnknown.get()==4,"unusable values: fully visible, counted");
        check(f.fadeFrames.get()==3,"frames with values "+f.fadeFrames.get());
        check(throwsIae(()->f.fades(8,new long[2],new float[1],0)),"lengths must match");

        // A recovered or ended consumer keeps nothing.
        f.fades(9,new long[]{A},new float[]{0f},0);
        f.restart();
        check(f.view(9,list,null,null)&&f.latestView().fades().of(A)==1f,"restart forgets waiting values");
        f.fades(10,new long[]{A},new float[]{0f},0);
        f.close();
        long unknown=f.fadesUnknown.get();
        f.fades(11,new long[]{A},new float[]{-1f},5);
        check(!f.viewAgain(10)&&f.fadesUnknown.get()==unknown,"closed: nothing taken any more");
    }

    /** One value per command, on the right command, and the same draws in the same order as without fades. */
    private static void commands() {
        TerrainPlan p=new TerrainPlan(1<<16,1<<12);
        p.beginFrame(1);
        int quads=1;
        for (long k:new long[]{A,B,C}) p.place(k,TerrainFeed.SOLID,4*quads,6*quads++);
        p.place(C,TerrainFeed.CUTOUT,4*quads,6*quads);
        for (long k:new long[]{C,B,A}) p.place(k,TerrainFeed.TRANSLUCENT,4,6);
        long[][] layers={{A,B,D,C},{C},{C,B,A}}; // D has no mesh: it must not shift the values behind it
        var plain=new TerrainFeed.View(1,layers,camera());
        var fading=new TerrainFeed.View(1,layers,camera(),new TerrainFeed.Fades(Map.of(A,0f,C,0.5f,D,0.125f)));
        for (boolean indexed:new boolean[]{true,false}) {
            var b=p.build(plain,null,indexed);
            int[] commands=b.commands().clone();
            check(b.commandCount()==7&&p.lastFading==0,"without fades");
            for (int i=0; i<7; i++) check(b.fades()[i]==1f,"fully visible without a value");
            var f=p.build(fading,null,indexed);
            check(Arrays.equals(commands,f.commands())&&f.draws().equals(b.draws())&&f.commandCount()==7,"draws and their order do not depend on fades");
            // Solid A, C (region 0), B (region 1); cutout C; translucent in blend order C, B, A.
            check(Arrays.equals(Arrays.copyOf(f.fades(),7),new float[]{0f,0.5f,1f,0.5f,0.5f,1f,0f}),"values "+Arrays.toString(Arrays.copyOf(f.fades(),7)));
            check(p.lastFading==5&&p.lastMissing==1,"counted "+p.lastFading);
            for (int i=0; i<7; i++)
                check(f.commands()[i*TerrainPlan.INTS_PER_COMMAND+4]==(indexed?i:0),"command "+i+" names its value");
        }
        check(p.sectionsFaded==10,"total");

        // Past the first size of the value array.
        TerrainPlan many=new TerrainPlan(1<<20,64);
        many.beginFrame(1);
        long[] keys=new long[3000];
        Map<Long,Float> values=new HashMap<>();
        for (int i=0; i<keys.length; i++) {
            keys[i]=TerrainPlan.sectionKey(i%8,i/8%4,0)+(i/32L<<42)*8;
            many.place(keys[i],TerrainFeed.SOLID,4,6);
            if (i%3==0) values.put(keys[i],i/3000f);
        }
        var big=many.build(new TerrainFeed.View(1,new long[][]{keys,null,null},camera(),new TerrainFeed.Fades(values)),null,true);
        int right=0;
        for (int i=0; i<big.commandCount(); i++) if (big.fades()[i]==(i%3==0?i/3000f:1f)) right++;
        check(right==big.commandCount()&&right>1024,"values grow with the commands: "+right+" of "+big.commandCount());
    }

    /** What VkTerrain does with a sink's calls, onto a feed of its own. */
    private static final class ToFeed extends TerrainContractCheck.RecordingSink {
        final TerrainFeed feed=new TerrainFeed(1<<20);
        final List<Long> fadeSerials=new ArrayList<>();
        @Override public void fades(long serial, Fades f) {
            fadeSerials.add(serial);
            feed.fades(serial,f.sections(),f.visibility(),f.unknown());
        }
        @Override public void complete(long serial) { feed.complete(serial); }
        @Override public void visible(long serial, long[] solid, long[] cutout, long[] translucent) {
            super.visible(serial,solid,cutout,translucent);
            check(feed.view(serial,solid,cutout,translucent),"view published");
        }
        @Override public boolean repeated(long serial) { return super.repeated(serial)&&feed.viewAgain(serial); }
    }

    /** The bridge's frames: the lists go out once, the values every frame, each under its own frame's serial. */
    private static void module() {
        if (!TerrainBridge.active()) return;
        TerrainBridge.MeshSink old=TerrainBridge.sink();
        ToFeed sink=new ToFeed();
        sink.feed.camera(camera());
        TerrainBridge.sink(sink);
        try {
            Object a=new Object(), b=new Object();
            for (Object token:new Object[]{a,b}) {
                var mesh=new SectionMesh(token==a?100:101,0,0,Layer.SOLID,TerrainContractCheck.BLOCK,4,6,TerrainContract.Indices.SHARED_QUADS,
                        TerrainBridge.nextVersion());
                TerrainBridge.beginUpload(Layer.SOLID,mesh.key(),mesh,ByteBuffer.allocateDirect(4*32).order(ByteOrder.nativeOrder()),null);
                TerrainBridge.endUpload(Layer.SOLID,token);
            }
            long ka=TerrainContract.sectionKey(100,0,0), kb=TerrainContract.sectionKey(101,0,0);
            Map<Layer,List<Object>> draws=Map.of(Layer.SOLID,List.of(a,b));
            var collector=new TerrainContract.FadeCollector();
            for (float v:new float[]{0f,0.5f,1f}) {
                collector.add(1600,0,0,v);
                collector.add(1616,0,0,1f);
                TerrainBridge.frame(draws,t->false,collector.take());
                var view=sink.feed.latestView();
                check(view.serial()==TerrainBridge.frames&&view.fades().of(ka)==v&&view.fades().of(kb)==1f
                        &&Arrays.equals(view.layers()[0],new long[]{ka,kb}),"section at "+v);
            }
            check(sink.frames.size()==1&&sink.repeats==2&&sink.fadeSerials.size()==3,"lists sent once, values with every frame");
            TerrainBridge.frame(draws,t->false,null);
            check(sink.fadeSerials.size()==3&&sink.feed.latestView().fades().of(ka)==1f&&sink.feed.fadesMissing.get()==1
                    &&sink.feed.fadesStale.get()==0,"a producer without values: fully visible, never the last frame's");
            // Whether a picture of these lists could stand in for the game's draw: every solid and cutout draw known, each frame anew.
            check(!sink.feed.latestView().complete(),"no cutout list: not complete");
            Map<Layer,List<Object>> both=Map.of(Layer.SOLID,List.of(a,b),Layer.CUTOUT,List.of());
            for (int i=0; i<2; i++) {
                TerrainBridge.frame(both,t->false,null);
                check(sink.feed.latestView().complete(),"every draw known, frame "+i);
            }
            TerrainBridge.frame(Map.of(Layer.SOLID,List.of(a,b,new Object()),Layer.CUTOUT,List.of()),t->false,null);
            check(!sink.feed.latestView().complete(),"one draw without a published mesh: not complete");
        } finally {
            TerrainBridge.sink(old);
        }
    }

    /**
     * With the game's classes on the class path (not in the normal build): renderBlockLayers itself writes the per-section
     * values, which is where FrameMixin reads them. Without that call every section would silently stay fully visible.
     */
    private static void hookTarget() {
        try (var raw=TerrainContractFadeCheck.class.getResourceAsStream("/net/minecraft/class_761.class")) {
            if (raw==null) return;
            int calls=calls(new DataInputStream(raw),"method_72157","net/minecraft/class_11282","method_76294",
                    "([Lnet/minecraft/class_11282$class_12294;)[Lcom/mojang/blaze3d/buffers/GpuBufferSlice;");
            check(calls==1,"renderBlockLayers writes the section values "+calls+" times");
            System.out.println("Vesper engine chunk fade hook target found in the game's class.");
        } catch (IOException e) { throw new AssertionError("chunk fade: "+e); }
    }
    /** How often a method's code calls owner.name descriptor (class file format, JVM specification 4). */
    private static int calls(DataInputStream in, String method, String owner, String name, String descriptor) throws IOException {
        in.readInt(); in.readInt();
        int n=in.readUnsignedShort();
        Object[] pool=new Object[n];
        for (int i=1; i<n; i++) {
            int tag=in.readUnsignedByte();
            switch (tag) {
                case 1 -> pool[i]=in.readUTF();
                case 3,4 -> in.readInt();
                case 5,6 -> { in.readLong(); i++; }
                case 7,8,16,19,20 -> pool[i]=new int[]{in.readUnsignedShort()};
                case 9,10,11,12,17,18 -> pool[i]=new int[]{in.readUnsignedShort(),in.readUnsignedShort()};
                case 15 -> { in.readUnsignedByte(); in.readUnsignedShort(); }
                default -> throw new IOException("constant "+tag);
            }
        }
        in.readUnsignedShort(); in.readUnsignedShort(); in.readUnsignedShort();
        in.skipNBytes(2L*in.readUnsignedShort());
        int found=0;
        for (int kind=0; kind<2; kind++) { // fields, then methods
            for (int m=in.readUnsignedShort(); m>0; m--) {
                in.readUnsignedShort();
                Object member=pool[in.readUnsignedShort()];
                in.readUnsignedShort();
                for (int a=in.readUnsignedShort(); a>0; a--) {
                    Object attribute=pool[in.readUnsignedShort()];
                    byte[] data=in.readNBytes(in.readInt());
                    if (kind==0||!method.equals(member)||!"Code".equals(attribute)) continue;
                    ByteBuffer code=ByteBuffer.wrap(data);
                    int end=8+code.getInt(4);
                    for (int at=8; at+2<end; at++) {
                        if ((data[at]&255)!=0xB6) continue; // invokevirtual
                        int index=code.getShort(at+1)&0xFFFF;
                        if (index<n&&pool[index] instanceof int[] ref&&ref.length==2&&pool[ref[0]] instanceof int[] type&&type.length==1
                                &&owner.equals(pool[type[0]])&&pool[ref[1]] instanceof int[] sig&&sig.length==2
                                &&name.equals(pool[sig[0]])&&descriptor.equals(pool[sig[1]])) found++;
                    }
                }
            }
        }
        return found;
    }
}
