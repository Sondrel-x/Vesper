package vesper.engine.vulkan;

import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Tells when a driver call does not come back. For calls that know no time limit and have to stay on the thread that owns the
 * window: a driver may send that thread a message in them, which it only gets while it is in the call itself. So they are not
 * moved to another thread and nobody can go on without them; but the report then says which call it was, instead of nothing.
 *
 * One thread calls; a daemon looks a few times a second. A call that comes back late is not an error, and is told as well.
 */
final class GpuWatch implements AutoCloseable{
    private static final long LOOK_NS=100_000_000L;

    private static final class Call{
        final String name;
        final long since=System.nanoTime();
        /** Guarded by this. */
        boolean over, told;
        Call(String name){this.name=name;}
    }
    /** How long a call may take before it is told, in ns; asked each time. */
    private final LongSupplier patience;
    private volatile Call now;
    private volatile Consumer<String> listener=s->{};
    private volatile boolean closed;
    private Thread thread;

    GpuWatch(LongSupplier patience){this.patience=patience;}

    /** Hears, on the watching thread, what does not come back, and null, on the calling one, when it did after all. */
    void listener(Consumer<String> l){listener=l;}

    <T> T call(String name,Supplier<T> native_){
        if(thread==null&&!closed){
            thread=new Thread(this::look,"Vesper engine Vulkan watch");
            thread.setDaemon(true);
            thread.start();
        }
        Call c=new Call(name), outer=now;
        now=c;
        try{
            return native_.get();
        }finally{
            now=outer;
            boolean told;
            synchronized(c){
                c.over=true;
                told=c.told;
            }
            if(told)tell(null);
        }
    }

    private void look(){
        while(!closed){
            LockSupport.parkNanos(LOOK_NS);
            Call c=now;
            if(c==null)continue;
            long limit=patience.getAsLong();
            if(System.nanoTime()-c.since<limit)continue;
            // Under the lock, so that "came back" is never told before "does not come back".
            synchronized(c){
                if(c.over||c.told)continue;
                c.told=true;
                tell(c.name+" has not come back for "+limit/1_000_000L+" ms");
            }
        }
    }
    private void tell(String what){
        try{listener.accept(what);}catch(RuntimeException|LinkageError e){System.err.println("Vesper engine: "+what+" ("+e+")");}
    }

    @Override public void close(){
        closed=true;
        if(thread!=null)LockSupport.unpark(thread);
    }
}
