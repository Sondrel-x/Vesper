package vesper.engine.bridge;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.LongConsumer;
import vesper.engine.Modules;
import vesper.engine.bridge.SodiumMeshes.Order;

/**
 * sodiumbridge without Sodium: the vertex decoder on hand-made bytes, and SodiumMeshes against a recording sink. Whether
 * the byte layout and the reflective access match the real jar is tools/interop-scan/SodiumMeshConformance's job.
 */
public final class SodiumBridgeCheck{
    private SodiumBridgeCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("sodiumbridge: "+what);}

    /** Records what a sink is told; buffers are copied during the call, as the contract asks. */
    static final class Recorder implements TerrainBridge.MeshSink{
        final List<String> log=new ArrayList<>();
        int[] indices;
        float firstX;
        long[][] lists;
        boolean holds=true;
        private static int[] ints(ByteBuffer b){
            if(b==null)return null;
            int[] out=new int[b.remaining()/4];
            b.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer().get(out);
            return out;
        }
        @Override public void uploaded(long key,int layer,int stride,int position,int vertices,int count,ByteBuffer v,ByteBuffer sorted){
            check(stride==28&&position==0&&v.remaining()==vertices*28,"decoded vertex bytes");
            check((sorted!=null)==(layer==2)&&(sorted==null||sorted.remaining()==count*4),"indices only for translucent");
            log.add("up "+key+"/"+layer+" "+vertices+"v "+count+"i");
            if(sorted!=null)indices=ints(sorted);
            firstX=v.getFloat(v.position());
        }
        @Override public void resorted(long key,int count,ByteBuffer sorted){log.add("sort "+key+" "+count);indices=ints(sorted);}
        @Override public void dropped(long key,int layer){log.add("drop "+key+"/"+layer);}
        @Override public void visible(long serial,long[] a,long[] b,long[] c){log.add("lists");lists=new long[][]{a,b,c};}
        @Override public boolean repeated(long serial){if(holds)log.add("same");return holds;}
        @Override public void producerStopped(String why){log.add("stopped");}
        String take(){String s=String.join(", ",log);log.clear();return s;}
    }

    static ByteBuffer quads(int n){
        ByteBuffer b=ByteBuffer.allocateDirect(n*80).order(ByteOrder.nativeOrder());
        for(int v=0;v<n*4;v++){
            // x = 1 block: q = (1+8) * 2^20 / 32 = 294912 = 288 << 10
            b.putInt(v*20,288|256<<10|256<<20);
            b.putInt(v*20+8,0x80402010);
            b.putShort(v*20+12,(short)(16384|0x8000));
            b.putShort(v*20+14,(short)8192);
            b.put(v*20+16,(byte)8).put(v*20+17,(byte)248);
        }
        return b;
    }
    static ByteBuffer ints(int... v){
        ByteBuffer b=ByteBuffer.allocateDirect(v.length*4).order(ByteOrder.nativeOrder());
        for(int i=0;i<v.length;i++)b.putInt(i*4,v[i]);
        return b;
    }
    private static void built(SodiumMeshes m,long key,int solid,int cutout,int translucent,Order order,ByteBuffer sorted){
        int[] n={solid,cutout,translucent};
        m.built(key,i->n[i]==0?null:quads(n[i]),order,sorted);
    }
    private static SodiumMeshes.Visible lists(long... keys){
        return (reverse,out)->{for(int i=0;i<keys.length;i++)out.accept(keys[reverse?keys.length-1-i:i]);};
    }

    /** Run in a fresh JVM: bridge failure is terminal for the session. */
    public static void main(String[] args){
        run();
        Recorder r=new Recorder();
        TerrainBridge.sink(r);
        built(SodiumBridge.MESHES,1,1,0,1,Order.SORTED,ints(0,1,2,2,3,0));
        check(SodiumBridge.MESHES.known()==1,"cached sorted section");
        r.take();
        SodiumBridge.uploading(null); // force the upload hook's failure path
        check(SodiumBridge.MESHES.known()==0&&TerrainBridge.sink()==null&&r.take().equals("stopped"),
                "failed bridge releases sections and detaches without replaying drops");
    }

    public static void run(){
        decoder();
        meshes();
        frames();
        engagement();
        System.out.println("Vesper engine sodiumbridge verified.");
    }

    private static void decoder(){
        ByteBuffer out=ByteBuffer.allocateDirect(28*4).order(ByteOrder.nativeOrder());
        SodiumMesh.decode(quads(1),4,out);
        check(out.getFloat(0)==1f&&out.getFloat(4)==0f&&out.getFloat(8)==0f&&out.getInt(12)==0x80402010,"position and colour");
        check(out.getFloat(16)==0.5f&&out.getFloat(20)==0.25f&&out.getShort(24)==0&&out.getShort(26)==240,"texture and light");
        check(SodiumMesh.vertices(160)==8&&SodiumMesh.vertices(100)==-1&&SodiumMesh.vertices(0)==-1,"whole quads only");
        check(SodiumMesh.key(8,-4,16,5<<5|3<<2|2)==TerrainContract.sectionKey(13,-2,19),"section index");
        boolean threw=false;
        try{SodiumMesh.decode(quads(1),8,out);}catch(IllegalArgumentException e){threw=true;}
        check(threw,"short buffers refused");
    }

    private static void meshes(){
        Recorder r=new Recorder();
        TerrainBridge.MeshSink[] sink={null};
        SodiumMeshes m=new SodiumMeshes(()->sink[0]);
        built(m,1,1,0,0,Order.UNKNOWN,null);
        check(!m.wanted()&&m.known()==0&&m.uploads==0,"nothing without a sink");
        sink[0]=r;
        built(m,1,2,1,0,Order.UNKNOWN,null);
        check(r.take().equals("up 1/0 8v 12i, up 1/1 4v 6i")&&r.firstX==1f&&m.orderUnknown==0,"opaque layers");
        // Translucent: explicit order, a re-sort, an order Sodium keeps across a rebuild, then the shared pattern.
        built(m,1,2,0,2,Order.SORTED,ints(4,5,6,6,7,4,0,1,2,2,3,0));
        check(r.take().equals("up 1/0 8v 12i, drop 1/1, up 1/2 8v 12i")&&r.indices[0]==4,"sorted upload");
        m.sorted(1,Order.SORTED,ints(0,1,2,2,3,0,4,5,6,6,7,4));
        check(r.take().equals("sort 1 12")&&r.indices[0]==0,"re-sort");
        m.sorted(1,Order.SORTED,ints(4,5,6,6,7,4,0,1,2,2,3,0));
        r.take();
        built(m,1,0,0,2,Order.KEEP,null);
        check(r.take().equals("drop 1/0, up 1/2 8v 12i")&&r.indices[0]==4,"kept order sent again");
        built(m,1,0,0,300,Order.SHARED,null);
        check(r.take().equals("up 1/2 1200v 1800i")&&r.indices[6]==4&&r.indices[1799]==1196,"shared pattern grows");
        // An order for another quad count cannot replace the current one.
        m.sorted(1,Order.SORTED,ints(0,1,2,2,3,0));
        check(r.take().equals("drop 1/2")&&m.refusedShape==1,"mismatched re-sort drops the mesh");
        m.sorted(1,Order.SHARED,null);
        check(r.take().isEmpty(),"re-sort without a mesh ignored");
        built(m,2,0,0,1,Order.KEEP,null);
        check(r.take().equals("up 2/2 4v 6i")&&m.orderUnknown==1,"kept order we never saw is counted");
        built(m,2,0,0,1,Order.SORTED,ints(0,1,2,2,3,0,0,1,2,2,3,0));
        check(r.take().equals("up 2/2 4v 6i")&&m.refusedShape==2,"more indices than quads refused");
        m.built(3,i->i==0?ByteBuffer.allocateDirect(50):null,Order.UNKNOWN,null);
        check(r.take().isEmpty()&&m.refusedShape==3&&m.known()==1,"broken vertex data refused");
        m.removed(2);
        m.removed(99);
        check(r.take().equals("drop 2/2"),"removal");
        built(m,4,1,1,0,Order.UNKNOWN,null);
        r.take();
        m.clear();
        check(r.take().equals("drop 4/0, drop 4/1")&&m.known()==0,"clear drops everything");
        // A new sink has none of the old meshes.
        built(m,5,1,0,0,Order.UNKNOWN,null);
        sink[0]=new Recorder();
        check(m.wanted()&&m.known()==0,"a new sink starts empty");
    }

    private static void frames(){
        Recorder r=new Recorder();
        SodiumMeshes m=new SodiumMeshes(()->r);
        built(m,1,1,0,1,Order.SHARED,null);
        built(m,2,1,1,1,Order.SHARED,null);
        r.take();
        m.frame(lists(1,2,7));
        check(r.take().equals("lists")&&Arrays.equals(r.lists[0],new long[]{1,2})&&Arrays.equals(r.lists[1],new long[]{2})
                &&Arrays.equals(r.lists[2],new long[]{2,1}),"per layer, translucent reversed");
        check(m.lastSections==3&&m.lastUnknown==1&&m.sectionsPublished==5,"counters");
        m.frame(lists(1,2,7));
        check(r.take().equals("same")&&m.framesRepeated==1,"unchanged frame");
        m.frame(lists(2,1));
        check(r.take().equals("lists")&&r.lists[2][0]==1,"changed order is sent");
        r.holds=false;
        m.frame(lists(2,1));
        check(r.take().equals("lists"),"a sink that lost the lists gets them again");
        r.holds=true;
        built(m,1,0,0,0,Order.UNKNOWN,null);
        r.take();
        m.frame(lists(2,1));
        check(r.take().equals("lists")&&r.lists[0].length==1&&m.lastUnknown==1,"an emptied section leaves the lists");
        long[] many=new long[1000];
        for(int i=0;i<many.length;i++){many[i]=100+i;built(m,many[i],1,0,0,Order.UNKNOWN,null);}
        r.take();
        m.frame(lists(many));
        m.clear();
        built(m,9,0,0,1,Order.SORTED,ints(0,1,2,2,3,0));
        check(m.retainedBytes()==24,"one retained order");
        m.sorted(9,Order.SHARED,null);
        check(m.retainedBytes()==0,"replacement releases order");
        m.clear();
        for(long key:many)built(m,key,1,0,0,Order.UNKNOWN,null);
        r.take();
        m.frame(lists(many));
        check(r.take().equals("lists"),"new world must resend identical keys");
        check(r.lists[0].length==1000&&r.lists[0][999]==1099,"lists grow");
    }

    private static void engagement(){
        var on=new Modules.State(true,"explicit on");
        var off=new Modules.State(false,"explicit off");
        Recorder r=new Recorder();
        SodiumMeshes m=new SodiumMeshes(()->r);
        check(SodiumBridge.snapshot(new JsonObject(),off,m,null).equals(off),"off stays off");
        check(SodiumBridge.snapshot(new JsonObject(),on,m,null).reason().startsWith("awaiting Sodium section uploads"),"no uploads");
        built(m,1,1,0,0,Order.UNKNOWN,null);
        check(SodiumBridge.snapshot(new JsonObject(),on,m,null).reason().startsWith("awaiting a frame"),"no frame");
        m.frame(lists(1));
        JsonObject e=new JsonObject();
        check(SodiumBridge.snapshot(e,on,m,null).equals(on)&&e.get("onScreen").getAsString().equals("sodium"),"engaged");
        check(!SodiumBridge.snapshot(new JsonObject(),on,m,"upload: boom").on(),"a failure is never engaged");
        // Off in this JVM: the hooks do nothing and never look for Sodium.
        if(!SodiumBridge.enabled()){
            SodiumBridge.armFrame();
            SodiumBridge.rendering(new Object());
            check(SodiumBridge.MESHES.frames==0,"inert when off");
        }
    }
}
