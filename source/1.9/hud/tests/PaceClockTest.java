import vesper.render.pace.PaceClock;

/** Frame-cap cadence with a fake clock: steady deadlines, adaptive spin, reset after stalls. */
public class PaceClockTest{
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static long t=1_000_000_000L,oversleep=0,sleeps=0;
    public static void main(String[] a){
        var clock=new PaceClock(new PaceClock.Clock(){
            public long now(){return t;}
            public void sleep(long n){t+=n+oversleep;sleeps++;}
            public void spin(){t+=10_000;}
        });
        long period=1_000_000_000L/144;
        clock.waitFrame(144);                       // starts the cadence
        long start=t;
        for(int i=1;i<=100;i++){t+=2_000_000;long late=clock.waitFrame(144);check(late<20_000,"meets each slot within 20 us");}
        check(Math.abs((t-start)-100*period)<100*20_000,"100 frames take 100 periods: no drift");
        // The OS starts waking the thread 1.5 ms late: spin window grows so slots are still met.
        oversleep=1_500_000;
        for(int i=0;i<40;i++){t+=1_000_000;clock.waitFrame(144);}
        check(clock.spinNanos()>=2_000_000-1,"spin window adapts to late wake-ups (capped at 2 ms)");
        long late=0;for(int i=0;i<20;i++){t+=1_000_000;late=Math.max(late,clock.waitFrame(144));}
        check(late<1_000_000,"with the wider spin window slots are met despite 1.5 ms oversleep");
        // A 100 ms stall resets the cadence instead of rushing frames.
        oversleep=0;t+=100_000_000;long before=t;clock.waitFrame(144);
        check(t==before,"a stalled frame gets no extra wait");
        before=t;t+=1_000_000;clock.waitFrame(144);
        check(t-before>=period-20_000,"after a stall the cadence restarts from the late frame");
        // Frames slightly over the period (60 cap, 17 ms frames) must run at ~58 FPS, not 30.
        var c2=new PaceClock(new PaceClock.Clock(){public long now(){return t;}public void sleep(long n){t+=n;}public void spin(){t+=10_000;}});
        c2.waitFrame(60);long s=t;for(int i=0;i<60;i++){t+=17_000_000;c2.waitFrame(60);}
        check(t-s<60*17_000_000L+5_000_000,"frames over the cap get no added wait");
        check(!PaceClock.paces(0)&&!PaceClock.paces(-1)&&!PaceClock.paces(5000)&&PaceClock.paces(144),"only real caps are paced");
        System.out.println("Frame pacing clock verified.");
    }
}
