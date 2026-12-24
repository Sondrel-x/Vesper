package vesper.engine.vulkan;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * Native calls for TerrainScene through LWJGL core's org.lwjgl.system.JNI, exactly like VkCalls (same signature
 * letters, same LWJGL 3.3 stub naming via VkCalls.jniName/spellings), kept separate so the vkdevice presenter's own
 * signature list is unchanged. Every signature spells the full C argument list of a Vulkan 1.0 command LWJGL's Vulkan
 * binding calls, so the game's lwjgl core jar carries the stub; VkTerrainCheck resolves each one against that jar.
 *
 * Also a native arena (alloc/release/freeAll) for structs built once at setup.
 */
public final class TerrainCalls{
    /** Every signature TerrainScene calls, with the Vulkan commands that use it. */
    public static final List<String> SIGNATURES=List.of(
            "PPV",          // vkGetPhysicalDeviceMemoryProperties, vkGetPhysicalDeviceFeatures
            "PIPV",         // vkGetPhysicalDeviceFormatProperties
            "PPPPI",        // vkCreateBuffer/Image/ImageView/ShaderModule/PipelineLayout/DescriptorSetLayout/DescriptorPool/Sampler/CommandPool, vkAllocateMemory
            "PJPV",         // vkDestroy*, vkFreeMemory, vkGet{Buffer,Image}MemoryRequirements
            "PPPI",         // vkAllocateDescriptorSets, vkAllocateCommandBuffers
            "PJJJI",        // vkBindBufferMemory, vkBindImageMemory
            "PJJJIPI",      // vkMapMemory
            "PJV",          // vkUnmapMemory
            "PIPIPV",       // vkUpdateDescriptorSets
            "PJIPPPI",      // vkCreateGraphicsPipelines
            "PIJV",         // vkCmdBindPipeline
            "PIIPPV",       // vkCmdBindVertexBuffers
            "PJJIV",        // vkCmdBindIndexBuffer
            "PIJIIPIPV",    // vkCmdBindDescriptorSets
            "PJIIIPV",      // vkCmdPushConstants
            "PJJIIV",       // vkCmdDrawIndexedIndirect
            "PIIPV",        // vkCmdSetViewport, vkCmdSetScissor
            "PJJIIPV",      // vkCmdCopyBufferToImage
            "PIIIIPIPIPV"); // vkCmdPipelineBarrier

    final MethodHandle ppv, pipv, ppppi, pjpv, pppi, pjjji, pjjjipi, pjv, pipipv, pjipppi, pijv, piippv, pjjiv, pijiipipv,
            pjiiipv, pjjiiv, piipv, pjjiipv, piiiipipipv;
    private final ArrayDeque<Long> allocations=new ArrayDeque<>();

    TerrainCalls() throws ReflectiveOperationException{this(VkCalls.jniClass());}

    private TerrainCalls(Class<?> c) throws ReflectiveOperationException{
        ppv=find(c,"PPV"); pipv=find(c,"PIPV"); ppppi=find(c,"PPPPI"); pjpv=find(c,"PJPV"); pppi=find(c,"PPPI");
        pjjji=find(c,"PJJJI"); pjjjipi=find(c,"PJJJIPI"); pjv=find(c,"PJV"); pipipv=find(c,"PIPIPV"); pjipppi=find(c,"PJIPPPI");
        pijv=find(c,"PIJV"); piippv=find(c,"PIIPPV"); pjjiv=find(c,"PJJIV"); pijiipipv=find(c,"PIJIIPIPV");
        pjiiipv=find(c,"PJIIIPV"); pjjiiv=find(c,"PJJIIV"); piipv=find(c,"PIIPV"); pjjiipv=find(c,"PJJIIPV");
        piiiipipipv=find(c,"PIIIIPIPIPV");
    }

    /** Resolves every stub against the LWJGL on the classpath without loading natives. Null when all resolve. */
    public static String resolveProblem(){
        try{
            Class<?> c=VkCalls.jniClass();
            List<String> missing=new ArrayList<>();
            for(String sig:SIGNATURES){
                try{find(c,sig);}catch(NoSuchMethodException e){missing.add(sig+" (tried "+String.join(", ",VkCalls.spellings(sig))+")");}
            }
            if(!missing.isEmpty())return "unresolved JNI stubs: "+missing;
            new TerrainCalls(c);
            return null;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            return "JNI stubs: "+e;
        }
    }

