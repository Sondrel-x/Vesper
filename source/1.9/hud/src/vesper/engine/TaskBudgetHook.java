package vesper.engine;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Queue;
import java.util.function.IntSupplier;
import net.minecraft.*;

/** The same batcher class also runs on the integrated server. Only the client's instance may yield. */
public final class TaskBudgetHook implements IntSupplier {
    private static TaskBudgetHook active;
    private static Object probe;
    private final TaskBudget budget=new TaskBudget(System.getProperty("vesper.engine.taskbudget.ms","1"));
    private final VarHandle entries, listener, packet;

    // Entry is a non-public nested record. Resolve read-only access once so a changed layout
    // disables this experiment instead of failing the required mixin config with a bad shadow.
    private TaskBudgetHook() throws ReflectiveOperationException {
        var lookup=MethodHandles.lookup();
        var batcher=class_11980.class;
        entries=MethodHandles.privateLookupIn(batcher,lookup).findVarHandle(batcher,"field_62768",Queue.class);
        var entry=Class.forName("net.minecraft.class_11980$class_11981",false,batcher.getClassLoader());
        var fields=MethodHandles.privateLookupIn(entry,lookup);
        listener=fields.findVarHandle(entry,"comp_4821",class_2547.class);
        packet=fields.findVarHandle(entry,"comp_4822",class_2596.class);
    }

    static TaskBudget install() throws ReflectiveOperationException {
        var hook=new TaskBudgetHook();
        // Verify the actual transformed loop, including require=0 misses, before reporting "on".
        try(var test=new class_11980(Thread.currentThread())) {
            probe=test;
            test.method_74449();
            if(probe!=null)throw new IllegalStateException("PacketApplyBatcher.apply hook missing");
        } finally { probe=null; }
        active=hook;
        return hook.budget;
    }

    public static boolean stop(Object source,boolean first,boolean empty) {
        TaskBudgetHook hook=active;
        if(hook==null) {
            if(source==probe&&first&&empty)probe=null;
            return empty;
        }
        try {
            class_310 mc=class_310.method_1551();
            if(mc==null||mc.method_74186()!=source||!mc.method_18854())return empty;
            class_634 handler=mc.method_1562();
            boolean playing=mc.field_1687!=null&&mc.field_1755==null&&mc.method_18506()==null&&!mc.method_1493()
                    &&handler!=null&&handler.method_76760()&&handler.method_48106();
            return hook.budget.stop(first,empty,playing,System::nanoTime,hook);
        } catch(RuntimeException|LinkageError e) {
            active=null;
            hook.budget.failure="packet guard unavailable: "+e;
            System.err.println("Vesper engine: taskbudget off, "+hook.budget.failure);
            return empty;
        }
    }

    @Override public int getAsInt() {
        class_310 mc=class_310.method_1551();
        class_634 handler=mc.method_1562();
        Queue<?> queue=(Queue<?>)entries.get(mc.method_74186());
        int count=0;
        // Inspect just once at the proposed cut. Unknown packets, other sessions, bundles,
        // respawns, disconnects and excessively large backlogs all veto the cut.
        for(Object entry:queue) {
            if(++count>256||listener.get(entry)!=handler)return 0;
            Object p=packet.get(entry);
            if(p.getClass()!=class_2672.class&&p.getClass()!=class_2676.class)return 0;
        }
        // MinecraftClient.runTasks follows apply. Do not move a known executor submission
        // (including submitAndJoin) ahead of terrain that was already waiting.
        return mc.method_21684()==0&&handler.method_48106()?count:0;
    }
}
