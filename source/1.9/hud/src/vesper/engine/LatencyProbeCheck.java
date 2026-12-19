package vesper.engine;

import com.google.gson.JsonObject;

final class LatencyProbeCheck {
    private static void check(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args){run();}
    static void run(){
        Module module=Modules.ALL.stream().filter(m->m.id().equals("latencyprobe")).findFirst().orElseThrow();
        check(!module.defaultOn()&&!Modules.state(module,id->false).on());
        LatencyProbe probe=new LatencyProbe();
        Modules.State on=new Modules.State(true,"requested");
        check(!probe.snapshot(new JsonObject(),on,false).on());
        for(int i=1;i<=100;i++){
            long delta=i*1_000_000L;
            probe.input.event(1);
            probe.input.render();
            probe.input.submit(1+delta);
            probe.packet(1,1+delta,1+2*delta);
        }
        JsonObject out=new JsonObject();
        check(probe.snapshot(out,on,false).on());
        check(!probe.snapshot(out,on,true).on());
        for(String key:new String[]{"inputToEligibleSubmit","nettyToMain","packetQueueWait"}){
            JsonObject hist=out.getAsJsonObject(key);
            check(hist.get("samples").getAsInt()==100);
            for(int p:new int[]{50,95,99})
                check(hist.get("p"+p+"Us").getAsInt()==p*(key.equals("nettyToMain")?2000:1000));
        }
        probe.input.render();
        probe.input.event(10);
        probe.input.submit(20);
        check(probe.input.delay.count==100);
        Object packet=new Object();
        PacketDelayProbe.arrive(packet);
        check(PacketDelayProbe.take(new Object())==0);
        check(PacketDelayProbe.take(packet)!=0&&PacketDelayProbe.take(packet)==0);
        PacketDelayProbe.end();
        try{
            PacketDelayProbe.dispatch(packet,null,a->{throw new IllegalStateException();});
            throw new AssertionError();
        }catch(IllegalStateException expected){}
        check(PacketDelayProbe.take(packet)==0);

        InputLatencyProbe ring=new InputLatencyProbe();
        for(int i=0;i<4097;i++)ring.event(1);
        ring.render();
        ring.submit(1_000_000_002L);
        check(ring.dropped==1&&ring.delay.count==4096&&ring.delay.overflow==4096);
        check(ring.delay.json().get("p99Us").getAsInt()==1_000_000);
        ring.event(2);
        ring.render();
        ring.submit(1_000_000_002L);
        check(ring.delay.count==4097&&ring.delay.overflow==4096);

        LatencyProbe.render();
        LatencyProbe.submit();
        long now=System.nanoTime();
        Thread worker=new Thread(()->LatencyProbe.apply(now,now));
        worker.start();
        try{worker.join();}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
        LatencyProbe.report(out,on);
        long before=out.getAsJsonObject("nettyToMain").get("samples").getAsLong();
        check(before==0);
        LatencyProbe.apply(now,now);
        check(LatencyProbe.report(out,on).on());
        check(out.getAsJsonObject("inputToEligibleSubmit").get("samples").getAsInt()==0);
    }
}
