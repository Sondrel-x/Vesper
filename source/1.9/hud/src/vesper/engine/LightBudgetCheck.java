package vesper.engine;

import java.util.*;

/** No game or lighting mod required. Model the linked queue's poll to null, including new arrivals. */
final class LightBudgetCheck {
    private static final long MS=1_000_000L;
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    private static int drain(LightBudget b,Deque<Integer> queue,List<Integer> ran,long start) {
        long now=start;
        while(!queue.isEmpty()) {
            int n=queue.size();
            if(b.starting())b.begin(n,true,500,MS,0,now);
            else if(b.due(n,true,now)&&b.cut(n,true,now-start,now))return -1;
            ran.add(queue.remove());
            now+=MS;
        }
        return b.end(now);
    }

    static void run(EngineMixinPlugin plugin) {
        var module=Modules.ALL.stream().filter(m->m.id().equals("lightbudget")).findFirst().orElseThrow();
        String key="vesper.engine.lightbudget",mixin="vesper.engine.mixin.lightbudget.LightQueueMixin";
        for(String mode:List.of("auto","off","on")) {
            System.setProperty(key,mode);
            check(!Modules.state(module,id->false).on());
            var state=Modules.state(module,"scalablelux"::equals);
            check(plugin.applies(mixin,Map.of(module.id(),state))==mode.equals("on"));
        }
        System.setProperty("vesper.engine","off");
        check(!Modules.state(module,id->true).on());
        System.clearProperty("vesper.engine");

        Boolean[] column={true,false,true};
        check(LightBudget.distantColumn(column,3,-3,0)&&LightBudget.distantColumn(column,3,0,3));
        check(!LightBudget.distantColumn(column,3,2,-2)&&!LightBudget.distantColumn(column,4,10,0));
        column[1]=null;
        check(!LightBudget.distantColumn(column,3,0,9)&&!LightBudget.distantColumn(null,3,0,9));

        LightBudget b=new LightBudget("1");
        Deque<Integer> queue=new ArrayDeque<>(List.of(1,2,3,4));
        List<Integer> ran=new ArrayList<>();
        check(drain(b,queue,ran,0)==-1);
        check(ran.equals(List.of(1))&&queue.getFirst()==2);
        queue.add(5);
        check(drain(b,queue,ran,2*MS)==3);
        check(queue.isEmpty()&&ran.equals(List.of(1,2,3,4,5)));
        check(b.drains==2&&b.maxQueue==4&&b.drainsBudgeted==1&&b.fullDrainsByCap==1);
        check(b.drainsDeferred==1&&b.chunksDeferred==3&&b.maxDeferralNs==5*MS);
        var states=Map.of(module.id(),new Modules.State(true,"explicit on"));
        var json=EngineReport.json(states,null,b).getAsJsonObject("modules").getAsJsonObject(module.id());
        check(json.get("chunksDeferred").getAsLong()==3&&json.get("maxDeferralMs").getAsDouble()==5);
        b.failure="guard unavailable";
        check(EngineReport.json(states,null,b).getAsJsonObject("modules").getAsJsonObject(module.id())
                .get("state").getAsString().equals("off"));

        // 2 ms period minus 0.5 ms spent and 75% of a 1.6 ms render leaves 0.3 ms.
        b=new LightBudget("1");
        b.begin(5,true,500,1_600_000,500_000,0);
        check(!b.due(4,true,299_999)&&b.due(3,true,300_000));
        check(!b.cut(3,false,810_000,310_000)&&!b.due(2,true,MS));
        check(b.end(MS)==0&&b.fullDrainsByVeto==1);
        b.begin(4,true,500,MS,0,0);
        check(!b.due(3,false,MS)&&!b.due(2,true,2*MS)); // screen opened mid-drain
        check(b.end(3*MS)==0&&b.fullDrainsByVeto==2);
        b.begin(4,true,500,MS,0,0);
        check(b.due(3,true,MS)&&!b.cut(3,true,18*MS,18*MS)); // stall while checking
        check(b.end(19*MS)==0&&b.fullDrainsByCap==1);
        b.begin(33,true,500,MS,0,0);
        check(!b.due(1,true,MS)&&b.end(MS)==0&&b.fullDrainsByCap==2);
        b.begin(23,true,500,MS,0,0);
        check(!b.due(17,true,MS)&&b.due(16,true,2*MS)&&b.cut(16,true,2*MS,2*MS));
        b.reset(); // world replaced, no old redraws or deadlines
        b.begin(4,false,500,MS,0,3*MS);
        check(!b.due(3,true,4*MS)&&b.end(5*MS)==0);
        for(int fps:List.of(0,35,50)) {
            b.begin(3,true,fps,MS,0,0);
            check(!b.due(2,true,MS)&&b.end(2*MS)==0);
        }
        for(String bad:List.of("NaN","-1","Infinity","bad","0"))check(new LightBudget(bad).ceiling==MS);
        check(new LightBudget("100").ceiling==8*MS&&new LightBudget("0.01").ceiling==50_000);
        b=new LightBudget("0.25");
        b.begin(3,true,100,4*MS,0,0);
        check(!b.due(2,true,249_999)&&b.due(1,true,250_000)&&b.cut(1,true,250_000,250_000));
        b.begin(2,true,100,4*MS,0,40*MS);
        check(!b.due(1,true,41*MS)&&b.end(42*MS)==1&&b.maxDeferralNs==41_750_000);

        // Continuous arrivals crossing both size thresholds. Check every element and every cut.
        b=new LightBudget("1");
        int next=6;
        boolean deferred=false;
        for(int i=0;i<120;i++) {
            for(int n=i%40;n>0;n--)queue.add(next++);
            if(queue.isEmpty())continue;
            boolean cut=drain(b,queue,ran,i*100*MS)==-1;
            check(!(cut&&deferred)&&queue.size()<=LightBudget.MAX_TAIL);
            deferred=cut;
        }
        check(queue.isEmpty()&&ran.size()==next-1);
        for(int i=0;i<ran.size();i++)check(ran.get(i)==i+1);
        System.out.println("Vesper light budget verified.");
    }
}
