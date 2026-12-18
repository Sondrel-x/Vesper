package vesper.engine;

import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import com.google.gson.JsonObject;

public final class UploadBudgetCheck {
    private static void check(boolean condition) {
        if(!condition)throw new AssertionError();
    }

    public static void main(String[] args) {
        run(new EngineMixinPlugin());
        System.out.println("UploadBudgetCheck passed");
    }

    static void run(EngineMixinPlugin plugin) {
        Module module=Modules.ALL.stream().filter(m->m.id().equals("uploadbudget")).findFirst().orElseThrow();
        check(!module.defaultOn()&&!Modules.state(module,"sodium"::equals).on());
        var on=new Modules.State(true,"test");
        var states=Map.of("uploadbudget",on);
        check(plugin.applies("vesper.engine.mixin.uploadbudget.UploadMixin",states));
        check(plugin.applies("vesper.engine.mixin.frameclock.FrameMixin",states));
        check(!UploadBudget.report(new JsonObject(),on).on());

        long[] now={0};
        var b=new UploadBudget(()->now[0]);
        var d=new UploadBudget.Drain();
        var q=new ConcurrentLinkedDeque<Integer>();
        int[] next={0};
        for(int i=0;i<64;i++)q.add(i);
        Runnable upload=()->{
            Object item;
            while((item=b.poll(d,q))!=null)check(item.equals(next[0]++));
            now[0]+=UploadBudget.LIMIT_NS/2;
        };
        for(int frame=1;frame<=4;frame++) {
            b.run(d,frame,upload);
            check(next[0]==frame*16);
            long deferred=b.uploadsDeferred;
            b.run(d,frame,upload);
            check(next[0]==frame*16&&deferred==b.uploadsDeferred);
            for(int i=0;i<16;i++)q.add(64+(frame-1)*16+i);
        }
        // All original sections progress even with continuous arrivals.
        check(b.sectionsAdmittedLate==48&&b.uploadsDeferred==4*48);
        check(b.maxFrameUploadNs==UploadBudget.LIMIT_NS*3/2);
        check(b.poll(d,q).equals(64)); // Unscoped cleanup is unrestricted.
        next[0]++;
        b.run(d,0,upload);
        check(q.isEmpty());
        b.run(d,5,()->{});
        check(b.failed);
        for(int i=128;i<160;i++)q.add(i);
        b.run(d,6,upload);
        check(q.isEmpty());
    }
}
