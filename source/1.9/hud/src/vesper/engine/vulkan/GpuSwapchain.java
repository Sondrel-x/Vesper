package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import org.lwjgl.system.MemoryUtil;

/**
 * Shows VulkanGpu's finished pictures in the game's window: the swapchain on its surface, remade when the window changes, and
 * the surface itself, remade when it is lost. Every decision is SwapchainPlan's; how often a lost surface is tried again is
 * RecoveringPresenter's rule. Unlike VkPresenter it has no thread and never sleeps: a frame that cannot be shown is left out,
 * and the next one tries again. Render thread only.
 *
 * A picture is copied, not drawn: pixel by pixel into the window's lower left corner, turned over, because row 0 is the lowest
 * in the game and the topmost on a Vulkan surface. The rendering is sent off before the window is asked for an image, so the
 * GPU works on the frame while the CPU may have to wait for the screen.
 *
 * Losing the device is not handled here: VkLost goes to the caller, since every texture is gone with it.
 */
final class GpuSwapchain implements AutoCloseable{
    private static final int USAGE=IMAGE_USAGE_TRANSFER_DST;

    private final GpuContext gpu;
    private final VkCalls c;
    private final FrameRing ring=new FrameRing(SwapchainPlan.FRAMES_IN_FLIGHT);
    private final RecoveringPresenter.Policy policy=new RecoveringPresenter.Policy(3,RecoveringPresenter.WINDOW_NS,RecoveringPresenter.BASE_NS);
    private final long fnCaps, fnFormats, fnModes, fnCreate, fnDestroy, fnImages, fnAcquire, fnPresent, fnSemaphore, fnDestroySemaphore, fnBlit, fnClear, fnToBuffer;
    private final long caps, pHandle, present, waitSlot, swapchainSlot, indexSlot, blit, range, black;
    /** For each frame slot: the semaphore of its acquired image, and the batch that waits for it. */
    private final long[] acquired=new long[SwapchainPlan.FRAMES_IN_FLIGHT], used=new long[SwapchainPlan.FRAMES_IN_FLIGHT];
    private long swapchain;
    private long[] images={}, finished={};
    private int width, height, builtW=-1, builtH=-1, mode=-1, format;
    private int[] modes={};
    private boolean vsync, stale=true, closed, lost;
    private long retryAt;
    // For reports and the probe.
    long shown, left, rebuilds, timeouts, losses, recoveries;
    String lastLoss;

    /**
     * Only for the probe: the result the next acquire or present is to pretend, and whether shown pictures are read back. A
     * pretended acquire is not made, so it has to be one that brings no image.
     */
    int pretendAcquire, pretendPresent;
    /** Only for the probe: how much longer showing takes than it does, in ns. */
    long pretendSlowPresent;
    private boolean reading;
    /** What the window's image held when it was handed over: RGBA, topmost row first. */
    byte[] read;

    /** Builds everything at once, so that whatever does not work here is known before the game loads anything. */
    GpuSwapchain(GpuContext gpu,int windowW,int windowH,boolean vsync){
        this.gpu=gpu;
        this.vsync=vsync;
        c=gpu.c;
        fnCaps=gpu.need("vkGetPhysicalDeviceSurfaceCapabilitiesKHR"); fnFormats=gpu.need("vkGetPhysicalDeviceSurfaceFormatsKHR");
        fnModes=gpu.need("vkGetPhysicalDeviceSurfacePresentModesKHR");
        fnCreate=gpu.fn("vkCreateSwapchainKHR"); fnDestroy=gpu.fn("vkDestroySwapchainKHR"); fnImages=gpu.fn("vkGetSwapchainImagesKHR");
        fnAcquire=gpu.fn("vkAcquireNextImageKHR"); fnPresent=gpu.fn("vkQueuePresentKHR"); fnSemaphore=gpu.fn("vkCreateSemaphore");
        fnDestroySemaphore=gpu.fn("vkDestroySemaphore"); fnBlit=gpu.fn("vkCmdBlitImage"); fnClear=gpu.fn("vkCmdClearColorImage");
        fnToBuffer=gpu.fn("vkCmdCopyImageToBuffer");
        caps=c.alloc(CAPS_SIZE); pHandle=c.alloc(8); waitSlot=c.alloc(8); swapchainSlot=c.alloc(8); indexSlot=c.alloc(4);
        present=gpu.struct(PRESENT_SIZE,ST_PRESENT_INFO);
        MemoryUtil.memPutInt(present+PRESENT_WAIT_COUNT,1);
        MemoryUtil.memPutAddress(present+PRESENT_WAITS,waitSlot);
        MemoryUtil.memPutInt(present+PRESENT_SWAPCHAIN_COUNT,1);
        MemoryUtil.memPutAddress(present+PRESENT_SWAPCHAINS,swapchainSlot);
        MemoryUtil.memPutAddress(present+PRESENT_INDICES,indexSlot);
        blit=c.alloc(IB_SIZE);
        range=c.alloc(ISR_SIZE);
        MemoryUtil.memPutInt(range+ISR_ASPECT,ASPECT_COLOR);
        MemoryUtil.memPutInt(range+ISR_LEVELS,1);
        MemoryUtil.memPutInt(range+ISR_LAYERS,1);
        black=c.alloc(CLEAR_SIZE);
        MemoryUtil.memPutFloat(black+12,1f);
        try{
            rebuild(windowW,windowH);
        }catch(RuntimeException e){
            close();
            throw e;
        }
    }