    private static MethodHandle find(Class<?> c,String sig) throws NoSuchMethodException,IllegalAccessException{
        MethodType t=VkCalls.type(sig);
        for(String name:VkCalls.spellings(sig)){
            try{return MethodHandles.publicLookup().findStatic(c,name,t);}catch(NoSuchMethodException next){}
        }
        throw new NoSuchMethodException(VkCalls.JNI_CLASS+"."+VkCalls.spellings(sig).get(0)+t+" (signature "+sig+")");
    }

    // ---- typed invokers (invokeExact needs the exact static type at each call site) ----
    void ppv(long a,long b,long fn){try{ppv.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}}
    void pipv(long a,int b,long c,long fn){try{pipv.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int ppppi(long a,long b,long c,long d,long fn){try{return (int)ppppi.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjpv(long a,long b,long c,long fn){try{pjpv.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int pppi(long a,long b,long c,long fn){try{return (int)pppi.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int pjjji(long a,long b,long c,long d,long fn){try{return (int)pjjji.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    int pjjjipi(long a,long b,long c,long d,int e,long f,long fn){try{return (int)pjjjipi.invokeExact(a,b,c,d,e,f,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjv(long a,long b,long fn){try{pjv.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}}
    void pipipv(long a,int b,long c,int d,long e,long fn){try{pipipv.invokeExact(a,b,c,d,e,fn);}catch(Throwable t){throw rethrow(t);}}
    int pjipppi(long a,long b,int c,long d,long e,long f,long fn){try{return (int)pjipppi.invokeExact(a,b,c,d,e,f,fn);}catch(Throwable t){throw rethrow(t);}}
    void pijv(long a,int b,long c,long fn){try{pijv.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    void piippv(long a,int b,int c,long d,long e,long fn){try{piippv.invokeExact(a,b,c,d,e,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjjiv(long a,long b,long c,int d,long fn){try{pjjiv.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    void pijiipipv(long a,int b,long c,int d,int e,long f,int g,long h,long fn){try{pijiipipv.invokeExact(a,b,c,d,e,f,g,h,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjiiipv(long a,long b,int c,int d,int e,long f,long fn){try{pjiiipv.invokeExact(a,b,c,d,e,f,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjjiiv(long a,long b,long c,int d,int e,long fn){try{pjjiiv.invokeExact(a,b,c,d,e,fn);}catch(Throwable t){throw rethrow(t);}}
    void piipv(long a,int b,int c,long d,long fn){try{piipv.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjjiipv(long a,long b,long c,int d,int e,long f,long fn){try{pjjiipv.invokeExact(a,b,c,d,e,f,fn);}catch(Throwable t){throw rethrow(t);}}
    void piiiipipipv(long a,int b,int c,int d,int e,long f,int g,long h,int i,long j,long fn){try{piiiipipipv.invokeExact(a,b,c,d,e,f,g,h,i,j,fn);}catch(Throwable t){throw rethrow(t);}}

    private static RuntimeException rethrow(Throwable t){
        if(t instanceof RuntimeException r)return r;
        if(t instanceof Error e)throw e;
        return new IllegalStateException(t);
    }

    // ---- arena ----
    long alloc(long size){
        long p=MemoryUtil.nmemCalloc(1,size);
        if(p==0)throw new IllegalStateException("native allocation of "+size+" bytes failed");
        allocations.push(p);
        return p;
    }
    long cstr(String s){
        byte[] b=s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        long p=alloc(b.length+1);
        for(int i=0;i<b.length;i++)MemoryUtil.memPutByte(p+i,b[i]);
        return p;
    }
    void release(long p){
        if(allocations.removeFirstOccurrence(p))MemoryUtil.nmemFree(p);
    }
    void freeAll(){while(!allocations.isEmpty())MemoryUtil.nmemFree(allocations.pop());}
}
