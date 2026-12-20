package vesper.engine;

import com.google.gson.JsonObject;
import java.lang.invoke.*;
import java.util.function.*;
import net.minecraft.class_310;

/** Optional Sodium 0.8.12 bridge. All graph changes and traversal run on the client thread. */
public final class CullReuseHook {
    private static final String PREFIX="net.caffeinemc.mods.sodium.client.render.";
    private static final CullReuse.Stats stats=new CullReuse.Stats();
    private static volatile CullReuseHook active;
    private static CullReuseHook capturing; // render-thread only, normally null in both per-node hooks
    private static long links,builds;
    // Render thread. Set only after install() proved the getter reads back the stamp; until
    // then (or if Sodium lacks it) every graph change invalidates, as before.
    private static MethodHandle lastVisible; // (Object)int
    private static int lastFrame=Integer.MIN_VALUE;
    private static boolean adaptive;
    private static long traversalStart;

    private final Class<?> collector,simple;
    private final VarHandle outside,transform,frustum,x,y,z,sx,sy,sz;
    private final VarHandle[] planes=new VarHandle[24];
    private final float[] snapshot=new float[24];
    private final MethodHandle withinRange,box,rangeExact;
    private final BiPredicate<Object,Object> inside,loose,range;
    private final BiConsumer<Object,Object> visit;
    private final ObjIntConsumer<Object> stamp;
    private float rangeDistance;

    // Live only between the first and final queue flips of a capture.
    private CullReuse recording;
    private Object view,visitor,camera,expected;
    private boolean submit;

    private static boolean relevant(Object section) {
        var getter=lastVisible;
        if(getter==null||section==null)return true;
        try {
            return CullReuse.touched((int)getter.invokeExact(section),lastFrame);
        } catch(Throwable e) {
            if(e instanceof Error error&&!(e instanceof LinkageError))throw error;
            lastVisible=null;
            stats.precise=false;
            return true;
        }
    }

    /** Sodium links both sides, so the touched side of any new or removed link reports here. */
    public static void linksChanged(Object section) {
        if(relevant(section))links++;
        else stats.linksIgnored++;
    }
    public static void infoChanged(Object section) {
        if(relevant(section))builds++;
        else stats.infoIgnored++;
    }

    /**
     * findVisible HEAD. Starts the traversal clock and returns the occlusion flag to use. A
     * frustum-only request from Sodium (user setting, spectator in a block) is always kept and
     * pauses the adaptive window. Frame times come from {@link #renderedFrame}, not from here.
     */
    public static boolean occlusion(boolean requested) {
        if(active==null)return requested;
        traversalStart=System.nanoTime();
        stats.occlusionCalls++;
        if(!adaptive)return requested;
        return stats.adaptive.traversal(requested);
    }

    /** MinecraftClient.render HEAD: one call per rendered frame feeds the adaptive window. */
    public static void renderedFrame() {
        if(active==null||!adaptive)return;
        stats.adaptive.renderedFrame(System.nanoTime());
    }

