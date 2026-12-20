package vesper.engine;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.function.Predicate;

/**
 * vkvisibilityprobe without a game or VulkanMod: off by default, on only in the plain VulkanMod profile, refused under
 * Sodium (and under Both, Bridge or any profile override, and when detection failed); the per-frame core with an
 * explicit clock; the engagement rules of its report; the class-file scan that gates the SectionGraph injector; and the
 * field readers against a stand-in SectionGraph.
 */
final class VkVisibilityCheck {
    private VkVisibilityCheck() {}
    private static void check(boolean ok,String what) { if(!ok)throw new AssertionError("vkvisibilityprobe: "+what); }
    private static Predicate<String> mods(String... ids) { return Set.of(ids)::contains; }
    private static EngineConfig config(String... lines) {
        List<String> keys=new ArrayList<>();
        keys.add(EngineConfig.MASTER);
        for(Module m:Modules.ALL)keys.add(m.id());
        return EngineConfig.parse(null,List.of(lines),keys);
    }
    private static final String ID=VkVisibilityProbe.ID;

    /** Stand-in for VulkanMod's SectionGraph: the two fields the probe reads and one void instance update. */
    static final class Queue {
        int n;
        int size() { return n; }
    }
    static final class Graph {
        int nonEmptyChunks=7;
        final Queue sectionQueue=new Queue();
        void update(Object camera,Object frustum,boolean spectator) {}
    }

    static void run(EngineMixinPlugin plugin) {
        List<String> props=new ArrayList<>(List.of("vesper.engine","vesper.engine."+Environment.PROFILE_KEY));
        for(Module m:Modules.ALL)props.add("vesper.engine."+m.id());
        Map<String,String> saved=new HashMap<>();
        for(String p:props) {
            String v=System.getProperty(p);
            if(v!=null)saved.put(p,v);
            System.clearProperty(p);
        }
        try {
            decisions();
            mixins(plugin);
            core();
            readers();
            scan();
        } finally {
            for(String p:props) {
                if(saved.containsKey(p))System.setProperty(p,saved.get(p)); else System.clearProperty(p);
            }
        }
        System.out.println("Vesper engine vkvisibilityprobe verified.");
    }

    private static void decisions() {
        Module m=Modules.module(ID).orElseThrow();
        check(!m.defaultOn()&&m.providedBy().isEmpty()&&m.minimumTier().isEmpty(),"registered off by default");
        check(AutoRules.TABLE.containsKey(ID)&&!AutoRules.TABLE.get(ID).verified(),"unverified auto row");
        Predicate<String> none=mods(), sodium=mods("sodium"), vulkan=mods("vulkanmod"), both=mods("sodium","vulkanmod");
        // Default off: no setting, and "auto", in every profile.
        for(Predicate<String> loaded:List.of(none,sodium,vulkan,both)) {
            check(!Modules.state(m,loaded,config()).on(),"off by default");
            check(!Modules.state(m,loaded,config(ID+"=auto")).on(),"auto stays off");
        }
        check(Modules.state(m,vulkan,config()).reason().startsWith("auto "+ID),"auto reason");
        // VulkanMod only.
        EngineConfig on=config(ID+"=on");
        check(Modules.state(m,vulkan,on).equals(new Modules.State(true,"config on")),"on under VulkanMod");
        check(Modules.state(m,none,on).equals(new Modules.State(false,"requires VulkanMod")),"standalone refused");
        check(Modules.state(m,sodium,on).equals(new Modules.State(false,"requires VulkanMod")),"Sodium alone refused");
        // Refused under Sodium, even when forced on.
        var withSodium=Modules.state(m,both,on);
        check(!withSodium.on()&&withSodium.reason().startsWith("refused under Sodium"),"refused under Sodium + VulkanMod");
        System.setProperty("vesper.engine."+ID,"on");
        check(!Modules.state(m,both,config()).on(),"-D on refused under Sodium");
        check(Modules.state(m,vulkan,config()).equals(new Modules.State(true,"explicit on")),"-D on under VulkanMod");
        System.clearProperty("vesper.engine."+ID);
        check(!Modules.state(m,vulkan,config(EngineConfig.MASTER+"=off",ID+"=on")).on(),"engine off wins");
        check(Modules.state(m,vulkan,config(ID+"=off")).equals(new Modules.State(false,"config off")),"config off");
        // Profile overrides (honoured only with environment=on) can only refuse, never enable.
        for(String profile:List.of("sodium","both","bridge","standalone")) {
            var refused=Modules.state(m,vulkan,config(ID+"=on","environment=on","environment.profile="+profile));
            check(!refused.on()&&refused.reason().contains("vulkanmod profile only"),"override "+profile+" refuses");
        }
        check(Modules.state(m,vulkan,config(ID+"=on","environment=on","environment.profile=vulkanmod")).on(),"vulkanmod override");
        check(Modules.state(m,vulkan,config(ID+"=on","environment.profile=sodium")).on(),"override ignored while environment off");
        check(!Modules.state(m,sodium,config(ID+"=on","environment=on","environment.profile=vulkanmod")).on(),
                "an override never adds VulkanMod");
        // Failed detection refuses; other modules are not gated by this rule.
        var failed=new Environment.Profiles(Environment.Profile.STANDALONE,null,"boom");
        var refused=Environment.vulkanModOnly(ID,vulkan,failed);
        check(refused!=null&&!refused.on()&&refused.reason().contains("detection failed"),"failed detection refuses");
        check(Environment.vulkanModOnly(ID,vulkan,Environment.profiles(vulkan,config(),false))==null,"plain VulkanMod passes");
        check(Environment.vulkanModOnly("frameclock",none,failed)==null,"other modules unaffected");
        check(Environment.VULKANMOD_ONLY.equals(Set.of(ID)),"VulkanMod-only set");
        check(Environment.exclusion(ID,Environment.profiles(vulkan,config(),false))==null,"not a Sodium render-path exclusion");
    }

