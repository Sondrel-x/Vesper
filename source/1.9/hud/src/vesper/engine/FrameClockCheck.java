package vesper.engine;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;

/** Deterministic clock. No game, Sodium, ScalableLux or Voxy required. */
final class FrameClockCheck {
    private static final long MS=1_000_000L;
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }

    private static JsonObject entry(Map<String,Modules.State> states) {
        return EngineReport.json(states,null,null,null).getAsJsonObject("modules").getAsJsonObject("frameclock");
    }

    static void run(EngineMixinPlugin plugin) {
        FramePoolCheck.run();
        var module=Modules.ALL.stream().filter(m->m.id().equals("frameclock")).findFirst().orElseThrow();
        String key="vesper.engine.frameclock";
        List<String> mixins=List.of("FrameMixin","PacketApplyMixin","LightDrainMixin","NodeSyncMixin","UploadMixin");

        // Default-off rules: only an explicit "on" engages it, the master switch wins, no mod provides it.
        // "auto" goes through AutoRules, whose frameclock row is off: it only measures.
        check(!module.defaultOn()&&module.providedBy().isEmpty());
        System.clearProperty("vesper.engine");
        System.clearProperty(key);
        var auto=Modules.state(module,"sodium"::equals);
        check(!auto.on()&&auto.reason().startsWith("auto frameclock"));
        for(String mode:List.of("off","auto","on")) {
            System.setProperty(key,mode);
            var state=Modules.state(module,id->!id.equals("vulkanmod")); // every mod except a second renderer
            check(state.on()==mode.equals("on"));
            for(String mixin:mixins)
                check(plugin.applies("vesper.engine.mixin.frameclock."+mixin,Map.of(module.id(),state))==mode.equals("on"));
        }
        System.setProperty("vesper.engine","off");
        check(!Modules.state(module,id->true).on());
        System.clearProperty("vesper.engine");
        System.setProperty(key,"on");
        var on=Modules.state(module,id->false);
        check(on.equals(new Modules.State(true,"explicit on")));
        var states=Map.of(module.id(),on);
        var previous=FrameClock.counters();
        try {
            // Hooks never applied: nothing installed, or installed but no frame boundary ever fired.
            FrameClock.activate(null);
            check(entry(states).get("state").getAsString().equals("off"));
            Thread render=Thread.currentThread(), other=new Thread(()->{});
            var c=new FrameClock(render);
            FrameClock.activate(c);
            c.begin(FrameClock.TASK,0,render);
            c.end(FrameClock.TASK,MS,render);
            var e=entry(states);
            check(e.get("state").getAsString().equals("off")&&e.get("reason").getAsString().equals("awaiting frame hook"));
            check(e.get("frames").getAsLong()==0);
            check(EngineReport.json(Map.of(module.id(),new Modules.State(false,"default"))).getAsJsonObject("modules")
                    .getAsJsonObject("frameclock").get("reason").getAsString().equals("default"));

            // Counters: 100 frames of 10 ms. Packets 1 ms on every frame, a 3 ms light drain on every tenth frame,
            // Voxy 2 ms on frame 50 only, uploads never. Off-thread work and pre-first-frame work are ignored.
            c=new FrameClock(render);
            FrameClock.activate(c);
            c.begin(FrameClock.TASK,0,render);
            c.end(FrameClock.TASK,5*MS,render); // Before the first frame boundary: discarded.
            c.begin(FrameClock.TASK,0,other);
            c.poll(FrameClock.LIGHT,false,0,other);
            long t=10*MS;
            for(int f=0;f<100;f++,t+=10*MS) {
                c.frameStart(t,render);
                c.begin(FrameClock.TASK,t+MS,render);
                c.end(FrameClock.TASK,t+2*MS,render);
                c.end(FrameClock.TASK,t+3*MS,render); // An unmatched end adds nothing.
                c.poll(FrameClock.LIGHT,true,t+3*MS,render); // Idle check: not a drain.
                if(f%10==0) {
                    c.poll(FrameClock.LIGHT,false,t+4*MS,render);
                    c.poll(FrameClock.LIGHT,false,t+5*MS,render);
                    c.poll(FrameClock.LIGHT,true,t+7*MS,render);
                }
                if(f==50) {
                    c.begin(FrameClock.FAR,t+7*MS,render);
                    c.end(FrameClock.FAR,t+9*MS,render);
                }
                if(f==60)c.begin(FrameClock.UPLOAD,t+8*MS,render); // Unwound by an exception: dropped at the boundary.
                c.workEnd(t+9*MS,render);
            }
            c.frameStart(t,render); // Closes frame 99.
            check(c.frames.count()==100&&c.work.count()==100);
            check(c.observed());
            var task=c.consumers[FrameClock.TASK];
            check(c.calls[FrameClock.TASK]==101&&task.count()==100&&task.active()==100&&task.total()==100*MS);
            check(task.quantile(0.99,false)>=MS&&task.quantile(0.99,false)<=MS*9/8);
            check(task.max()==MS);
            var light=c.consumers[FrameClock.LIGHT];
            check(c.calls[FrameClock.LIGHT]==10&&light.active()==10&&light.total()==30*MS&&light.max()==3*MS);
            check(light.quantile(0.50,false)==0&&light.quantile(0.99,false)==3*MS&&light.quantile(0.99,true)==3*MS);
            var far=c.consumers[FrameClock.FAR];
            check(c.calls[FrameClock.FAR]==1&&far.active()==1&&far.total()==2*MS&&far.quantile(0.99,false)==0
                    &&far.quantile(0.999,false)==2*MS);
            var upload=c.consumers[FrameClock.UPLOAD];
            check(c.calls[FrameClock.UPLOAD]==1&&upload.active()==0&&upload.total()==0);
            check(c.sum.max()==6*MS&&c.sum.total()==132*MS);
            check(c.frames.max()==10*MS&&c.frames.quantile(0.5,false)>=10*MS&&c.work.max()==9*MS);
            check(c.offThreadCalls.sum()==2);

            e=entry(states);
            check(e.get("state").getAsString().equals("on")&&e.get("reason").getAsString().equals("explicit on"));
            check(e.get("frames").getAsLong()==100&&e.get("offThreadCalls").getAsLong()==2);
            var per=e.getAsJsonObject("consumers");
            for(String name:FrameClock.NAMES)check(per.has(name));
            check(per.getAsJsonObject("taskbudget").get("calls").getAsLong()==101);
            check(per.getAsJsonObject("lightbudget").get("activeFrames").getAsLong()==10);
            check(per.getAsJsonObject("lightbudget").get("p99Active").getAsDouble()==3.0);
            check(per.getAsJsonObject("farbudget").get("total").getAsDouble()==2.0);
            check(e.getAsJsonObject("budgetedSumMs").get("max").getAsDouble()==6.0);

            check(e.get("uploadHookSeen").getAsBoolean()&&!e.has("failure"));

            // A fault freezes it: still installed, the report says why, and the pre-fault snapshot survives.
            // Driven only through the public mixin entry points and the real report path; no re-activation.
            FrameClock.begin(99); // Out-of-range consumer from a mixin would throw: fail open.
            check(FrameClock.counters()==c&&c.failure!=null&&c.failure.startsWith("frame clock fault"));
            String first=c.failure;
            FrameClock.frameStart(); // This thread is the owner: a healthy clock would close a frame here.
            FrameClock.begin(FrameClock.TASK);
            FrameClock.end(FrameClock.TASK);
            FrameClock.poll(FrameClock.LIGHT,false);
            FrameClock.workEnd();
            FrameClock.begin(-1); // Would fault again if it ran; a frozen clock never reaches it, so the first reason stays.
            check(c.frames.count()==100&&c.work.count()==100&&c.calls[FrameClock.TASK]==101&&c.calls[FrameClock.LIGHT]==10);
            check(c.failure.equals(first));
            e=entry(states);
            check(e.get("state").getAsString().equals("off")&&e.get("reason").getAsString().equals(first));
            check(e.get("failure").getAsString().equals(first));
            check(e.get("frames").getAsLong()==100&&e.get("offThreadCalls").getAsLong()==2);
            per=e.getAsJsonObject("consumers");
            check(per.getAsJsonObject("taskbudget").get("calls").getAsLong()==101);
            check(per.getAsJsonObject("lightbudget").get("p99Active").getAsDouble()==3.0);
            check(e.getAsJsonObject("budgetedSumMs").get("max").getAsDouble()==6.0);

            // A clock that never reached the Sodium upload hook says so rather than reporting free uploads.
            c=new FrameClock(render);
            FrameClock.activate(c);
            c.frameStart(10*MS,render);
            c.frameStart(20*MS,render);
            e=entry(states);
            check(e.get("state").getAsString().equals("on")&&!e.get("uploadHookSeen").getAsBoolean());
            check(e.getAsJsonObject("consumers").getAsJsonObject("upload").get("calls").getAsLong()==0);

            // Histogram bounds: every bucket's upper bound is monotone and covers its own values.
            for(long v:new long[]{0,1,1023,1024,1151,1152,2047,2048,MS,999*MS,1L<<40,Long.MAX_VALUE}) {
                int i=FrameClock.Histogram.index(v);
                check(i>=0&&i<FrameClock.Histogram.SIZE);
                if(v<(1L<<41))check(FrameClock.Histogram.upper(i)>=v&&(i==0||FrameClock.Histogram.upper(i-1)<v));
            }
            for(int i=1;i<FrameClock.Histogram.SIZE;i++)check(FrameClock.Histogram.upper(i)>FrameClock.Histogram.upper(i-1));
        } finally {
            FrameClock.activate(previous);
            System.clearProperty(key);
        }
    }
}