    static Modules.State report(JsonObject entry,Modules.State state) { return stats.report(entry,state); }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(PREFIX+name,false,CullReuseHook.class.getClassLoader());
    }

    private static VarHandle field(Class<?> owner,String name,Class<?> value) throws ReflectiveOperationException {
        return MethodHandles.privateLookupIn(owner,MethodHandles.lookup()).findVarHandle(owner,name,value);
    }

    // Link public hot-loop calls once with their actual receiver and parameter types. The HUD
    // compiler and the engine jar need no Sodium classes, and replay needs no reflective dispatch.
    private static <T> T bind(Class<T> api,String name,MethodHandle target) throws ReflectiveOperationException {
        try {
            var signature=target.type();
            var erased=signature.changeParameterType(0,Object.class);
            if(!signature.parameterType(1).isPrimitive())erased=erased.changeParameterType(1,Object.class);
            return api.cast(LambdaMetafactory.metafactory(MethodHandles.lookup(),name,MethodType.methodType(api),
                    erased,target,signature).getTarget().invoke());
        } catch(Throwable e) {
            if(e instanceof Error error)throw error;
            throw new ReflectiveOperationException("cannot link "+name,e);
        }
    }

    @SuppressWarnings("unchecked")
    private CullReuseHook(Class<?> section) throws ReflectiveOperationException {
        var culler=type("chunk.occlusion.OcclusionCuller");
        var viewport=type("viewport.Viewport");
        var transformType=type("viewport.CameraTransform");
        var visitorType=type("chunk.lists.RenderSectionVisitor");
        collector=type("chunk.lists.OcclusionSectionCollector");
        simple=type("viewport.frustum.SimpleFrustum");
        outside=field(culler,"outOfWorldRadius",int.class);
        transform=field(viewport,"transform",transformType);
        frustum=field(viewport,"frustum",type("viewport.frustum.Frustum"));
        x=field(transformType,"x",double.class);
        y=field(transformType,"y",double.class);
        z=field(transformType,"z",double.class);
        sx=field(section,"chunkX",int.class);
        sy=field(section,"chunkY",int.class);
        sz=field(section,"chunkZ",int.class);
        int i=0;
        for(String p:new String[]{"nx","px","ny","py","nz","pz"}) {
            for(String axis:new String[]{"X","Y","Z"})planes[i++]=field(simple,p+axis,float.class);
            planes[i++]=field(simple,"neg"+Character.toUpperCase(p.charAt(0))+p.charAt(1)+"W",float.class);
        }
        var lookup=MethodHandles.lookup();
        inside=bind(BiPredicate.class,"test",lookup.findStatic(culler,"isWithinFrustum",
                MethodType.methodType(boolean.class,viewport,section)));
        loose=bind(BiPredicate.class,"test",lookup.findStatic(culler,"isWithinNearbySectionFrustum",
                MethodType.methodType(boolean.class,viewport,section)));
        visit=bind(BiConsumer.class,"accept",lookup.findVirtual(visitorType,"visit",
                MethodType.methodType(void.class,section)));
        stamp=bind(ObjIntConsumer.class,"accept",lookup.findVirtual(section,"setLastVisibleFrame",
                MethodType.methodType(void.class,int.class)));
        withinRange=MethodHandles.privateLookupIn(culler,lookup).findStatic(culler,"isWithinRenderDistance",
                MethodType.methodType(boolean.class,transformType,section,float.class));
        rangeExact=withinRange.asType(MethodType.methodType(boolean.class,Object.class,Object.class,float.class));
        // Same predicate the capture used, re-run with the moved camera of the filtered frame.
        range=(view,node)->{
            try {
                return (boolean)rangeExact.invokeExact((Object)transform.get(view),node,rangeDistance);
            } catch(RuntimeException|Error e) {
                throw e;
            } catch(Throwable e) {
                throw new IllegalStateException("range test failed",e);
            }
        };
        box=lookup.findVirtual(viewport,"isBoxVisibleDirect",
                MethodType.methodType(boolean.class,float.class,float.class,float.class,float.class));
    }

    static void install() throws ReflectiveOperationException {
        var section=type("chunk.RenderSection");
        var hook=new CullReuseHook(section);
        // A disconnected, unbuilt section owns no region resources. Prove all invalidators
        // actually fire even with require=0 before allowing a single replay.
        var empty=section.getConstructor(type("chunk.region.RenderRegion"),int.class,int.class,int.class)
                .newInstance(null,0,0,0);
        long before=links;
        section.getMethod("setAdjacentNode",int.class,section).invoke(empty,0,null);
        if(links==before)throw new IllegalStateException("missing adjacency hook");
        var info=type("chunk.data.BuiltSectionInfo");
        var setInfo=section.getMethod("setInfo",info);
        before=builds;
        setInfo.invoke(empty,info.getField("EMPTY").get(null));
        if(builds==before)throw new IllegalStateException("missing section build hook");
        before=builds;
        setInfo.invoke(empty,(Object)null);
        if(builds==before)throw new IllegalStateException("missing section clear hook");
        before=links;
        section.getMethod("delete").invoke(empty);
        if(links==before)throw new IllegalStateException("missing delete hook");
        // Optional: touched-only invalidation. Any doubt leaves the global counters in charge.
        try {
            var getter=MethodHandles.lookup().findVirtual(section,"getLastVisibleFrame",MethodType.methodType(int.class))
                    .asType(MethodType.methodType(int.class,Object.class));
            hook.stamp.accept(empty,123456789);
            if((int)getter.invokeExact((Object)empty)==123456789) {
                lastVisible=getter;
                stats.precise=true;
            }
        } catch(Throwable e) {
            if(e instanceof Error error&&!(e instanceof LinkageError))throw error;
            System.err.println("Vesper engine: cullreuse touched-only invalidation unavailable: "+e);
        }
        adaptive=!"off".equalsIgnoreCase(System.getProperty("vesper.engine.cullreuse.adaptive","on"));
        stats.adaptiveEnabled=adaptive;
        active=hook;
    }

    private void stopRecording() {
        capturing=null;
        recording=null;
        view=visitor=camera=expected=null;
    }

    private void disable(Throwable error) {
        active=null;
        stopRecording();
        stats.failure="culler guard unavailable: "+error;
        System.err.println("Vesper engine: cullreuse off, "+stats.failure);
    }

    public static boolean layer(CullReuse cache,Object owner,boolean more,Object visitor,Object viewport,
                                float distance,boolean occlusion,int frame) {
        boolean result=layer0(cache,owner,more,visitor,viewport,distance,occlusion,frame);
        // Final flip of this traversal (or replay): init plus BFS, without addNearbySections.
        if(!result&&traversalStart!=0) {
            stats.traversal.add(System.nanoTime()-traversalStart);
            traversalStart=0;
        }
        return result;
    }

    private static boolean layer0(CullReuse cache,Object owner,boolean more,Object visitor,Object viewport,
                                  float distance,boolean occlusion,int frame) {
        var hook=active;
        if(hook==null)return more;
        CullReuse.Action action;
        try {
            if(cache.layer!=0&&cache.frame==frame) {
                if(more)cache.layer++;
                else {
                    cache.layer=0;
                    if(hook.recording==cache) {
                        if(hook.expected!=null||cache.stamped.isEmpty())
                            throw new IllegalStateException("incomplete capture hooks");
                        if(cache.complete(links,builds))stats.captures++;
                        hook.stopRecording();
                    }
                }
                return more;
            }
            if(hook.recording!=null)throw new IllegalStateException("overlapping cullers");
            // Sodium stamps this frame onto every section the traversal touches, and a
            // replay re-stamps all recorded ones; see CullReuse.touched.
            lastFrame=frame;
            if(cache.layer!=0)cache.reset();
            cache.layer=more?1:0;
            action=hook.prepare(cache,owner,more,visitor,viewport,distance,occlusion,frame);
            cache.frame=frame;
            if(action==CullReuse.Action.FULL||action==CullReuse.Action.CAPTURE) {
                stats.fullTraversals++;
                return more;
            }
        } catch(RuntimeException|LinkageError e) {
            hook.disable(e);
            return more;
        }

        // No speculative writes. A failed guard above leaves the first queue intact. Once
        // committed, never retry a throwing Sodium visitor (it may already have submitted work).
        cache.layer=0;
        for(int i=0;i<cache.stamped.size();i++)hook.stamp.accept(cache.stamped.get(i),frame);
        for(int i=0;i<cache.visible.size();i++)hook.visit.accept(visitor,cache.visible.get(i));
        stats.sectionsReplayed+=cache.visible.size();
        if(action==CullReuse.Action.REUSE)stats.framesReused++;
        else stats.framesFiltered++;
        return false;
    }

    private CullReuse.Action prepare(CullReuse cache,Object owner,boolean more,Object visitor,Object viewport,
                                     float distance,boolean occlusion,int frame) {
        Object clip=frustum.get(viewport),pos=transform.get(viewport);
        double cx=(double)x.get(pos),cy=(double)y.get(pos),cz=(double)z.get(pos);
        boolean supported=more&&frame>0&&(int)outside.get(owner)==-1&&visitor.getClass()==collector
                &&clip!=null&&clip.getClass()==simple&&class_310.method_1551().method_18854()
                &&Double.isFinite(cx)&&Double.isFinite(cy)&&Double.isFinite(cz)
                &&Float.isFinite(distance)&&distance>=48;
        for(int i=0;supported&&i<planes.length;i++) {
            snapshot[i]=(float)planes[i].get(clip);
            supported=Float.isFinite(snapshot[i]);
        }
        if(!supported) {
            stats.unsupported++;
            cache.reset();
            return CullReuse.Action.FULL;
        }
        rangeDistance=distance;
        var action=cache.begin(stats,frame,links,builds,cx,cy,cz,distance,occlusion,snapshot,viewport,inside,loose,range);
        if(action==CullReuse.Action.CAPTURE) {
            recording=cache;
            view=viewport;
            this.visitor=visitor;
            camera=pos;
            capturing=this;
        }
        return action;
    }

    public static boolean candidate(boolean visible,Object section,Object viewport,float distance) {
        var hook=capturing;
        if(hook==null||hook.view!=viewport)return visible;
        try {
            if(hook.expected!=null)throw new IllegalStateException("missing visitor hook");
            boolean range=visible||(boolean)hook.withinRange.invoke(hook.camera,section,distance);
            boolean near=hook.recording.nearLayer();
            boolean show=visible||(near&&range&&hook.loose.test(viewport,section));
            boolean extra=!show&&range&&(near||hook.inMargin(section));
            if(!hook.recording.record(section,show,range,extra))return false;
            hook.expected=section;
            hook.submit=show;
            return true;
        } catch(Throwable e) {
            if(e instanceof Error error&&!(e instanceof LinkageError))throw error;
            hook.disable(e);
            return visible;
        }
    }

    // Approximation only selects extra BFS work. Every rejection is still checked against
    // Sodium's actual section predicate on a rotated frame, including changes to projection.
    private boolean inMargin(Object node) throws Throwable {
        float dx=(float)((int)sx.get(node)*16+8-(double)x.get(camera));
        float dy=(float)((int)sy.get(node)*16+8-(double)y.get(camera));
        float dz=(float)((int)sz.get(node)*16+8-(double)z.get(camera));
        return (boolean)box.invoke(view,dx,dy,dz,24f);
    }

    public static boolean submit(Object visitor,Object section) {
        var hook=capturing;
        if(hook==null||hook.visitor!=visitor)return true;
        if(section!=hook.expected) {
            hook.disable(new IllegalStateException("inconsistent culler visit"));
            return true;
        }
        hook.expected=null;
        return hook.submit;
    }
}
