package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;
import vesper.engine.vulkan.ApiChoice;
import vesper.engine.vulkan.GpuInfo;
import vesper.engine.vulkan.ProbeResult;

/**
 * vkprobe without a game or a Vulkan driver: off by default and under "auto"; the mixin follows the module; the
 * per-GPU API choice row (unverified, so always OpenGL); the struct offsets the native layer uses; and the engagement
 * rules of the report (not hooked, fault, timeout, no loader, devices). Never loads LWJGL natives or a Vulkan loader.
 */
final class VkProbeCheck{
    private VkProbeCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkprobe: "+what);}

    static GpuInfo gpu(String name,int type,int api,boolean full){
        Map<String,Boolean> f=new LinkedHashMap<>();
        f.put(GpuInfo.MULTI_DRAW_INDIRECT,true);
        f.put(GpuInfo.DRAW_INDIRECT_FIRST_INSTANCE,true);
        if(full)for(String k:List.of(GpuInfo.DESCRIPTOR_INDEXING,GpuInfo.RUNTIME_ARRAY,GpuInfo.PARTIALLY_BOUND,GpuInfo.SAMPLED_IMAGE_NON_UNIFORM))
            f.put(k,true);
        return new GpuInfo(name,0x10DE,0x2d05,type,api,0,List.of(new GpuInfo.Heap(8L<<30,true),new GpuInfo.Heap(16L<<30,false)),f);
    }

    static void run(EngineMixinPlugin plugin){
        String key="vesper.engine."+VkProbe.ID;
        String saved=System.getProperty(key), master=System.getProperty("vesper.engine");
        System.clearProperty("vesper.engine");
        try{
            decisions(plugin,key);
        }finally{
            if(saved==null)System.clearProperty(key);else System.setProperty(key,saved);
            if(master!=null)System.setProperty("vesper.engine",master);
        }
        choice();
        offsets();
        libraries();
        enumeration();
        engagement();
        System.out.println("Vesper engine vkprobe verified.");
    }

    static void decisions(EngineMixinPlugin plugin,String key){
        Module m=Modules.module(VkProbe.ID).orElseThrow();
        check(!m.defaultOn(),"off by default");
        System.clearProperty(key);
        check(!Modules.state(m,id->false).on(),"off with no property");
        System.setProperty(key,"auto");
        var auto=Modules.state(m,id->false);
        check(!auto.on()&&auto.reason().startsWith("auto "+VkProbe.ID)&&auto.reason().contains("experimental"),"auto stays off: "+auto);
        System.setProperty(key,"on");
        var on=Modules.state(m,id->false);
        check(on.on(),"explicit on");
        // Observe only: no renderer conflicts (VulkanMod, Sodium and Iris keep their own instance).
        check(Modules.state(m,Set.of("sodium","iris")::contains).on()&&Modules.state(m,"vulkanmod"::equals).on(),"on next to other renderers");
        System.setProperty(key,"off");
        check(!Modules.state(m,id->false).on(),"explicit off");
        check(plugin.applies(VkProbe.MIXIN,Map.of(VkProbe.ID,on)),"mixin applies when on");
        check(!plugin.applies(VkProbe.MIXIN,Map.of(VkProbe.ID,new Modules.State(false,"off"))),"mixin skipped when off");
        check(plugin.shouldApplyMixin("net.minecraft.class_3682",VkProbe.MIXIN)==Modules.STARTUP.get(VkProbe.ID).on(),"startup decision");
    }

