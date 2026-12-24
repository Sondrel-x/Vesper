package vesper.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * vkvisibilityprobe (M15 bridge step 1): observe-only measurement of VulkanMod's own section visibility pass,
 * SectionGraph.update, so the laptop can measure the visibility workload a Sodium-style culler could later reduce.
 * It never changes VulkanMod's state, a return value or control flow: HEAD and RETURN callbacks take a timestamp, and
 * after RETURN two fields are read through cached handles (no allocation per frame).
 *
 * Runs only in the plain VulkanMod profile (Environment.vulkanModOnly): Sodium and VulkanMod together cannot load,
 * and a bridge is a later step. Per frame (MinecraftClient.render HEAD to the next HEAD, render thread only) it records
 * the summed sampled time, all update calls, and section counts from the last sampled update in the frame:
 *   sectionsVisited = SectionGraph.sectionQueue.size() (BFS queue, every section the traversal enqueued),
 *   sectionsVisible = SectionGraph.nonEmptyChunks (non-empty sections queued for drawing).
 * Those two field names come from VulkanMod's LGPL source and are not confirmed against the 0.6.8 jar; the startup
 * scan (VkVisibilityTarget) lists the real fields in the report, and a missing field is reported as unavailable,
 * never as zero sections.
 */
public final class VkVisibilityProbe {
    static final String ID="vkvisibilityprobe";
    public static final String TARGET="net.vulkanmod.render.chunk.graph.SectionGraph";
    public static final String LEGACY_TARGET="net.vulkanmod.render.chunk.SectionGraph";
    static final String GRAPH_MIXIN="vesper.engine.mixin.vkvisibilityprobe.SectionGraphMixin";
    static final String FRAME_MIXIN="vesper.engine.mixin.vkvisibilityprobe.FrameMixin";
    static final String VISIBLE_FIELD="nonEmptyChunks", QUEUE_FIELD="sectionQueue";
    /** Counts go into the nanosecond histogram shifted left by this, so its 12.5% buckets also cover small counts. */
    static final int COUNT_SHIFT=10;
    static final VkVisibilityProbe LIVE=new VkVisibilityProbe(Integer.getInteger("vesper.engine.vkvisibilityprobe.sampleEvery",16));

    // ---- Startup scan of SectionGraph (written once from the mixin plugin, before any frame). ----
    volatile String hookTarget=TARGET;
    volatile boolean targetScanned, targetReady;
    volatile String targetFailure;
    volatile List<String> targetMethods=List.of(), targetFields=List.of();

    // ---- Render-thread state. ----
    private Thread owner;
    private long frameStart, updateStart;
    private int depth, frameUpdates, frameVisited=-1, frameVisible=-1;
    private long frameUpdateNs;
    final FrameClock.Histogram updateNs=new FrameClock.Histogram(), frameUpdateNsHist=new FrameClock.Histogram(),
            visited=new FrameClock.Histogram(), visible=new FrameClock.Histogram();
    /** Frames with 0, 1, 2, 3 and 4+ update calls. */
    final long[] updatesPerFrame=new long[5];
    volatile long frames, updates, offThreadCalls, reentrantCalls;
    volatile String failure;

    // ---- Field readers, resolved on the first update from the live SectionGraph. ----
    private boolean readersResolved;
    private MethodHandle visibleGetter, queueGetter, queueSize;
    volatile String visibleSource="not resolved", visitedSource="not resolved";

    /** One update in sampleEvery is timed and read (1 = all); the others only count, without a clock read. */
    private final int sampleEvery;
    private int remaining;
    private boolean sampling, sampledFrame;

    VkVisibilityProbe(int interval) { sampleEvery=interval>0?interval:16; }

    // ---- Startup scan results (VkVisibilityTarget). ----

    boolean scanned(VkVisibilityTarget.Shape shape) {
        hookTarget=shape.name();
        targetMethods=shape.methods().stream().map(VkVisibilityTarget.Member::label).toList();
        targetFields=shape.fields().stream().map(f->f.name()+":"+f.desc()).toList();
        String problem=VkVisibilityTarget.problem(shape);
        targetFailure=problem;
        targetReady=problem==null;
        targetScanned=true;
        if(problem!=null)System.err.println("Vesper engine: vkvisibilityprobe skips "+shape.name()+": "+problem);
        return targetReady;
    }

    boolean scanFailed(String why) {
        targetFailure=why;
        targetReady=false;
        targetScanned=true;
        System.err.println("Vesper engine: vkvisibilityprobe skips SectionGraph: "+why);
        return false;
    }

    // ---- Mixin entry points. A fault freezes the probe (it keeps what it measured and the reason) and never
    // propagates into VulkanMod or the game loop.

