package vesper.engine;

import java.util.*;

/** Exercise the actual loop predicate with a fake clock and a single FIFO consumer. */
final class TaskBudgetCheck {
    private static final long MS=1_000_000L;
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    private static boolean test(TaskBudget b,boolean first,boolean empty,boolean playing,long now,int tail) {
        return b.stop(first,empty,playing,()->now,()->tail);
    }

    private static TaskBudget warm(String ms,long interval) {
        TaskBudget b=new TaskBudget(ms);
        for(int i=0;i<10;i++)check(test(b,true,true,true,i*interval,0));
        return b;
    }

    private static void idle(TaskBudget b,long from,long interval,int frames) {
        for(int i=0;i<frames;i++)check(test(b,true,true,true,from+i*interval,0));
    }

    private static void frame(TaskBudget b,Deque<Integer> queue,List<Integer> ran,long start) {
        boolean first=true;
        long now=start;
        while(!test(b,first,queue.isEmpty(),true,now,queue.size())) {
            ran.add(queue.remove());
            first=false;
            now+=MS;
        }
    }

    static void run() {
        // A cut defers the suffix once. The next frame runs all of it, even when its own budget
        // runs out while the old suffix is still queued (the 42.5 ms bug re-deferred it).
        TaskBudget b=warm("1",2*MS);
        Deque<Integer> queue=new ArrayDeque<>(List.of(1,2,3,4));
        List<Integer> ran=new ArrayList<>();
        frame(b,queue,ran,20*MS);
        check(ran.equals(List.of(1))&&queue.getFirst()==2);
        queue.add(5);
        frame(b,queue,ran,22*MS);
        check(queue.isEmpty()&&ran.equals(List.of(1,2,3,4,5)));
        check(b.framesBudgeted==2&&b.framesDeferred==1&&b.tasksDeferred==3);
        check(b.fullDrainsByCap==1&&b.maxDeferralNs==MS&&b.capOverruns==0);
        var states=Map.of("taskbudget",new Modules.State(true,"explicit on"));
        var json=EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget");
        check(json.get("tasksDeferred").getAsLong()==3&&json.get("maxDeferralMs").getAsDouble()==1);
        b.failure="hook missing";
        check(EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget")
                .get("state").getAsString().equals("off"));

        // Once the old suffix has run, new entries may be cut. Their age starts at their own cut.
        b=warm("1",2*MS);
        ran=new ArrayList<>();
        queue=new ArrayDeque<>(List.of(6,7));
        frame(b,queue,ran,20*MS);
        check(ran.equals(List.of(6)));
        queue.addAll(List.of(8,9));
        frame(b,queue,ran,22*MS);
        check(ran.equals(List.of(6,7))&&queue.size()==2);
        frame(b,queue,ran,24*MS); // MAX_SKIPS: the third frame in a row drains in full.
        check(ran.equals(List.of(6,7,8,9))&&queue.isEmpty());
        check(b.framesDeferred==2&&b.tasksDeferred==3&&b.maxDeferralNs==MS&&b.fullDrainsByCap==1);

        // One long frame must not skew the 2 ms median budget. Equality with the 400 us budget cuts.
        b=warm("1",2*MS);
        check(!test(b,true,false,true,26*MS,5));
        check(!test(b,false,false,true,26*MS+399_999,4));
        check(test(b,false,false,true,26*MS+400_000,3));
        // A hitch nobody could forecast: the overrun is counted at per-packet precision and the
        // deferred entries drain at once.
        check(!test(b,true,false,true,47*MS,3));
        check(!test(b,false,false,true,48*MS,2));
        check(b.fullDrainsByCap==1&&b.maxDeferralNs==20_600_000&&b.capOverruns==1);
        check(test(b,false,true,true,49*MS,0));
        // An overrun suspends deferral for COOLDOWN, even once the window is steady again.
        idle(b,50*MS,2*MS,10);
        long budgeted=b.framesBudgeted;
        check(!test(b,true,false,true,70*MS,3));
        check(!test(b,false,false,true,71*MS,2));
        check(test(b,false,true,true,72*MS,0));
        check(b.framesBudgeted==budgeted&&b.framesDeferred==1);
        long after=47*MS+TaskBudget.COOLDOWN;
        idle(b,after,2*MS,10);
        check(!test(b,true,false,true,after+20*MS,3));
        check(test(b,false,false,true,after+21*MS,2));
        check(b.framesDeferred==2&&b.capOverruns==1);

        // The forecast is the worst recent interval: one 15 ms hitch in the window blocks cuts
        // (the old median forecast of 2 ms would have budgeted this frame).
        b=warm("1",2*MS);
        idle(b,33*MS,2*MS,1);
        budgeted=b.framesBudgeted;
        check(!test(b,true,false,true,35*MS,3));
        check(!test(b,false,false,true,36*MS,2));
        check(b.framesBudgeted==budgeted&&b.framesDeferred==0);

        // Steady 14 ms frames: elapsed + forecast reaches the 15 ms plan, so no cut.
        b=warm("1",14*MS);
        check(!test(b,true,false,true,140*MS,2));
        check(!test(b,false,false,true,141*MS,1));
        check(b.framesBudgeted==1&&b.framesDeferred==0&&b.fullDrainsByCap==1);
        // Steady 16 ms frames are past the plan before the drain starts.
        b=warm("1",16*MS);
        check(!test(b,true,false,true,160*MS,2));
        check(b.framesBudgeted==0);

        b=warm("0.25",10*MS);
        check(!test(b,true,false,true,100*MS,2));
        check(test(b,false,false,true,100*MS+250_000,1));
        check(!test(b,true,false,true,110*MS,2));
        check(test(b,false,false,true,111*MS,1)); // old suffix ran: a fresh one may be cut
        check(!test(b,true,false,true,120*MS,1)); // MAX_SKIPS
        check(test(b,false,true,true,121*MS,0));
        check(b.fullDrainsByCap==1&&b.framesDeferred==2&&b.maxDeferralNs==9_750_000);
        for(String bad:List.of("NaN","-1","Infinity","bad","0"))check(new TaskBudget(bad).ceiling==MS);
        check(new TaskBudget("100").ceiling==8*MS&&new TaskBudget("0.01").ceiling==50_000);

        // A veto is sticky until empty. No retry after a critical entry or a screen change.
        b=warm("1",2*MS);
        check(!test(b,true,false,true,20*MS,3));
        check(!test(b,false,false,true,21*MS,0));
        check(!test(b,false,false,true,22*MS,1));
        check(test(b,false,true,true,23*MS,0));
        check(!test(b,true,false,true,24*MS,3));
        check(!test(b,false,false,false,25*MS,2));
        check(!test(b,false,false,true,26*MS,1));
        check(test(b,false,true,true,27*MS,0));
        check(!test(b,true,false,false,28*MS,2));
        check(!test(b,false,false,false,29*MS,1));
        check(b.framesDeferred==0&&b.fullDrainsByVeto==1);

        // A stall inside the tail inspection must also veto deferral.
        b=warm("1",2*MS);
        check(!test(b,true,false,true,20*MS,2));
        long[] clock={21*MS};
        check(!b.stop(false,false,true,()->clock[0],()->{clock[0]+=20*MS;return 1;}));
        check(b.fullDrainsByCap==1&&b.framesDeferred==0);

        // Whole-loop simulation, per packet. Steady jitter must never break the cap; with hitches,
        // maxDeferralNs and capOverruns must equal the true per-packet waits.
        for(long seed=1;seed<=4;seed++) {
            simulate(seed,20_000,0);
            simulate(seed,20_000,0.03);
        }
        System.out.println("Vesper task budget verified.");
    }