    static void choice(){
        int v13=GpuInfo.makeVersion(1,3,280), v11=GpuInfo.makeVersion(1,1,0);
        check(GpuInfo.version(v13).equals("1.3.280"),"version decode");
        var dgpu=gpu("RTX",GpuInfo.TYPE_DISCRETE,v13,true);
        var igpu=gpu("Radeon Graphics",GpuInfo.TYPE_INTEGRATED,v13,true);
        check(dgpu.mdi()&&dgpu.descriptorIndexing(),"full features");
        check(gpu("x",GpuInfo.TYPE_DISCRETE,v11,false).descriptorIndexing()==null,"unqueried bits are unknown");
        check(ApiChoice.candidate(dgpu).api().equals(ApiChoice.VULKAN),"dGPU candidate is Vulkan");
        check(ApiChoice.candidate(igpu).api().equals(ApiChoice.OPENGL),"iGPU candidate is OpenGL");
        check(ApiChoice.candidate(gpu("old",GpuInfo.TYPE_DISCRETE,v11,true)).api().equals(ApiChoice.OPENGL),"Vulkan 1.1 is OpenGL");
        check(ApiChoice.candidate(gpu("nodi",GpuInfo.TYPE_DISCRETE,v13,false)).api().equals(ApiChoice.OPENGL),"unknown indexing is OpenGL");
        for(int t:new int[]{GpuInfo.TYPE_OTHER,GpuInfo.TYPE_VIRTUAL,GpuInfo.TYPE_CPU})
            check(ApiChoice.candidate(gpu("t",t,v13,true)).api().equals(ApiChoice.OPENGL),"type "+t+" is OpenGL");
        check(!ApiChoice.ROW.verified(),"row unverified");
        // Hybrid laptop: integrated first, discrete second; the discrete one is primary.
        var hybrid=ApiChoice.decide(ApiChoice.ROW,List.of(igpu,dgpu));
        check(hybrid.candidate().equals(ApiChoice.VULKAN)&&hybrid.api().equals(ApiChoice.OPENGL)&&hybrid.primary().equals("RTX"),"unverified row stays OpenGL");
        check(hybrid.reason().contains("unverified"),"reason says unverified");
        var verified=new ApiChoice.Row(true,"test");
        check(ApiChoice.decide(verified,List.of(igpu,dgpu)).api().equals(ApiChoice.VULKAN),"verified row picks Vulkan on dGPU");
        check(ApiChoice.decide(verified,List.of(igpu)).api().equals(ApiChoice.OPENGL),"verified row keeps OpenGL on iGPU");
        check(ApiChoice.decide(verified,List.of()).api().equals(ApiChoice.OPENGL),"no device is OpenGL");
        check(dgpu.deviceLocalBytes()==8L<<30,"device-local heaps only");
        JsonObject j=dgpu.json();
        check(j.get("type").getAsString().equals("discrete")&&j.get("vendor").getAsString().equals("NVIDIA")
                &&j.get("deviceLocalMiB").getAsLong()==8192&&j.get("apiCandidate").getAsString().equals("vulkan"),"device json "+j);
    }

    /** The hand-written C layouts (64-bit) the native layer reads. */
    static void offsets(){
        check(vesper.engine.vulkan.VkNativeLayout.ok(),"struct offsets: "+vesper.engine.vulkan.VkNativeLayout.problem());
    }

    /** Loader names per os.name; "Mac OS X" and "Darwin" ("darwin" contains "win") must get the macOS loaders. */
    static void libraries(){
        var mac=List.of("libvulkan.1.dylib","libvulkan.dylib","libMoltenVK.dylib");
        var linux=List.of("libvulkan.so.1","libvulkan.so");
        check(ProbeResult.libraries("Windows 11",null).equals(List.of("vulkan-1.dll")),"windows");
        check(ProbeResult.libraries("Mac OS X",null).equals(mac),"mac os x");
        check(ProbeResult.libraries("Darwin",null).equals(mac),"darwin is macOS, not Windows: "+ProbeResult.libraries("Darwin",null));
        check(ProbeResult.libraries("Linux","").equals(linux),"linux, blank override ignored");
        check(ProbeResult.libraries("FreeBSD",null).equals(linux),"other unix");
        check(ProbeResult.libraries("Darwin","/opt/vk/libvulkan.dylib").equals(
                java.util.stream.Stream.concat(java.util.stream.Stream.of("/opt/vk/libvulkan.dylib"),mac.stream()).toList()),"override first");
    }

    /** Enumeration errors are FAILED (not engaged); a successful zero-device answer is OK (engaged, OpenGL). */
    static void enumeration(){
        int v=GpuInfo.makeVersion(1,3,0);
        var tried=List.of("vulkan-1.dll");
        var dev=List.of(gpu("RTX",GpuInfo.TYPE_DISCRETE,v,true));
        final int SUCCESS=0, INCOMPLETE=5, OUT_OF_HOST=-1, INIT_FAILED=-3;
        var zero=ProbeResult.enumerated(SUCCESS,0,SUCCESS,List.of(),"vulkan-1.dll",v,1000L,tried);
        check(zero.status().equals(ProbeResult.OK)&&zero.worked()&&zero.devices().isEmpty()&&zero.detail().isEmpty(),"zero devices is ok: "+zero);
        var countErr=ProbeResult.enumerated(INIT_FAILED,0,SUCCESS,List.of(),"vulkan-1.dll",v,1000L,tried);
        check(countErr.status().equals(ProbeResult.FAILED)&&!countErr.worked()&&countErr.detail().contains("-3"),"count error is failed: "+countErr);
        // A count error with a stale non-zero count still fails.
        check(!ProbeResult.enumerated(OUT_OF_HOST,2,SUCCESS,List.of(),"vulkan-1.dll",v,1000L,tried).worked(),"count error ignores count");
        var fillErr=ProbeResult.enumerated(SUCCESS,1,OUT_OF_HOST,List.of(),"vulkan-1.dll",v,1000L,tried);
        check(fillErr.status().equals(ProbeResult.FAILED)&&fillErr.detail().contains("-1"),"fill error is failed: "+fillErr);
        check(ProbeResult.enumerated(SUCCESS,1,INCOMPLETE,dev,"vulkan-1.dll",v,1000L,tried).devices().size()==1,"incomplete keeps devices");
        check(ProbeResult.enumerated(SUCCESS,1,SUCCESS,dev,"vulkan-1.dll",v,1000L,tried).status().equals(ProbeResult.OK),"devices ok");
        // No second call when the count is zero: its result is ignored.
        check(ProbeResult.enumerated(SUCCESS,0,OUT_OF_HOST,List.of(),"vulkan-1.dll",v,1000L,tried).worked(),"fill ignored at zero count");

        // Through the report: zero devices engages, an enumeration error does not.
        var on=new Modules.State(true,"explicit on");
        var okProbe=new VkProbe(1000);
        okProbe.run(()->zero);
        JsonObject z=new JsonObject();
        check(okProbe.snapshot(z,on).on()&&z.get("status").getAsString().equals("ok")&&z.get("devices").getAsInt()==0,"zero devices engaged "+z);
        var errProbe=new VkProbe(1000);
        errProbe.run(()->countErr);
        JsonObject f=new JsonObject();
        var fs=errProbe.snapshot(f,on);
        check(!fs.on()&&fs.reason().contains("vkEnumeratePhysicalDevices")&&f.get("status").getAsString().equals("failed"),"enumeration error not engaged: "+fs);
    }