    private static void mixins(EngineMixinPlugin plugin) {
        var on=Map.of(ID,new Modules.State(true,"config on"));
        var off=Map.of(ID,new Modules.State(false,"refused under Sodium"));
        var vulkan=Environment.profiles(mods("vulkanmod"),config(),false);
        for(String mixin:List.of(VkVisibilityProbe.GRAPH_MIXIN,VkVisibilityProbe.FRAME_MIXIN)) {
            check(plugin.applies(mixin,on)&&plugin.applies(mixin,on,vulkan),"applies when on: "+mixin);
            check(!plugin.applies(mixin,off)&&!plugin.applies(mixin,off,vulkan),"skipped when off: "+mixin);
        }
        // The plugin follows the startup decision; while off it never reads SectionGraph.
        boolean scanned=VkVisibilityProbe.LIVE.targetScanned;
        if(!Modules.STARTUP.get(ID).on()) {
            check(!plugin.shouldApplyMixin(VkVisibilityProbe.TARGET,VkVisibilityProbe.GRAPH_MIXIN),"startup off skips the hook");
            check(VkVisibilityProbe.LIVE.targetScanned==scanned,"no scan while off");
        }
        check(VkVisibilityTarget.ready("net.minecraft.class_310",VkVisibilityProbe.FRAME_MIXIN),"frame hook is not scanned");
    }