    private static void simulate(long seed,int frames,double hitchChance) {
        Random r=new Random(seed);
        TaskBudget b=new TaskBudget("1");
        ArrayDeque<long[]> queue=new ArrayDeque<>(); // {deferredAt or -1}
        long[] clock={0};
        long[] recent=new long[9];
        int seen=0;
        long t=0, prev=0, cutAt=-1, cutWorst=0, maxWait=0, lastOverrun=Long.MIN_VALUE/2;
        int overruns=0;
        for(int f=0;f<frames;f++) {
            if(f>0)recent[seen++%recent.length]=t-prev;
            if(cutAt>=0) {
                long wait=t-cutAt;
                maxWait=Math.max(maxWait,wait);
                // The only way past the cap: the frame after the cut ran >5 ms over the worst
                // interval of the window (the quarter of headroom below the cap).
                check(wait<=TaskBudget.MAX_WAIT||t-prev>cutWorst+5*MS);
                if(wait>TaskBudget.MAX_WAIT) {
                    overruns++;
                    lastOverrun=t;
                }
                cutAt=-1;
            }
            clock[0]=t;
            for(int i=r.nextInt(5);i>0;i--)queue.add(new long[]{-1});
            boolean first=true;
            while(true) {
                boolean empty=queue.isEmpty();
                int size=queue.size();
                if(b.stop(first,empty,true,()->clock[0],()->size)) {
                    if(!empty) {
                        for(long[] p:queue) {
                            check(p[0]<0); // never deferred twice
                            p[0]=clock[0];
                        }
                        check(clock[0]-lastOverrun>=TaskBudget.COOLDOWN);
                        cutAt=clock[0];
                        long worst=0;
                        for(int i=0;i<Math.min(seen,recent.length);i++)worst=Math.max(worst,recent[i]);
                        cutWorst=worst;
                    }
                    break;
                }
                first=false;
                queue.poll();
                clock[0]+=100_000+r.nextInt(500_000);
            }
            long next=r.nextDouble()<hitchChance?25*MS+r.nextInt(30_000_000):3*MS+r.nextInt(2_000_000);
            next=Math.max(next,clock[0]-t+200_000); // a frame cannot end before its own drain
            prev=t;
            t+=next;
        }
        check(b.framesDeferred>100); // not vacuous
        check(b.maxDeferralNs==maxWait&&b.capOverruns==overruns);
        if(hitchChance==0)check(overruns==0&&maxWait<TaskBudget.PLAN);
        else check(overruns>0);
    }
}
