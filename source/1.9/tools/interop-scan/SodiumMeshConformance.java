import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.lwjgl.system.MemoryUtil;
import vesper.engine.bridge.SodiumMesh;
import vesper.engine.bridge.TerrainContract;

/**
 * Black-box conformance of vesper.engine.bridge.SodiumMesh against the real Sodium jar on the classpath (no game, no GL):
 * known vertices go through Sodium's own encoder, SodiumMesh decodes them, and position, colour, texture coordinate,
 * light, quad index pattern and section index layout must match. Run it again before accepting another Sodium version.
 */
public final class SodiumMeshConformance{
    private static final String P="net.caffeinemc.mods.sodium.client.render.chunk.";
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    public static void main(String[] args) throws Exception{
        SodiumFixture.main(args);
        SodiumFixture.hooks();
        Class<?> vertexClass=Class.forName(P+"vertex.format.ChunkVertexEncoder$Vertex");
        Object type=Class.forName(P+"vertex.format.impl.CompactChunkVertex").getConstructor().newInstance();
        Class<?> typeApi=Class.forName(P+"vertex.format.ChunkVertexType"), encoderApi=Class.forName(P+"vertex.format.ChunkVertexEncoder");
        Object encoder=typeApi.getMethod("getEncoder").invoke(type);
        Method write=encoderApi.getMethod("write",long.class,int.class,vertexClass.arrayType(),int.class);
        Field fx=vertexClass.getField("x"), fy=vertexClass.getField("y"), fz=vertexClass.getField("z"), fc=vertexClass.getField("color"),
                fao=vertexClass.getField("ao"), fu=vertexClass.getField("u"), fv=vertexClass.getField("v"), fl=vertexClass.getField("light");
        check(type.getClass().getField("STRIDE").getInt(null)==SodiumMesh.SODIUM_STRIDE,"stride");

        long p=MemoryUtil.nmemCalloc(1,4L*SodiumMesh.SODIUM_STRIDE);
        ByteBuffer raw=MemoryUtil.memByteBuffer(p,4*SodiumMesh.SODIUM_STRIDE).order(ByteOrder.nativeOrder());
        ByteBuffer out=ByteBuffer.allocateDirect(4*SodiumMesh.STRIDE).order(ByteOrder.nativeOrder());
        Random random=new Random(20261223);
        float worstPosition=0, worstUv=0;
        int worstLight=0;
        for(int round=0;round<20_000;round++){
            Object quad=Array.newInstance(vertexClass,4);
            float[][] want=new float[4][5];
            int[] color=new int[4], light=new int[4];
            for(int i=0;i<4;i++){
                Object v=vertexClass.getConstructor().newInstance();
                Array.set(quad,i,v);
                for(int k=0;k<3;k++)want[i][k]=random.nextFloat()*18-1;
                want[i][3]=0.25f+random.nextFloat()*0.01f;
                want[i][4]=0.5f+random.nextFloat()*0.01f;
                color[i]=random.nextInt();
                light[i]=random.nextInt(16)<<4|random.nextInt(16)<<20;
                fx.setFloat(v,want[i][0]); fy.setFloat(v,want[i][1]); fz.setFloat(v,want[i][2]);
                fc.setInt(v,color[i]); fao.setFloat(v,1f); fu.setFloat(v,want[i][3]); fv.setFloat(v,want[i][4]); fl.setInt(v,light[i]);
            }
            int section=random.nextInt(256);
            long end=(long)write.invoke(encoder,p,1,quad,section);
            check(end==p+4L*SodiumMesh.SODIUM_STRIDE,"bytes written");
            SodiumMesh.decode(raw,4,out);
            for(int i=0;i<4;i++){
                int b=i*SodiumMesh.STRIDE;
                if(round==0)System.out.println("raw "+hex(raw,i)+"  colour "+Integer.toHexString(color[i])+" light "+Integer.toHexString(light[i])
                        +" -> uv2 "+out.getShort(b+24)+","+out.getShort(b+26)+" colour "+Integer.toHexString(out.getInt(b+12)));
                for(int k=0;k<3;k++)worstPosition=Math.max(worstPosition,Math.abs(out.getFloat(b+4*k)-want[i][k]));
                for(int k=0;k<2;k++)worstUv=Math.max(worstUv,Math.abs(out.getFloat(b+16+4*k)-want[i][3+k]));
                worstLight=Math.max(worstLight,Math.max(Math.abs(out.getShort(b+24)-(light[i]&0xFFFF)),Math.abs(out.getShort(b+26)-(light[i]>>>16))));
                check(out.getInt(b+12)==color[i],"colour "+Integer.toHexString(color[i])+" read as "+Integer.toHexString(out.getInt(b+12)));
                check((raw.get(i*SodiumMesh.SODIUM_STRIDE+19)&0xFF)==section,"section index byte");
            }
        }
        System.out.println("worst position error "+worstPosition+" blocks, uv "+worstUv+", light "+worstLight+" of 240");
        check(worstPosition<=1f/16384,"position");
        check(worstUv<=1.5f/32768,"uv");
        check(worstLight==0,"light");

        // AO: how it reaches the bytes (Vesper draws the colour as it is).
        Object quad=Array.newInstance(vertexClass,4);
        for(int i=0;i<4;i++){
            Object v=vertexClass.getConstructor().newInstance();
            Array.set(quad,i,v);
            fc.setInt(v,0xFFFFFFFF); fao.setFloat(v,0.5f);
        }
        write.invoke(encoder,p,1,quad,0);
        System.out.println("white at ao 0.5 encodes as "+Integer.toHexString(raw.getInt(8)));

        // Section index inside a region.
        Method pack=Class.forName(P+"LocalSectionIndex").getMethod("pack",int.class,int.class,int.class);
        for(int x=0;x<8;x++)for(int y=0;y<4;y++)for(int z=0;z<8;z++)
            check(SodiumMesh.key(80,-4,-16,(int)pack.invoke(null,x,y,z))==TerrainContract.sectionKey(80+x,-4+y,-16+z),"section index "+x+","+y+","+z);

        // The shared quad pattern Sodium draws unsorted meshes with.
        Class<?> indexType=Class.forName(P+"SharedQuadIndexBuffer$IndexType");
        Object ints=indexType.getField("INTEGER").get(null);
        Method fill=indexType.getMethod("createIndexBuffer",ByteBuffer.class,int.class);
        fill.setAccessible(true);
        ByteBuffer theirs=ByteBuffer.allocateDirect(3*24).order(ByteOrder.nativeOrder());
        fill.invoke(ints,theirs,3);
        ByteBuffer ours=SodiumMesh.quadIndices(3);
        for(int i=0;i<18;i++)check(theirs.getInt(i*4)==ours.getInt(i*4),"quad index "+i+": "+theirs.getInt(i*4)+" / "+ours.getInt(i*4));
        MemoryUtil.nmemFree(p);
        bridge(vertexClass);
        System.out.println("SodiumMesh matches the Sodium jar on the classpath.");
    }
    private static Object make(String cls,Class<?>[] types,Object... args) throws Exception{
        var c=Class.forName(cls).getDeclaredConstructor(types);
        c.setAccessible(true);
        return c.newInstance(args);
    }

