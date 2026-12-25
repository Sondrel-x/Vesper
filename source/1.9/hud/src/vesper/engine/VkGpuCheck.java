package vesper.engine;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vesper.engine.vulkan.GpuCheck;

/**
 * vkgpu without a game or a driver: off unless asked for by name, refused where OpenGL is not the game's renderer, "on" in the
 * report only after a self-test that agreed with OpenGL, and the driver-free parts of the device (GpuCheck). With the mapped
 * game jar on the class path also that the hooked method exists.
 */
final class VkGpuCheck{
    private VkGpuCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkgpu: "+what);}

    static void run(EngineMixinPlugin plugin){
        String key="vesper.engine."+VkGpu.ID, saved=System.getProperty(key), master=System.getProperty("vesper.engine");
        System.clearProperty("vesper.engine");
        try{
            decisions(plugin,key);
        }finally{
            if(saved==null)System.clearProperty(key);else System.setProperty(key,saved);
            if(master!=null)System.setProperty("vesper.engine",master);
        }
        outcomes();
        boolean game=hook();
        GpuCheck.run(game);
        System.out.println("Vesper engine vkgpu verified"+(game?"":" (game jar not on the class path: hook and comparison rules not checked)")+".");
    }

    private static void decisions(EngineMixinPlugin plugin,String key){
        Module m=Modules.module(VkGpu.ID).orElseThrow();
        System.clearProperty(key);
        check(!m.defaultOn()&&!Modules.state(m,id->false).on(),"off by default");
        System.setProperty(key,"auto");
        check(!Modules.state(m,id->false).on(),"auto stays off");
        System.setProperty(key,"on");
        var on=Modules.state(m,id->false);
        check(on.on()&&Modules.state(m,Set.of("sodium","lithium")::contains).on(),"on by name, also with Sodium and Lithium");
        check(Modules.state(m,"vulkanmod"::equals).reason().equals("conflicts with vulkanmod"),"refused with VulkanMod");
        check(plugin.applies(VkGpu.MIXIN,Map.of(VkGpu.ID,on))&&!plugin.applies(VkGpu.MIXIN,Map.of(VkGpu.ID,new Modules.State(false,"off"))),"the mixin follows the module");
    }

    private static void outcomes(){
        var on=new Modules.State(true,"explicit on");
        var off=new Modules.State(false,"explicit off");
        check(new VkGpu().snapshot(new JsonObject(),off).equals(off),"off keeps its reason");
        check(new VkGpu().snapshot(new JsonObject(),on).reason().startsWith("awaiting the game's device"),"not hooked");
        check(after(new VkGpu.Outcome("GPU",null,90,List.of())).equals(on),"agreed");
        check(after(new VkGpu.Outcome("",  "no Vulkan loader library",0,List.of())).reason().equals("refused, OpenGL stays: no Vulkan loader library"),"refused with the reason");
        var wrong=after(new VkGpu.Outcome("GPU",null,90,List.of("blend: x")));
        check(!wrong.on()&&wrong.reason().contains("1 of 90")&&wrong.reason().contains("blend: x"),"differences: "+wrong);
        check(!after(new VkGpu.Outcome("GPU",null,0,List.of())).on(),"nothing compared is not a success");
        check(!after(null).on(),"no outcome");
        var thrown=new VkGpu();
        thrown.run(()->{throw new IllegalStateException("boom");});
        thrown.run(()->new VkGpu.Outcome("GPU",null,90,List.of()));
        JsonObject e=new JsonObject();
        var s=thrown.snapshot(e,on);
        check(!s.on()&&s.reason().contains("boom")&&!e.get("drawsTheGame").getAsBoolean(),"a failure stays, and runs once: "+s);
    }
    private static Modules.State after(VkGpu.Outcome o){
        var v=new VkGpu();
        v.run(()->o);
        return v.snapshot(new JsonObject(),new Modules.State(true,"explicit on"));
    }

    /** False when the game's classes are not here. */
    private static boolean hook(){
        try{
            Class<?> system=Class.forName("com.mojang.blaze3d.systems.RenderSystem",false,VkGpuCheck.class.getClassLoader());
            Class<?> source=Class.forName("net.minecraft.class_12289",false,VkGpuCheck.class.getClassLoader());
            var m=system.getDeclaredMethod("initRenderer",long.class,int.class,boolean.class,source,boolean.class);
            check(java.lang.reflect.Modifier.isStatic(m.getModifiers())&&m.getReturnType()==void.class,"initRenderer is not what the mixin hooks: "+m);
            return true;
        }catch(ClassNotFoundException e){
            return false;
        }catch(NoSuchMethodException e){
            throw new AssertionError("vkgpu: the game has no "+e.getMessage());
        }
    }
}
