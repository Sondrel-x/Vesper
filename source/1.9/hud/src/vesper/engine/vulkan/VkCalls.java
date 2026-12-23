package vesper.engine.vulkan;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import org.lwjgl.system.MemoryUtil;

/**
 * Native calls for VkPresenter through LWJGL core only (org.lwjgl.system.JNI), like VkNative: no lwjgl-vulkan jar.
 * Each signature is the one LWJGL's own Vulkan/GLFW bindings use (P = pointer or dispatchable handle, J = 64-bit
 * non-dispatchable handle or uint64, I = uint32/enum/VkBool32/VkResult, V = void; the last letter is the return), so
 * the game's lwjgl core jar carries the stub. On 64-bit targets J and P are the same register class, so a missing J
 * stub falls back to the P spelling. Every stub is resolved up front: a missing one fails setup, never a frame.
 *
 * Also a small native arena: everything allocated through alloc()/cstr() is freed by freeAll() at teardown.
 */
final class VkCalls{
    final MethodHandle ppp, pp, pi, ppi, pppi, ppppi, ppv, pppv, pv, pii, ppiv, pipi, piipv, pijpi, pjpi, pjppi, pjpv,
            pipiji, pjjjjpi, pipji;
    private final ArrayDeque<Long> allocations=new ArrayDeque<>();

    VkCalls() throws ReflectiveOperationException{
        Class<?> c=Class.forName("org.lwjgl.system.JNI");
        ppp=find(c,"PPP"); pp=find(c,"PP"); pi=find(c,"PI"); ppi=find(c,"PPI"); pppi=find(c,"PPPI"); ppppi=find(c,"PPPPI");
        ppv=find(c,"PPV"); pppv=find(c,"PPPV"); pv=find(c,"PV"); pii=find(c,"PII"); ppiv=find(c,"PPIV"); pipi=find(c,"PIPI");
        piipv=find(c,"PIIPV"); pijpi=find(c,"PIJPI"); pjpi=find(c,"PJPI"); pjppi=find(c,"PJPPI"); pjpv=find(c,"PJPV");
        pipiji=find(c,"PIPIJI"); pjjjjpi=find(c,"PJJJJPI"); pipji=find(c,"PIPJI");
    }

    /** Java type of an LWJGL JNI signature: arguments, then the function address (long); last letter is the return. */
    static MethodType type(String sig){
        Class<?>[] params=new Class<?>[sig.length()];
        for(int i=0;i<sig.length()-1;i++)params[i]=javaType(sig.charAt(i));
        params[sig.length()-1]=long.class;
        return MethodType.methodType(javaType(sig.charAt(sig.length()-1)),params);
    }
    static Class<?> javaType(char ch){
        return switch(ch){
            case 'P','J'->long.class;
            case 'I'->int.class;
            case 'F'->float.class;
            case 'V'->void.class;
            default->throw new IllegalArgumentException("signature letter "+ch);
        };
    }

    private static MethodHandle find(Class<?> c,String sig) throws ReflectiveOperationException{
        MethodType t=type(sig);
        for(String spelling:sig.indexOf('J')>=0?new String[]{sig,sig.replace('J','P')}:new String[]{sig}){
            for(String prefix:new String[]{"call","invoke"}){
                try{return MethodHandles.publicLookup().findStatic(c,prefix+spelling,t);}catch(NoSuchMethodException next){}
            }
        }
        throw new NoSuchMethodException("org.lwjgl.system.JNI.call"+sig);
    }

    // ---- typed invokers (invokeExact needs the exact static type at each call site) ----
    long ppp(long a,long b,long fn){try{return (long)ppp.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}}
    long pp(long a,long fn){try{return (long)pp.invokeExact(a,fn);}catch(Throwable t){throw rethrow(t);}}
    int pi(long a,long fn){try{return (int)pi.invokeExact(a,fn);}catch(Throwable t){throw rethrow(t);}}
    int ppi(long a,long b,long fn){try{return (int)ppi.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}}
    int pppi(long a,long b,long c,long fn){try{return (int)pppi.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int ppppi(long a,long b,long c,long d,long fn){try{return (int)ppppi.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    void ppv(long a,long b,long fn){try{ppv.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}}
    void pppv(long a,long b,long c,long fn){try{pppv.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    void pv(long a,long fn){try{pv.invokeExact(a,fn);}catch(Throwable t){throw rethrow(t);}}
    int pii(long a,int b,long fn){try{return (int)pii.invokeExact(a,b,fn);}catch(Throwable t){throw rethrow(t);}}
    void ppiv(long a,long b,int c,long fn){try{ppiv.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int pipi(long a,int b,long c,long fn){try{return (int)pipi.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    void piipv(long a,int b,int c,long d,long fn){try{piipv.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    int pijpi(long a,int b,long c,long d,long fn){try{return (int)pijpi.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    int pjpi(long a,long b,long c,long fn){try{return (int)pjpi.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int pjppi(long a,long b,long c,long d,long fn){try{return (int)pjppi.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}
    void pjpv(long a,long b,long c,long fn){try{pjpv.invokeExact(a,b,c,fn);}catch(Throwable t){throw rethrow(t);}}
    int pipiji(long a,int b,long c,int d,long e,long fn){try{return (int)pipiji.invokeExact(a,b,c,d,e,fn);}catch(Throwable t){throw rethrow(t);}}
    int pjjjjpi(long a,long b,long c,long d,long e,long f,long fn){try{return (int)pjjjjpi.invokeExact(a,b,c,d,e,f,fn);}catch(Throwable t){throw rethrow(t);}}
    int pipji(long a,int b,long c,long d,long fn){try{return (int)pipji.invokeExact(a,b,c,d,fn);}catch(Throwable t){throw rethrow(t);}}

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
        byte[] b=s.getBytes(StandardCharsets.UTF_8);
        long p=alloc(b.length+1);
        for(int i=0;i<b.length;i++)MemoryUtil.memPutByte(p+i,b[i]);
        return p;
    }
    /** Frees one allocation before teardown (paths that run again on every swapchain rebuild). */
    void release(long p){
        if(allocations.removeFirstOccurrence(p))MemoryUtil.nmemFree(p);
    }
    void freeAll(){while(!allocations.isEmpty())MemoryUtil.nmemFree(allocations.pop());}

    static String string(long p,int max){return VkNative.string(p,max);}
}