    private static void core() {
        Thread t=Thread.currentThread();
        var on=new Modules.State(true,"config on");
        var off=new Modules.State(false,"explicit off");
        VkVisibilityProbe p=new VkVisibilityProbe(1);
        check(p.snapshot(new JsonObject(),off).equals(off),"off passes through");
        check(p.snapshot(new JsonObject(),on).equals(new Modules.State(false,"awaiting SectionGraph.update")),"not engaged before updates");

        var sparse=new VkVisibilityProbe(16);
        for(int i=1;i<=33;i++) {
            sparse.frame(i*100L,t);
            sparse.start(i*100L+1,t);
            sparse.end(i*100L+1+i,t,i,i);
        }
        sparse.frame(3400,t);
        check(sparse.updates==33&&sparse.updateNs.count()==3&&sparse.updateNs.total()==51
                &&sparse.visited.count()==3&&sparse.frameUpdateNsHist.count()==3,"sample only updates 1,17,33");

        // 100 frames of 16 ms, one update each taking 10..1000 us, visited 1000..1099, visible 500.
        for(int k=0;k<100;k++) {
            long base=(k+1)*16_000_000L;
            p.frame(base,t);
            p.start(base+1_000_000L,t);
            p.end(base+1_000_000L+(k+1)*10_000L,t,1000+k,500);
        }
        check(p.frames==99,"the open frame is not counted yet");
        p.frame(101*16_000_000L,t);
        check(p.frames==100&&p.updates==100&&p.updatesPerFrame[1]==100,"one update per frame");
        JsonObject out=new JsonObject();
        check(p.snapshot(out,on).equals(on),"engaged");
        check(out.getAsJsonObject("updateMs").get("max").getAsDouble()==1.0,"update max 1 ms");
        check(out.getAsJsonObject("updateMs").get("p50").getAsDouble()>=0.5,"update p50 bucket bound");
        check(out.getAsJsonObject("sectionsVisiblePerFrame").get("p50").getAsLong()==500,"visible p50");
        check(out.getAsJsonObject("sectionsVisiblePerFrame").get("mean").getAsDouble()==500.0,"visible mean");
        check(out.getAsJsonObject("sectionsVisitedPerFrame").get("max").getAsLong()==1099,"visited max");
        check(out.getAsJsonObject("updatesPerFrame").get("1").getAsLong()==100,"updatesPerFrame json");
        check(out.get("updates").getAsLong()==100&&out.get("hookTarget").getAsString().equals(VkVisibilityProbe.TARGET+".update"),"json");

        // A frame with two updates (no counts read), then a frame with none. Opening it closes the frame left open
        // above, which had no update either: two frames with 0 updates in total.
        long b=200*16_000_000L;
        p.frame(b,t);
        p.start(b+1,t); p.end(b+2,t,-1,-1);
        p.start(b+3,t); p.end(b+4,t,-1,-1);
        p.frame(b+16_000_000L,t);
        p.frame(b+32_000_000L,t);
        check(p.updatesPerFrame[2]==1&&p.updatesPerFrame[0]==2&&p.updates==102,"0 and 2 updates per frame");
        check(p.visited.count()==100&&p.visible.count()==100,"no counts recorded when unavailable");

        // Re-entrant update: timed once, outermost only.
        p.start(b+32_000_001L,t); p.start(b+32_000_002L,t); p.end(b+32_000_003L,t,-1,-1); p.end(b+32_000_004L,t,-1,-1);
        check(p.updates==103&&p.reentrantCalls==1,"re-entrant update counted once");
        // An update that threw (no RETURN) is dropped at the next frame; the following one is measured.
        p.start(b+32_000_005L,t);
        p.frame(b+48_000_000L,t);
        p.start(b+48_000_001L,t); p.end(b+48_000_002L,t,-1,-1);
        check(p.updates==104,"unwound update dropped");
        // Other threads are counted and ignored.
        Thread worker=new Thread(()->{ p.start(1,Thread.currentThread()); p.end(2,Thread.currentThread(),5,5); });
        worker.start();
        try { worker.join(); } catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
        check(p.offThreadCalls==1&&p.updates==104,"off-thread ignored");

        // Hook problems report off, with what was measured.
        VkVisibilityProbe missing=new VkVisibilityProbe(1);
        check(!missing.scanFailed("net.vulkanmod.render.chunk.SectionGraph not installed (class file not found)"),"scan failure");
        missing.frame(1,t); missing.start(2,t); missing.end(3,t,1,1); missing.frame(20,t);
        var unavailable=missing.snapshot(new JsonObject(),on);
        check(!unavailable.on()&&unavailable.reason().startsWith("SectionGraph.update hook unavailable: "),"unscanned target is not engaged");
        VkVisibilityProbe noFrames=new VkVisibilityProbe(1);
        noFrames.start(1,t); noFrames.end(2,t,1,1);
        check(noFrames.snapshot(new JsonObject(),on).equals(new Modules.State(false,"awaiting frame hook")),"needs the frame hook");
        p.failure="probe fault: test";
        JsonObject faulted=new JsonObject();
        check(p.snapshot(faulted,on).equals(new Modules.State(false,"probe fault: test"))&&faulted.has("failure"),"fault not engaged");

        // EngineReport: off keeps its reason; on with the live probe (no game here) is not engaged.
        JsonObject report=EngineReport.json(Map.of(ID,off)).getAsJsonObject("modules").getAsJsonObject(ID);
        check(report.get("state").getAsString().equals("off")&&report.get("reason").getAsString().equals("explicit off"),"report off");
        if(VkVisibilityProbe.LIVE.updates==0) {
            JsonObject live=EngineReport.json(Map.of(ID,on)).getAsJsonObject("modules").getAsJsonObject(ID);
            check(live.get("state").getAsString().equals("off")&&live.has("updateMs")&&live.has("targetFields"),"live report not engaged");
        }
    }

