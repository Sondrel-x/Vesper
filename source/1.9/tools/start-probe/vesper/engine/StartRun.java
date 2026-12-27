package vesper.engine;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.*;
import org.lwjgl.glfw.GLFW;
import vesper.engine.vulkan.Eyes;
import vesper.engine.vulkan.VkLost;
import vesper.engine.vulkan.VulkanGpu;

/** The part of StartProbe that runs inside the game's class loader, with the mixins applied. */
public final class StartRun{
    private StartRun(){}
    private static Path dir;
    private static class_9955 clouds;
    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }

    public static void run(String how,Path folder) throws Throwable{
        dir=folder;
        // As the game does: mods first, then the client's constructor with the window in the middle of it.
        class_155.method_36208();
        RenderSystem.initRenderThread();
        new EngineReport().onInitializeClient();
        check(Files.exists(dir.resolve("vesper-engine.json")),"the first report is written before the window");
        boolean other=how.equals("sodium-other");
        if(how.startsWith("sodium"))SodiumRun.before(VkSodium.VERSION);
        if(!how.equals("off")&&!other)check(entry().get("reason").getAsString().equals("awaiting the game's window"),"and vkgame waits for it");
        if(how.endsWith("pipeline"))unknownPipeline();
        // As if another mod had changed how the game draws solid blocks.
        if(how.equals("sodium-refused"))put(RenderPipeline.class.getDeclaredField("depthBiasConstant"),class_11515.field_60923.method_72020(),-1f);
        // The driver does not come back from the first instance until the game's OpenGL has shown frames.
        var driver=new java.util.concurrent.CountDownLatch(1);
        if(how.equals("hang"))VkProbe.pretend=call->{
            if(call.equals("vkCreateInstance"))try{driver.await();}catch(InterruptedException e){throw new IllegalStateException(e);}
        };
        class_310 game=client();
        RenderSystem.initBackendSystem();
        class_1041 window=window();
        RenderSystem.initRenderer(window.method_4490(),0,false,(id,type)->null,false);
        class_289.method_54560();       // the client's constructor does this too, a little later
        // The end of each frame turns the buffers of the game's cloud renderer, a real one.
        put(class_761.class.getDeclaredField("field_53076"),game.field_1769,clouds=new class_9955());
        window.method_4497(true);
        int code=0;
        switch(how){
            case "off"->off(window,"explicit off",()->{});
            case "sodium-other"->off(window,"requires Sodium "+VkSodium.VERSION+", found 0.8.13+mc1.21.11",()->SodiumRun.places(game,window,false,false));
            case "sodium-refused"->openGl(window,"Sodium (its layer minecraft:pipeline/solid_terrain has a depth bias) draws the game",false,()->SodiumRun.places(game,window,false,false));
            case "sodium-pipeline"->openGl(window,"vesper_probe:unknown",false,()->SodiumRun.places(game,window,false,true));
            case "sodium","sodium-empty"->{if(vulkan(window)){SodiumRun.places(game,window,true,how.equals("sodium"));works(window);}else code=2;}
            case "works"->{if(vulkan(window))works(window);else code=2;}
            case "lost"->{if(vulkan(window))lost(game,window);else code=2;}
            case "mod"->openGl(window,"calls OpenGL itself: The mod draws [draws] (CallsOpenGl: GL11C.glEnable)",false);
            case "pack"->openGl(window,"brings shaders of its own, which need OpenGL: resource pack bright (assets/minecraft/shaders/core/terrain.fsh)",false);
            case "marker"->openGl(window,"the last start with Vulkan did not end properly",true);
            case "hook"->openGl(window,"vkgame's window hook is not in the game's window: another mod has taken its place",false);
            case "hang"->openGl(window,"the graphics driver hangs: vkCreateInstance has not come back for 3000 ms",false,()->{
                check(entry().get("lastCallThatHung").getAsString().startsWith("vkCreateInstance "),"the call that hangs is named while it does");
                driver.countDown();
            });
            case "pipeline"->openGl(window,"vesper_probe:unknown",false);
            default->throw new IllegalArgumentException(how);
        }
        System.out.println(code==0?"start \""+how+"\" as expected":"no usable Vulkan here: "+entry().get("reason"));
        System.exit(code);
    }

    // ---------------------------------------------------------------- the game's objects

    /** A client that was never constructed: only for the two places that ask for it at the end of a frame and in a crash. */
    private static class_310 client() throws ReflectiveOperationException{
        class_310 c=(class_310)blank(class_310.class);
        put(class_310.class.getDeclaredField("field_1769"),c,blank(class_761.class));
        put(class_310.class.getDeclaredField("field_1697"),c,dir.toFile());
        put(class_310.class.getDeclaredField("field_1700"),null,c);
        return c;
    }
    private static Object blank(Class<?> type) throws ReflectiveOperationException{
        Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return ((sun.misc.Unsafe)f.get(null)).allocateInstance(type);
    }
    private static void put(Field f,Object on,Object value) throws ReflectiveOperationException{
        f.setAccessible(true);
        f.set(on,value);
    }
    private static class_1041 window(){
        class_3678 events=(class_3678)Proxy.newProxyInstance(StartRun.class.getClassLoader(),new Class<?>[]{class_3678.class},(self,m,a)->null);
        return new class_1041(events,new class_323(class_313::new),new class_543(480,300,OptionalInt.empty(),OptionalInt.empty(),false),null,"Vesper start probe");
    }
    private static JsonObject report(){
        // The final report is written by a thread at the end; it may be half there.
        for(int i=0;;i++)try{
            return JsonParser.parseString(Files.readString(dir.resolve("vesper-engine.json"))).getAsJsonObject();
        }catch(java.io.IOException|RuntimeException e){
            if(i==50)throw new AssertionError("vesper-engine.json: "+e);
            java.util.concurrent.locks.LockSupport.parkNanos(100_000_000L);
        }
    }
    private static JsonObject entry(){return report().getAsJsonObject("modules").getAsJsonObject(VkGame.ID);}
    private static boolean marker(){return Files.exists(dir.resolve(VkGame.MARKER));}
    /** vkgame's handlers in a class. Other modules (videosettings, on by default) have handlers of their own in some of them. */
    private static long hooksIn(Class<?> c){
        return Arrays.stream(c.getDeclaredMethods()).filter(m->VkGame.HOOKS.stream().anyMatch(h->m.getName().endsWith("$"+h.handler())||m.getName().equals(h.handler()))).count();
    }

    /** One frame as the game ends it: its own render target, cleared, put on the screen, flipped. */
    private static void frame(class_1041 window,class_6367 target,int argb){
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(target.method_30277(),argb);
        target.method_1237();
        RenderSystem.flipFrame(window,null);
    }

    // ---------------------------------------------------------------- the starts

    /** More to look at while the window is open. */
    private interface Then{void run() throws Throwable;}

    private static void off(class_1041 window,String why,Then then) throws Throwable{
        for(String c:List.of("net.minecraft.class_1041","com.mojang.blaze3d.systems.RenderSystem","net.minecraft.class_10151","net.minecraft.class_310"))
            check(hooksIn(Class.forName(c,false,StartRun.class.getClassLoader()))==0,"switched off: nothing of vkgame in "+c);
        opened(window,then);
        check(!marker()&&entry().get("state").getAsString().equals("off"),"no marker, reported as off: "+entry().get("reason").getAsString());
        if(!why.equals("explicit off"))check(entry().get("reason").getAsString().equals(why),"and why");
    }

    /** The game's OpenGL, working, whatever came before it. */
    private static void opened(class_1041 window,Then then) throws Throwable{
        check(GLFW.glfwGetWindowAttrib(window.method_4490(),GLFW.GLFW_CLIENT_API)==GLFW.GLFW_OPENGL_API&&GLFW.glfwGetCurrentContext()==window.method_4490(),"the window is for OpenGL and its context is current");
        check(GLFW.glfwGetWindowAttrib(window.method_4490(),GLFW.GLFW_VISIBLE)==0,"the window is hidden");
        GpuDevice d=RenderSystem.getDevice();
        check(d.getClass()==class_10865.class,"the game has its own OpenGL device: "+RenderSystem.getApiDescription());
        class_6367 target=new class_6367("probe",window.method_4489(),window.method_4506(),true);
        for(int i=0;i<3;i++)frame(window,target,0xFF102030);
        window.method_4497(false);
        frame(window,target,0xFF102030);
        check(org.lwjgl.opengl.GL11C.glGetError()==0,"four frames, vsync on and off, no OpenGL error");
        then.run();
        target.method_1238();
        clouds.close();
        d.close();
        window.close();
    }
    private static void openGl(class_1041 window,String why,boolean marked) throws Throwable{openGl(window,why,marked,()->{});}
    private static void openGl(class_1041 window,String why,boolean marked,Then then) throws Throwable{
        opened(window,then);
        VkGameHost.closed();
        JsonObject e=entry(), backend=report().getAsJsonObject("backend");
        check(e.get("state").getAsString().equals("off")&&e.get("reason").getAsString().startsWith("OpenGL is used: ")&&e.get("reason").getAsString().contains(why),"vesper-engine.json: "+e.get("reason").getAsString());
        check(!e.get("drawsTheGame").getAsBoolean()&&!backend.get("vesperVulkanPresentsGameFrames").getAsBoolean(),"and it does not claim to draw the game");
        check(marker()==marked,marked?"the marker stays until the player asks for Vulkan again":"no marker is left");
        if(marked){
            VkGame.switched("on",dir);
            check(!marker(),"switched on again in the settings: Vulkan is tried at the next start");
        }
    }

    private static boolean vulkan(class_1041 window) throws Throwable{
        if(!VkGame.drawing()){
            check(entry().get("reason").getAsString().startsWith("OpenGL is used: "),"OpenGL, with a reason: "+entry().get("reasonsForOpenGl"));
            return false;
        }
        long handle=window.method_4490();
        check(GLFW.glfwGetWindowAttrib(handle,GLFW.GLFW_CLIENT_API)==GLFW.GLFW_NO_API&&GLFW.glfwGetCurrentContext()==0,"the game's window has no OpenGL, and there is no context anywhere");
        check(GLFW.glfwGetWindowAttrib(handle,GLFW.GLFW_VISIBLE)==0,"the window is hidden");
        check(RenderSystem.getDevice() instanceof VulkanGpu&&RenderSystem.getDynamicUniforms()!=null&&RenderSystem.getSamplerCache().method_75294(com.mojang.blaze3d.textures.FilterMode.LINEAR)!=null,
                "the game's device is Vulkan: "+RenderSystem.getApiDescription()+" ("+RenderSystem.getDevice().getBackendName()+")");
        check(VkGame.LIVE.missingHooks()==null,"every hook landed");
        check(marker(),"the marker is there while Vulkan runs");
        check(entry().get("reason").getAsString().equals("no frame was shown yet"),"a window is not reported as success");
        return true;
    }

    private static void works(class_1041 window) throws Throwable{
        VulkanGpu gpu=(VulkanGpu)RenderSystem.getDevice();
        Eyes.open(gpu);
        class_6367 target=new class_6367("probe",window.method_4489(),window.method_4506(),true);
        int[] colours={0xFF3060C0,0xFFFF0000,0xFF00FF00,0xFF112233};
        for(int c:colours){
            frame(window,target,c);
            exact(gpu,window,c);
        }
        check(true,colours.length+" frames through the game's own render target and RenderSystem.flipFrame, every pixel of "+window.method_4489()+"x"+window.method_4506()+" as it should be");
        check(entry().get("state").getAsString().equals("on")&&report().getAsJsonObject("backend").get("vesperVulkanPresentsGameFrames").getAsBoolean()
                &&report().getAsJsonObject("backend").get("screenSubmitter").getAsString().equals("vkgame")
                &&report().getAsJsonObject("backend").get("provider").getAsString().equals("vkgame")
                &&!report().getAsJsonObject("backend").get("reason").getAsString().contains("OpenGL"),"reported after the first frame");
        check(Eyes.mode(gpu).equals("fifo"),"the vsync option is on: "+Eyes.mode(gpu));
        window.method_4497(false);
        frame(window,target,colours[0]);
        check(!Eyes.mode(gpu).equals("fifo"),"and off: "+Eyes.mode(gpu));
        window.method_4497(true);

        // The player pulls at the window: the game hears of it while flipFrame polls events.
        GLFW.glfwSetWindowSize(window.method_4490(),641,333);
        for(int i=0;i<50&&window.method_4489()!=641;i++)frame(window,target,colours[1]);
        check(window.method_4489()==641&&window.method_4506()==333,"the game's window has heard of its new size");
        target.method_1234(641,333);
        Eyes.picture(gpu);
        frame(window,target,colours[2]);
        exact(gpu,window,colours[2]);
        check(true,"and a frame of that size is exact");

        shaders();
        target.method_1238();
        clouds.close();
        gpu.close();
        window.close();
        VkGameHost.closed();
        check(!marker()&&entry()!=null&&VkGame.LIVE.snapshot(new JsonObject(),new Modules.State(true,"config on")).on(),"closed in the game's order: no marker, still a success");
    }
    private static void exact(VulkanGpu gpu,class_1041 window,int argb){
        byte[] p=Eyes.picture(gpu);
        if(p==null||p.length!=4*window.method_4489()*window.method_4506())throw new AssertionError("no picture of the window's size: "+(p==null?"none":p.length+" bytes")+", "+gpu.describe());
        for(int i=0;i<p.length;i+=4)
            if((p[i]&255)!=(argb>>16&255)||(p[i+1]&255)!=(argb>>8&255)||(p[i+2]&255)!=(argb&255))
                throw new AssertionError("pixel "+i/4+" is "+(p[i]&255)+","+(p[i+1]&255)+","+(p[i+2]&255)+" instead of "+Integer.toHexString(argb));
    }

    /**
     * The shader loader's two hooks, on a loader without textures. It holds two effects: the game's menu blur from its jar, and the same with
     * a shader nobody knows. The resource manager has one foreign shader.
     */
    private static void shaders() throws Throwable{
        class_10151 loader=(class_10151)blank(class_10151.class);
        String file;
        try(var in=StartRun.class.getClassLoader().getResourceAsStream("assets/minecraft/post_effect/blur.json")){file=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}
        String foreign=file.replace("minecraft:post/box_blur","vesper_probe:post/unknown");
        check(!foreign.equals(file),"the game's blur uses the shader this check replaces");
        class_2960 blur=class_2960.method_60656("blur"), unknown=class_2960.method_60655("vesper_probe","unknown");
        put(class_10151.class.getDeclaredField("field_60129"),loader,new class_11278("post",0.1f,1000f,false));
        var definitions=Class.forName("net.minecraft.class_10151$class_10153").getDeclaredConstructor(Map.class,Map.class);
        definitions.setAccessible(true);
        var cache=Class.forName("net.minecraft.class_10151$class_10170").getDeclaredConstructors()[0];
        cache.setAccessible(true);
        put(class_10151.class.getDeclaredField("field_54020"),loader,cache.newInstance(loader,definitions.newInstance(Map.of(),Map.of(blur,effect(file),unknown,effect(foreign)))));
        Set<class_2960> targets=Set.of(class_9960.field_53083);
        class_279 drawn=loader.method_62941(blur,targets);
        check(drawn!=null&&loader.method_62941(blur,targets)==drawn,"the game's menu blur is loaded and stays");
        check(loader.method_62941(unknown,targets)==null&&loader.method_62941(unknown,targets)==null,"a post effect with an unknown shader is left out, as the game does with one it cannot load");
        class_3262 pack=(class_3262)Proxy.newProxyInstance(StartRun.class.getClassLoader(),new Class<?>[]{class_3262.class},(self,m,a)->
                m.getReturnType()==String.class?"file/later.zip":null);
        class_3298 shader=new class_3298(pack,()->java.io.InputStream.nullInputStream());
        class_3300 resources=(class_3300)Proxy.newProxyInstance(StartRun.class.getClassLoader(),new Class<?>[]{class_3300.class},(self,m,a)->
                m.getReturnType()==Map.class?m.getName().equals("method_14488")&&"shaders".equals(a[0])?Map.of(class_2960.method_60656("shaders/core/other.txt"),shader):Map.of():null);
        Method prepare=class_10151.class.getDeclaredMethod("method_62942",class_3300.class,class_3695.class);
        prepare.setAccessible(true);
        prepare.invoke(loader,resources,null);
        JsonObject e=new JsonObject();
        VkGame.LIVE.snapshot(e,new Modules.State(true,"config on"));
        check(e.getAsJsonArray("packsWithShadersSwitchedOnLater").toString().equals("[\"file/later.zip\"]"),"a pack with shaders that comes later is noticed: "+e.get("packsWithShadersSwitchedOnLater"));
        var out=e.getAsJsonArray("postEffectsLeftOut");
        check(out.size()==1&&out.get(0).getAsString().startsWith("vesper_probe:unknown: ")&&out.get(0).getAsString().contains("vesper_probe:post/unknown"),"the report names the effect and the reason: "+out);
        loader.close();
    }
    private static class_9962 effect(String json){
        return class_9962.field_53111.parse(com.mojang.serialization.JsonOps.INSTANCE,JsonParser.parseString(json)).getOrThrow();
    }

    /** A pipeline like a later version of the game might bring: its shaders have no Vulkan version. */
    private static void unknownPipeline() throws ReflectiveOperationException{
        RenderPipeline p=RenderPipeline.builder().withLocation(class_2960.method_60655("vesper_probe","unknown")).withVertexShader("core/unknown").withFragmentShader("core/unknown")
                .withVertexFormat(class_290.field_1592,VertexFormat.class_5596.field_27382).build();
        Method add=class_10799.class.getDeclaredMethod("method_67887",RenderPipeline.class);
        add.setAccessible(true);
        add.invoke(null,p);
    }

    private static void lost(class_310 game,class_1041 window) throws Throwable{
        List<String> told=Collections.synchronizedList(new ArrayList<>());
        VkGame.tell=told::add;
        class_6367 target=new class_6367("probe",window.method_4489(),window.method_4506(),true);
        for(int i=0;i<3;i++)frame(window,target,0xFF3060C0);
        VulkanGpu gpu=(VulkanGpu)RenderSystem.getDevice();
        Eyes.lose(gpu);
        VkLost lost=null;
        try{frame(window,target,0xFF3060C0);}catch(VkLost e){lost=e;}
        check(lost!=null,"the loss comes out of RenderSystem.flipFrame: "+lost);
        // A world's server that says it has stopped but cannot save anything: it was never constructed. The game swallows that.
        class_1132 server=(class_1132)blank(class_1132.class);
        put(net.minecraft.server.MinecraftServer.class.getDeclaredField("field_4561"),server,true);
        for(Field f:class_310.class.getDeclaredFields())if(f.getType()==class_1132.class)put(f,game,server);
        check(game.method_1576()==server&&server.method_3750(),"a world is open whose server cannot save");
        // From here on the game's own crash path, which ends the process; the rest is looked at when it does.
        Runtime.getRuntime().addShutdownHook(new Thread(()->{
            int code=0;
            try{
                check(told.size()==1&&told.getFirst().contains("The next start uses OpenGL"),"the player is told once: "+told.toString().replace('\n',' '));
                check(told.getFirst().contains("It is not known whether")&&!told.getFirst().contains("was saved"),"and not that the world was saved");
                check(entry().get("reason").getAsString().startsWith("the Vulkan device was lost: "),"vesper-engine.json: "+entry().get("reason").getAsString());
                check(marker(),"the marker stays, so the next start uses OpenGL");
                try(var all=Files.list(dir.resolve("crash-reports"))){check(all.count()==1,"the game has written its crash report");}
                System.out.println("start \"lost\" as expected");
            }catch(Throwable t){
                System.out.println("FAIL "+t);
                code=1;
            }
            Runtime.getRuntime().halt(code);
        }));
        try{
            game.method_54580(new class_128("Unexpected error",lost));
        }catch(NullPointerException e){
            // The last two things the game does there, with the report written: stop the sound, whose class does not load without
            // the game's registries, and System.exit. Anything else that is missing is a failure.
            if(!e.getStackTrace()[0].getMethodName().equals("method_1565")||!String.valueOf(e.getMessage()).contains("class_1144.method_54649"))throw e;
            System.exit(-1);
        }
        throw new AssertionError("the game did not end after a crash");
    }
}
