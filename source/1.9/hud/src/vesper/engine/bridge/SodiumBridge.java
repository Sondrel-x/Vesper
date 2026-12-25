package vesper.engine.bridge;

import com.google.gson.JsonObject;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongConsumer;
import vesper.engine.Modules;

/**
 * sodiumbridge module, off by default, test only: Sodium stays the only renderer on screen, and its finished section
 * meshes and visible-section lists are also handed to the registered MeshSink (vkterrain's Vulkan test window). Read only:
 * nothing Sodium owns is changed, delayed or kept past the call.
 *
 * Exact Sodium 0.8.12+mc1.21.11 only (Environment.ADAPTERS), without Iris or Nvidium (both change what the buffers hold)
 * and never next to VulkanMod. No Sodium class is needed to compile or load this one: members are looked up by name once,
 * at the first hook, and a missing one stops the module. The hooks (mixin.sodiumbridge):
 *   RenderRegionManager.uploadResults HEAD    results about to be uploaded; their native buffers are still alive
 *   RenderSectionManager.onSectionRemoved, destroy HEAD
 *   RenderSectionManager.renderLayer HEAD     first call after vkterrain has the frame's camera: publish visible sections
 *
 * Any failure stops the module for the session and tells the sink; Sodium itself never sees an exception.
 */
public final class SodiumBridge{
    private SodiumBridge(){}
    public static final String ID="sodiumbridge";
    private static final String SODIUM="net.caffeinemc.mods.sodium.client.", CHUNK=SODIUM+"render.chunk.";

    static final SodiumMeshes MESHES=new SodiumMeshes(SodiumBridge::compatibleSink);

    private static TerrainBridge.MeshSink compatibleSink(){
        TerrainBridge.MeshSink sink=TerrainBridge.sink();
        // Only the exact Environment adapter pin reaches this reader.
        String version="0.8.12+mc1.21.11";
        if(!SodiumFade.reject(version,sink))return sink;
        if(TerrainBridge.unsink(sink)){
            try{sink.producerStopped("sodiumbridge "+SodiumFade.status(version));}
            catch(RuntimeException|LinkageError ignored){ /* already detached */ }
        }
        return null;
    }
    private static volatile boolean enabled;
    private static volatile String failure;
    private static boolean armed;

    /** Mixin plugin load, from the frozen module decisions. */
    public static void startup(Map<String,Modules.State> states){
        Modules.State s=states==null?null:states.get(ID);
        enabled=s!=null&&s.on();
    }
    public static boolean enabled(){return enabled;}

    // ---- hooks (render thread); never throw into Sodium ----
    public static void uploading(Collection<?> results){
        if(failure!=null)return;
        try{
            if(!MESHES.wanted())return;
            for(Object result:results)take(MESHES,result);
        }catch(Throwable e){fail("upload",e);}
    }
    public static void removed(int x,int y,int z){
        if(failure!=null)return;
        try{MESHES.removed(TerrainContract.sectionKey(x,y,z));}catch(Throwable e){fail("section removal",e);}
    }
    public static void destroyed(){
        if(failure!=null)return;
        try{MESHES.clear();}catch(Throwable e){fail("renderer teardown",e);}
    }
    /** vkterrain has this frame's camera: the next renderLayer call publishes the frame. */
    public static void armFrame(){armed=enabled;}
    public static void rendering(Object sectionManager){
        if(!armed||failure!=null)return;
        armed=false;
        try{
            if(MESHES.wanted())frame(MESHES,(Object)Sodium.RENDER_LISTS.invokeExact(sectionManager));
        }catch(Throwable e){fail("frame",e);}
    }

    private static void fail(String where,Throwable e){
        if(e instanceof VirtualMachineError fatal&&!(e instanceof OutOfMemoryError))throw fatal;
        MESHES.discard();
        Throwable cause=e instanceof ExceptionInInitializerError&&e.getCause()!=null?e.getCause():e;
        failure=where+": "+cause;
        System.err.println("Vesper engine: sodiumbridge stopped: "+failure);
        TerrainBridge.MeshSink s=TerrainBridge.sink();
        if(s!=null&&TerrainBridge.unsink(s))
            try{s.producerStopped("sodiumbridge "+failure);}catch(RuntimeException|LinkageError gone){ /* the sink is gone either way */ }
    }