    private static void readers() {
        Thread t=Thread.currentThread();
        VkVisibilityProbe p=new VkVisibilityProbe(1);
        Graph graph=new Graph();
        graph.sectionQueue.n=42;
        p.frame(1,t);
        p.start(2,t);
        p.end(3,t,graph);
        p.frame(16_000_001L,t);
        check(p.visibleSource.equals("Graph.nonEmptyChunks")&&p.visitedSource.equals("Graph.sectionQueue.size()"),"readers resolved");
        check(p.visible.max()>>VkVisibilityProbe.COUNT_SHIFT==7&&p.visited.max()>>VkVisibilityProbe.COUNT_SHIFT==42,"counts read");
        // A graph without those fields: still timed, counts unavailable (never reported as zero sections).
        VkVisibilityProbe q=new VkVisibilityProbe(1);
        q.frame(1,t);
        q.start(2,t);
        q.end(3,t,new Object());
        q.frame(16_000_001L,t);
        check(q.updates==1&&q.visible.count()==0&&q.visited.count()==0,"no counts without fields");
        check(q.visibleSource.startsWith("unavailable")&&q.visitedSource.startsWith("unavailable"),"sources unavailable");
        check(q.snapshot(new JsonObject(),new Modules.State(true,"config on")).on(),"timing alone engages");
    }

    private static VkVisibilityTarget.Shape shape(VkVisibilityTarget.Member... methods) {
        return new VkVisibilityTarget.Shape("t",List.of(),List.of(methods));
    }

    private static void scan() {
        String desc="(Lnet/minecraft/class_4184;Lnet/minecraft/class_4604;Z)V";
        var update=new VkVisibilityTarget.Member(0x0001,"update",desc);
        var other=new VkVisibilityTarget.Member(0x0002,"bfs","()V");
        check(VkVisibilityTarget.problem(shape(update,other))==null,"one void instance update");
        check("no update method".equals(VkVisibilityTarget.problem(shape(other))),"missing update");
        check("2 update overloads".equals(VkVisibilityTarget.problem(shape(update,new VkVisibilityTarget.Member(1,"update","()V")))),"overloads");
        check("update is static".equals(VkVisibilityTarget.problem(shape(new VkVisibilityTarget.Member(0x0009,"update",desc)))),"static");
        check("update returns Z".equals(VkVisibilityTarget.problem(shape(new VkVisibilityTarget.Member(1,"update","()Z")))),"non-void");

        VkVisibilityProbe p=new VkVisibilityProbe(1);
        check(p.scanned(shape(update))&&p.targetReady&&p.targetScanned&&p.targetFailure==null,"scan ready");
        check(p.scanned(new VkVisibilityTarget.Shape(VkVisibilityProbe.LEGACY_TARGET,List.of(),List.of(update)))
                &&p.hookTarget.equals(VkVisibilityProbe.LEGACY_TARGET),"legacy hook reported");
        check(p.targetMethods.equals(List.of("update"+desc)),"methods listed");
        check(!p.scanned(shape(new VkVisibilityTarget.Member(0x0009,"update",desc)))&&"update is static".equals(p.targetFailure),"scan refused");
        check(p.targetMethods.equals(List.of("update"+desc+" static")),"static listed");

        // The reader parses real class files: the stand-in graph, and the probe itself.
        try {
            var g=VkVisibilityTarget.parse(bytes("VkVisibilityCheck$Graph.class"));
            check(g.name().equals("vesper.engine.VkVisibilityCheck$Graph"),"graph name");
            check(VkVisibilityTarget.problem(g)==null,"graph ready");
            check(g.fields().stream().anyMatch(f->f.name().equals("nonEmptyChunks")&&f.desc().equals("I")),"graph int field");
            check(g.fields().stream().anyMatch(f->f.name().equals("sectionQueue")&&f.desc().equals("Lvesper/engine/VkVisibilityCheck$Queue;")),
                    "graph queue field");
            var probe=VkVisibilityTarget.parse(bytes("VkVisibilityProbe.class"));
            check(probe.name().equals("vesper.engine.VkVisibilityProbe"),"probe name");
            check(probe.fields().stream().anyMatch(f->f.name().equals("frames")&&f.desc().equals("J")),"probe field");
            check(probe.methods().stream().anyMatch(m->m.label().equals("updateEnd(Ljava/lang/Object;)V static")),"probe static method");
            check(probe.methods().stream().anyMatch(m->m.label().equals("frame(JLjava/lang/Thread;)V")),"probe method");
            check(VkVisibilityTarget.problem(probe).equals("no update method"),"probe has no update");
        } catch(IOException e) {
            throw new AssertionError("vkvisibilityprobe: class file parse failed",e);
        }
        boolean rejected=false;
        try { VkVisibilityTarget.parse(new byte[]{1,2,3,4,0,0,0,0}); } catch(IOException expected) { rejected=true; }
        check(rejected,"not a class file");
    }

    private static byte[] bytes(String name) throws IOException {
        try(InputStream in=VkVisibilityCheck.class.getResourceAsStream(name)) {
            if(in==null)throw new IOException("missing "+name);
            return in.readAllBytes();
        }
    }
}