    /** As the game's vsync option; takes effect with the next picture. */
    void vsync(boolean on){
        vsync=on;
        if(mode>=0&&SwapchainPlan.gameMode(modes,on)!=mode)stale=true;
    }
    /** For the probe. */
    void reading(boolean on){
        if(on!=reading)stale=true;
        reading=on;
    }
    int width(){return width;}
    int height(){return height;}
    String mode(){return SwapchainPlan.presentModeName(mode);}

    String describe(){
        return width+"x"+height+", "+images.length+" images, "+mode()+" of "+SwapchainPlan.presentModeNames(modes)+", "+SwapchainPlan.formatName(format)+", "+shown+" shown, "+left
                +" left out, "+rebuilds+" rebuilt, "+timeouts+" timeouts, "+losses+" losses"+(lastLoss==null?"":" (last: "+lastLoss+")")+", "+recoveries+" recoveries";
    }

    /**
     * Shows mip level `mip` (w x h pixels) of an image in the GENERAL layout. windowW, windowH = the window's framebuffer now.
     * False = this frame is not shown: minimised, or the window is just changing. Throws VkLost when there is no going on.
     */
    boolean show(long image,int mip,int w,int h,int windowW,int windowH){
        gpu.submit();
        boolean done=false;
        if(windowW>0&&windowH>0)try{
            done=surface()&&handOver(image,mip,w,h,windowW,windowH);
        }catch(VkLost e){
            if(!e.surfaceOnly)throw e;
            lose(e.getMessage());
        }
        if(done){
            shown++;
            if(lost)recoveries++;
            lost=false;
        }else left++;
        return done;
    }

    // ---------------------------------------------------------------- the surface

    private static VkLost surfaceLost(String why){return new VkLost(why,ERROR_SURFACE_LOST);}

    /** Lets go of the surface and sets the time for the next try; gives up after too many. */
    private void lose(String why){
        losses++;
        lastLoss=why;
        lost=stale=true;
        gpu.idle();
        release();
        gpu.destroySurface();
        long now=System.nanoTime(), wait=policy.next(now);
        if(wait<0)throw new VkLost(why+" (the window's surface was lost too often)");
        retryAt=now+wait;
    }
    /** True if there is one; a lost one is made again when its time has come. */
    private boolean surface(){
        if(gpu.surface()!=0)return true;
        if(System.nanoTime()-retryAt<0)return false;
        String problem=gpu.createSurface();
        if(problem!=null)throw surfaceLost(problem);
        return true;
    }

    // ---------------------------------------------------------------- the swapchain

