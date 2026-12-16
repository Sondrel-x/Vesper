import vesper.render.ThrottlePolicy;

// F3 throttle: cheap entries stay live every frame, expensive ones refresh on the interval.
class ThrottlePolicyTest{
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    public static void main(String[] a){
        long ms=1_000_000L;
        var p=new ThrottlePolicy<String>(250*ms,40_000);
        String coords="coords",chunks="chunks";
        long t=0;
        // Warm-up: everything live and timed.
        for(int i=0;i<ThrottlePolicy.WARMUP;i++){
            p.beginFrame(t);t+=ms;
            check(p.live(coords,i>0)&&p.live(chunks,i>0),"warm-up frames gather live");
            p.timed(coords,5_000);p.timed(chunks,400_000);
        }
        p.beginFrame(t);t+=ms; // 3 ms after the first refresh: not a refresh frame
        check(!p.refreshing(),"between refreshes");
        check(p.live(coords,true),"cheap entry (coordinates) stays live");
        check(!p.live(chunks,true),"expensive entry replays");
        check(p.live(chunks,false),"no cached lines yet: must gather");
        check(p.throttled()==1&&p.known()==2,"one throttled of two");
        p.beginFrame(260*ms);
        check(p.refreshing()&&p.live(chunks,true),"refresh after the interval");
        // An expensive entry that becomes cheap goes back to live.
        for(int i=0;i<12;i++)p.timed(chunks,1_000);
        p.beginFrame(261*ms);
        check(p.live(chunks,true),"became cheap: live again");
        p.invalidate();p.beginFrame(262*ms);
        check(p.refreshing(),"invalidate forces a refresh");
        check(ThrottlePolicy.millis(null,250)==250&&ThrottlePolicy.millis("off",250)==-1&&ThrottlePolicy.millis("100",250)==100,"switch parsing");
        check(ThrottlePolicy.millis("0",250)==-1&&ThrottlePolicy.millis("99999",250)==5000&&ThrottlePolicy.millis("junk",250)==250,"switch bounds");
        System.out.println("F3 throttle policy verified.");
    }
}
