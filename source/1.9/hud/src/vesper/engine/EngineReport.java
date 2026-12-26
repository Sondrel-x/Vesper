package vesper.engine;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class EngineReport implements ClientModInitializer{
    static JsonObject json(Map<String,Modules.State> states){
        return json(states,null);
    }
    static JsonObject json(Map<String,Modules.State> states,TaskBudget budget){
        return json(states,budget,null);
    }
    static JsonObject json(Map<String,Modules.State> states,TaskBudget budget,LightBudget light){
        return json(states,budget,light,FarBudgetHook.counters());
    }
    static JsonObject json(Map<String,Modules.State> states,TaskBudget budget,LightBudget light,FarBudget far){
        JsonObject root=new JsonObject(),modules=new JsonObject();
        root.add("modules",modules);
        states.forEach((id,state)->{
            JsonObject entry=new JsonObject();
            if(id.equals(ThreadPlan.ID)){
                entry.addProperty("engaged",false);
                if(state.on()&&!ThreadPlan.report(entry))
                    state=new Modules.State(false,"waiting for all planned worker pools");
            }
            if(id.equals("regionscan")&&state.on())state=RegionScan.report(entry,state);
            if(id.equals("cullreuse")&&state.on())state=CullReuseHook.report(entry,state);
            if(id.equals("taskbudget")&&budget!=null){
                if(budget.failure!=null)state=new Modules.State(false,budget.failure);
                entry.addProperty("ceilingMs",budget.ceiling/1e6);
                entry.addProperty("framesBudgeted",budget.framesBudgeted);
                entry.addProperty("framesDeferred",budget.framesDeferred);
                entry.addProperty("tasksDeferred",budget.tasksDeferred);
                entry.addProperty("maxDeferralMs",budget.maxDeferralNs/1e6);
                entry.addProperty("fullDrainsByCap",budget.fullDrainsByCap);
                entry.addProperty("fullDrainsByVeto",budget.fullDrainsByVeto);
                // Per-packet waits over the 20 ms cap. The first one ends deferral for the session.
                entry.addProperty("capOverruns",budget.capOverruns);
                entry.addProperty("deferralTripped",budget.tripped);
            }
            if(id.equals("lightbudget")&&light!=null){
                if(light.failure!=null)state=new Modules.State(false,light.failure);
                entry.addProperty("ceilingMs",light.ceiling/1e6);
                entry.addProperty("drains",light.drains);
                entry.addProperty("maxQueue",light.maxQueue);
                entry.addProperty("drainsBudgeted",light.drainsBudgeted);
                entry.addProperty("drainsDeferred",light.drainsDeferred);
                entry.addProperty("chunksDeferred",light.chunksDeferred);
                entry.addProperty("maxDeferralMs",light.maxDeferralNs/1e6);
                entry.addProperty("fullDrainsByCap",light.fullDrainsByCap);
                entry.addProperty("fullDrainsByVeto",light.fullDrainsByVeto);
            }
            if(id.equals("farbudget")&&far!=null){
                if(far.failure!=null)state=new Modules.State(false,far.failure);
                else if(!far.observed())state=new Modules.State(false,"awaiting Voxy traversal and readback");
                far.report(entry);
            }
            if(id.equals("lightscan")&&state.on())state=LightScan.report(entry,state);
            if(id.equals("entityvis")&&state.on())EntityVis.report(entry);
            if(id.equals("renderstack")&&state.on())RenderStack.report(entry);
            if(id.equals("framepool")&&state.on())state=FrameClock.poolReport(entry,state);
            if(id.equals("particlewrite")&&state.on()){
                ParticleWrite.report(entry);
                if(entry.get("verticesWritten").getAsLong()==0)state=new Modules.State(false,"no supported billboard writes");
            }
            if(id.equals("uploadbudget"))state=UploadBudget.report(entry,state);
            if(id.equals("frameclock")&&state.on()){
                state=FrameClock.report(entry,state);
                // Skipped under VulkanMod/Both/Bridge: upload calls=0 there means "not hooked", not "uploads are free".
                entry.addProperty("uploadHookExcluded",Modules.ENVIRONMENT.excludesMixin(Environment.UPLOAD_MIXIN));
            }
            if(id.equals("latencyprobe")&&state.on())state=LatencyProbe.report(entry,state);
            if(id.equals("entityglow")&&state.on())state=EntityGlow.report(entry,state);
            if(id.equals("terrainbatch")&&state.on())state=TerrainBatchProbe.report(entry,state);
            // Engaged only when the draw hook ran, solid uploads were mirrored and region draws were submitted without a fallback.
            if(id.equals(VesperTerrainPlan.ID)&&state.on())state=VesperTerrain.report(entry,state);
            // Engaged only with a read-back pyramid, a verified section transform and regionsTested>0, without a failure.
            if(id.equals(VesperHizCull.ID)&&state.on())state=VesperHiz.report(entry,state);
            // Engaged only when uploads were published, frames built and visible sections resolved, with no failure.
            if(id.equals(vesper.engine.bridge.TerrainBridge.ID)&&state.on())state=vesper.engine.bridge.TerrainBridge.report(entry,state);
            // Engaged only when SectionGraph passed the startup scan and both hooks fired (updates>0, frames>0).
            if(id.equals(VkVisibilityProbe.ID)&&state.on())state=VkVisibilityProbe.report(entry,state);
            // Engaged only when the window hook ran the probe and it finished without a fault or timeout.
            if(id.equals(VkProbe.ID)&&state.on())state=VkProbe.report(entry,state);
            // Engaged only when the test window hook ran and at least one Vulkan frame was presented without a failure.
            if(id.equals(VkDevice.ID)&&state.on())state=VkDevice.report(entry,state);
            // Engaged only when Vulkan frames were presented and contract terrain was drawn (vkDrawCalls>0) without a failure.
            if(id.equals(VkTerrain.ID)&&state.on())state=VkTerrain.report(entry,state);
            // Engaged only when Sodium meshes were handed over and a frame listed sections that have one, with no failure.
            if(id.equals(vesper.engine.bridge.SodiumBridge.ID)&&state.on())state=vesper.engine.bridge.SodiumBridge.report(entry,state);
            // Engaged only when the startup self-test ran and every result was as in OpenGL.
            if(id.equals(VkGpu.ID)&&state.on())state=VkGpu.report(entry,state);
            // Engaged only when Vulkan has shown frames of the game itself and nothing went wrong up to now.
            if(id.equals(VkGame.ID)&&state.on())state=VkGame.report(entry,state);
            // Engaged only when the startup record was built without a failure and with the overrides honoured.
            if(id.equals(Environment.ID)&&state.on())state=Modules.ENVIRONMENT.report(entry,state);
            // Engaged only when all four hooks fired, at least one entity pass used the section set, and no fallback tripped.
            if(id.equals(EntityOcclusion.ID)&&state.on())state=EntityOcclusion.report(entry,state);
            entry.addProperty("state",state.label());
            entry.addProperty("reason",state.reason());
            modules.add(id,entry);
        });
        vesper.engine.settings.VideoStats.report(root);
        return root;
    }
    @Override public void onInitializeClient(){
        var states=new LinkedHashMap<>(Modules.STARTUP);
        Path path=FabricLoader.getInstance().getGameDir().resolve("vesper-engine.json");
        if(states.get("cullreuse").on()){
            try{
                CullReuseHook.install();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
                states.put("cullreuse",new Modules.State(false,"culler hook unavailable: "+e));
            }
        }
        TaskBudget budget=null;
        if(states.get("taskbudget").on()){
            try{
                budget=TaskBudgetHook.install();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
                states.put("taskbudget",new Modules.State(false,"packet hook unavailable: "+e));
            }
        }
        LightBudget light=null;
        if(states.get("lightbudget").on()){
            try{
                light=LightBudgetHook.install();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
                states.put("lightbudget",new Modules.State(false,"light hook unavailable: "+e));
            }
        }
        if(states.get("farbudget").on()){
            try{
                FarBudgetHook.install();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
                states.put("farbudget",new Modules.State(false,"Voxy hook unavailable: "+e));
            }
        }
        // Observe only: counters, no decisions. uploadbudget reads its frame stamp.
        if(states.get("frameclock").on()||states.get("uploadbudget").on())FrameClock.install();
        StringJoiner line=new StringJoiner(", ");
        states.forEach((id,s)->line.add(id+"="+s.label()+" ("+s.reason()+")"));
        System.out.println("Vesper engine: "+line.setEmptyValue("no modules"));
        var env=Modules.ENVIRONMENT;
        System.out.println("Vesper engine environment: profile="+env.profiles.detected().id+", fpsBoost="+env.fpsBoost
                +(env.failure!=null?", detection failed ("+env.failure+")":""));
        write(path,states,budget,light);
        boolean counting=budget!=null||light!=null||FarBudgetHook.counters()!=null;
        counting|=states.get(ThreadPlan.ID).on();
        for(String id:List.of("regionscan","cullreuse","lightscan","entityvis","renderstack","frameclock","uploadbudget",
                "latencyprobe","entityglow","framepool","particlewrite",VkVisibilityProbe.ID,"terrainbatch",VesperTerrainPlan.ID,EntityOcclusion.ID))
            counting|=states.get(id).on();
        counting|=states.get(vesper.engine.bridge.TerrainBridge.ID).on();
        // vkprobe runs at window creation, after this first write: the final report carries its result.
        counting|=states.get(VkProbe.ID).on();
        // vkdevice and vkterrain present frames after this first write: the final report carries their counters.
        counting|=states.get(VkDevice.ID).on()||states.get(VkTerrain.ID).on()||states.get(VkGpu.ID).on();
        counting|=states.get(VkGame.ID).on();
        counting|=states.get("videosettings").on()||states.get(ThreadPlan.ID).on();
        if(counting){
            TaskBudget counters=budget;
            LightBudget lightCounters=light;
            again=()->write(path,states,counters,lightCounters);
            // The local harness archives this file after process exit. No per-frame file I/O.
            try{
                Runtime.getRuntime().addShutdownHook(new Thread(()->{
                    VkGame.LIVE.past("when the game ended");
                    write(path,states,counters,lightCounters);
                },"Vesper engine report"));
            }catch(IllegalStateException|SecurityException e){
                System.err.println("Vesper engine: cannot register final report: "+e);
            }
        }
    }
    private static volatile Runnable again;
    /** Writes the report now, for vkgame: after a driver crash there is no final report. Nothing before the first one. */
    static void refresh(){
        Runnable r=again;
        if(r!=null)r.run();
    }
    /** Root "environment" section (profile, FPS Boost overlay, adapters, exclusions). Never stops the report. */
    static void environment(JsonObject root,Environment environment){
        try{
            root.add("environment",(environment!=null?environment:Environment.failed("no startup record")).json());
        }catch(RuntimeException e){
            JsonObject failed=new JsonObject();
            failed.addProperty("failure","environment report failed: "+e);
            root.add("environment",failed);
        }
    }
    private static void write(Path path,Map<String,Modules.State> states,TaskBudget budget,LightBudget light){
        try{
            JsonObject root=json(states,budget,light);
            environment(root,Modules.ENVIRONMENT);
            BackendPlan.report(root);
            EngineConfig.current().report(root);
            Files.writeString(path,root.toString());
        }catch(IOException|SecurityException e){
            System.err.println("Vesper engine: cannot write report: "+e);
        }
    }
}