    static ProbeResult result(String status,List<GpuInfo> devices){
        return new ProbeResult(status,"vulkan-1.dll",GpuInfo.makeVersion(1,3,0),devices,"",2_500_000L,List.of("vulkan-1.dll"));
    }

    static void engagement(){
        var on=new Modules.State(true,"explicit on");
        var off=new Modules.State(false,"explicit off");
        // Off: the report keeps the module's own reason.
        check(new VkProbe(100).snapshot(new JsonObject(),off).equals(off),"off stays off");
        // On but the window hook never ran.
        var idle=new VkProbe(100).snapshot(new JsonObject(),on);
        check(!idle.on()&&idle.reason().startsWith("awaiting window creation hook"),"not hooked: "+idle);

        var p=new VkProbe(1000);
        p.run(()->result(ProbeResult.OK,List.of(gpu("RTX",GpuInfo.TYPE_DISCRETE,GpuInfo.makeVersion(1,3,0),true))));
        JsonObject e=new JsonObject();
        check(p.snapshot(e,on).equals(on),"engaged");
        check(e.get("hooked").getAsBoolean()&&e.get("devices").getAsInt()==1&&e.get("probeMs").getAsDouble()==2.5
                &&e.get("status").getAsString().equals("ok"),"counters "+e);
        var api=e.getAsJsonObject("apiChoice");
        check(api.get("api").getAsString().equals("opengl")&&api.get("candidate").getAsString().equals("vulkan")
                &&!api.get("verified").getAsBoolean(),"api choice recorded "+api);
        // Second call is ignored.
        p.run(()->{throw new IllegalStateException("must not run");});
        check(p.snapshot(new JsonObject(),on).on(),"runs once");

        // No loader is a valid answer (OpenGL only), not a failure.
        var none=new VkProbe(1000);
        none.run(()->new ProbeResult(ProbeResult.NO_LOADER,"",0,List.of(),"no Vulkan loader library",1000L,List.of("vulkan-1.dll")));
        JsonObject n=new JsonObject();
        check(none.snapshot(n,on).on()&&n.get("devices").getAsInt()==0&&n.getAsJsonObject("apiChoice").get("api").getAsString().equals("opengl"),"no loader "+n);

        var failed=new VkProbe(1000);
        failed.run(()->ProbeResult.failed("LWJGL JNI call path unavailable",0,List.of()));
        check(!failed.snapshot(new JsonObject(),on).on(),"failed probe is not engaged");

        var thrown=new VkProbe(1000);
        thrown.run(()->{throw new IllegalStateException("boom");});
        var t=thrown.snapshot(new JsonObject(),on);
        check(!t.on()&&t.reason().contains("boom"),"fault: "+t);

        var slow=new VkProbe(20);
        long t0=System.nanoTime();
        slow.run(()->{try{Thread.sleep(5000);}catch(InterruptedException ignored){}return result(ProbeResult.OK,List.of());});
        check(System.nanoTime()-t0<2_000_000_000L,"timeout does not block");
        JsonObject s=new JsonObject();
        var st=slow.snapshot(s,on);
        check(!st.on()&&st.reason().contains("timed out")&&s.get("timedOut").getAsBoolean(),"timeout: "+st);

        // In time: nobody is told of a hang.
        List<String> told=Collections.synchronizedList(new ArrayList<>());
        var quick=new VkProbe(60_000,told::add);
        quick.run(()->{quick.step("vkCreateInstance");return result(ProbeResult.OK,List.of());});
        check(told.isEmpty()&&quick.hung==null&&!quick.timedOut,"no hang: "+told);
    }
}
