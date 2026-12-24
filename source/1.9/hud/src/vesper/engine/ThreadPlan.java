package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Function;

/**
 * Startup-only caps. Never persist settings or increase a smaller user limit.
 *
 * C2ME's pool keeps its share of the plan but is not capped: C2ME's own mixin plugins load GlobalExecutors before our
 * config is prepared, and Mixin rejects an already loaded target before it asks shouldApplyMixin. A mixin on that class
 * therefore stops the game at startup even with this module off (bench-1223-184225-17ad, all 18 FPS Boost attempts).
 */
public final class ThreadPlan {
    static final String ID="threadplan";
    /** Pools with a share but no hook: reported as uncapped, never as applied. */
    static final Set<String> UNCAPPED=Set.of("c2me-base");
    private static final Map<String,String> versions=Map.of(
        "sodium","0.8.12+mc1.21.11","c2me-base","0.4.0-alpha.0.28+1.21.11","voxy","0.2.16-beta");
    private static volatile ThreadPlan current;
    final Map<String,Integer> caps;
    private final Map<String,Integer> applied=new HashMap<>();
    private final int capacity;

    ThreadPlan(int capacity,Set<String> pools){
        this.capacity=capacity;
        var limits=new LinkedHashMap<String,Integer>();
        // These are independent ceilings, not dedicated cores. Allow two workers per
        // pool at six cores, scaling down on smaller CPUs and reserving three on large CPUs.
        int floor=Math.min(2,Math.max(1,capacity/3));
        int remaining=Math.max(capacity-3,floor*pools.size());
        int count=pools.size();
        for(String pool:List.of("sodium","c2me-base","voxy")){
            if(!pools.contains(pool))continue;
            int share=(remaining+count-1)/count;
            limits.put(pool,share);
            remaining-=share;
            count--;
        }
        caps=Map.copyOf(limits);
    }

    static int capacity(int logical,int physical,int efficient){
        // Discount E cores by half. Never assume all SMT siblings are cores.
        if(physical<=0||physical>logical||efficient<0||efficient>physical)
            return Math.max(1,logical/2);
        return physical-efficient/2;
    }

    private static int detect(){
        int logical=Runtime.getRuntime().availableProcessors();
        try{
            // Optional Minecraft library, absent from the standalone HUD compiler.
            Class<?> info=Class.forName("oshi.SystemInfo");
            Object hardware=info.getMethod("getHardware").invoke(info.getConstructor().newInstance());
            Object cpu=Class.forName("oshi.hardware.HardwareAbstractionLayer").getMethod("getProcessor").invoke(hardware);
            Class<?> type=Class.forName("oshi.hardware.CentralProcessor");
            var cores=(List<?>)type.getMethod("getPhysicalProcessors").invoke(cpu);
            var efficiency=Class.forName("oshi.hardware.CentralProcessor$PhysicalProcessor").getMethod("getEfficiency");
            int max=0;
            for(Object core:cores)max=Math.max(max,(int)efficiency.invoke(core));
            int efficient=0;
            for(Object core:cores)if((int)efficiency.invoke(core)<max)efficient++;
            return capacity(logical,cores.size(),efficient);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return capacity(logical,0,0);
        }
    }

    static boolean start(Function<String,String> version){
        return start(version,ThreadPlan::detect);
    }

    static synchronized boolean start(Function<String,String> version,java.util.function.IntSupplier cores){
        if(current!=null)return true;
        var supported=new HashSet<String>();
        versions.forEach((id,v)->{if(v.equals(version.apply(id)))supported.add(id);});
        if(supported.size()<2)return false;
        int capacity=cores.getAsInt();
        if(capacity<=6)return false; // Preserve native pool sizes on small CPUs.
        current=new ThreadPlan(capacity,supported);
        System.out.println("Vesper engine threadplan caps "+current.caps);
        return true;
    }

    static boolean supports(String name){
        ThreadPlan plan=current;
        if(plan==null)return false;
        return plan.caps.containsKey(switch(name.substring(name.lastIndexOf('.')+1)){
            case "SodiumMixin" -> "sodium";
            case "VoxyMixin" -> "voxy";
            default -> "";
        });
    }

    public static int limit(String pool,int original){
        ThreadPlan plan=current;
        return plan==null?original:plan.apply(pool,original);
    }

    synchronized int apply(String pool,int original){
        Integer cap=caps.get(pool);
        if(capacity<=6||cap==null||original<=0||UNCAPPED.contains(pool))return original;
        int result=Math.min(cap,original);
        applied.put(pool,result);
        return result;
    }

    static boolean report(JsonObject entry){
        ThreadPlan plan=current;
        return plan!=null&&plan.write(entry);
    }

    synchronized boolean write(JsonObject entry){
        entry.addProperty("capacity",capacity);
        JsonObject planned=new JsonObject(),observed=new JsonObject();
        var uncapped=new com.google.gson.JsonArray();
        var hooked=new HashSet<>(caps.keySet());
        for(String pool:UNCAPPED)if(hooked.remove(pool))uncapped.add(pool);
        caps.forEach(planned::addProperty);
        applied.forEach(observed::addProperty);
        entry.add("plannedThreads",planned);
        entry.add("appliedThreads",observed);
        entry.add("uncappedPools",uncapped);
        boolean engaged=caps.size()>=2&&!hooked.isEmpty()&&applied.keySet().equals(hooked);
        entry.addProperty("engaged",engaged);
        return engaged;
    }
}
