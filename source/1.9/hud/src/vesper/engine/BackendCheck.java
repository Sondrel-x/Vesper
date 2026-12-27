package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Predicate;
import vesper.engine.BackendPlan.Provider;
import vesper.engine.BackendPlan.Row;
import vesper.engine.BackendPlan.Support;

/** The provider matrix row by row, the renderer.backend setting against every module, and the "backend" report. */
final class BackendCheck{
    private BackendCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("backend: "+what);}
    private static Predicate<String> mods(String... ids){return Set.of(ids)::contains;}
    private static EngineConfig config(String... lines){
        List<String> keys=new ArrayList<>(List.of(EngineConfig.MASTER));
        for(Module m:Modules.ALL)keys.add(m.id());
        EngineConfig c=EngineConfig.parse(null,List.of(lines),keys);
        check(c.ignored.isEmpty(),"config "+c.ignored);
        return c;
    }
    private static Modules.State state(String id,Predicate<String> loaded,String... lines){
        return Modules.state(Modules.module(id).orElseThrow(),loaded,config(lines));
    }
    private static void row(String request,Predicate<String> loaded,Provider provider,Support support,String submitter,Set<String> modules){
        Row r=BackendPlan.row(request,Environment.profiles(loaded,config(),false),loaded);
        check(r.provider()==provider&&r.support()==support&&r.submitter().equals(submitter)&&r.modules().equals(modules)
                &&!r.reason().isEmpty(),request+" -> "+r);
    }

    static void run(EngineMixinPlugin plugin){
        String property="vesper.engine."+BackendPlan.KEY, saved=System.getProperty(property);
        System.clearProperty(property);
        try{
            matrix();
            modules();
            report();
            System.setProperty(property,"nonsense");
            check(BackendPlan.request(config()).equals("auto"),"an unknown -D value changes nothing");
            System.setProperty(property,"opengl");
            check(!state(VkTerrain.ID,mods(),"vkterrain=on").on(),"-D setting beats the file");
        }finally{
            if(saved==null)System.clearProperty(property);else System.setProperty(property,saved);
        }
        var on=new Modules.State(true,"config on");
        for(String mixin:List.of("UploadMixin","SectionMixin")){
            String name="vesper.engine.mixin.sodiumbridge."+mixin;
            check(plugin.applies(name,Map.of(BackendPlan.BRIDGE,on))
                    &&!plugin.applies(name,Map.of(BackendPlan.BRIDGE,new Modules.State(false,"x"))),name);
        }
        System.out.println("Vesper engine backend matrix verified.");
    }

    private static void matrix(){
        Set<String> none=Set.of(), vanilla=Set.of("vkterrain","terraincontract"), sodium=Set.of("vkterrain","sodiumbridge");
        for(String r:List.of("auto","opengl")){
            row(r,mods(),Provider.STANDALONE_GL,Support.SUPPORTED,"vanilla",none);
            row(r,mods("sodium"),Provider.SODIUM,Support.SUPPORTED,"sodium",none);
        }
        row("vulkan",mods(),Provider.STANDALONE_VULKAN,Support.TEST_WINDOW,"vanilla",vanilla);
        row("vulkan",mods("sodium"),Provider.SODIUM_VULKAN,Support.TEST_WINDOW,"sodium",sodium);
        row("vulkan",mods("sodium","iris"),Provider.SODIUM_VULKAN,Support.REFUSED,"sodium",none);
        row("vulkan",mods("sodium","nvidium"),Provider.SODIUM_VULKAN,Support.REFUSED,"sodium",none);
        row("auto",mods("vulkanmod"),Provider.VULKANMOD,Support.SUPPORTED,"vulkanmod",none);
        row("opengl",mods("vulkanmod"),Provider.VULKANMOD,Support.REFUSED,"vulkanmod",none);
        row("vulkan",mods("vulkanmod"),Provider.VULKANMOD,Support.REFUSED,"vulkanmod",none);
        // Sodium and VulkanMod together, and a bridge between them, are refused whatever is asked for.
        for(String r:BackendPlan.VALUES){
            row(r,mods("sodium","vulkanmod"),Provider.SODIUM_VULKANMOD,Support.REFUSED,"undefined",none);
            Row bridge=BackendPlan.row(r,new Environment.Profiles(Environment.Profile.BRIDGE,null,null),mods("vulkanmod"));
            check(bridge.provider()==Provider.BRIDGE&&bridge.support()==Support.REFUSED,"bridge "+bridge);
            Row failed=BackendPlan.row(r,new Environment.Profiles(Environment.Profile.STANDALONE,null,"boom"),mods());
            check(failed.provider()==Provider.UNKNOWN&&failed.support()==Support.REFUSED&&failed.reason().contains("boom"),"failed detection "+failed);
        }
        Row overridden=BackendPlan.row("vulkan",Environment.profiles(mods("sodium"),config("environment.profile=vulkanmod"),true),mods("sodium"));
        check(overridden.support()==Support.REFUSED&&overridden.submitter().equals("sodium"),"a profile override only takes away: "+overridden);
    }

    private static void modules(){
        List<Predicate<String>> stacks=List.of(mods(),mods("sodium"),mods("vulkanmod"),mods("sodium","vulkanmod"));
        for(Predicate<String> stack:stacks)for(Module m:Modules.ALL){
            // renderer.backend changes the Vulkan modules only: the setup's own defaults stay as they are.
            boolean defaultOn=(stack==stacks.get(1)?EngineOnCheck.SODIUM:stack==stacks.get(2)?EngineOnCheck.VULKANMOD:EngineOnCheck.SCREEN).contains(m.id());
            check(state(m.id(),stack).on()==defaultOn&&state(m.id(),stack,"renderer.backend=auto").on()==defaultOn,m.id()+" under auto");
            check(state(m.id(),stack,"renderer.backend=opengl").on()==defaultOn,m.id()+" under opengl");
            boolean on=state(m.id(),stack,"renderer.backend=vulkan").on();
            Row r=BackendPlan.row("vulkan",Environment.profiles(stack,config(),false),stack);
            check(on==(defaultOn||r.modules().contains(m.id())),m.id()+" under vulkan: "+on+", row "+r);
        }
        // opengl beats a module forced on; an explicit off beats vulkan.
        for(String id:BackendPlan.VULKAN_MODULES)
            check(state(id,mods("sodium"),"renderer.backend=opengl",id+"=on").equals(new Modules.State(false,"renderer.backend=opengl")),id);
        check(state("terraincontract",mods(),"renderer.backend=opengl","terraincontract=on").on(),"the contract is not a Vulkan module");
        check(state(VkTerrain.ID,mods(),"renderer.backend=vulkan","vkterrain=off").equals(new Modules.State(false,"config off")),"explicit off");
        check(!state(VkTerrain.ID,mods(),"renderer.backend=vulkan","engine=off").on(),"master switch off");
        var refused=state(VkTerrain.ID,mods("vulkanmod"),"renderer.backend=vulkan");
        check(!refused.on()&&refused.reason().startsWith("renderer.backend=vulkan refused: VulkanMod"),"refusal says why: "+refused);

        // sodiumbridge by hand: Sodium alone, with vkterrain.
        String[] both={"sodiumbridge=on","vkterrain=on"};
        check(state(BackendPlan.BRIDGE,mods("sodium"),both).on(),"bridge on Sodium");
        check(state(BackendPlan.BRIDGE,mods("sodium"),"sodiumbridge=on").reason().equals("requires vkterrain"),"bridge needs vkterrain");
        check(state(BackendPlan.BRIDGE,mods(),both).reason().equals("requires Sodium"),"bridge needs Sodium");
        check(state(BackendPlan.BRIDGE,mods("sodium","vulkanmod"),both).reason().equals(AutoRules.BOTH),"bridge refused with both renderers");
        for(String other:List.of("iris","nvidium"))
            check(state(BackendPlan.BRIDGE,mods("sodium",other),both).reason().equals("conflicts with "+other),"bridge refused with "+other);
        check(!state(BackendPlan.BRIDGE,mods("sodium"),"sodiumbridge=on","vkterrain=on","environment=on","environment.profile=bridge").on(),"override");
        check(EngineConfig.template(Modules.ALL).contains("# renderer.backend=auto|opengl|vulkan\n"),"template");
    }

    private static void report(){
        Row row=BackendPlan.row("vulkan",Environment.profiles(mods("sodium"),config(),false),mods("sodium"));
        JsonObject vk=new JsonObject(), modules=new JsonObject();
        vk.addProperty("state","off");
        vk.addProperty("reason","VK_ERROR_DEVICE_LOST");
        modules.add(VkTerrain.ID,vk);
        JsonObject game=new JsonObject();
        modules.add(VkGame.ID,game);
        game.addProperty("drawsTheGame",true);
        check(BackendPlan.json("auto",row,modules).get("activeRenderer").getAsString().equals("engine_vulkan"),"engine Vulkan");
        game.addProperty("drawsTheGame",false);
        var reasons=new com.google.gson.JsonArray();
        reasons.add("driver refused");
        game.add("reasonsForOpenGl",reasons);
        var fallback=BackendPlan.json("auto",row,modules);
        check(fallback.get("activeRenderer").getAsString().equals("opengl")&&fallback.get("fallbackReason").getAsString().equals("driver refused"),"OpenGL recovery");
        modules.remove(VkGame.ID);
        var mod=BackendPlan.row("auto",Environment.profiles(mods("vulkanmod"),config(),false),mods("vulkanmod"));
        check(BackendPlan.json("auto",mod,modules).get("activeRenderer").getAsString().equals("vulkanmod"),"VulkanMod");
        JsonObject down=BackendPlan.json("vulkan",row,modules);
        check(down.get("vulkanTestWindow").getAsString().contains("DEVICE_LOST")&&down.get("fallback").getAsString().contains("sodium")
                &&down.get("screenSubmitter").getAsString().equals("sodium"),"fallback reported "+down);
        vk.addProperty("state","on");
        JsonObject up=BackendPlan.json("vulkan",row,modules);
        check(up.get("vulkanTestWindow").getAsString().equals("drawing terrain")&&!up.has("fallback")
                &&!up.get("vesperVulkanPresentsGameFrames").getAsBoolean()&&up.getAsJsonArray("missingForGameFrames").size()==BackendPlan.MISSING.size(),
                "never claims the game's frames "+up);
        JsonObject root=new JsonObject();
        root.add("modules",new JsonObject());
        BackendPlan.report(root);
        check(root.getAsJsonObject("backend").has("provider"),"live section "+root);
    }
}