    // ---- Sodium objects ----
    static void take(SodiumMeshes meshes,Object result) throws Throwable{
        if(!Sodium.SORT_OUTPUT.isInstance(result))return;
        Object section=(Object)Sodium.SECTION.invokeExact(result);
        long key=TerrainContract.sectionKey((int)Sodium.SECTION_X.invokeExact(section),(int)Sodium.SECTION_Y.invokeExact(section),
                (int)Sodium.SECTION_Z.invokeExact(section));
        SodiumMeshes.Order order=SodiumMeshes.Order.UNKNOWN;
        ByteBuffer sorted=null;
        if((boolean)Sodium.REUSES_INDICES.invokeExact(result))order=SodiumMeshes.Order.KEEP;
        else{
            Object sorter=(Object)Sodium.SORTER.invokeExact(result);
            if(Sodium.SHARED_SORTER.isInstance(sorter))order=SodiumMeshes.Order.SHARED;
            else if(sorter!=null){
                sorted=bytes((Object)Sodium.INDEX_BUFFER.invokeExact(sorter));
                if(sorted!=null)order=SodiumMeshes.Order.SORTED;
            }
        }
        if(!Sodium.BUILD_OUTPUT.isInstance(result)){
            meshes.sorted(key,order,sorted);
            return;
        }
        ByteBuffer[] layers=new ByteBuffer[SodiumMeshes.LAYERS];
        for(int i=0;i<layers.length;i++){
            Object mesh=(Object)Sodium.MESH.invokeExact(result,Sodium.PASSES[i]);
            if(mesh!=null)layers[i]=bytes((Object)Sodium.VERTICES.invokeExact(mesh));
        }
        meshes.built(key,i->layers[i],order,sorted);
    }
    private static ByteBuffer bytes(Object nativeBuffer) throws Throwable{
        return nativeBuffer==null?null:((ByteBuffer)Sodium.BYTES.invokeExact(nativeBuffer)).duplicate();
    }

    static void frame(SodiumMeshes meshes,Object lists){
        meshes.frame((reverse,section)->{
            try{each(lists,reverse,section);}
            catch(RuntimeException|Error e){throw e;}
            catch(Throwable e){throw new IllegalStateException(e);}
        });
    }
    private static void each(Object lists,boolean reverse,LongConsumer out) throws Throwable{
        Iterator<?> regions=(Iterator<?>)Sodium.REGIONS.invokeExact(lists,reverse);
        while(regions.hasNext()){
            Object list=regions.next();
            Object sections=(Object)Sodium.SECTIONS.invokeExact(list,reverse);
            if(sections==null)continue;   // no section with geometry in this region
            Object region=(Object)Sodium.REGION.invokeExact(list);
            int x=(int)Sodium.REGION_X.invokeExact(region), y=(int)Sodium.REGION_Y.invokeExact(region), z=(int)Sodium.REGION_Z.invokeExact(region);
            while((boolean)Sodium.HAS_NEXT.invokeExact(sections))out.accept(SodiumMesh.key(x,y,z,(int)Sodium.NEXT.invokeExact(sections)));
        }
    }

