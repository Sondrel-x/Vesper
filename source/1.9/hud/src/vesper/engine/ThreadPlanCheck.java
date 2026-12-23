package vesper.engine;

import com.google.gson.JsonObject;
import java.util.*;

public final class ThreadPlanCheck {
    private static void check(boolean ok){
        if(!ok)throw new AssertionError();
    }

    public static void main(String[] args){
        check(ThreadPlan.capacity(12,6,0)==6);
        check(ThreadPlan.capacity(22,16,10)==11);
        check(ThreadPlan.capacity(8,16,10)==4);
        var pools=Set.of("sodium","c2me-base","voxy");
        for(int cores=1;cores<=64;cores++){
            var plan=new ThreadPlan(cores,pools);
            check(plan.caps.values().stream().allMatch(n->n>=1));
            check(plan.caps.values().stream().mapToInt(i->i).sum()==Math.max(cores>=6?6:3,cores-3));
        }
        var six=new ThreadPlan(6,pools);
        for(String pool:pools){
            check(six.apply(pool,12)==2);
            check(six.apply(pool,1)==1);
        }
        var plan=new ThreadPlan(11,pools);
        var json=new JsonObject();
        check(!plan.write(json));
        check(plan.apply("unknown",9)==9);
        check(plan.apply("sodium",9)==3);
        check(plan.apply("c2me-base",1)==1);
        check(plan.apply("voxy",0)==0&&!plan.write(json));
        check(plan.apply("voxy",8)==2&&plan.write(json));
        check(json.getAsJsonObject("appliedThreads").get("c2me-base").getAsInt()==1);
        check(!ThreadPlan.start(id->"unsupported"));
        System.out.println("ThreadPlan checks passed");
    }
}
