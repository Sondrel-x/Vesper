package vesper.play;

import java.util.concurrent.*;
import net.minecraft.*;

// One batch per open screen. Workers only mutate detached status records, never servers.dat.
final class ServerStatus {
    private final class_644 pinger=new class_644();
    private final ExecutorService workers=Executors.newFixedThreadPool(4,Thread.ofPlatform().daemon().name("Vesper server status ",0).factory());
    private final ServerIndex.Cache<Result> cache=new ServerIndex.Cache<>();
    private volatile boolean closed;
    private final java.util.Set<Result> pending=new java.util.HashSet<>();
    private final Semaphore slots=new Semaphore(12);

    static final class Result {
        final class_642 data;
        volatile String state="Pending";
        final long started=System.nanoTime();
        long received;
        String display(){
            return ServerIndex.describe(state,System.nanoTime()-received);
        }
        class_8573 icon;
        byte[] previous;
        Result(class_642 saved){
            data=new class_642(saved.field_3752,saved.field_3761,saved.method_55616());
            data.method_49305(saved.method_49306());
        }
        class_2960 icon(){
            byte[] bytes=data.method_49306();
            if(previous!=bytes){
                previous=bytes;
                if(icon!=null)icon.close();
                icon=bytes==null?null:PlayLists.texture(class_8573.method_52202(class_310.method_1551().method_1531(),data.field_3761),bytes);
            }
            return icon==null?null:icon.method_52201();
        }
    }
    Result visible(class_642 saved){
        if(closed||saved==null||saved.field_3761==null||saved.field_3761.isBlank())return null;
        Result known=cache.find(saved.field_3761);
        if(known!=null)return known;
        if(pending.size()>=12||!slots.tryAcquire())return null;
        return cache.get(saved.field_3761,()->{
            Result r=new Result(saved);
            var transport=class_12239.method_75867(class_310.method_1551().field_1690.method_1639());
            pending.add(r);
            workers.submit(()->{
                try{
                    if(closed||!ServerIndex.accepts(r.state,System.nanoTime()-r.started))return;
                    pinger.method_3003(r.data,()->{},()->{
                        class_310.method_1551().execute(()->{
                            if(!closed&&cache.current(r.data.field_3761,r)&&ServerIndex.accepts(r.state,System.nanoTime()-r.started)){
                                r.received=System.nanoTime();
                                r.state=r.data.field_3756==class_155.method_16673().comp_4027()
                                ?(r.data.field_3758<0?"Unavailable":"Status "+r.data.field_3758+" ms"):"Incompatible";
                            }
                        });
                    },transport);
                }catch(Exception failure){r.state="Offline";}
                finally{slots.release();if(closed)pinger.method_3004();}
            });
            return r;
        });
    }
    void tick(){
        pinger.method_3000();
        long now=System.nanoTime();
        pending.removeIf(r->{
            if(ServerIndex.accepts(r.state,now-r.started))return false;
            if("Pending".equals(r.state))r.state="Offline";
            return true;
        });
    }
    void close(){
        closed=true;
        workers.shutdownNow();
        pinger.method_3004();
        for(var r:cache.values())if(r.icon!=null)r.icon.close();
        pending.clear();
        cache.clear();
    }
}