    public static void frame() {
        var p=LIVE;
        if(p.failure==null)try { p.frame(System.nanoTime(),Thread.currentThread()); } catch(RuntimeException|LinkageError e) { p.fail(e); }
    }
    public static void updateStart() {
        var p=LIVE;
        if(p.failure==null)try { p.start(p.remaining==0&&p.depth==0?System.nanoTime():0,Thread.currentThread()); } catch(RuntimeException|LinkageError e) { p.fail(e); }
    }
    public static void updateEnd(Object graph) {
        var p=LIVE;
        if(p.failure==null)try { p.end(p.sampling&&p.depth==1?System.nanoTime():0,Thread.currentThread(),graph); } catch(RuntimeException|LinkageError e) { p.fail(e); }
    }

    /** RETURN of the outermost update: time first (field reads are not part of updateMs), then the two counts. */
    void end(long now,Thread thread,Object graph) {
        if(thread!=owner||depth!=1||!sampling) { end(now,thread,-1,-1); return; }
        resolve(graph);
        end(now,thread,readVisited(graph),readVisible(graph));
    }

    private synchronized void fail(Throwable e) {
        if(failure!=null)return;
        failure="probe fault: "+e;
        System.err.println("Vesper engine: vkvisibilityprobe frozen, "+failure);
    }

    // ---- Core, driven with an explicit clock so VkVisibilityCheck can prove it. ----

    private boolean owned(Thread thread) {
        if(owner==null)owner=thread; // The first caller is the render thread (frame hook or SectionGraph.update).
        return thread==owner;
    }

    void frame(long now,Thread thread) {
        if(!owned(thread))return;
        if(frameStart!=0&&now>=frameStart) {
            updatesPerFrame[Math.min(frameUpdates,4)]++;
            if(sampledFrame||sampleEvery==1)frameUpdateNsHist.record(frameUpdateNs);
            if(frameVisited>=0)visited.record((long)frameVisited<<COUNT_SHIFT);
            if(frameVisible>=0)visible.record((long)frameVisible<<COUNT_SHIFT);
            frames++;
        }
        // An update still open at a frame boundary lost its RETURN (VulkanMod threw): drop it.
        depth=0;
        sampledFrame=false;
        frameUpdates=0;
        frameUpdateNs=0;
        frameVisited=-1;
        frameVisible=-1;
        frameStart=now;
    }

    void start(long now,Thread thread) {
        if(!owned(thread)) { offThreadCalls++; return; }
        if(depth++>0) { reentrantCalls++; return; }
        sampling=remaining==0;
        if(sampling)updateStart=now;
    }

    /** visitedCount / visibleCount: -1 when the field is unavailable. */
    void end(long now,Thread thread,int visitedCount,int visibleCount) {
        if(thread!=owner||depth==0)return;
        if(--depth>0)return;
        updates++;
        frameUpdates++;
        if(!sampling) { remaining--; return; }
        remaining=sampleEvery-1;
        sampledFrame=true;
        long spent=Math.max(0,now-updateStart);
        updateNs.record(spent);
        frameUpdateNs+=spent;
        if(visitedCount>=0)frameVisited=visitedCount;
        if(visibleCount>=0)frameVisible=visibleCount;
    }

    // ---- Field readers. Resolved once; a missing or mistyped field leaves its counter unavailable. ----

    private void resolve(Object graph) {
        if(readersResolved||graph==null)return;
        readersResolved=true;
        Class<?> type=graph.getClass();
        MethodHandles.Lookup lookup=MethodHandles.lookup();
        try {
            Field f=field(type,VISIBLE_FIELD);
            if(f==null)visibleSource="unavailable: no field "+VISIBLE_FIELD;
            else if(f.getType()!=int.class||Modifier.isStatic(f.getModifiers()))visibleSource="unavailable: "+VISIBLE_FIELD+" is "+f;
            else {
                f.setAccessible(true);
                visibleGetter=lookup.unreflectGetter(f).asType(MethodType.methodType(int.class,Object.class));
                visibleSource=type.getSimpleName()+"."+VISIBLE_FIELD;
            }
        } catch(ReflectiveOperationException|RuntimeException e) {
            visibleSource="unavailable: "+e;
        }
        try {
            Field q=field(type,QUEUE_FIELD);
            Method size=q==null?null:sizeMethod(q.getType());
            if(q==null)visitedSource="unavailable: no field "+QUEUE_FIELD;
            else if(size==null)visitedSource="unavailable: "+q.getType().getName()+" has no int size()";
            else if(Modifier.isStatic(q.getModifiers()))visitedSource="unavailable: "+QUEUE_FIELD+" is "+q;
            else {
                q.setAccessible(true);
                size.setAccessible(true);
                queueGetter=lookup.unreflectGetter(q).asType(MethodType.methodType(Object.class,Object.class));
                queueSize=lookup.unreflect(size).asType(MethodType.methodType(int.class,Object.class));
                visitedSource=type.getSimpleName()+"."+QUEUE_FIELD+".size()";
            }
        } catch(ReflectiveOperationException|RuntimeException e) {
            visitedSource="unavailable: "+e;
        }
    }

