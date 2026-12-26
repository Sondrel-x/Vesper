package vesper.engine.vulkan;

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
}
