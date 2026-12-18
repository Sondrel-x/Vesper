package vesper.engine;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.ref.WeakReference;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

/** ScalableLux applies packet data immediately. Only its later client propagation pass may yield. */
public final class LightBudgetHook {
    private static final String ENGINE="ca.spottedleaf.starlight.common.light.StarLightInterface";
    private static volatile LightBudgetHook active;
    private static Object probe;
    private final LightBudget budget=new LightBudget(System.getProperty("vesper.engine.lightbudget.ms","1"));
    private final VarHandle manager, provider, tasks, positions, sections, sky, block, work, ticket, completion;
    private final VarHandle lastFrame;
    private WeakReference<Object> owner=new WeakReference<>(null), player=new WeakReference<>(null);
    private final long[] redraw=new long[LightBudget.MAX_TAIL];

    private static VarHandle field(Class<?> type,String name) throws ReflectiveOperationException {
        return MethodHandles.privateLookupIn(type,MethodHandles.lookup()).unreflectVarHandle(type.getDeclaredField(name));
    }

    private LightBudgetHook(Class<?> engine,Class<?> queue,Class<?> task) throws ReflectiveOperationException {
        manager=field(queue,"manager");
        provider=field(engine,"lightEngine");
        tasks=field(queue,"chunkTasks");
        positions=field(task,"changedPositions");
        sections=field(task,"changedSectionSet");
        sky=field(task,"queuedEdgeChecksSky");
        block=field(task,"queuedEdgeChecksBlock");
        work=field(task,"lightTasks");
        ticket=field(task,"isTicketAdded");
        completion=field(task,"onComplete");
        lastFrame=field(class_310.class,"field_1750");
    }

    static LightBudget install() throws ReflectiveOperationException {
        var mod=FabricLoader.getInstance().getModContainer("scalablelux")
                .orElseThrow(()->new IllegalStateException("requires ScalableLux"));
        // Modules.state already refused an unsupported version before LightQueueMixin was selected (Environment adapter);
        // the same adapter is re-checked here so a hook can never install against fields of another build.
        String version=mod.getMetadata().getVersion().getFriendlyString();
        var verdict=Environment.adapter("lightbudget").orElseThrow().check(version);
        if(!verdict.on())throw new IllegalStateException(verdict.reason());
        var loader=LightBudgetHook.class.getClassLoader();
        var engine=Class.forName(ENGINE,false,loader);
        var queue=Class.forName(ENGINE+"$LightQueue",false,loader);
        var task=Class.forName(ENGINE+"$LightQueue$ChunkTasks",false,loader);
        var hook=new LightBudgetHook(engine,queue,task);
        // An empty queue doesn't consult its manager. Detect even a require=0 miss at startup.
        try {
            probe=queue.getConstructor(engine).newInstance((Object)null);
            queue.getMethod("removeFirstTask").invoke(probe);
            if(probe!=null)throw new IllegalStateException("ScalableLux queue hook missing");
        } finally { probe=null; }
        active=hook;
        return hook.budget;
    }

    public static boolean stop(Object source,boolean empty) {
        var hook=active;
        if(hook==null) {
            if(source==probe&&empty)probe=null;
            return empty;
        }
        try {
            class_310 mc=class_310.method_1551();
            if(mc==null||!mc.method_18854())return empty;
            class_638 world=mc.field_1687;
            if(world==null||hook.provider.get(hook.manager.get(source))!=world.method_2935().method_12130())return empty;
            return hook.poll(source,empty,mc,world);
        } catch(RuntimeException|LinkageError e) {
            active=null;
            hook.budget.failure="light guard unavailable: "+e;
            System.err.println("Vesper engine: lightbudget off, "+hook.budget.failure);
            return empty;
        }
    }

    private boolean poll(Object source,boolean empty,class_310 mc,class_638 world) {
        boolean changed=owner.get()!=source;
        if(changed) {
            // Never retain a discarded world or replay its work against the new world.
            budget.reset();
            owner=new WeakReference<>(source);
        }
        if(player.get()!=mc.field_1724) {
            changed=true;
            player=new WeakReference<>(mc.field_1724);
        }
        long now=class_156.method_648();
        if(empty) {
            // A mesh built in the intervening frame may have sampled the fallback skylight
            // before the emptiness map existed. Re-dirty the same footprint as scheduleRenderChunk.
            int count=budget.end(now);
            for(int i=0;i<count;i++) {
                int x=class_1923.method_8325(redraw[i]),z=class_1923.method_8332(redraw[i]);
                if(world.method_2935().method_12123(x,z))
                    world.method_62146(x-1,world.method_32891(),z-1,x+1,world.method_31597(),z+1);
            }
            return true;
        }
        var handler=mc.method_1562();
        boolean playing=!changed&&mc.field_1724!=null&&mc.field_1755==null&&mc.method_18506()==null
                &&!mc.method_1493()&&handler!=null&&handler.method_76760()&&handler.method_48106();
        var queue=(Long2ObjectLinkedOpenHashMap<?>)tasks.get(source);
        int size=queue.size();
        if(budget.starting()) {
            budget.begin(size,playing,mc.method_47599(),mc.method_47600(),now-(long)lastFrame.get(mc),now);
            return false;
        }
        if(!budget.due(size,playing,now))return false;
        boolean safe=eligible(queue,world,mc.field_1724.method_31476());
        long cut=class_156.method_648();
        return budget.cut(size,safe,cut-(long)lastFrame.get(mc),cut);
    }

    // Called under removeFirstTask's own monitor. Never remove, duplicate or reinsert a task.
    // Only whole, distant section maps may wait. Block edits, edge checks and waiters veto the cut.
    private boolean eligible(Long2ObjectLinkedOpenHashMap<?> queue,class_638 world,class_1923 center) {
        int count=0;
        for(var entry:queue.long2ObjectEntrySet()) {
            Object task=entry.getValue();
            if(!((Set<?>)positions.get(task)).isEmpty()
                    ||sky.get(task)!=null||block.get(task)!=null||work.get(task)!=null||(boolean)ticket.get(task)
                    ||((CompletableFuture<?>)completion.get(task)).getNumberOfDependents()!=0)return false;
            long key=entry.getLongKey();
            int x=class_1923.method_8325(key),z=class_1923.method_8332(key);
            if(!LightBudget.distantColumn((Boolean[])sections.get(task),world.method_32890(),center.field_9181-x,center.field_9180-z)
                    ||!world.method_2935().method_12123(x,z))return false;
            redraw[count++]=key;
        }
        return count==queue.size();
    }
}
