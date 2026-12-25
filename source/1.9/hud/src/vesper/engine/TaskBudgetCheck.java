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
        // Overruns below switch the module off for this JVM: leave nothing behind for the other checks.
        try { budget(); } finally { ModuleGuard.resetForCheck(); }
        System.out.println("Vesper task budget verified.");
    }

    private static void budget() {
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
        // Waits are per packet, measured when vanilla polls each one: 2 waited 1 ms, 3 waited for 2
        // as well (2 ms), 4 for both (3 ms). Measuring at the frame start would have said 1 ms.
        check(b.framesBudgeted==2&&b.framesDeferred==1&&b.tasksDeferred==3);
        check(b.fullDrainsByCap==1&&b.maxDeferralNs==3*MS&&b.capOverruns==0&&!b.tripped);
        var states=Map.of("taskbudget",new Modules.State(true,"explicit on"));
        var json=EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget");
        check(json.get("tasksDeferred").getAsLong()==3&&json.get("maxDeferralMs").getAsDouble()==3);
        check(json.get("capOverruns").getAsLong()==0&&!json.get("deferralTripped").getAsBoolean());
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
        check(b.framesDeferred==2&&b.tasksDeferred==3&&b.maxDeferralNs==2*MS&&b.fullDrainsByCap==1);

        // One long frame must not skew the 2 ms median budget. Equality with the 400 us budget cuts.
        b=warm("1",2*MS);
        check(!test(b,true,false,true,26*MS,5));
        check(!test(b,false,false,true,26*MS+399_999,4));
        check(test(b,false,false,true,26*MS+400_000,3));
        // A hitch nobody could forecast (the client thread cannot run the suffix during it). Every
        // deferred packet's real wait is counted as vanilla polls it, and deferral ends for good.
        check(!ModuleGuard.failed("taskbudget"));
        check(EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget")
                .get("state").getAsString().equals("on"));
        check(!test(b,true,false,true,47*MS,3));
        check(b.maxDeferralNs==20_600_000&&b.capOverruns==1&&b.tripped&&b.failure==null);
        check(!test(b,false,false,true,48*MS,2));
        check(!test(b,false,false,true,49*MS,1));
        check(test(b,false,true,true,50*MS,0));
        check(b.fullDrainsByCap==1&&b.maxDeferralNs==22_600_000&&b.capOverruns==3);
        json=EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget");
        check(json.get("capOverruns").getAsLong()==3&&json.get("deferralTripped").getAsBoolean());
        // Deferral is over for the session: the report and the settings screen say off, with the first overrun as reason.
        String why="failed, off for this session: a deferred packet waited 20.6 ms, over the 20 ms limit";
        check(json.get("state").getAsString().equals("off")&&json.get("reason").getAsString().equals(why));
        check(Modules.session(Modules.module("taskbudget").orElseThrow(),states).equals("This session: off ("+why+")"));
        // The latch holds once the window is steady again, however long the session runs.
        for(long from:new long[]{51*MS,3_600_000*MS}) {
            idle(b,from,2*MS,10);
            long budgeted=b.framesBudgeted;
            check(!test(b,true,false,true,from+20*MS,3));
            check(!test(b,false,false,true,from+21*MS,2));
            check(!test(b,false,false,true,from+22*MS,1));
            check(test(b,false,true,true,from+23*MS,0));
            check(b.framesBudgeted==budgeted&&b.framesDeferred==1&&b.capOverruns==3);
        }

        // The suffix's own apply time counts: at 2 ms per entry seen in this drain, a 7-entry tail
        // would leave its last entry 2+2+6*2 = 16 ms behind (over the 15 ms plan); 5 entries fit.
        b=warm("1",2*MS);
        check(!test(b,true,false,true,20*MS,8));
        check(!test(b,false,false,true,22*MS,7));
        check(b.fullDrainsByCap==1&&b.framesDeferred==0);
        b=warm("1",2*MS);
        check(!test(b,true,false,true,20*MS,6));
        check(test(b,false,false,true,22*MS,5));
        check(b.framesDeferred==1&&b.tasksDeferred==5);

        // The forecast is the worst recent interval: one 15 ms hitch in the window blocks cuts
        // (the old median forecast of 2 ms would have budgeted this frame).
        b=warm("1",2*MS);
        idle(b,33*MS,2*MS,1);
        long budgeted=b.framesBudgeted;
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

        // Whole-loop simulation. The reference wait of each deferred packet is taken when the
        // simulated loop polls it (after the deferred entries ahead of it have been applied), not
        // at the next frame start. Steady jitter, including slow entries, must never break the cap.
        // With hitches, the counters must equal those true waits, an overrun may only follow an
        // injected hitch, and the first overrun ends deferral.
        for(long seed=1;seed<=4;seed++) {
            simulate(seed,20_000,0);
            simulate(seed,20_000,0.03);
        }
    }

    private static void simulate(long seed,int frames,double hitchChance) {
        Random r=new Random(seed);
        TaskBudget b=new TaskBudget("1");
        ArrayDeque<long[]> queue=new ArrayDeque<>(); // {deferredAt or -1, cut id}
        long[] clock={0};
        long t=0, maxWait=0, cuts=0, overrunCut=-1;
        boolean hitchSinceCut=false;
        int overruns=0;
        for(int f=0;f<frames;f++) {
            clock[0]=t;
            for(int i=r.nextInt(5);i>0;i--)queue.add(new long[]{-1,-1});
            boolean first=true;
            while(true) {
                boolean empty=queue.isEmpty();
                int size=queue.size();
                if(b.stop(first,empty,true,()->clock[0],()->size)) {
                    if(!empty) {
                        check(overruns==0); // the latch: no cut after an overrun
                        cuts++;
                        for(long[] p:queue) {
                            check(p[0]<0); // never deferred twice
                            p[0]=clock[0];
                            p[1]=cuts;
                        }
                        hitchSinceCut=false;
                    }
                    break;
                }
                first=false;
                long[] p=queue.poll();
                if(p[0]>=0) {
                    long wait=clock[0]-p[0]; // its apply starts right after this test
                    maxWait=Math.max(maxWait,wait);
                    if(wait>TaskBudget.MAX_WAIT) {
                        check(hitchSinceCut);
                        check(overrunCut<0||overrunCut==p[1]); // all overruns come from one suffix
                        overrunCut=p[1];
                        overruns++;
                    }
                }
                // Mostly 0.1-0.6 ms per entry, with an occasional 2-4 ms chunk.
                clock[0]+=r.nextInt(100)==0?2*MS+r.nextInt(2_000_000):100_000+r.nextInt(500_000);
            }
            boolean hitch=r.nextDouble()<hitchChance;
            hitchSinceCut|=hitch;
            long next=hitch?25*MS+r.nextInt(30_000_000):3*MS+r.nextInt(2_000_000);
            next=Math.max(next,clock[0]-t+200_000); // a frame cannot end before its own drain
            t+=next;
        }
        check(b.maxDeferralNs==maxWait&&b.capOverruns==overruns&&b.tripped==(overruns>0));
        if(hitchChance==0)check(b.framesDeferred>100&&overruns==0&&maxWait<TaskBudget.PLAN);
        else check(b.framesDeferred>0&&overruns>0);
    }
}
