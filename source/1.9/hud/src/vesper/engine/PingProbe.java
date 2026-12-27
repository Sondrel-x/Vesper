package vesper.engine;

import com.google.gson.JsonObject;

/**
 * Two sides of a high ping, for latencyprobe: the figure the server sends for this player, and how long this game held each
 * keepalive before it answered. The server times its own keepalive, so only the second part can come from the game.
 * Sends nothing. Keeps no server, player or keepalive number for the report.
 */
final class PingProbe{
    final LatencyProbe.Histogram held=new LatencyProbe.Histogram();
    long received,replied,postponed,unanswered;
    private boolean waiting;
    private long id,arrival;

    private long listed;
    private int last,min,max;

    void received(long keepAlive,long now){
        // The server sends the next one only after a reply, so this is a lost connection or a hook that did not land.
        if(waiting)unanswered++;
        received++;
        waiting=true;
        id=keepAlive;
        arrival=now;
    }
    void postponed(long keepAlive){
        if(waiting&&keepAlive==id)postponed++;
    }
    void replied(long keepAlive,long now){
        if(!waiting||keepAlive!=id)return;
        waiting=false;
        replied++;
        held.record(now-arrival);
    }
    void listed(int ms){
        min=listed==0?ms:Math.min(min,ms);
        max=listed==0?ms:Math.max(max,ms);
        last=ms;
        listed++;
    }

    void report(JsonObject out){
        JsonObject keepAlive=new JsonObject();
        keepAlive.addProperty("status",replied>0?"sampled":received>0?"no reply observed":"no keepalive observed");
        keepAlive.addProperty("received",received);
        keepAlive.addProperty("replied",replied);
        keepAlive.addProperty("postponedByWindowEvents",postponed);
        keepAlive.addProperty("unanswered",unanswered);
        keepAlive.add("heldBeforeReply",held.json());
        out.add("keepAlive",keepAlive);

        JsonObject tab=new JsonObject();
        tab.addProperty("source","sent by the server, not measured here");
        tab.addProperty("updates",listed);
        if(listed>0){
            tab.addProperty("lastMs",last);
            tab.addProperty("minMs",min);
            tab.addProperty("maxMs",max);
        }
        out.add("tabLatency",tab);
    }
}
