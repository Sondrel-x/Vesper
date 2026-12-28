package vesper.hud;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import java.lang.management.*;
import java.lang.ref.WeakReference;
import java.nio.file.*;
import java.util.*;

/** Samples actual HUD frame intervals, excluding warm-up. */
public final class Benchmark{
    private Benchmark(){}
    private static long traversalNs, traversalSamples;

    // Keep the timer window independent of the render thread's measuring flag.
    private static final ThreadLocal<long[]> traversalStart=ThreadLocal.withInitial(()->new long[1]);
    private static long windowStart;
    public static void beginTraversal(){traversalStart.get()[0]=System.nanoTime();}
    public static void endTraversal(){
        long end=System.nanoTime();
        long[] slot=traversalStart.get();
        long start=slot[0];slot[0]=0;
        synchronized(Benchmark.class){
            if(windowStart!=0 && start!=0 && start>=windowStart && end>start){
                traversalNs+=end-start;traversalSamples++;
            }
        }
    }
    private static final long SECOND=1_000_000_000L,WARMUP=3*SECOND;
    private static final int SECONDS=Integer.getInteger("vesper.bench.length",60);
    static final long LENGTH=(SECONDS>0?SECONDS:60)*SECOND;
    private static final int AUTO=Integer.getInteger("vesper.bench.auto",-1);
    // Capture during warmup so the screenshot stall stays outside the measured frame window. A surprising
    // result can be checked by eye (e.g. a renderer that draws less). Saved as screenshots/vesper-bench-<label>.png.
    private static final boolean SHOT=Boolean.getBoolean("vesper.bench.shot");
    private static boolean shotTaken,previewing;
    private static boolean pending=AUTO>=0,waiting,spin,measuring,menus,fly;
    /** "fly" path: a straight, level flight at a fixed speed through new terrain, so chunk building and loading are measured
     *  (where stutter shows). Same start, heading and speed every run. */
    private static final double FLY_SPEED=Double.parseDouble(System.getProperty("vesper.bench.flySpeed","16")); // blocks per second
    private static double flyX,flyY,flyZ,flyDist;
    private static long flyLast,flyHeld,nextBeat;
    private static String scene;
    private static boolean f3,previousF3;
    private static Random particles;
    private static double x,feet,eye,z;
    private static class_437 inventory;
    private static long transition,peak;
    private static final List<Long> opens=new ArrayList<>(),closes=new ArrayList<>();
    private static long spawn,started,sampleStart,last,heapSum,heapMax,gcCount,gcMs;
    private static float yaw,pitch;
    private static WeakReference<class_746> owner;
    private static long[] frames;
    private static int count;
    private static List<GarbageCollectorMXBean> collectors;
    public static boolean running(){return owner!=null;}
    private static final String FIXTURE=System.getProperty("vesper.bench.fixture","");
    private static final boolean COMBAT=FIXTURE.equals("combat");
    private static int bursts,switches;
    private static boolean fixtureClient(class_310 mc){
        var entry=mc.method_1558();
        String address=System.getProperty("vesper.bench.loopback","");
        return (COMBAT||FIXTURE.equals("multiplayer"))&&AUTO>=0&&TEST_SAVE==null
            &&"VesperLocalTest".equals(mc.method_1548().method_1676())&&entry!=null
            &&address.matches("127[.]0[.]0[.]1:[0-9]{1,5}")&&address.equals(entry.field_3761);
    }
    private static boolean local(class_310 mc){
        return mc.method_1496()&&!mc.method_1576().method_3860(); // Exclude worlds open to LAN.
    }
    private static final String TEST_SAVE=AUTO>=0?System.getProperty("vesper.bench.testSave"):null;
    private static boolean startedWet;
    private static BenchmarkSetup setup;
    private static class_746 tester;
    private static volatile boolean prepared,spawnInWater,lifted,failed;
    // Bench configs opt in: always start flying at Y = max(150, spawn Y + 24), so a spawn in or next to water can never
    // give a wet start, and both arms of a pair start at the same height whatever the template's spawn looks like.
    private static final boolean LIFT=Boolean.getBoolean("vesper.bench.lift");
    private static boolean creative(class_310 mc){
        return mc.field_1761!=null&&mc.field_1761.method_2920()==class_1934.field_9220
            &&mc.field_1724.method_31549().field_7478;
    }
    private static boolean water(class_746 p){return p.method_5799()||p.method_5869();}
    // Only run_local opts in. Verify the actual integrated save before touching server state.
    private static boolean isolated(class_310 mc){
        if(!local(mc)||!"VesperLocalTest".equals(mc.method_1548().method_1676())
            ||!TEST_SAVE.matches("vesper-local-test|vesper-bench--?[0-9]+"))return false;
        try{
            String cache=System.getenv("VESPER_DEV_CACHE");
            Path root=(cache==null?Path.of(System.getProperty("user.home"),".cache","vesper-dev"):Path.of(cache))
                .resolve("local-game").toRealPath();
            Path game=mc.field_1697.toPath().toRealPath();
            return root.equals(game.getParent())&&game.resolve("saves").resolve(TEST_SAVE)
                .equals(mc.method_1576().method_27050(class_5218.field_24188).toRealPath());
        }catch(java.io.IOException e){return false;}
    }
    private static void prepare(class_310 mc,class_746 p){
        tester=p;
        if(!isolated(mc)){failed=true;return;}
        var server=mc.method_1576();
        var id=p.method_5667();
        boolean submerged=water(p);
        server.execute(()->{
            try{
                var player=server.method_3760().method_14602(id);
                if(server.method_3860()||player==null||!player.method_5805())return;
                player.method_7336(class_1934.field_9220);
                if(player.field_13974.method_14257()!=class_1934.field_9220)return;
                // The first server tick may not have updated the entity water flags yet.
                spawnInWater=submerged||player.method_5799()||player.method_5869()
                    ||player.method_51469().method_8316(player.method_24515()).method_15767(class_3486.field_15517);
                if(spawnInWater||LIFT){
                    player.method_31549().field_7479=true;
                    player.method_5859(player.method_23317(),Math.max(150,player.method_23318()+24),player.method_23321());
                    player.method_18800(0,0,0);
                    lifted=true;
                }
                player.method_7355();
                prepared=true;
            }finally{if(!prepared)failed=true;}
        });
    }
    private static void reject(class_310 mc,String reason){
        pending=false;
        cancel();
        boolean died=mc.field_1724!=null&&!mc.field_1724.method_5805();
        System.out.println("Vesper benchmark invalid: "+reason+" gamemode="
            +(mc.field_1724!=null&&creative(mc)?"creative":"unconfirmed")+" spawnInWater="+spawnInWater+" startInWater="+startedWet
            +" inWater="+(mc.field_1724!=null&&water(mc.field_1724))+" died="+died);
        tester=null;
        if(Boolean.getBoolean("vesper.bench.quit"))mc.method_1592();
    }
    static void start(){
        var mc=Hud.game();var p=mc.field_1724;if(p==null||running())return;
        if(TEST_SAVE!=null&&(!prepared||tester!=p||!creative(mc)||water(p)))return;
        startedWet=water(p);pending=false;owner=new WeakReference<>(p);
        spin="spin".equals(System.getProperty("vesper.bench.path"))&&(local(mc)||fixtureClient(mc));
        menus=COMBAT?fixtureClient(mc):"menus".equals(System.getProperty("vesper.bench.path"))&&local(mc);
        bursts=switches=0;
        fly="fly".equals(System.getProperty("vesper.bench.path"))&&local(mc);
        if(fly){flyX=p.method_23317();flyY=Math.max(p.method_23318()+24,150);flyZ=p.method_23321();flyDist=0;flyLast=System.nanoTime();flyHeld=0;p.method_31549().field_7479=true;}
        scene=local(mc)?BenchStats.scene(System.getProperty("vesper.bench.scene","")):"";
        f3=scene.contains("f3");
        particles=scene.contains("particles")?new Random(42):null;
        if(particles!=null){x=p.method_23317();feet=p.method_23318();eye=p.method_23320();z=p.method_23321();}
        opens.clear();closes.clear();
        if(spin){yaw=p.method_36454();pitch=p.method_36455();}
        collectors=ManagementFactory.getGarbageCollectorMXBeans();
        frames=new long[20000];count=0;nextBeat=0;heapSum=heapMax=0;measuring=false;shotTaken=previewing=false;
        started=System.nanoTime();
        say("Benchmark started. "+(spin?"Camera spinning":menus?"Cycling inventory":fly?"Flying through new terrain":"Play normally")+" for "+LENGTH/SECOND+" seconds.");
    }
    private static void stop(){
        var mc=Hud.game();var p=owner.get();
        if(spin&&p!=null&&p==mc.field_1724&&(local(mc)||fixtureClient(mc))){p.method_36456(yaw);p.method_36457(pitch);}
        if((measuring||previewing)&&f3)mc.field_61504.method_72770(previousF3);
        synchronized(Benchmark.class){windowStart=0;}
        particles=null;
        owner=null;tester=null;
        if(inventory!=null&&mc.field_1755==inventory)mc.method_1507(null);
        inventory=null;
    }
    static void cancel(){if(running()){stop();frames=null;say("Benchmark cancelled.");}}
    /** Called once per rendered HUD frame. */
    public static void frame(){
        if(!running()&&!pending)return;
        var mc=Hud.game();var p=mc.field_1724;long now=System.nanoTime();
        if(!FIXTURE.isEmpty()){
            if(tester==null&&p==null)return;
            if(!fixtureClient(mc)||p==null||!p.method_5805()||(tester!=null&&tester!=p)){
                reject(mc,"lost isolated fixture");return;
            }
            if(tester==null&&!creative(mc))return;
            tester=p;
            if(!creative(mc)||water(p)){reject(mc,"unsafe fixture player");return;}
            mc.field_1690.field_1842=false;
        }
        if(TEST_SAVE!=null){
            if(tester==null){
                if(p==null)return;
                setup=new BenchmarkSetup(now);
                prepare(mc,p);
            }
            if(failed||p!=tester||!local(mc)||!p.method_5805()){
                reject(mc,"setup failed, disconnected or died");return;
            }
            var action=setup.check(now,prepared&&creative(mc),water(p),lifted,measuring,running()||waiting);
            if(action==BenchmarkSetup.Action.REJECT){
                reject(mc,"creative setup incomplete or player in water");return;
            }
            if(action!=BenchmarkSetup.Action.READY){
                // Cancel only the warm-up. Keep the original tester and setup deadline.
                if(running()){cancel();tester=p;}
                waiting=false;pending=true;
                if(action==BenchmarkSetup.Action.LIFT){
                    prepared=false;
                    prepare(mc,p);
                }
                return;
            }
        }
        if(!running()){
            if(p==null){waiting=false;return;}
            if(!waiting){spawn=now;waiting=true;}
            if(now-spawn>=AUTO*SECOND)start();
            return;
        }
        if(menus&&inventory instanceof class_490&&mc.field_1755 instanceof class_481)
            inventory=mc.field_1755; // deferred switch on the next tick
        if((TEST_SAVE!=null||COMBAT)&&menus&&mc.field_1755!=inventory){reject(mc,"unexpected menu screen");return;}
        if(p==null||p!=owner.get()||((spin||menus||fly||!scene.isEmpty())&&!local(mc)&&!fixtureClient(mc))||(menus&&mc.field_1755!=inventory)){cancel();return;}
        long elapsed=now-started;
        if(spin){p.method_36456(yaw+(float)(elapsed*18.0/SECOND));p.method_36457(0);}
        if(fly){
            // Heading +X (yaw -90), level, at wall-clock speed so slow frames don't shorten the route. It holds while the game
            // is paused or the terrain two chunks ahead has not reached the client yet (never flies into unloaded void);
            // the held time is reported as a loading measure.
            long dt=now-flyLast;flyLast=now;
            double next=flyDist+FLY_SPEED*dt/(double)SECOND;
            int ahead=(int)Math.floor((flyX+next)/16.0)+2,cz=(int)Math.floor(flyZ/16.0);
            if(!mc.method_1493()&&mc.field_1687!=null&&mc.field_1687.method_2935().method_12123(ahead,cz))flyDist=next;
            else if(measuring)flyHeld+=dt;
            p.method_31549().field_7479=true;p.method_36456(-90f);p.method_36457(0f);p.method_18800(0,0,0);
            p.method_5814(flyX+flyDist,flyY,flyZ);
        }
        // Progress line every 30 s: long, quiet runs (soak, slow flight) otherwise look frozen to log-watching runners.
        if(elapsed>=nextBeat){
            if(nextBeat>0)System.out.println(String.format(java.util.Locale.ROOT,"Vesper benchmark: %d s%s",elapsed/SECOND,fly?String.format(java.util.Locale.ROOT,", %.0f blocks flown",flyDist):""));
            nextBeat=(elapsed/(30*SECOND)+1)*30*SECOND;
        }
        if(SHOT&&!shotTaken&&!measuring){
            // Let the requested scene render before reading the framebuffer.
            if(!previewing){
                previewing=true;
                if(f3)previousF3=mc.field_61504.method_72776();
                if(menus)toggle(mc,now);
                sceneFrame(mc);
                return;
            }
            if(elapsed<SECOND){sceneFrame(mc);return;}
            shotTaken=true;
            String label=System.getProperty("vesper.bench.label","run").replaceAll("[^A-Za-z0-9._-]","_");
            net.minecraft.class_318.method_22690(mc.field_1697,"vesper-bench-"+label+".png",mc.method_1522(),1,msg->{});
            if(inventory!=null)toggle(mc,now);
            if(f3)mc.field_61504.method_72770(previousF3);
            if(particles!=null)particles=new Random(42);
            previewing=false;
            return;
        }
        if(elapsed<WARMUP)return;
        if(!measuring){
            synchronized(Benchmark.class){traversalNs=traversalSamples=0;windowStart=now;}
            if(!FIXTURE.isEmpty())System.out.println("Vesper fixture measuring");
            measuring=true;sampleStart=last=now;gcCount=gcMs=0;
            for(var bean:collectors){gcCount-=Math.max(0,bean.getCollectionCount());gcMs-=Math.max(0,bean.getCollectionTime());}
            if(f3)previousF3=mc.field_61504.method_72776();
            sceneFrame(mc);
            if(menus)toggle(mc,now);
            return;
        }
        if(count==frames.length)frames=Arrays.copyOf(frames,count*2);
        frames[count++]=now-last;last=now;
        Runtime rt=Runtime.getRuntime();long heap=rt.totalMemory()-rt.freeMemory();
        heapSum+=heap;heapMax=Math.max(heapMax,heap);
        long elapsedSample=now-sampleStart;
        if(COMBAT){
            if(bursts<90&&elapsedSample>=bursts*SECOND/2){
                for(int i=0;i<48;i++){
                    double angle=i*Math.PI/24;
                    mc.field_1713.method_3056(class_2398.field_11207,3*Math.cos(angle),-58+Math.sin(angle),4+bursts%5,0,0,0);
                }
                bursts++;
            }
            if(inventory==null&&elapsedSample>=(3+4*switches)*SECOND){
                p.method_31548().method_61496(++switches%3);
            }
        }
        if(menus){
            // Include the whole interval even when a freeze crosses the window boundary.
            long dt=frames[count-1];
            if(now-transition-dt<SECOND/2)peak=Math.max(peak,dt);
            if(elapsedSample>=LENGTH||(COMBAT?elapsedSample>=(opens.size()+closes.size()+1)*2*SECOND:now-transition>=2*SECOND)&&LENGTH-elapsedSample>=SECOND/2){
                (inventory!=null?opens:closes).add(peak);
                if(elapsedSample<LENGTH)toggle(mc,now);
            }
        }
        if(elapsedSample>=LENGTH)finish();
        else sceneFrame(mc);
    }
    private static void sceneFrame(class_310 mc){
        if(f3)mc.field_61504.method_72770(true);
        if(particles==null)return;
        for(int i=0;i<200;i++){
            double dx,dy,dz;
            do{
                dx=particles.nextDouble(-24,24);dy=particles.nextDouble(-24,24);dz=particles.nextDouble(-24,24);
            }while(dx*dx+dy*dy+dz*dz>576);
            double y=i<100?eye+dy:feet-particles.nextDouble(8,24);
            mc.field_1713.method_3056(class_2398.field_11207,x+dx,y,z+dz,0,0,0);
        }
    }
    private static void toggle(class_310 mc,long now){
        transition=now;peak=0;
        inventory=inventory==null?new class_490(mc.field_1724):null;
        mc.method_1507(inventory);
        // InventoryScreen can switch to CreativeInventoryScreen during init.
        if(inventory!=null&&mc.field_1755 instanceof class_481)inventory=mc.field_1755;
    }
    private static String spikes(List<Long> samples){
        if(samples.isEmpty())return ",";
        return String.format(Locale.ROOT,"%.3f,%.3f",BenchStats.spikeMedianMs(samples),Collections.max(samples)/1e6);
    }
    static long remaining(){return running()?Math.max(0,(WARMUP+LENGTH-(System.nanoTime()-started))/SECOND):0;}
    private static String csv(String s){
        return s.matches("[^,\"\\r\\n]*")?s:"\""+s.replace("\"","\"\"")+"\"";
    }
    private static String flag(String key){return System.getProperty("vesper.render"+key,"default");}
    private static String stat(String cls)throws ReflectiveOperationException{return String.valueOf(Class.forName(cls).getMethod("stats").invoke(null));}
    private static void finish(){
        if(COMBAT&&(switches!=11||bursts!=90||opens.size()!=12||closes.size()!=11)){
            reject(Hud.game(),"incomplete combat schedule");return;
        }
        if(!FIXTURE.isEmpty())System.out.println("Vesper fixture complete");
        for(var bean:collectors){gcCount+=Math.max(0,bean.getCollectionCount());gcMs+=Math.max(0,bean.getCollectionTime());}
        stop();
        if(Boolean.getBoolean("vesper.bench.timer")){
            try{
                Files.writeString(Path.of("benchmark-scene.json"),
                    "{\"path\":\""+(fly?"fly":spin?"spin":"other")+"\",\"samples\":"+traversalSamples+
                    ",\"totalNs\":"+traversalNs+",\"frames\":"+count+"}");
            }catch(java.io.IOException e){System.err.println("Benchmark timer: "+e);}
        }
        var s=BenchStats.of(frames,count);frames=null;
        var loader=FabricLoader.getInstance();
        String sodium=loader.getModContainer("sodium").map(m->m.getMetadata().getVersion().getFriendlyString()).orElse("");
        String flags="render="+flag("")+";f3="+flag(".f3")+";particles="+flag(".particles");
        if(fly)System.out.println(String.format(java.util.Locale.ROOT,"Vesper benchmark fly: %.0f blocks, waited %.1f s for terrain",flyDist,flyHeld/1e9));
        String header="time,average_fps,low_1_percent,low_0_1_percent,frames,tuning,preset,frame_time_spread_ms,"
            +"median_fps,p99_ms,p999_ms,gc_count,gc_ms,heap_avg_mb,heap_max_mb,label,path,render_flags,sodium"
            +",menu_open_ms,menu_open_max_ms,menu_close_ms,menu_close_max_ms,menu_transitions,scene,backend,spawnInWater,gamemode,startInWater,died";
        String line=String.format(Locale.ROOT,"%s,%.0f,%.0f,%.0f,%d,%s,%s,%.2f,%.2f,%.3f,%.3f,%d,%d,%.2f,%.2f,%s,%s,%s,%s",
            java.time.LocalDateTime.now().withNano(0),s.average(),s.low1(),s.low01(),count,
            csv(System.getProperty("vesper.tuning","unknown")),csv(System.getProperty("vesper.preset","custom")),
            s.spreadMs(),s.median(),s.p99Ms(),s.p999Ms(),gcCount,gcMs,heapSum/1048576.0/count,heapMax/1048576.0,
            csv(System.getProperty("vesper.bench.label","")),spin?"spin":menus?"menus":fly?"fly":"free",csv(flags),csv(sodium));
        line+=menus?","+spikes(opens)+","+spikes(closes)+","+(opens.size()+closes.size()):",,,,,";
        line+=","+csv(scene)+","+activeBackend(loader.isModLoaded("vulkanmod"));
        var client=Hud.game();
        line+=","+(TEST_SAVE!=null?Boolean.toString(spawnInWater):"")+","+(creative(client)?"creative":"other")+","+startedWet+","+!client.field_1724.method_5805();
        try{
            Path file=loader.getGameDir().resolve("vesper-benchmarks.csv");
            try{Files.writeString(file,header+"\n",StandardOpenOption.CREATE_NEW);}
            catch(FileAlreadyExistsException existing){/* Preserve legacy headers. */}
            Files.writeString(file,line+"\n",StandardOpenOption.APPEND);
        }catch(Exception ex){System.err.println("Vesper benchmark: "+ex);say("Could not save benchmark.");return;}
        say(String.format(Locale.ROOT,"Benchmark: %.0f FPS average, %.0f FPS 1%% low, %.0f FPS 0.1%% low, frame times vary by %.1f ms.",s.average(),s.low1(),s.low01(),s.spreadMs()));
        // What each Vesper Render optimization actually did during the run (the log only; never changes results).
        // Looked up by name: the HUD also ships without Vesper Engine (vesper-hud-noengine.jar), where these classes are absent.
        try{
            if((boolean)Class.forName("vesper.render.VesperRender").getField("ON").get(null))
                System.out.println("Vesper Render stats: "+stat("vesper.render.ParticleCull")+" | "+stat("vesper.render.DebugThrottle")+" | GUI: "+stat("vesper.render.gui.WorldReuse"));
        }catch(ReflectiveOperationException|LinkageError absent){ /* engine not installed */ }
        if(Boolean.getBoolean("vesper.bench.quit"))Hud.game().method_1592();
    }
    // Sample at export, outside the timed loop. Support the engine-free HUD too.
    static String activeBackend(boolean separateMod){
        if(separateMod)return "vulkan";
        try{
            var vk=Class.forName("vesper.engine.VkGame",false,Benchmark.class.getClassLoader());
            return Boolean.TRUE.equals(vk.getMethod("drawing").invoke(null))?"engine_vulkan":"opengl";
        }catch(ClassNotFoundException absent){return "opengl";}
        catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return "unknown";}
    }
    private static void say(String s){var mc=Hud.game();if(mc.field_1705!=null)mc.field_1705.method_1743().method_1812(class_2561.method_43470("[Vesper] "+s));}
}
