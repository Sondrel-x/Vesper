package vesper.engine;

import java.util.concurrent.ConcurrentLinkedDeque;

public final class FramePoolCheck {
    private static final long MS=1_000_000;
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    public static void main(String[] args) {
        var plugin=new EngineMixinPlugin();
        System.setProperty("vesper.engine.framepool","on");
        System.setProperty("vesper.engine","off");
        System.setProperty("vesper.adaptiveTerrain","4");
        for(var m:Modules.ALL) {
            if(!java.util.Set.of("frameclock","uploadbudget","farbudget").contains(m.id()))continue;
            String key="vesper.engine."+m.id();
            System.setProperty(key,"on");
            check(!Modules.state(m,java.util.Set.of("voxy","sodium")::contains).on());
            System.setProperty("vesper.engine","on");
            check(Modules.state(m,java.util.Set.of("voxy","sodium")::contains).on());
            System.setProperty("vesper.engine","off");
            System.clearProperty(key);
        }
        System.clearProperty("vesper.engine");
        System.clearProperty("vesper.adaptiveTerrain");
        System.clearProperty("vesper.engine.framepool");
        FrameClockCheck.run(plugin);
        FarBudgetCheck.run(plugin);
        UploadBudgetCheck.run(plugin);
        System.out.println("FrameClock, FramePool, FarBudget and UploadBudget checks passed");
    }

    static void run() {
        var p=new FramePool(60);
        p.rollover(0,MS);
        check(p.remaining(MS)==Long.MAX_VALUE);
        p.rollover(MS,21*MS);
        p.span(FrameClock.UPLOAD,21*MS,true);
        p.span(FrameClock.FAR,22*MS,true);
        p.span(FrameClock.FAR,22*MS+100,true);
        p.span(FrameClock.FAR,22*MS+200,false);
        p.span(FrameClock.FAR,22*MS+300,false);
        p.span(FrameClock.UPLOAD,22*MS+400,false);
        check(p.remaining(23*MS)==MS-400);
        p.rollover(21*MS,21*MS);
        check(p.remaining(23*MS)==MS-400);
        check(p.distant(50,23*MS)==50);
        // Packet work consumes terrain headroom without delaying any packet.
        p.span(FrameClock.TASK,23*MS,true);
        p.span(FrameClock.FAR,23*MS+100,true);
        p.span(FrameClock.FAR,23*MS+200,false);
        p.span(FrameClock.TASK,23*MS+300,false);
        check(p.remaining(23*MS+300)==MS-700);
        var far=new FarBudget(60);
        far.choose(50,21*MS,true,p);
        for(int i=0;i<4;i++) {
            long t=(40+19*i)*MS;
            p.rollover(t-19*MS,t);
            check(p.remaining(t)==2*MS);
            p.span(FrameClock.FAR,t,true);
            p.span(FrameClock.FAR,t+2*MS,false);
            check(far.choose(50,t+2*MS,true,p)==(i==3?50:4));
        }
        check(p.farCuts==3);
        long[] now={104*MS};
        var b=new UploadBudget(()->now[0]);
        var d=new UploadBudget.Drain();
        var q=new ConcurrentLinkedDeque<Integer>();
        for(int i=0;i<24;i++)q.add(i);
        Runnable drain=()->{ while(b.poll(d,q)!=null)now[0]++; };
        b.run(d,101*MS,drain,p);
        check(q.size()==16&&p.uploadStops==1);
        p.rollover(97*MS,111*MS);
        now[0]=111*MS;
        p.span(FrameClock.FAR,now[0],true);
        now[0]+=2*MS;
        p.span(FrameClock.FAR,now[0],false);
        b.run(d,111*MS,drain,p);
        check(q.size()==8&&b.sectionsAdmittedLate==8&&q.peek()==16);
        d.directResult();
        b.run(d,111*MS,drain,p);
        check(q.isEmpty()&&b.urgentDrains==1);
        p.rollover(111*MS,121*MS);
        p.span(FrameClock.FAR,121*MS,true);
        check(p.distant(50,124*MS)==50);
        p.rollover(121*MS,131*MS);
        check(p.remaining(131*MS)==Long.MAX_VALUE);
        for(int i=0;i<24;i++)q.add(i);
        b.run(d,131*MS,drain,null);
        check(q.size()==8&&b.admitted==40);
        b.run(d,141*MS,drain,null);
        check(q.isEmpty()&&b.admitted==48);
    }
}
