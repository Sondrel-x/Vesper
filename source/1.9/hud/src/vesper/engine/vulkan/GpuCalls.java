package vesper.engine.vulkan;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * The native calls GpuContext needs on top of VkCalls and TerrainCalls: same letters, same LWJGL 3.3 stub naming. VkGpuCheck
 * resolves every signature against the game's LWJGL jar.
 */
public final class GpuCalls{
    public static final List<String> SIGNATURES=List.of(
            "PIIIIV",      // vkCmdDraw
            "PIIIIIV",     // vkCmdDrawIndexed
            "PJJIPV",      // vkCmdCopyBuffer
            "PJIJIIPV",    // vkCmdCopyImage
            "PJIJIPV",     // vkCmdCopyImageToBuffer
            "PJIPIPV",     // vkCmdClearColorImage, vkCmdClearDepthStencilImage
            "PJII",        // vkResetDescriptorPool
            "PJIJIIPIV",   // vkCmdBlitImage
            "PJIIV",       // vkCmdResetQueryPool
            "PIJIV",       // vkCmdWriteTimestamp
            "PJIIPPJII");  // vkGetQueryPoolResults

    private final MethodHandle draw, drawIndexed, copyBuffer, copyImage, copyToBuffer, clearImage, resetPool, blitImage, resetQueries, timestamp, queryResults;

    GpuCalls() throws ReflectiveOperationException{
        Class<?> c=VkCalls.jniClass();
        draw=find(c,"PIIIIV"); drawIndexed=find(c,"PIIIIIV"); copyBuffer=find(c,"PJJIPV"); copyImage=find(c,"PJIJIIPV");
        copyToBuffer=find(c,"PJIJIPV"); clearImage=find(c,"PJIPIPV"); resetPool=find(c,"PJII");
        blitImage=find(c,"PJIJIIPIV"); resetQueries=find(c,"PJIIV"); timestamp=find(c,"PIJIV"); queryResults=find(c,"PJIIPPJII");
    }

    /** Null when every stub exists in the LWJGL on the class path. Loads no natives. */
    public static String resolveProblem(){
        try{
            Class<?> c=VkCalls.jniClass();
            List<String> missing=new ArrayList<>();
            for(String sig:SIGNATURES)try{find(c,sig);}catch(NoSuchMethodException e){missing.add(sig);}
            return missing.isEmpty()?null:"unresolved JNI stubs: "+missing;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            return "JNI stubs: "+e;
        }
    }
    private static MethodHandle find(Class<?> c,String sig) throws NoSuchMethodException,IllegalAccessException{
        MethodType t=VkCalls.type(sig);
        for(String name:VkCalls.spellings(sig))
            try{return MethodHandles.publicLookup().findStatic(c,name,t);}catch(NoSuchMethodException next){}
        throw new NoSuchMethodException(sig);
    }

    void draw(long cb,int vertices,int instances,int first,int firstInstance,long fn){
        try{draw.invokeExact(cb,vertices,instances,first,firstInstance,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void drawIndexed(long cb,int indices,int instances,int first,int baseVertex,int firstInstance,long fn){
        try{drawIndexed.invokeExact(cb,indices,instances,first,baseVertex,firstInstance,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void copyBuffer(long cb,long from,long to,int count,long regions,long fn){
        try{copyBuffer.invokeExact(cb,from,to,count,regions,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void copyImage(long cb,long from,int fromLayout,long to,int toLayout,int count,long regions,long fn){
        try{copyImage.invokeExact(cb,from,fromLayout,to,toLayout,count,regions,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void copyToBuffer(long cb,long image,int layout,long buffer,int count,long regions,long fn){
        try{copyToBuffer.invokeExact(cb,image,layout,buffer,count,regions,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void clearImage(long cb,long image,int layout,long value,int count,long ranges,long fn){
        try{clearImage.invokeExact(cb,image,layout,value,count,ranges,fn);}catch(Throwable t){throw rethrow(t);}
    }
    int resetPool(long device,long pool,int flags,long fn){
        try{return (int)resetPool.invokeExact(device,pool,flags,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void blitImage(long cb,long from,int fromLayout,long to,int toLayout,int count,long regions,int filter,long fn){
        try{blitImage.invokeExact(cb,from,fromLayout,to,toLayout,count,regions,filter,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void resetQueries(long cb,long pool,int first,int count,long fn){
        try{resetQueries.invokeExact(cb,pool,first,count,fn);}catch(Throwable t){throw rethrow(t);}
    }
    void timestamp(long cb,int stage,long pool,int query,long fn){
        try{timestamp.invokeExact(cb,stage,pool,query,fn);}catch(Throwable t){throw rethrow(t);}
    }
    int queryResults(long device,long pool,int first,int count,long bytes,long to,long stride,int flags,long fn){
        try{return (int)queryResults.invokeExact(device,pool,first,count,bytes,to,stride,flags,fn);}catch(Throwable t){throw rethrow(t);}
    }
    private static RuntimeException rethrow(Throwable t){
        if(t instanceof RuntimeException r)return r;
        if(t instanceof Error e)throw e;
        return new IllegalStateException(t);
    }
}