    /**
     * SodiumBridge's reflective access end to end: real Sodium result and list objects, built by hand (no GL, no world),
     * go through the hook entry points into a sink. Covers every member SodiumBridge looks up.
     */
    private static void bridge(Class<?> vertexClass) throws Exception{
        // NativeBuffer asks Sodium's options whether to trace memory: the in-memory defaults, nothing read from disk.
        Field options=Class.forName("net.caffeinemc.mods.sodium.client.SodiumClientMod").getDeclaredField("OPTIONS");
        options.setAccessible(true);
        options.set(null,Class.forName("net.caffeinemc.mods.sodium.client.gui.SodiumOptions").getMethod("defaults").invoke(null));
        Class<?> region=Class.forName(P+"region.RenderRegion"), section=Class.forName(P+"RenderSection"), pass=Class.forName(P+"terrain.TerrainRenderPass"),
                nativeBuffer=Class.forName("net.caffeinemc.mods.sodium.client.util.NativeBuffer"), parts=Class.forName(P+"data.BuiltSectionMeshParts"),
                sorter=Class.forName(P+"translucent_sorting.data.Sorter"), sortOutput=Class.forName(P+"compile.ChunkSortOutput"),
                translucentData=Class.forName(P+"translucent_sorting.data.TranslucentData"), info=Class.forName(P+"data.BuiltSectionInfo"),
                staging=Class.forName("net.caffeinemc.mods.sodium.client.gl.arena.staging.StagingBuffer");
        Object r=make(P+"region.RenderRegion",new Class<?>[]{int.class,int.class,int.class,staging},1,-1,2,null);
        int sx=8+5, sy=-4+2, sz=16+3;
        Object s=make(P+"RenderSection",new Class<?>[]{region,int.class,int.class,int.class},r,sx,sy,sz);
        long key=TerrainContract.sectionKey(sx,sy,sz);
        Class<?> passes=Class.forName(P+"terrain.DefaultTerrainRenderPasses");
        Method copy=nativeBuffer.getMethod("copy",ByteBuffer.class);
        ByteBuffer quad=ByteBuffer.allocateDirect(80).order(ByteOrder.nativeOrder());
        var meshes=new java.util.HashMap<Object,Object>();
        for(String name:new String[]{"SOLID","TRANSLUCENT"})
            meshes.put(passes.getField(name).get(null),parts.getConstructor(nativeBuffer,int[].class).newInstance(copy.invoke(null,quad),new int[]{4,0}));
        Object build=make(P+"compile.ChunkBuildOutput",new Class<?>[]{section,int.class,translucentData,info,java.util.Map.class},s,0,null,null,meshes);
        Object shared=make(P+"translucent_sorting.data.SharedIndexSorter",new Class<?>[]{int.class},1);
        sortOutput.getMethod("setSorter",sorter).invoke(build,shared);

        var log=new java.util.ArrayList<String>();
        var sink=new vesper.engine.bridge.TerrainBridge.MeshSink(){
            @Override public void uploaded(long k,int layer,int stride,int position,int vertices,int count,ByteBuffer v,ByteBuffer sorted){
                check(k==key,"section key");
                log.add("up"+layer+":"+vertices+":"+count+":"+(sorted!=null));
            }
            @Override public void resorted(long k,int count,ByteBuffer sorted){log.add("sort:"+count+":"+sorted.order(ByteOrder.nativeOrder()).getInt(0));}
            @Override public void dropped(long k,int layer){log.add("drop"+layer);}
            @Override public void visible(long serial,long[] a,long[] b,long[] c){
                check(a.length==1&&a[0]==key&&b.length==0&&c.length==1&&c[0]==key,"visible lists");
                check(serial==1,"first camera serial");
                log.add("lists");
            }
            @Override public boolean repeated(long serial){check(serial==2,"fresh serial on repeat");log.add("same");return true;}
            @Override public void producerStopped(String why){throw new AssertionError(why);}
        };
        vesper.engine.bridge.TerrainBridge.sink(sink);
        vesper.engine.bridge.SodiumBridge.startup(java.util.Map.of(vesper.engine.bridge.SodiumBridge.ID,new vesper.engine.Modules.State(true,"conformance")));
        vesper.engine.bridge.SodiumBridge.uploading(java.util.List.of(build));
        check(log.toString().equals("[up0:4:6:false, up2:4:6:true]"),"build result: "+log);

        // A sort-only result with explicit indices (any Sorter: a proxy stands in for the translucent sorters).
        ByteBuffer order=ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder());
        for(int i:new int[]{2,3,0,0,1,2})order.putInt(i);
        order.flip();
        Object indices=copy.invoke(null,order);
        Object proxy=java.lang.reflect.Proxy.newProxyInstance(sorter.getClassLoader(),new Class<?>[]{sorter},
                (self,m,a)->m.getName().equals("getIndexBuffer")?indices:null);
        log.clear();
        vesper.engine.bridge.SodiumBridge.uploading(java.util.List.of(make(P+"compile.ChunkSortOutput",new Class<?>[]{section,int.class,sorter},s,0,proxy)));
        check(log.toString().equals("[sort:6:2]"),"sort result: "+log);

