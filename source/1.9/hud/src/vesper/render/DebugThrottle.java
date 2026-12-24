package vesper.render;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.*;
import java.util.*;
import java.lang.ref.WeakReference;

/**
 * Vesper Render: the F3 screen stops recomputing slow entries every frame.
 * Each entry is timed; cheap ones (coordinates, FPS, facing, targeted block)
 * are still gathered every frame so they never lag, while expensive ones
 * (chunk statistics, light, biome, memory and similar) are gathered at the
 * refresh interval and their recorded lines replayed in between. Changing
 * world or reopening F3 refreshes everything. The frame-time charts are
 * untouched. See {@link ThrottlePolicy}.
 *
 * Switches: -Dvesper.render.f3=off | interval in ms (default 250, max 5000);
 *           -Dvesper.render.f3.live=microseconds below which an entry stays live (default 40).
 */
public final class DebugThrottle{
    private DebugThrottle(){}
    public static final long PERIOD_MS=ThrottlePolicy.millis(System.getProperty("vesper.render.f3"),250);
    public static final boolean ON=VesperRender.ON&&PERIOD_MS>0;
    private static final ThrottlePolicy<class_11632> policy=new ThrottlePolicy<>(Math.max(1,PERIOD_MS)*1_000_000L,
        Math.max(0,ThrottlePolicy.millis(System.getProperty("vesper.render.f3.live"),40))*1_000L);
    private static final Map<class_11632,List<Object[]>> cache=new IdentityHashMap<>();
    private static final boolean DIRECT="on".equals(System.getProperty("vesper.render.f3.direct"));
    private static long directCalls,replays;
    private static WeakReference<Object> lastWorld=new WeakReference<>(null);
    private static long lastFrame;

    /** Start of DebugHud.render: decide whether this frame refreshes the slow entries. */
    public static void beginFrame(){
        if(!ON)return;
        long now=System.nanoTime();
        var mc=class_310.method_1551();
        Object world=mc==null?null:mc.field_1687;
        // F3 was closed for a while, or the world changed: nothing cached is trustworthy.
        if(world==null||!lastWorld.refersTo(world)||now-lastFrame>1_000_000_000L){
            cache.clear();
            policy.invalidate();
            if(!lastWorld.refersTo(world))lastWorld=new WeakReference<>(world);
        }
        lastFrame=now;
        policy.beginFrame(now);
    }
    /** Replaces one entry's render call inside DebugHud.render. */
    public static void render(class_11632 entry,class_11630 lines,class_1937 world,class_2818 clientChunk,class_2818 chunk,Operation<Void> original){
        if(!ON){original.call(entry,lines,world,clientChunk,chunk);return;}
        if(DIRECT&&!policy.needsRecording(entry)){
            // A cost spike must force fresh capture before the next replay.
            cache.remove(entry);
            long start=System.nanoTime();
            original.call(entry,lines,world,clientChunk,chunk);
            policy.timed(entry,System.nanoTime()-start);
            directCalls++;
            return;
        }
        var ops=cache.get(entry);
        if(!policy.live(entry,ops!=null)){replay(ops,lines);replays++;return;}
        var rec=new Recorder(lines);
        long t=System.nanoTime();
        original.call(entry,rec,world,clientChunk,chunk);
        policy.timed(entry,System.nanoTime()-t);
        cache.put(entry,rec.ops);
    }
    /** For benchmarks and the launcher panel. */
    public static String stats(){
        return ON?"F3: direct="+(DIRECT?"on":"off")+" directCalls="+directCalls+" replays="+replays
            +", "+policy.throttled()+" of "+policy.known()+" entries refreshed every "+PERIOD_MS+" ms, the rest live":"F3 throttle off";
    }
    @SuppressWarnings("unchecked")
    static void replay(List<Object[]> ops,class_11630 to){
        for(var op:ops)switch((Integer)op[0]){
            case 0 -> to.method_72743((class_2960)op[1],(String)op[2]);
            case 1 -> to.method_72744((class_2960)op[1],(Collection<String>)op[2]);
            case 2 -> to.method_72745((String)op[1]);
            default -> to.method_72747((String)op[1]);
        }
    }
    /** Passes lines through and remembers them for the frames in between. */
    static final class Recorder implements class_11630{
        final class_11630 to;final List<Object[]> ops=new ArrayList<>();
        Recorder(class_11630 to){this.to=to;}
        public void method_72743(class_2960 section,String line){ops.add(new Object[]{0,section,line});to.method_72743(section,line);}
        public void method_72744(class_2960 section,Collection<String> lines){ops.add(new Object[]{1,section,new ArrayList<>(lines)});to.method_72744(section,lines);}
        public void method_72745(String line){ops.add(new Object[]{2,line});to.method_72745(line);}
        public void method_72747(String line){ops.add(new Object[]{3,line});to.method_72747(line);}
    }
}
