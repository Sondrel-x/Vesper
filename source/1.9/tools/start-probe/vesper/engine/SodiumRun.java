package vesper.engine;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import net.minecraft.class_1041;
import net.minecraft.class_310;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * StartRun with Sodium: each place where Sodium wants OpenGL is entered as Sodium's own code would, on either API. Sodium's classes are
 * reached by name, so that the other starts compile and run without its jar.
 */
final class SodiumRun{
    private SodiumRun(){}
    private static final String CLIENT="net.caffeinemc.mods.sodium.client.", DEVICE=CLIENT+"gl.device.RenderDevice";
    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }
    private static Class<?> type(String name,boolean init) throws ClassNotFoundException{return Class.forName(name,init,SodiumRun.class.getClassLoader());}
    private static Object call(Method m,Object on,Object... args) throws Throwable{
        m.setAccessible(true);
        try{return m.invoke(on,args);}catch(InvocationTargetException e){throw e.getCause();}
    }
    /** What a mixin of Sodium has left in a class of the game. */
    private static Method handler(Class<?> c,String name){
        var all=Arrays.stream(c.getDeclaredMethods()).filter(m->m.getName().endsWith("$"+name)).toList();
        if(all.size()!=1)throw new AssertionError(name+" in "+c.getName()+": "+all);
        return all.getFirst();
    }

    /** Before the window, as the loader does it: Sodium looks at the graphics cards and reads its settings. */
    static void before(String version) throws Throwable{
        Class<?> pre=type("net.caffeinemc.mods.sodium.fabric.SodiumPreLaunch",true);
        call(pre.getMethod("onPreLaunch"),pre.getConstructor().newInstance());
        call(type(CLIENT+"SodiumClientMod",true).getMethod("onInitialization",String.class),null,version);
    }

    /** With the window and the device there and frames shown. terrain: draw some too, through the game's and Sodium's own calls (GameTerrain). */
    static void places(class_310 game,class_1041 window,boolean vulkan,boolean terrain) throws Throwable{
        String api=vulkan?"Vulkan":"OpenGL";
        // The constant.
        Class<?> renderDevice=type(DEVICE,true);
        Object device=renderDevice.getField("INSTANCE").get(null);
        check(device.getClass().getName().equals(vulkan?VkSodium.PART:CLIENT+"gl.device.GLRenderDevice"),api+": Sodium's device is "+device.getClass().getSimpleName());
        buffer(renderDevice,device);

        // The frame limiter. The client was never constructed, so its queue has to be put there.
        LongArrayFIFOQueue fences=new LongArrayFIFOQueue();
        Field queue=Arrays.stream(class_310.class.getDeclaredFields()).filter(f->f.getType()==LongArrayFIFOQueue.class&&!Modifier.isStatic(f.getModifiers())).findFirst().orElseThrow();
        queue.setAccessible(true);
        queue.set(game,fences);
        call(handler(class_310.class,"postRender"),game,true,new CallbackInfo("probe",false));
        check(fences.size()==(vulkan?0:1),api+": the frame limiter has made "+fences.size()+" fences");

        // The two looks at the context. initRenderer and flipFrame have run by now; once more, whether they reached the ends of those or not.
        Class<?> system=com.mojang.blaze3d.systems.RenderSystem.class;
        call(handler(system,"postContextReady"),null,window.method_4490(),0,false,null,false,new CallbackInfo("probe",false));
        check(true,api+": the look at the new context passes");
        // The second one is silent without a context. It remembers the last one it saw, so it is given a wrong one.
        var seen=Arrays.stream(system.getDeclaredFields()).filter(f->f.getType()==long.class&&Modifier.isStatic(f.getModifiers())&&f.getName().toLowerCase(java.util.Locale.ROOT).contains("context")).toList();
        if(seen.size()!=1)throw new AssertionError("the context Sodium remembers: "+seen);
        seen.getFirst().setAccessible(true);
        seen.getFirst().setLong(null,1);
        call(handler(system,"preSwapBuffers"),null,window,null,new CallbackInfo("probe",false));
        check((seen.getFirst().getLong(null)==1)==vulkan,api+": the look at the context after a frame "+(vulkan?"is left out":"is made"));

        // The setting.
        Method enabled=Arrays.stream(type(CLIENT+"gui.SodiumConfigBuilder",true).getDeclaredMethods())
                .filter(m->m.getName().startsWith("lambda$buildNoErrorContextOption$")&&m.getReturnType()==Boolean.class&&m.getParameterCount()==1).findFirst().orElseThrow();
        Object on=call(enabled,null,(Object)null);
        check(!vulkan||on.equals(false),api+": the setting \"no error context\" can be used: "+on);

        chunks(game,renderDevice,device,vulkan,terrain,api);
    }

    /**
     * Sodium's own manager of the terrain, made as loading a world does, but without a world, and only up to its chunk renderer (GameLoader):
     * the rest needs all of the game's registries.
     */
    private static void chunks(class_310 game,Class<?> renderDevice,Object device,boolean vulkan,boolean terrain,String api) throws Throwable{
        Class<?> manager=type(CLIENT+"render.chunk.RenderSectionManager",true), list=type(CLIENT+"gl.device.CommandList",false), sorting=type(CLIENT+"render.chunk.translucent_sorting.SortBehavior",true);
        call(renderDevice.getMethod("enterManagedCode"),null);
        try{
            Object commands=call(renderDevice.getMethod("createCommandList"),device), made;
            try{
                made=manager.getConstructor(net.minecraft.class_638.class,int.class,sorting,list).newInstance(null,2,sorting.getField("OFF").get(null),commands);
            }catch(InvocationTargetException e){
                throw e.getCause();
            }
            Field f=manager.getDeclaredField("chunkRenderer");
            f.setAccessible(true);
            Object renderer=f.get(made);
            check(renderer.getClass().getName().equals(vulkan?"vesper.engine.sodiumvk."+(terrain?"SodiumTerrain":"SodiumNoTerrain"):CLIENT+"render.chunk.DefaultChunkRenderer"),api+": the terrain is drawn by "+renderer.getClass().getSimpleName());
            if(terrain){
                // The game's own call switches Sodium's device on and off by itself.
                call(renderDevice.getMethod("exitManagedCode"),null);
                try{
                    String file=System.getProperty("vesper.startprobe.terrain");
                    call(type("vesper.engine.sodiumvk.GameTerrain",true).getMethod("run",class_310.class,Object.class,boolean.class,java.nio.file.Path.class),null,game,made,vulkan,file==null?null:java.nio.file.Path.of(file));
                }finally{
                    call(renderDevice.getMethod("enterManagedCode"),null);
                }
            }
            call(type(CLIENT+"render.chunk.ChunkRenderer",false).getMethod("delete",list),renderer,commands);
        }finally{
            call(renderDevice.getMethod("exitManagedCode"),null);
        }
    }

    /** One small upload through the device Sodium has. */
    private static void buffer(Class<?> renderDevice,Object device) throws Throwable{
        Class<?> list=type(CLIENT+"gl.device.CommandList",false), mutable=type(CLIENT+"gl.buffer.GlMutableBuffer",false), buffer=type(CLIENT+"gl.buffer.GlBuffer",false), usage=type(CLIENT+"gl.buffer.GlBufferUsage",true);
        call(renderDevice.getMethod("enterManagedCode"),null);
        var data=MemoryUtil.memAlloc(64);
        try{
            Object commands=call(renderDevice.getMethod("createCommandList"),device);
            Object b=call(list.getMethod("createMutableBuffer"),commands);
            call(list.getMethod("uploadData",mutable,java.nio.ByteBuffer.class,usage),commands,b,data,usage.getField("STATIC_DRAW").get(null));
            call(list.getMethod("deleteBuffer",buffer),commands,b);
        }finally{
            MemoryUtil.memFree(data);
            call(renderDevice.getMethod("exitManagedCode"),null);
        }
        check(true,"Sodium's device takes an upload");
    }
}