        // Visible lists: Sodium's own region list and sorted lists, behind a manager that was never constructed.
        Object list=region.getMethod("getRenderList").invoke(r);
        Object sections=Class.forName(P+"LocalSectionIndex").getMethod("pack",int.class,int.class,int.class).invoke(null,5,2,3);
        list.getClass().getMethod("reset",int.class,boolean.class).invoke(list,1,false);
        list.getClass().getMethod("add",int.class,int.class).invoke(list,sections,-1);
        // As createRenderLists does before it hands the lists out: fills the ordered section array from the bitmap.
        Class<?> provider=Class.forName(P+"lists.SortItemsProvider");
        int[][] items={new int[256]};
        Object scratch=java.lang.reflect.Proxy.newProxyInstance(provider.getClassLoader(),new Class<?>[]{provider},(self,m,a)->switch(m.getName()){
            case "getCachedSortItems"->items[0];
            case "setCachedSortItems"->{items[0]=(int[])a[0];yield null;}
            default->java.lang.reflect.InvocationHandler.invokeDefault(self,m,a);
        });
        list.getClass().getMethod("prepareForRender",net.minecraft.class_4076.class,provider)
                .invoke(list,net.minecraft.class_4076.method_18676(0,0,0),scratch);
        Object arrays=Class.forName("it.unimi.dsi.fastutil.objects.ObjectArrayList").getConstructor().newInstance();
        ((java.util.List<Object>)arrays).add(list);
        Object sorted=make(P+"lists.SortedRenderLists",new Class<?>[]{arrays.getClass()},arrays);
        Class<?> managerClass=Class.forName(P+"RenderSectionManager");
        Field unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object manager=((sun.misc.Unsafe)unsafeField.get(null)).allocateInstance(managerClass);
        Field lists=managerClass.getDeclaredField("renderLists");
        lists.setAccessible(true);
        lists.set(manager,sorted);
        log.clear();
        for(int i=0;i<2;i++){
            vesper.engine.bridge.SodiumBridge.armFrame();
            vesper.engine.bridge.SodiumBridge.rendering(manager);
            vesper.engine.bridge.SodiumBridge.rendering(manager);   // later layers of the same frame publish nothing
        }
        check(log.toString().equals("[lists, same]"),"frames: "+log);
        log.clear();
        vesper.engine.bridge.SodiumBridge.removed(sx,sy,sz);
        check(log.toString().equals("[drop0, drop2]"),"removal: "+log);
        log.clear();
        vesper.engine.bridge.SodiumBridge.armFrame();
        vesper.engine.bridge.SodiumBridge.destroyed();
        vesper.engine.bridge.SodiumBridge.rendering(manager);
        check(log.isEmpty(),"destroy cancels pending camera");
        System.out.println("SodiumBridge reads real Sodium results and lists.");
    }

    private static String hex(ByteBuffer b,int vertex){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<5;i++)s.append(String.format("%08x ",b.getInt(vertex*SodiumMesh.SODIUM_STRIDE+4*i)));
        return s.toString();
    }
}
