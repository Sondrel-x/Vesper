package vesper.engine.vulkan;

import static vesper.engine.vulkan.VkStructs.*;

import org.lwjgl.system.MemoryUtil;

/**
 * What a window's surface offers, and making a swapchain from it: the native half of SwapchainPlan's rules, shared by the
 * test window's presenter (VkPresenter) and the game's device (GpuSwapchain). Failures throw as VkLost.check does,
 * so GpuSwapchain calls these through GpuContext.watched, which remembers a lost device.
 */
final class SurfaceQuery{
    private SurfaceQuery(){}

    /** The present modes on offer, empty if none. */
    static int[] modes(VkCalls c,long physical,long surface,long fn){
        return list(c,physical,surface,fn,1,VkPresenter.MAX_MODES,"vkGetPhysicalDeviceSurfacePresentModesKHR");
    }
    /** {format, colour space} by SwapchainPlan's rule, null if the surface offers none. */
    static int[] format(VkCalls c,long physical,long surface,long fn){
        int[] pairs=list(c,physical,surface,fn,SF_SIZE/4,VkPresenter.MAX_FORMATS,"vkGetPhysicalDeviceSurfaceFormatsKHR");
        int[] formats=new int[pairs.length/2], spaces=new int[formats.length];
        for(int i=0;i<formats.length;i++){
            formats[i]=pairs[2*i+SF_FORMAT/4];
            spaces[i]=pairs[2*i+SF_COLOR_SPACE/4];
        }
        return SwapchainPlan.format(formats,spaces);
    }
    /** The swapchain's images, at least one, and all of them: any may be the next one to draw into. */
    static long[] images(VkCalls c,long device,long swapchain,long fn){
        int[] halves=list(c,device,swapchain,fn,2,VkPresenter.MAX_IMAGES+1,"vkGetSwapchainImagesKHR");
        if(halves.length==0)throw new IllegalStateException("swapchain has no images");
        if(halves.length>2*VkPresenter.MAX_IMAGES)throw new IllegalStateException("swapchain has more than "+VkPresenter.MAX_IMAGES+" images");
        long[] out=new long[halves.length/2];
        for(int i=0;i<out.length;i++)out[i]=halves[2*i]&0xFFFFFFFFL|(long)halves[2*i+1]<<32;
        return out;
    }
    /** The usual two calls (count, then values); `ints` 32-bit values for each element. */
    private static int[] list(VkCalls c,long owner,long of,long fn,int ints,int max,String what){
        long n=c.alloc(4), values=0;
        try{
            VkLost.check(c.pjppi(owner,of,n,0,fn),what+" (count)");
            int count=Math.clamp(MemoryUtil.memGetInt(n),0,max);
            if(count==0)return new int[0];
            values=c.alloc(4L*ints*count);
            MemoryUtil.memPutInt(n,count);
            int r=c.pjppi(owner,of,n,values,fn);
            if(r!=INCOMPLETE)VkLost.check(r,what);
            int[] out=new int[ints*Math.clamp(MemoryUtil.memGetInt(n),0,count)];
            for(int i=0;i<out.length;i++)out[i]=MemoryUtil.memGetInt(values+4L*i);
            return out;
        }finally{
            if(values!=0)c.release(values);
            c.release(n);
        }
    }

    /** Width and height a swapchain gets now; not positive = the window has no area (minimised). */
    static int[] extent(long caps,int wantW,int wantH){
        return SwapchainPlan.extent(MemoryUtil.memGetInt(caps+CAPS_CUR_W),MemoryUtil.memGetInt(caps+CAPS_CUR_H),
                MemoryUtil.memGetInt(caps+CAPS_MIN_W),MemoryUtil.memGetInt(caps+CAPS_MIN_H),
                MemoryUtil.memGetInt(caps+CAPS_MAX_W),MemoryUtil.memGetInt(caps+CAPS_MAX_H),wantW,wantH);
    }

    /** vkCreateSwapchainKHR with SwapchainPlan's image count and alpha rule. Returns its result; the handle goes to `out`. `old` is retired whatever comes out. */
    static int create(VkCalls c,long device,long surface,long caps,int[] format,int[] extent,int usage,int mode,long old,long out,long fn){
        int composite=SwapchainPlan.compositeAlpha(MemoryUtil.memGetInt(caps+CAPS_COMPOSITE));
        if(composite==0)throw new IllegalStateException("surface offers no composite alpha mode");
        long sci=c.alloc(SCI_SIZE);
        try{
            MemoryUtil.memPutInt(sci,ST_SWAPCHAIN_CREATE_INFO);
            MemoryUtil.memPutLong(sci+SCI_SURFACE,surface);
            MemoryUtil.memPutInt(sci+SCI_MIN_IMAGES,SwapchainPlan.imageCount(MemoryUtil.memGetInt(caps+CAPS_MIN_IMAGES),MemoryUtil.memGetInt(caps+CAPS_MAX_IMAGES)));
            MemoryUtil.memPutInt(sci+SCI_FORMAT,format[0]);
            MemoryUtil.memPutInt(sci+SCI_COLOR_SPACE,format[1]);
            MemoryUtil.memPutInt(sci+SCI_W,extent[0]);
            MemoryUtil.memPutInt(sci+SCI_H,extent[1]);
            MemoryUtil.memPutInt(sci+SCI_LAYERS,1);
            MemoryUtil.memPutInt(sci+SCI_USAGE,usage);
            MemoryUtil.memPutInt(sci+SCI_SHARING,SHARING_EXCLUSIVE);
            MemoryUtil.memPutInt(sci+SCI_TRANSFORM,MemoryUtil.memGetInt(caps+CAPS_CUR_TRANSFORM));
            MemoryUtil.memPutInt(sci+SCI_COMPOSITE,composite);
            MemoryUtil.memPutInt(sci+SCI_PRESENT_MODE,mode);
            MemoryUtil.memPutInt(sci+SCI_CLIPPED,VK_TRUE);
            MemoryUtil.memPutLong(sci+SCI_OLD,old);
            return c.ppppi(device,sci,0,out,fn);
        }finally{
            c.release(sci);
        }
    }
}
