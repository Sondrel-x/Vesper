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

        var previous=FrameClock.counters();
        var clock=new FrameClock(Thread.currentThread());
        try {
            FrameClock.activate(clock);
            clock.frameStart(1,Thread.currentThread());
            clock.frameStart(2,Thread.currentThread());
            check(UploadBudget.report(new JsonObject(),on).reason().equals("upload hook unavailable"));
        } finally {
            FrameClock.activate(previous);
        }

        JoinPressureCheck.run();
        long[] now={0};
        var b=new UploadBudget(()->now[0]);
        var d=new UploadBudget.Drain();
        var q=new ConcurrentLinkedDeque<Integer>();
        int[] next={0};
        for(int i=0;i<64;i++)q.add(i);
        int[] calls={0};
        Runnable upload=()->{
            calls[0]++;
            Object item;
            while((item=b.poll(d,q))!=null)check(item.equals(next[0]++));
            now[0]+=UploadBudget.LIMIT_NS/2;
        };
        for(int frame=1;frame<=4;frame++) {
            b.run(d,frame,upload);
            check(next[0]==frame*16);
            check(calls[0]==frame*2-1);
            long deferred=b.uploadsDeferred;
            b.run(d,frame,upload);
            check(next[0]==frame*16&&deferred==b.uploadsDeferred);
            for(int i=0;i<16;i++)q.add(64+(frame-1)*16+i);
        }
        // All original sections progress even with continuous arrivals.
        check(b.sectionsAdmittedLate==48&&b.uploadsDeferred==96&&b.pending==48);
        check(b.maxFrameUploadNs==UploadBudget.LIMIT_NS);
        check(b.maxFrameSections==16&&b.worstFrameSections==16);
        check(b.poll(d,q).equals(64)); // Unscoped cleanup is unrestricted.
        next[0]++;
        b.run(d,0,upload);
        check(q.isEmpty());
        for(int i=128;i<160;i++)q.add(i);
        b.run(d,5,upload);
        check(b.pending==16);
        d.blocking(1);
        b.run(d,5,upload);
        check(q.isEmpty()&&b.urgentDrains==1&&b.pending==0);
        for(int i=160;i<225;i++)q.add(i);
        b.run(d,5,upload);
        check(q.size()==64&&b.excessSections==1&&b.peakPending==65);
        check(b.maxFrameSections==33&&b.worstFrameSections==33);
        q.add(225);
        d.directResult();
        b.run(d,5,upload);
        check(q.isEmpty()&&b.urgentDrains==2);
        // Time can close admission before the count limit on a second call.
        b.run(d,6,()->{ upload.run(); now[0]+=UploadBudget.LIMIT_NS; });
        q.add(226);
        b.run(d,6,upload);
        check(q.size()==1&&b.pending==1);
        b.run(d,7,upload);
        check(q.isEmpty()&&b.pending==0);
        // Drain the entire excess above the deferred limit.
        for(int i=227;i<324;i++)q.add(i);
        b.run(d,8,upload);
        check(q.size()==64&&b.pending==64&&b.excessSections==18);
        long deferred=b.uploadsDeferred;
        b.run(d,8,upload);
        check(q.size()==64&&b.uploadsDeferred==deferred&&b.peakPending==81);
        for(int f=9;f<=13;f++)b.run(d,f,upload);
        check(q.isEmpty()&&next[0]==324);
        for(int i=324;i<484;i++)q.add(i);
        b.run(d,14,upload);
        check(q.size()==64&&b.excessSections==98);
        b.run(d,15,()->{ now[0]+=UploadBudget.LIMIT_NS; upload.run(); });
        check(q.size()==48&&b.excessSections==98);
        var pool=new FramePool(60);
        pool.rollover(now[0]-1,now[0]);
        pool.span(FrameClock.UPLOAD,now[0],true);
        pool.span(FrameClock.UPLOAD,++now[0],false);
        pool.span(FrameClock.FAR,now[0],true);
        now[0]+=UploadBudget.LIMIT_NS;
        pool.span(FrameClock.FAR,now[0],false);
        check(pool.remaining(now[0])==0);
        for(int frame=16;frame<48;frame++){
            for(int i=0;i<96;i++)q.add(484+(frame-16)*96+i);
            b.run(d,frame,upload,pool);
            check(q.size()==64&&b.pending==64);
        }
        check(next[0]==484+32*96-64);
        b.run(d,48,()->{});
        check(b.failed);
        b.run(d,49,upload);
        check(q.isEmpty());
    }
}
