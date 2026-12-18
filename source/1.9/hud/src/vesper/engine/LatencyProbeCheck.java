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
    }
}
