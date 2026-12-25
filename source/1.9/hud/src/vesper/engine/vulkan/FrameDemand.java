package vesper.engine.vulkan;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Drawing on demand: the render thread asks for one Vulkan frame and waits until the GPU has finished it, but never longer
 * than its timeout. The presenter thread serves one request at a time. Pure Java, so the unit check can drive both sides.
 *
 * A request that timed out is withdrawn. If the presenter is already drawing it, that late frame is finished and published
 * but belongs to an older request, so it is never what a later draw() reports as DONE.
 *
 * The presenter opens this once it can draw and closes it before it tears anything down: draw() then returns at once
 * instead of waiting for a session that is starting, recovering or gone.
 */
public final class FrameDemand{
    public record Request(long serial,int width,int height){}
    public enum Result{
        /** The requested frame is published in the shared images. */ DONE,
        /** No presenter session is ready to draw: nothing was asked, nothing was waited for. */ NOT_READY,
        /** The frame did not finish in time. */ TIMEOUT,
        /** The session ended while it was being waited for. */ STOPPED
    }

    private final ReentrantLock lock=new ReentrantLock();
    private final Condition asked=lock.newCondition(), changed=lock.newCondition();
    private Request pending;
    private long serial, finished;
    private boolean open, finishedWhole;

    // ---- presenter thread ----
    public void open(){
        lock.lock();
        try{open=true;pending=null;}finally{lock.unlock();}
    }
    public void close(){
        lock.lock();
        try{open=false;pending=null;changed.signalAll();}finally{lock.unlock();}
    }
    /** The next request, waiting up to waitNs for one; null when none came. */
    public Request next(long waitNs){
        lock.lock();
        try{
            long left=waitNs;
            while(pending==null&&left>0)left=asked.awaitNanos(left);
            Request r=pending;
            pending=null;
            return r;
        }catch(InterruptedException e){
            return null;   // nothing interrupts the presenter on purpose; it ends through PresentState
        }finally{lock.unlock();}
    }
    /** The GPU has finished this request's frame and it is published. whole: Scene.whole for that frame. */
    public void finish(Request r,boolean whole){
        lock.lock();
        try{
            if(r.serial()<=finished)return;
            finished=r.serial();
            finishedWhole=whole;
            changed.signalAll();
        }finally{lock.unlock();}
    }
    public void finish(Request r){finish(r,false);}

    // ---- render thread ----
    /** Whether the frame that draw() has just reported as DONE holds everything the game itself would have drawn. */
    public boolean whole(){
        lock.lock();
        try{return finished==serial&&finishedWhole;}finally{lock.unlock();}
    }
    /** Asks for a frame of this size and waits for it. An interrupt does not cut the wait short; it stays recorded. */
    public Result draw(int width,int height,long timeoutNs){
        boolean interrupted=false;
        lock.lock();
        try{
            if(!open)return Result.NOT_READY;
            Request mine=new Request(++serial,width,height);
            pending=mine;
            asked.signal();
            long deadline=System.nanoTime()+timeoutNs;
            while(finished<mine.serial()){
                if(!open)return Result.STOPPED;
                long left=deadline-System.nanoTime();
                if(left<=0){
                    if(pending==mine)pending=null;
                    return Result.TIMEOUT;
                }
                try{changed.await(left,TimeUnit.NANOSECONDS);}catch(InterruptedException e){interrupted=true;}
            }
            return Result.DONE;
        }finally{
            lock.unlock();
            if(interrupted)Thread.currentThread().interrupt();
        }
    }
}
