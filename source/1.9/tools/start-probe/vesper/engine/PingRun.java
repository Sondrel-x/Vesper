package vesper.engine;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.*;

/**
 * Run by startprobe.PingHooks. The game's play handler with a connection that is not open (it keeps what it is asked to send) and
 * no client: a reply that needed the client's packet queue would fail here.
 */
public final class PingRun{
    private PingRun(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    private static Field field(Class<?> type,String name) throws ReflectiveOperationException{
        Field f=type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private static Object blank(Class<?> type) throws ReflectiveOperationException{
        return ((sun.misc.Unsafe)field(sun.misc.Unsafe.class,"theUnsafe").get(null)).allocateInstance(type);
    }
    private static void put(Class<?> owner,String name,Object target,Object value) throws ReflectiveOperationException{
        var unsafe=(sun.misc.Unsafe)field(sun.misc.Unsafe.class,"theUnsafe").get(null);
        Field f=owner.getDeclaredField(name);
        unsafe.putObject(target,unsafe.objectFieldOffset(f),value);
    }
    private static boolean hooked(Class<?> type,String handler){
        return Arrays.stream(type.getDeclaredMethods()).anyMatch(m->m.getName().endsWith("$"+handler)||m.getName().equals(handler));
    }
    private static JsonObject report(){
        JsonObject out=new JsonObject();
        LatencyProbe.report(out,new Modules.State(true,"requested"));
        return out;
    }

    public static void run(boolean on) throws Exception{
        for(String handler:List.of("vesperKeepAlive","vesperPostponed","vesperReply"))
            check(hooked(class_8673.class,handler)==on,handler+" in the keepalive handler");
        check(hooked(class_640.class,"vesperListed")==on,"vesperListed in the player entry");
        check(Modules.STARTUP.get("latencyprobe").on()==on&&!Modules.STARTUP.get("taskbudget").on(),"decisions");

        // The play handler and the player need the game's registries.
        class_155.method_36208();
        class_2966.method_12851();
        class_634 handler=(class_634)blank(class_634.class);
        class_2535 connection=new class_2535(class_2598.field_11942);
        put(class_8673.class,"field_45589",handler,connection);
        List<?> aside=new ArrayList<>();
        put(class_8673.class,"field_45595",handler,aside);
        Queue<?> sent=(Queue<?>)field(class_2535.class,"field_45668").get(connection);

        handler.method_52782(new class_2670(123456789L));
        check(sent.size()==1&&aside.isEmpty(),"answered at once");

        // The window has been handling events for a second (someone drags it): the game waits with its reply.
        var polling=(AtomicBoolean)field(RenderSystem.class,"pollingEvents").get(null);
        var since=(AtomicLong)field(RenderSystem.class,"pollEventsWaitStart").get(null);
        since.set(class_156.method_658()-1000);
        polling.set(true);
        handler.method_52782(new class_2670(987654321L));
        check(sent.size()==1&&aside.size()==1,"put aside");
        Thread.sleep(60);
        polling.set(false);
        var later=class_8673.class.getDeclaredMethod("method_52789");
        later.setAccessible(true);
        later.invoke(handler);
        check(sent.size()==2&&aside.isEmpty(),"answered later");

        class_310 client=(class_310)blank(class_310.class);
        field(class_310.class,"field_1700").set(null,client);
        UUID own=new UUID(1,2);
        class_640 mine=entry(own), other=entry(new UUID(3,4));
        set(mine,250);
        check(mine.method_2959()==250,"the list without a player");
        class_746 player=(class_746)blank(class_746.class);
        put(class_1297.class,"field_6021",player,own);
        put(class_310.class,"field_1724",client,player);
        set(mine,300);
        set(other,20);
        check(mine.method_2959()==300&&other.method_2959()==20,"the list");

        JsonObject out=report(), keep=out.getAsJsonObject("keepAlive"), tab=out.getAsJsonObject("tabLatency");
        System.out.println(keep+" "+tab);
        check(keep.get("received").getAsInt()==(on?2:0)&&keep.get("replied").getAsInt()==(on?2:0)
                &&keep.get("postponedByWindowEvents").getAsInt()==(on?1:0)&&keep.get("unanswered").getAsInt()==0,"keepalives");
        if(on)check(keep.getAsJsonObject("heldBeforeReply").get("p99Us").getAsInt()>=60_000,"the time it was held");
        check(tab.get("updates").getAsInt()==(on?1:0)&&(!on||tab.get("lastMs").getAsInt()==300),"only this player's figure");
        check(!out.toString().contains("123456789")&&!out.toString().contains("987654321")&&!out.toString().contains(own.toString()),"no identifiers");
    }
    private static class_640 entry(UUID id) throws ReflectiveOperationException{
        class_640 e=(class_640)blank(class_640.class);
        put(class_640.class,"field_3741",e,new GameProfile(id,"probe"));
        return e;
    }
    private static void set(class_640 entry,int ms) throws ReflectiveOperationException{
        var m=class_640.class.getDeclaredMethod("method_2970",int.class);
        m.setAccessible(true);
        m.invoke(entry,ms);
    }
}