    private static Field field(Class<?> type,String name) {
        for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass()) {
            try { return c.getDeclaredField(name); } catch(NoSuchFieldException next) {}
        }
        return null;
    }

    /** An instance int size() declared on the queue's type or a superclass (public or not), else a public one. */
    private static Method sizeMethod(Class<?> type) {
        for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass()) {
            try {
                Method m=c.getDeclaredMethod("size");
                if(m.getReturnType()==int.class&&!Modifier.isStatic(m.getModifiers()))return m;
            } catch(NoSuchMethodException next) {}
        }
        try {
            Method m=type.getMethod("size");
            return m.getReturnType()==int.class&&!Modifier.isStatic(m.getModifiers())?m:null;
        } catch(NoSuchMethodException none) {
            return null;
        }
    }

    private int readVisible(Object graph) {
        if(visibleGetter==null)return -1;
        try { return (int)visibleGetter.invokeExact(graph); } catch(Throwable e) { visibleGetter=null; visibleSource="unavailable: "+e; return -1; }
    }

    private int readVisited(Object graph) {
        if(queueGetter==null)return -1;
        try {
            Object queue=(Object)queueGetter.invokeExact(graph);
            return queue==null?-1:(int)queueSize.invokeExact(queue);
        } catch(Throwable e) {
            queueGetter=null;
            visitedSource="unavailable: "+e;
            return -1;
        }
    }

    // ---- Report. ----

    static Modules.State report(JsonObject entry,Modules.State state) { return LIVE.snapshot(entry,state); }

    Modules.State snapshot(JsonObject e,Modules.State state) {
        e.addProperty("hookTarget",hookTarget+".update");
        e.addProperty("targetScanned",targetScanned);
        e.addProperty("targetReady",targetReady);
        if(targetFailure!=null)e.addProperty("targetFailure",targetFailure);
        e.add("targetMethods",array(targetMethods));
        e.add("targetFields",array(targetFields));
        e.addProperty("frames",frames);
        e.addProperty("updates",updates);
        e.addProperty("sampleEvery",sampleEvery);
        e.addProperty("sampledUpdates",updateNs.count());
        e.add("updateMs",updateNs.json(false));
        e.add(sampleEvery==1?"updateMsPerFrame":"sampledUpdateMsPerFrame",frameUpdateNsHist.json(true));
        JsonObject perFrame=new JsonObject();
        for(int i=0;i<updatesPerFrame.length;i++)perFrame.addProperty(i<4?String.valueOf(i):"4+",updatesPerFrame[i]);
        e.add("updatesPerFrame",perFrame);
        e.add("sectionsVisitedPerFrame",counts(visited));
        e.addProperty("visitedSource",visitedSource);
        e.add("sectionsVisiblePerFrame",counts(visible));
        e.addProperty("visibleSource",visibleSource);
        e.addProperty("offThreadCalls",offThreadCalls);
        e.addProperty("reentrantCalls",reentrantCalls);
        if(failure!=null)e.addProperty("failure",failure);
        if(!state.on())return state;
        if(failure!=null)return new Modules.State(false,failure);
        if(targetScanned&&!targetReady)return new Modules.State(false,"SectionGraph.update hook unavailable: "+targetFailure);
        if(updates==0)return new Modules.State(false,"awaiting SectionGraph.update");
        if(frames==0)return new Modules.State(false,"awaiting frame hook");
        return state;
    }

    /** Per-frame section counts; quantiles are histogram bucket upper bounds (at most 12.5% high). */
    static JsonObject counts(FrameClock.Histogram h) {
        JsonObject o=new JsonObject();
        o.addProperty("frames",h.count());
        o.addProperty("p50",h.quantile(0.50,false)>>COUNT_SHIFT);
        o.addProperty("p99",h.quantile(0.99,false)>>COUNT_SHIFT);
        o.addProperty("max",h.max()>>COUNT_SHIFT);
        o.addProperty("mean",h.count()==0?0:(double)(h.total()>>COUNT_SHIFT)/h.count());
        return o;
    }

    private static JsonArray array(List<String> values) {
        JsonArray a=new JsonArray();
        values.forEach(a::add);
        return a;
    }
}
