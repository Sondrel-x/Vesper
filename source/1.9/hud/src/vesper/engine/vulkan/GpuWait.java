package vesper.engine.vulkan;

import java.util.OptionalInt;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/** How long GpuContext waits for its batches, and when the GPU counts as hung. No Vulkan, so that GpuCheck can let time pass. */
final class GpuWait{
    private GpuWait(){}

    enum End{DONE,/** The caller's time is over, which is no error. */NOT_YET,HUNG}
    /** The batches at the GPU. */
    interface Queue{
        /** The number of the last one known to be done. */
        long done();
        boolean empty();
        /** Waits for the oldest one; false = not done in time. */
        boolean finishOldest(long ns);
    }

    /**
     * Until batch n is done, at most `limit` ns. Who is ready to wait as long as `stuck` waits for a result, not for a time: then each
     * batch gets `stuck`, because one that finishes shows that the GPU works, and one that does not means it hangs.
     */
    static End upTo(long n,long limit,long stuck,Queue q,LongSupplier clock){
        boolean patient=limit>=stuck;
        long start=clock.getAsLong();
        while(q.done()<n&&!q.empty())
            if(!q.finishOldest(patient?stuck:Math.max(0,limit-(clock.getAsLong()-start))))return patient?End.HUNG:End.NOT_YET;
        return q.done()>=n?End.DONE:End.NOT_YET;
    }

    /**
     * Gives native calls that know no time limit one. They run on a thread of its own, the same for all, made for the first; only
     * for calls that have nothing to do with a window (GpuWatch says why).
     */
    static final class Helper implements AutoCloseable{
        private final ExecutorService thread=Executors.newSingleThreadExecutor(r->{
            Thread t=new Thread(r,"Vesper engine Vulkan wait");
            t.setDaemon(true);
            return t;
        });
        /**
         * The call's result; empty if it did not come back within `ns`. Then the thread is left behind in it: a daemon, so it does not
         * keep the process alive. The caller waits here, so nothing else uses the device meanwhile; after an empty result nothing may
         * use it at all, nor this helper. An interrupt does not cut the wait short.
         */
        OptionalInt within(long ns,IntSupplier call){
            Future<Integer> task=thread.submit(call::getAsInt);
            long end=System.nanoTime()+ns;
            boolean interrupted=false;
            try{
                for(;;)try{
                    return OptionalInt.of(task.get(Math.max(0,end-System.nanoTime()),TimeUnit.NANOSECONDS));
                }catch(TimeoutException e){
                    return OptionalInt.empty();
                }catch(InterruptedException e){
                    interrupted=true;
                }catch(ExecutionException e){
                    if(e.getCause() instanceof Error error)throw error;
                    throw (RuntimeException)e.getCause();   // an IntSupplier throws nothing else
                }
            }finally{
                if(interrupted)Thread.currentThread().interrupt();
            }
        }
        /** Does not wait. */
        @Override public void close(){thread.shutdown();}
    }
}
