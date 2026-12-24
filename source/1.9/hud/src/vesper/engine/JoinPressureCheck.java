package vesper.engine;

import java.util.concurrent.ConcurrentLinkedDeque;

final class JoinPressureCheck {
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    public static void main(String[] args) {
        run();
        System.out.println("JoinPressureCheck passed");
    }

    static void run() {
        var previous=FrameClock.counters();
        var clock=new FrameClock(Thread.currentThread());
        FrameClock.activate(clock);
        try {
            var budget=new UploadBudget(()->1L,60);
            var drain=new UploadBudget.Drain();
            var queue=new ConcurrentLinkedDeque<Integer>();
            int[] head={0};
            Runnable collect=()->{
                Object item;
                while((item=budget.poll(drain,queue))!=null)check(item.equals(head[0]++));
            };
            long stamp=1;
            int tail=0;
            int[] intervals={10,10,10,25,25,25,10,10,10,25,25,300,25,25};
            int[] limits=   {16,16,16,16, 8, 8, 8, 8,16,16, 8, 16,16, 8};
            for(int i=0;i<intervals.length;i++) {
                stamp+=intervals[i]*1_000_000L;
                clock.frameStart(stamp,Thread.currentThread());
                while(queue.size()<48)queue.add(tail++);
                budget.run(drain,stamp,collect,null);
                budget.run(drain,stamp,collect,null);
                check(queue.size()==48-limits[i]);
            }
            check(budget.pressureStops>0);
            drain.blocking(1);
            budget.run(drain,stamp,collect,null);
            check(queue.isEmpty());
            queue.add(tail++);
            drain.directResult();
            budget.run(drain,stamp,collect,null);
            check(queue.isEmpty()&&budget.urgentDrains==2);

            var policy=new JoinPressure(60);
            check(policy.limit(1,1,32)==16);
            check(policy.limit(25000001,2,32)==16);
            check(policy.limit(50000001,3,32)==8);
            check(policy.limit(75000001,5,32)==16); // missed frame
            check(policy.limit(100000001,6,32)==16);
            check(policy.limit(125000001,7,0)==16); // idle
        } finally {
            FrameClock.activate(previous);
        }
    }
}
