package vesper.engine;

import java.util.Locale;

/** Upper bounds on automatic settings. Logical processors do not identify P/E cores or allow pinning. */
record ThreadPlan(int processors, Module.Tier tier, int sodium, int light, int c2me, int voxy) {
    static ThreadPlan choose(int processors,String renderer) {
        int n=Math.max(1,processors);
        // The two startup pools can precede device creation. Keep their caps CPU-only.
        // A single ScalableLux worker disables scaling, so never force a transition to one.
        int light=Math.clamp(n/6,2,4);
        int c2me=Math.clamp(n/4,1,6);
        Module.Tier tier=n<=6 ? Module.Tier.LOW :
                n<12||shared(renderer) ? Module.Tier.MID : Module.Tier.HIGH;
        // Shared memory: leave bandwidth for rendering. On a discrete GPU leave CPU
        // time for submissions and the integrated server while retaining more builders.
        int builders=switch(tier) {
            case LOW -> Math.max(1,n/4);
            case MID -> Math.min(4,n/4);
            case HIGH -> Math.min(8,(n-2)/2);
        };
        // Voxy normally counts borrowed Sodium builders toward this service target.
        return new ThreadPlan(n,tier,builders,light,c2me,builders+1);
    }

    private static boolean shared(String renderer) {
        String r=renderer.toLowerCase(Locale.ROOT).replace("(r)","").replace("(tm)","").trim();
        return r.startsWith("intel")&&(r.contains("uhd")||r.contains("iris")||r.contains("hd graphics")
                ||r.contains("arc graphics")||r.matches(".*arc [0-9]+v graphics.*"))
                ||r.contains("radeon graphics")||r.matches(".*radeon [0-9]+m graphics.*")
                ||r.startsWith("apple m");
    }

    int ceiling(String pool) {
        return switch(pool) {
            case "sodium" -> sodium;
            case "scalablelux" -> light;
            case "c2me" -> c2me;
            case "voxyService" -> voxy;
            default -> throw new IllegalArgumentException(pool);
        };
    }
}
