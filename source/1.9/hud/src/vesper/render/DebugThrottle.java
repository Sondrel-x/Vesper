package vesper.render;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.*;
import java.util.*;

/**
 * Vesper Render quick win: the F3 screen gathers its text 4 times a second
 * instead of every frame. Each debug entry's lines are recorded on a refresh
 * frame and replayed on the frames between, so the screen looks the same but
 * the costly lookups (chunk stats, light levels, biome, memory) run far less
 * often. The frame-time charts are drawn as before.
 * Switch: -Dvesper.render.f3=off.
 */
public final class DebugThrottle{
    private DebugThrottle(){}
    public static final long PERIOD=250_000_000L;
    public static final boolean ON=VesperRender.ON&&!"off".equals(System.getProperty("vesper.render.f3"));
    private static final Map<class_11632,List<Object[]>> cache=new IdentityHashMap<>();
    private static long last;private static boolean refresh=true;

    /** Start of DebugHud.render: decide whether this frame refreshes the text. */
    public static void beginFrame(){
        if(!ON)return;
        long now=System.nanoTime();
        refresh=now-last>=PERIOD;
        if(refresh)last=now;
    }
    /** Replaces one entry's render call inside DebugHud.render. */
    public static void render(class_11632 entry,class_11630 lines,class_1937 world,class_2818 clientChunk,class_2818 chunk,Operation<Void> original){
        if(!ON){original.call(entry,lines,world,clientChunk,chunk);return;}
        var ops=cache.get(entry);
        if(!refresh&&ops!=null){replay(ops,lines);return;}
        var rec=new Recorder(lines);
        original.call(entry,rec,world,clientChunk,chunk);
        cache.put(entry,rec.ops);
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
