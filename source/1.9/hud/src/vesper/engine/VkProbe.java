package vesper.engine;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import vesper.engine.vulkan.ApiChoice;
import vesper.engine.vulkan.ProbeResult;
import vesper.engine.vulkan.VkNative;

/**
 * vkprobe (M16 Vulkan V0): enumerate Vulkan GPUs before the game window exists, observe only. The hook is HEAD of
 * WindowProvider.createWindow, the point where a later Vulkan backend would have to pick its API (GLFW_CLIENT_API).
 * It creates a throwaway VkInstance, lists physical devices (vendor, type, API version, memory heaps, the MDI and
 * descriptor indexing feature bits), destroys the instance, evaluates the unverified ApiChoice row (effective API is
 * always OpenGL) and writes vesper-vulkan.json. Nothing reads the result yet.
 *
 * The probe runs on a daemon thread and the window waits at most TIMEOUT_MS for it, so a hanging driver cannot block
 * startup. No loader / no driver are valid answers (OpenGL only); only a fault or timeout reports "not engaged".
 * It writes its own file instead of vesper-render.json: Vesper Render rewrites that file on the first frame, and
 * AutoRules reads its OpenGL vendor/renderer.
 */
public final class VkProbe{
    public static final String ID="vkprobe";
    static final String MIXIN="vesper.engine.mixin.vkprobe.WindowMixin";
    static final String FILE="vesper-vulkan.json";
    static final VkProbe LIVE=new VkProbe(Long.getLong("vesper.vkprobe.timeoutMs",3000L));

    final long timeoutMs;
    private final AtomicBoolean started=new AtomicBoolean();
    volatile boolean hooked, timedOut;
    volatile ProbeResult result;
    volatile ApiChoice.Decision choice;
    volatile String failure;
    volatile long waitNs;

    VkProbe(long timeoutMs){this.timeoutMs=Math.max(1,timeoutMs);}

    /** WindowMixin entry point (main thread, before the window). Never throws into Minecraft. */
    public static void beforeWindow(){
        try{
            LIVE.run(()->VkNative.probe(VkNative.defaultLibraries()));
            LIVE.write(net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve(FILE));
        }catch(RuntimeException|LinkageError e){
            if(LIVE.failure==null)LIVE.failure="probe fault: "+e;
        }
    }

    /** Runs the probe once (later calls are ignored), waiting at most timeoutMs. */
    void run(Supplier<ProbeResult> probe){
        if(!started.compareAndSet(false,true))return;
        hooked=true;
        long t0=System.nanoTime();
        try{
            FutureTask<ProbeResult> task=new FutureTask<>(probe::get);
            Thread thread=new Thread(task,"Vesper vkprobe");
            thread.setDaemon(true);
            thread.start();
            ProbeResult r=task.get(timeoutMs,TimeUnit.MILLISECONDS);
            if(r==null)failure="probe returned nothing";
            else{
                result=r;
                choice=ApiChoice.decide(ApiChoice.ROW,r.devices());
                if(!r.worked())failure="probe failed: "+r.detail();
            }
        }catch(TimeoutException e){
            timedOut=true;
            failure="probe timed out after "+timeoutMs+" ms (window creation continued)";
        }catch(ExecutionException e){
            failure="probe fault: "+e.getCause();
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            failure="probe interrupted";
        }catch(RuntimeException|LinkageError e){
            failure="probe fault: "+e;
        }finally{
            waitNs=System.nanoTime()-t0;
        }
        System.out.println("Vesper engine: vkprobe "+summary());
    }

    String summary(){
        ProbeResult r=result;
        if(failure!=null)return failure;
        if(r==null)return "not run";
        StringBuilder s=new StringBuilder(r.status()).append(", ").append(r.devices().size()).append(" device(s) in ")
                .append(String.format(java.util.Locale.ROOT,"%.1f",r.nanos()/1e6)).append(" ms");
        for(var g:r.devices())s.append("; ").append(g.name()).append(" (").append(g.typeName()).append(", Vulkan ")
                .append(vesper.engine.vulkan.GpuInfo.version(g.apiVersion())).append(")");
        if(!r.detail().isEmpty())s.append("; ").append(r.detail());
        if(choice!=null)s.append("; api=").append(choice.api()).append(" candidate=").append(choice.candidate());
        return s.toString();
    }

    void write(Path path){
        try{
            JsonObject root=new JsonObject();
            json(root);
            Files.writeString(path,root.toString());
        }catch(Exception e){
            System.err.println("Vesper engine: vkprobe cannot write "+path.getFileName()+": "+e);
        }
    }

    void json(JsonObject e){
        e.addProperty("hooked",hooked);
        e.addProperty("waitMs",waitNs/1e6);
        e.addProperty("timedOut",timedOut);
        ProbeResult r=result;
        if(r!=null)r.json(e);
        else{
            e.addProperty("status","not run");
            e.addProperty("probeMs",0);
            e.addProperty("devices",0);
        }
        ApiChoice.Decision d=choice;
        JsonObject api=new JsonObject();
        api.addProperty("verified",ApiChoice.ROW.verified());
        if(d!=null)d.json(api);
        else api.addProperty("api",ApiChoice.OPENGL);
        e.add("apiChoice",api);
        if(failure!=null)e.addProperty("failure",failure);
    }

    static Modules.State report(JsonObject entry,Modules.State state){return LIVE.snapshot(entry,state);}

    /** Engaged only when the window hook ran the probe and it finished without a fault or timeout. */
    Modules.State snapshot(JsonObject e,Modules.State state){
        json(e);
        if(!state.on())return state;
        if(!hooked)return new Modules.State(false,"awaiting window creation hook ("+MIXIN+")");
        if(failure!=null)return new Modules.State(false,failure);
        if(result==null)return new Modules.State(false,"no probe result");
        return state;
    }
}
