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
        TaskBudget b=warm("1",2*MS);
        Deque<Integer> queue=new ArrayDeque<>(List.of(1,2,3,4));
        List<Integer> ran=new ArrayList<>();
        frame(b,queue,ran,20*MS);
        check(ran.equals(List.of(1))&&queue.getFirst()==2);
        queue.add(5);
        frame(b,queue,ran,22*MS);
        check(ran.equals(List.of(1,2))&&queue.getFirst()==3);
        frame(b,queue,ran,24*MS);
        check(queue.isEmpty()&&ran.equals(List.of(1,2,3,4,5)));
        check(b.framesBudgeted==2&&b.framesDeferred==2&&b.tasksDeferred==4);
        check(b.fullDrainsByCap==1&&b.maxDeferralNs==3*MS);
        var states=Map.of("taskbudget",new Modules.State(true,"explicit on"));
        var json=EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget");
        check(json.get("tasksDeferred").getAsLong()==4&&json.get("maxDeferralMs").getAsDouble()==3);
        b.failure="hook missing";
        check(EngineReport.json(states,b).getAsJsonObject("modules").getAsJsonObject("taskbudget")
                .get("state").getAsString().equals("off"));

        // A new suffix after the first has run still shares the frame cap, but not its age.
        b=warm("1",2*MS);
        queue.addAll(List.of(6,7));
        frame(b,queue,ran,20*MS);
        queue.add(8);
        frame(b,queue,ran,22*MS);
        frame(b,queue,ran,24*MS);
        check(b.tasksDeferred==2&&b.maxDeferralNs==MS&&b.fullDrainsByCap==1);

        // One long frame must not skew the 2 ms median. Equality with the 400 us budget cuts.
        b=warm("1",2*MS);
        check(!test(b,true,false,true,26*MS,5));
        check(!test(b,false,false,true,26*MS+399_999,4));
        check(test(b,false,false,true,26*MS+400_000,3));
        // A stall forces the next drain even when there has only been one cut.
        check(!test(b,true,false,true,47*MS,3));
        check(!test(b,false,false,true,48*MS,2));
        check(b.fullDrainsByCap==1&&b.maxDeferralNs==20_600_000);

        b=warm("0.25",10*MS);
        check(!test(b,true,false,true,100*MS,2));
        check(test(b,false,false,true,100*MS+250_000,1));
        check(!test(b,true,false,true,110*MS,2));
        check(!test(b,false,false,true,111*MS,1)); // next interval would cross 20 ms
        check(b.fullDrainsByCap==1);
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
        System.out.println("Vesper task budget verified.");
    }
}