    /** False (and nothing changed) while the window has no area. */
    private boolean rebuild(int windowW,int windowH){
        gpu.idle();
        GpuContext.check(gpu.watch.call("vkGetPhysicalDeviceSurfaceCapabilitiesKHR",()->c.pjpi(gpu.physical(),gpu.surface(),caps,fnCaps)),"vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
        int[] extent=SurfaceQuery.extent(caps,windowW,windowH);
        if(extent[0]<=0||extent[1]<=0)return false;
        int[] f=gpu.watch.call("vkGetPhysicalDeviceSurfaceFormatsKHR",()->SurfaceQuery.format(c,gpu.physical(),gpu.surface(),fnFormats));
        int offered=MemoryUtil.memGetInt(caps+CAPS_USAGE);
        String problem=SwapchainPlan.gameProblem(f,MemoryUtil.memGetInt(caps+CAPS_COMPOSITE),offered);
        // Later on (a window moved to another screen, say) it is tried again like a lost surface.
        if(problem!=null)throw builtW<0?new GpuContext.Refused(problem):surfaceLost(problem);
        if(reading&&(offered&IMAGE_USAGE_TRANSFER_SRC)==0)throw new GpuContext.Refused("the window's images cannot be read back");
        modes=gpu.watch.call("vkGetPhysicalDeviceSurfacePresentModesKHR",()->SurfaceQuery.modes(c,gpu.physical(),gpu.surface(),fnModes));
        mode=SwapchainPlan.gameMode(modes,vsync);
        long old=swapchain;
        int r=gpu.watch.call("vkCreateSwapchainKHR",()->SurfaceQuery.create(c,gpu.device,gpu.surface(),caps,f,extent,USAGE|(reading?IMAGE_USAGE_TRANSFER_SRC:0),mode,old,pHandle,fnCreate));
        long made=r==SUCCESS?MemoryUtil.memGetLong(pHandle):0;
        release();
        swapchain=made;
        // Anything but a lost device (a window just changing to fullscreen, say) may work again with a new surface.
        if(r==ERROR_DEVICE_LOST)throw failed(r,"vkCreateSwapchainKHR");
        if(r!=SUCCESS)throw new VkLost("vkCreateSwapchainKHR returned "+SwapchainPlan.result(r),ERROR_SURFACE_LOST);
        images=gpu.watch.call("vkGetSwapchainImagesKHR",()->SurfaceQuery.images(c,gpu.device,swapchain,fnImages));
        finished=new long[images.length];
        for(int i=0;i<finished.length;i++)finished[i]=semaphore();
        for(int i=0;i<acquired.length;i++)acquired[i]=semaphore();
        ring.reset(images.length);
        width=extent[0];
        height=extent[1];
        format=f[0];
        if(builtW>=0)rebuilds++;
        builtW=windowW;
        builtH=windowH;
        stale=false;
        return true;
    }
    private long semaphore(){
        long info=gpu.struct(SYNC_CI_SIZE,ST_SEMAPHORE_CREATE_INFO);
        try{return gpu.create(info,fnSemaphore,"vkCreateSemaphore");}finally{c.release(info);}
    }
    /** Destroys the swapchain and what belongs to it. The GPU is idle, or lost. */
    private void release(){
        for(long[] all:new long[][]{finished,acquired}){
            for(long s:all)if(s!=0)c.pjpv(gpu.device,s,0,fnDestroySemaphore);
            Arrays.fill(all,0);
        }
        if(swapchain!=0)gpu.watch.call("vkDestroySwapchainKHR",()->{c.pjpv(gpu.device,swapchain,0,fnDestroy);return 0;});
        swapchain=0;
        images=new long[0];
        finished=new long[0];
    }

    // ---------------------------------------------------------------- frames

    private boolean handOver(long image,int mip,int w,int h,int windowW,int windowH){
        // Out of date twice in one frame: the window is still changing, the next frame tries again.
        for(int attempt=0;attempt<2;attempt++){
            if((swapchain==0||stale||windowW!=builtW||windowH!=builtH)&&!rebuild(windowW,windowH))return false;
            int slot=ring.frame();
            gpu.finishUpTo(used[slot]);   // or the semaphore below would still be in use
            int r=pretendAcquire;
            pretendAcquire=0;
            if(r==0)r=c.pjjjjpi(gpu.device,swapchain,VkPresenter.WAIT_NS,acquired[slot],0,indexSlot,fnAcquire);
            switch(SwapchainPlan.acquired(r)){
                case GO->{}
                case GO_STALE->stale=true;
                case RECREATE->{stale=true;continue;}
                case RETRY->{timeouts++;return false;}
                default->throw failed(r,"vkAcquireNextImageKHR");
            }
            int index=MemoryUtil.memGetInt(indexSlot);
            GpuContext.Buffer copy=record(images[index],image,mip,w,h);
            used[slot]=gpu.submit(acquired[slot],finished[index]);
            ring.advance();
            if(copy!=null)take(copy,used[slot]);
            MemoryUtil.memPutLong(waitSlot,finished[index]);
            MemoryUtil.memPutLong(swapchainSlot,swapchain);
            r=gpu.watch.call("vkQueuePresentKHR",()->{
                for(long end=System.nanoTime()+pretendSlowPresent;pretendSlowPresent>0&&System.nanoTime()<end;)LockSupport.parkNanos(end-System.nanoTime());
                return c.ppi(gpu.queue(),present,fnPresent);
            });
            if(pretendPresent!=0)r=pretendPresent;
            pretendPresent=0;
            switch(SwapchainPlan.presented(r)){
                case PRESENTED->{return true;}
                case PRESENTED_STALE->{stale=true;return true;}
                case RECREATE->stale=true;
                default->throw failed(r,"vkQueuePresentKHR");
            }
        }
        return false;
    }
    private RuntimeException failed(int result,String what){
        String why=what+" returned "+SwapchainPlan.result(result);
        if(result==ERROR_DEVICE_LOST)gpu.fail(why);
        return VkLost.lost(result)?new VkLost(why,result):new IllegalStateException(why);
    }

    /** Records the copy into the window's image `to`; with reading, also one of that image into a buffer. */
    private GpuContext.Buffer record(long to,long from,int mip,int w,int h){
        long cb=gpu.next();
        // The stage the batch waits for the window's image in: nothing touches it before.
        gpu.imageBarrier(cb,to,STAGE_TRANSFER,0,LAYOUT_UNDEFINED,STAGE_TRANSFER,ACCESS_TRANSFER_WRITE,LAYOUT_TRANSFER_DST);
        int cw=Math.min(w,width), ch=Math.min(h,height);
        if(cw<width||ch<height){
            // For a frame or two around a change of size the picture can be smaller than the window.
            gpu.g.clearImage(cb,to,LAYOUT_TRANSFER_DST,black,1,range,fnClear);
            gpu.imageBarrier(cb,to,STAGE_TRANSFER,ACCESS_TRANSFER_WRITE,LAYOUT_TRANSFER_DST,STAGE_TRANSFER,ACCESS_TRANSFER_WRITE,LAYOUT_TRANSFER_DST);
        }
        MemoryUtil.memPutInt(blit+IB_SRC_ASPECT,ASPECT_COLOR);
        MemoryUtil.memPutInt(blit+IB_SRC_MIP,mip);
        MemoryUtil.memPutInt(blit+IB_SRC_LAYERS,1);
        corner(blit+IB_SRC_END,cw,ch,1);
        MemoryUtil.memPutInt(blit+IB_DST_ASPECT,ASPECT_COLOR);
        MemoryUtil.memPutInt(blit+IB_DST_LAYERS,1);
        corner(blit+IB_DST_FROM,0,height,0);
        corner(blit+IB_DST_END,cw,height-ch,1);
        gpu.g.blitImage(cb,from,LAYOUT_GENERAL,to,LAYOUT_TRANSFER_DST,1,blit,FILTER_NEAREST,fnBlit);
        GpuContext.Buffer copy=null;
        int layout=LAYOUT_TRANSFER_DST;
        if(reading){
            gpu.imageBarrier(cb,to,STAGE_TRANSFER,ACCESS_TRANSFER_WRITE,layout,STAGE_TRANSFER,ACCESS_TRANSFER_READ,LAYOUT_TRANSFER_SRC);
            layout=LAYOUT_TRANSFER_SRC;
            copy=gpu.buffer(4L*width*height,0,GpuMemory.Use.READ);
            long region=c.alloc(BIC_SIZE);
            try{
                MemoryUtil.memPutInt(region+BIC_ASPECT,ASPECT_COLOR);
                MemoryUtil.memPutInt(region+BIC_LAYERS,1);
                corner(region+BIC_W,width,height,1);
                gpu.g.copyToBuffer(cb,to,layout,copy.handle(),1,region,fnToBuffer);
            }finally{
                c.release(region);
            }
        }
        gpu.imageBarrier(cb,to,STAGE_TRANSFER,ACCESS_TRANSFER_WRITE,layout,STAGE_BOTTOM_OF_PIPE,0,LAYOUT_PRESENT_SRC);
        return copy;
    }
    private static void corner(long at,int x,int y,int z){
        MemoryUtil.memPutInt(at,x);
        MemoryUtil.memPutInt(at+4,y);
        MemoryUtil.memPutInt(at+8,z);
    }
    private void take(GpuContext.Buffer copy,long batch){
        gpu.finishUpTo(batch);
        byte[] out=new byte[4*width*height];
        MemoryUtil.memByteBuffer(copy.span().mapped(),out.length).get(out);
        gpu.destroy(copy);
        if(format==SwapchainPlan.B8G8R8A8_UNORM)for(int i=0;i<out.length;i+=4){
            byte blue=out[i];
            out[i]=out[i+2];
            out[i+2]=blue;
        }
        read=out;
    }

    @Override public void close(){
        if(closed)return;
        closed=true;
        if(!gpu.settle(e->{}))return;   // a lost device may be torn down, a hung one may not
        release();
        for(long m:List.of(caps,pHandle,waitSlot,swapchainSlot,indexSlot,present,blit,range,black))c.release(m);
    }
}