    /** Sodium's members, resolved at first use; every handle takes and returns Object where Sodium has its own types. */
    private static final class Sodium{
        static final Class<?> SORT_OUTPUT=type(CHUNK+"compile.ChunkSortOutput"), BUILD_OUTPUT=type(CHUNK+"compile.ChunkBuildOutput"),
                SHARED_SORTER=type(CHUNK+"translucent_sorting.data.SharedIndexSorter");
        private static final Class<?> RENDER_PASS=type(CHUNK+"terrain.TerrainRenderPass");
        static final Object[] PASSES={pass("SOLID"),pass("CUTOUT"),pass("TRANSLUCENT")};
        static final MethodHandle SECTION=field(CHUNK+"compile.BuilderTaskOutput","render"),
                SECTION_X=method(CHUNK+"RenderSection","getChunkX"), SECTION_Y=method(CHUNK+"RenderSection","getChunkY"),
                SECTION_Z=method(CHUNK+"RenderSection","getChunkZ"),
                MESH=method(CHUNK+"compile.ChunkBuildOutput","getMesh",RENDER_PASS),
                VERTICES=method(CHUNK+"data.BuiltSectionMeshParts","getVertexData"),
                BYTES=method(SODIUM+"util.NativeBuffer","getDirectBuffer"),
                SORTER=method(CHUNK+"compile.ChunkSortOutput","getSorter"),
                REUSES_INDICES=method(CHUNK+"compile.ChunkSortOutput","isReusingUploadedIndexData"),
                INDEX_BUFFER=method(CHUNK+"translucent_sorting.data.PresentSortData","getIndexBuffer"),
                RENDER_LISTS=method(CHUNK+"RenderSectionManager","getRenderLists"),
                REGIONS=method(CHUNK+"lists.SortedRenderLists","iterator",boolean.class),
                REGION=method(CHUNK+"lists.ChunkRenderList","getRegion"),
                SECTIONS=method(CHUNK+"lists.ChunkRenderList","sectionsWithGeometryIterator",boolean.class),
                REGION_X=method(CHUNK+"region.RenderRegion","getChunkX"), REGION_Y=method(CHUNK+"region.RenderRegion","getChunkY"),
                REGION_Z=method(CHUNK+"region.RenderRegion","getChunkZ"),
                HAS_NEXT=method(SODIUM+"util.iterator.ByteIterator","hasNext"), NEXT=method(SODIUM+"util.iterator.ByteIterator","nextByteAsInt");

        private static Class<?> type(String name){
            try{return Class.forName(name,false,SodiumBridge.class.getClassLoader());}
            catch(ClassNotFoundException e){throw new IllegalStateException("Sodium has no "+name);}
        }
        private static Object pass(String name){
            try{return type(CHUNK+"terrain.DefaultTerrainRenderPasses").getField(name).get(null);}
            catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium render pass "+name+": "+e);}
        }
        private static MethodHandle field(String owner,String name){
            try{
                Field f=type(owner).getField(name);
                f.setAccessible(true);
                return neutral(MethodHandles.lookup().unreflectGetter(f));
            }catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium field "+owner+"."+name+": "+e);}
        }
        private static MethodHandle method(String owner,String name,Class<?>... parameters){
            try{
                Method m=type(owner).getMethod(name,parameters);
                m.setAccessible(true);
                return neutral(MethodHandles.lookup().unreflect(m));
            }catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium method "+owner+"."+name+": "+e);}
        }
        private static MethodHandle neutral(MethodHandle h){
            var t=h.type();
            for(int i=0;i<t.parameterCount();i++)if(!t.parameterType(i).isPrimitive())t=t.changeParameterType(i,Object.class);
            Class<?> r=t.returnType();
            if(Iterator.class.isAssignableFrom(r))t=t.changeReturnType(Iterator.class);
            else if(!r.isPrimitive()&&r!=ByteBuffer.class)t=t.changeReturnType(Object.class);
            return h.asType(t);
        }
    }

    // ---- report ----
    /** Engaged only once meshes were handed over and a frame listed sections that have one, with no failure. */
    public static Modules.State report(JsonObject e,Modules.State state){return snapshot(e,state,MESHES,failure);}
    static Modules.State snapshot(JsonObject e,Modules.State state,SodiumMeshes m,String failure){
        e.addProperty("producer","sodium section builds (read only)");
        e.addProperty("onScreen","sodium");
        e.addProperty("uploads",m.uploads);
        e.addProperty("uploadBytes",m.uploadBytes);
        e.addProperty("drops",m.drops);
        e.addProperty("resorts",m.resorts);
        e.addProperty("refusedShape",m.refusedShape);
        e.addProperty("orderUnknown",m.orderUnknown);
        e.addProperty("frames",m.frames);
        e.addProperty("framesRepeated",m.framesRepeated);
        e.addProperty("sections",m.known());
        e.addProperty("sectionsPeak",m.peakSections);
        e.addProperty("sectionsLastFrame",m.lastSections);
        e.addProperty("unknownLastFrame",m.lastUnknown);
        if(failure!=null)e.addProperty("failure",failure);
        if(!state.on())return state;
        if(failure!=null)return new Modules.State(false,"stopped: "+failure);
        if(m.uploads==0)return new Modules.State(false,"awaiting Sodium section uploads");
        if(m.sectionsPublished==0)return new Modules.State(false,"awaiting a frame with visible Sodium sections");
        return state;
    }
}
