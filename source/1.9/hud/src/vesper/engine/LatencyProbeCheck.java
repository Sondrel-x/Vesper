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
        ping();
        selection();
        targets();
    }

    /** The report separates the server's figure from the time this game held the reply. */
    private static void ping(){
        long ms=1_000_000L;
        PingProbe slowNetwork=new PingProbe();
        JsonObject none=report(slowNetwork);
        check(none.getAsJsonObject("keepAlive").get("status").getAsString().equals("no keepalive observed"));
        check(!none.getAsJsonObject("tabLatency").has("lastMs"));
        // Far server: 300 ms in the list, every reply at once.
        for(int i=0;i<20;i++){
            slowNetwork.received(777_000_111L+i,i*15_000*ms);
            slowNetwork.replied(777_000_111L+i,i*15_000*ms+ms/10);
        }
        for(int listed:new int[]{0,280,310,300})slowNetwork.listed(listed);
        JsonObject far=report(slowNetwork), keep=far.getAsJsonObject("keepAlive"), tab=far.getAsJsonObject("tabLatency");
        check(keep.get("status").getAsString().equals("sampled")&&keep.get("received").getAsInt()==20&&keep.get("replied").getAsInt()==20);
        check(keep.getAsJsonObject("heldBeforeReply").get("p99Us").getAsInt()==100&&keep.get("postponedByWindowEvents").getAsInt()==0);
        check(tab.get("updates").getAsInt()==4&&tab.get("lastMs").getAsInt()==300&&tab.get("minMs").getAsInt()==0&&tab.get("maxMs").getAsInt()==310);
        check(!far.toString().contains("777000"));

        // Held here: the window blocked, the reply went out 300 ms later.
        PingProbe slowGame=new PingProbe();
        slowGame.received(5,0);
        slowGame.postponed(4);
        slowGame.postponed(5);
        slowGame.replied(4,ms);
        check(slowGame.replied==0&&slowGame.postponed==1);
        check(report(slowGame).getAsJsonObject("keepAlive").get("status").getAsString().equals("no reply observed"));
        slowGame.replied(5,300*ms);
        slowGame.replied(5,900*ms);
        check(slowGame.replied==1&&slowGame.held.count==1&&slowGame.held.json().get("p50Us").getAsInt()==300_000);
        // Connection lost before the reply: counted, and the next one is timed from its own arrival.
        slowGame.received(6,1000*ms);
        slowGame.received(7,2000*ms);
        slowGame.replied(6,2001*ms);
        slowGame.replied(7,2002*ms);
        check(slowGame.unanswered==1&&slowGame.replied==2&&slowGame.held.json().get("p50Us").getAsInt()==2000);

        // The entry points the hooks use, in a report of the live probe.
        LatencyProbe.keepAlive(9);
        LatencyProbe.postponed(9);
        LatencyProbe.replied(9);
        LatencyProbe.listed(42);
        JsonObject live=new JsonObject();
        LatencyProbe.report(live,new Modules.State(true,"requested"));
        check(live.getAsJsonObject("keepAlive").get("replied").getAsInt()==1&&live.getAsJsonObject("keepAlive").get("postponedByWindowEvents").getAsInt()==1);
        check(live.getAsJsonObject("tabLatency").get("lastMs").getAsInt()==42);
    }
    private static JsonObject report(PingProbe probe){
        JsonObject out=new JsonObject();
        probe.report(out);
        return out;
    }

    /** Both parts that touch packets are off in both setups; the hooks are listed, and used only when someone asks for them. */
    private static void selection(){
        Module probe=Modules.module("latencyprobe").orElseThrow();
        for(String setup:new String[]{"sodium","vulkanmod"})for(String id:new String[]{"latencyprobe","taskbudget"})
            check(!Modules.state(Modules.module(id).orElseThrow(),setup::equals).on());
        String config;
        try(var in=LatencyProbeCheck.class.getResourceAsStream("/vesper-engine.mixins.json")){
            check(in!=null);
            config=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }catch(java.io.IOException e){throw new AssertionError(e);}
        EngineMixinPlugin plugin=new EngineMixinPlugin();
        for(String hook:new String[]{"KeepAliveMixin","TabLatencyMixin"}){
            String name="vesper.engine.mixin.latencyprobe."+hook;
            check(config.contains("\"latencyprobe."+hook+"\""));
            check(plugin.applies(name,java.util.Map.of(probe.id(),new Modules.State(true,"explicit on"))));
            check(!plugin.applies(name,java.util.Map.of(probe.id(),new Modules.State(false,"auto"))));
        }
    }

    /** With the game on the class path: the hooked methods are there. Without it (the usual build check) nothing to read. */
    private static void targets(){
        try{
            byte[] handler=VkVisibilityTarget.read("net.minecraft.class_8673"), entry=VkVisibilityTarget.read("net.minecraft.class_640");
            if(handler==null||entry==null)return;
            has(handler,"method_52782","(Lnet/minecraft/class_2670;)V");
            has(handler,"method_52787","(Lnet/minecraft/class_2596;)V");
            has(handler,"method_52779","(Lnet/minecraft/class_2596;Ljava/util/function/BooleanSupplier;Ljava/time/Duration;)V");
            has(entry,"method_2970","(I)V");
            System.out.println("latencyprobe: ping hooks fit the game's classes");
        }catch(java.io.IOException e){throw new AssertionError(e);}
    }
    private static void has(byte[] type,String method,String desc) throws java.io.IOException {
        check(VkVisibilityTarget.parse(type).methods().stream().anyMatch(m->m.name().equals(method)&&m.desc().equals(desc)&&!m.isStatic()));
    }
}
