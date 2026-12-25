package vesper.engine.vulkan;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * Native calls for VkPresenter through LWJGL core only (org.lwjgl.system.JNI), like VkNative: no lwjgl-vulkan jar.
 * Each Vesper signature spells the full C argument list (P = pointer or dispatchable handle, J = 64-bit
 * non-dispatchable handle or uint64, I = uint32/enum/VkBool32/VkResult, V = void; the last letter is the return) and
 * matches a call LWJGL's own Vulkan/GLFW bindings make, so the game's lwjgl core jar carries the stub.
 *
 * LWJGL 3.3 names a stub after its pointer/long arguments and its return only: int arguments are not in the name, the
 * Java overload tells them apart (vkGetDeviceQueue P,I,I,P->V is callPPV(long,int,int,long,long), vkWaitForFences
 * P,I,P,I,J->I is callPPJI(long,int,long,int,long,long)). jniName() derives that name; older LWJGL spellings (full
 * signature, invoke* prefix, J written as P) are tried after it. Every stub is resolved up front: a missing one fails
 * setup, never a frame. VkDeviceCheck resolves every SIGNATURES entry against the real LWJGL jar.
 *
 * Also a small native arena: everything allocated through alloc()/cstr() is freed by freeAll() at teardown.
 */
public final class VkCalls{
    /** Every signature VkPresenter calls, in field order. */
    public static final List<String> SIGNATURES=List.of("PPP","PP","PI","PPI","PPPI","PPPPI","PPV","PPPV","PV","PII",
            "PPIV","PIPI","PIIPV","PIJPI","PJPI","PJPPI","PJPV","PIPIJI","PJJJJPI","PIPJI");
    static final String JNI_CLASS="org.lwjgl.system.JNI";

    final MethodHandle ppp, pp, pi, ppi, pppi, ppppi, ppv, pppv, pv, pii, ppiv, pipi, piipv, pijpi, pjpi, pjppi, pjpv,
            pipiji, pjjjjpi, pipji;
    private final ArrayDeque<Long> allocations=new ArrayDeque<>();

    VkCalls() throws ReflectiveOperationException{this(jniClass());}

    private VkCalls(Class<?> c) throws ReflectiveOperationException{
        ppp=find(c,"PPP"); pp=find(c,"PP"); pi=find(c,"PI"); ppi=find(c,"PPI"); pppi=find(c,"PPPI"); ppppi=find(c,"PPPPI");
        ppv=find(c,"PPV"); pppv=find(c,"PPPV"); pv=find(c,"PV"); pii=find(c,"PII"); ppiv=find(c,"PPIV"); pipi=find(c,"PIPI");
        piipv=find(c,"PIIPV"); pijpi=find(c,"PIJPI"); pjpi=find(c,"PJPI"); pjppi=find(c,"PJPPI"); pjpv=find(c,"PJPV");
        pipiji=find(c,"PIPIJI"); pjjjjpi=find(c,"PJJJJPI"); pipji=find(c,"PIPJI");
    }

    /**
     * Loads org.lwjgl.system.JNI without initialising it (its static block loads the LWJGL natives); a static method
     * handle initialises the class on first invoke, and in game LWJGL is long initialised by then.
     */
    static Class<?> jniClass() throws ClassNotFoundException{
        return Class.forName(JNI_CLASS,false,VkCalls.class.getClassLoader());
    }

    /**
     * Resolves every stub against the LWJGL on the classpath without loading natives or calling anything. Returns null
     * when all resolve, else what failed. For the unit check.
     */
    public static String resolveProblem(){
        try{
            Class<?> c=jniClass();
            List<String> missing=new ArrayList<>();
            for(String sig:SIGNATURES){
                try{find(c,sig);}catch(NoSuchMethodException e){missing.add(sig+" (tried "+String.join(", ",spellings(sig))+")");}
            }
            if(!missing.isEmpty())return "unresolved JNI stubs: "+missing;
            new VkCalls(c);
            return null;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            return "JNI stubs: "+e;
        }
    }

    /** LWJGL 3.3 stub name: pointer/long arguments, then the return letter (int arguments are only in the overload). */
    public static String jniName(String sig){
        StringBuilder b=new StringBuilder(sig.length());
        for(int i=0;i<sig.length()-1;i++){
            char ch=sig.charAt(i);
            if(ch=='P'||ch=='J')b.append(ch);
        }
        return b.append(sig.charAt(sig.length()-1)).toString();
    }

    /** Method names tried for a signature, most likely first (LWJGL 3.3 call*, then older spellings). */
    static List<String> spellings(String sig){
        LinkedHashSet<String> bodies=new LinkedHashSet<>();
        bodies.add(jniName(sig));
        bodies.add(sig);
        bodies.add(jniName(sig).replace('J','P'));
        bodies.add(sig.replace('J','P'));
        List<String> out=new ArrayList<>();
        for(String prefix:new String[]{"call","invoke"})for(String body:bodies)out.add(prefix+body);
        return out;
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

    private static MethodHandle find(Class<?> c,String sig) throws NoSuchMethodException,IllegalAccessException{
        MethodType t=type(sig);
        for(String name:spellings(sig)){
            try{return MethodHandles.publicLookup().findStatic(c,name,t);}catch(NoSuchMethodException next){}
        }
        throw new NoSuchMethodException(JNI_CLASS+"."+spellings(sig).get(0)+t+" (signature "+sig+")");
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
    /** Allocations not released yet (a probe checks that rebuilding a window does not gather them). */
    int held(){return allocations.size();}
    void freeAll(){while(!allocations.isEmpty())MemoryUtil.nmemFree(allocations.pop());}

    static String string(long p,int max){return VkNative.string(p,max);}
}
