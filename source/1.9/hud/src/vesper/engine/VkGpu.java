package vesper.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import java.util.function.Supplier;
import vesper.engine.vulkan.GpuScene;
import vesper.engine.vulkan.VulkanGpu;

/**
 * vkgpu: self-test of Vesper's Vulkan version of the game's GpuDevice, the first step towards a game without OpenGL
 * (VULKAN-BACKEND.md). Off by default, test only. When the game has made its OpenGL device, the same small scene is drawn on
 * that and on a Vulkan device of its own, offscreen, and the results are compared; then the Vulkan device is closed.
 *
 * The game keeps its OpenGL device whatever comes out. Startup takes longer by the test, nothing after it does.
 * vesper.vkgpu.validation=true asks for the Vulkan validation layer.
 */
public final class VkGpu{
    public static final String ID="vkgpu";
    static final String MIXIN="vesper.engine.mixin.vkgpu.DeviceMixin";
    static final VkGpu LIVE=new VkGpu();

    /** refusal: no usable Vulkan here, null if there is. different: the results that are not as in OpenGL. */
    record Outcome(String device,String refusal,int results,List<String> different){}

    volatile boolean hooked;
    volatile Outcome outcome;
    volatile String failure;
    volatile long nanos;

    /** DeviceMixin entry point (render thread, right after the game's device was made). Never throws into Minecraft. */
    public static void afterDevice(){LIVE.run(()->Test.run());}

    /** Apart, so that the rest of this class loads without the game's classes (EngineCheck). */
    private static final class Test{
        static Outcome run(){
            VulkanGpu.Opened opened=VulkanGpu.open(Boolean.getBoolean("vesper.vkgpu.validation"));
            if(opened.device()==null)return new Outcome("",opened.refusal(),0,List.of());
            try(VulkanGpu vulkan=opened.device()){
                var differences=GpuScene.compare(GpuScene.run(RenderSystem.getDevice()),GpuScene.run(vulkan));
                return new Outcome(vulkan.getImplementationInformation()+", "+vulkan.describe(),null,differences.size(),
                        differences.stream().filter(d->!d.same()).map(GpuScene.Difference::toString).toList());
            }
        }
    }

    /** Once; later calls are ignored. */
    synchronized void run(Supplier<Outcome> test){
        if(hooked)return;
        hooked=true;
        long t0=System.nanoTime();
        try{
            outcome=test.get();
            if(outcome==null)failure="self-test returned nothing";
        }catch(RuntimeException|LinkageError|AssertionError e){
            failure="self-test failed: "+(e.getMessage()!=null?e.getMessage():e);
        }finally{
            nanos=System.nanoTime()-t0;
        }
        System.out.println("Vesper engine: vkgpu "+summary());
    }

    /** What went wrong, or null. */
    private String problem(){
        if(!hooked)return "awaiting the game's device ("+MIXIN+")";
        Outcome o=outcome;
        if(failure!=null||o==null)return failure!=null?failure:"self-test did not finish";
        if(o.refusal()!=null)return "refused, OpenGL stays: "+o.refusal();
        if(o.results()==0)return "nothing was compared";
        return o.different().isEmpty()?null:o.different().size()+" of "+o.results()+" results differ from OpenGL, first "+o.different().getFirst();
    }
    String summary(){
        String p=problem();
        return p!=null?p:outcome.results()+" results as in OpenGL ("+outcome.device()+"); the game keeps OpenGL";
    }

    static Modules.State report(JsonObject entry,Modules.State state){return LIVE.snapshot(entry,state);}

    /** Engaged only when the self-test ran and every result was as in OpenGL. */
    Modules.State snapshot(JsonObject e,Modules.State state){
        e.addProperty("hooked",hooked);
        e.addProperty("drawsTheGame",false);
        e.addProperty("selfTestMs",nanos/1e6);
        Outcome o=outcome;
        if(o!=null){
            e.addProperty("device",o.device());
            e.addProperty("results",o.results());
            JsonArray wrong=new JsonArray();
            o.different().forEach(wrong::add);
            e.add("different",wrong);
        }
        String p=problem();
        return !state.on()||p==null?state:new Modules.State(false,p);
    }
}
