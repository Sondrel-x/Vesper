package vesper.engine.vulkan;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Plain-Java swapchain decisions (no LWJGL, no Vulkan): present mode, surface format, image count, extent, composite
 * alpha, the device and queue family to present from, and how acquire/present results drive the frame loop. Kept apart
 * from VkPresenter so the unit check can exercise every branch without a driver.
 */
public final class SwapchainPlan{
    private SwapchainPlan(){}

    public static final int IMMEDIATE=0, MAILBOX=1, FIFO=2, FIFO_RELAXED=3;
    public static final int FORMAT_UNDEFINED=0, R8G8B8A8_UNORM=37, R8G8B8A8_SRGB=43, B8G8R8A8_UNORM=44, B8G8R8A8_SRGB=50;
    public static final int SRGB_NONLINEAR=0;
    public static final int COMPOSITE_OPAQUE=0x1;
    /** VkSurfaceCapabilitiesKHR.currentExtent of 0xFFFFFFFF: the surface size follows the swapchain. */
    public static final int EXTENT_UNDEFINED=-1;
    /** Frames the CPU may record ahead of the GPU (one fence + one acquire semaphore each). */
    public static final int FRAMES_IN_FLIGHT=2;

    public static final String PREFER_FIFO="fifo", PREFER_MAILBOX="mailbox", PREFER_IMMEDIATE="immediate",
            PREFER_LOW_LATENCY="lowlatency";

    public static String presentModeName(int mode){
        return switch(mode){
            case IMMEDIATE->"immediate";
            case MAILBOX->"mailbox";
            case FIFO->"fifo";
            case FIFO_RELAXED->"fifo-relaxed";
            default->"mode-"+mode;
        };
    }

    public static String formatName(int format){
        return switch(format){
            case R8G8B8A8_UNORM->"R8G8B8A8_UNORM";
            case R8G8B8A8_SRGB->"R8G8B8A8_SRGB";
            case B8G8R8A8_UNORM->"B8G8R8A8_UNORM";
            case B8G8R8A8_SRGB->"B8G8R8A8_SRGB";
            default->"format-"+format;
        };
    }

    /** Normalises the vesper.vkdevice.presentMode property; anything unknown is FIFO. */
    public static String preference(String raw){
        String p=raw==null?"":raw.trim().toLowerCase(Locale.ROOT).replace("-","").replace("_","");
        return switch(p){
            case PREFER_MAILBOX,PREFER_IMMEDIATE,PREFER_LOW_LATENCY->p;
            default->PREFER_FIFO;
        };
    }

    /**
     * FIFO is the only mode every implementation must support, so every preference falls back to it.
     * lowlatency = MAILBOX (no tearing), then IMMEDIATE (tears), then FIFO.
     */
    public static int presentMode(int[] available,String preference){
        String p=preference(preference);
        return switch(p){
            case PREFER_MAILBOX->has(available,MAILBOX)?MAILBOX:FIFO;
            case PREFER_IMMEDIATE->has(available,IMMEDIATE)?IMMEDIATE:FIFO;
            case PREFER_LOW_LATENCY->has(available,MAILBOX)?MAILBOX:has(available,IMMEDIATE)?IMMEDIATE:FIFO;
            default->FIFO;
        };
    }

    /**
     * For the game's own window. Vsync on = FIFO: every frame waits for the screen, nothing tears. Off = IMMEDIATE, what
     * OpenGL's swap interval 0 does (it tears); MAILBOX where that is not offered (no tearing, no waiting), and FIFO where
     * nothing else is. The frame limit is the game's own wait between frames and needs no mode.
     */
    public static int gameMode(int[] available,boolean vsync){
        if(vsync)return FIFO;
        return has(available,IMMEDIATE)?IMMEDIATE:has(available,MAILBOX)?MAILBOX:FIFO;
    }

    /**
     * Why the game's window cannot be shown with what a surface offers; null = it can. Pictures are copied byte for byte: an
     * sRGB format would change their colours, and without an opaque window the picture's alpha would let the desktop through.
     */
    public static String gameProblem(int[] format,int compositeAlpha,int usage){
        if(format==null)return "the window's surface offers no format";
        if(format[0]!=B8G8R8A8_UNORM&&format[0]!=R8G8B8A8_UNORM||format[1]!=SRGB_NONLINEAR)
            return "the window's surface offers no plain 8-bit format, only "+formatName(format[0])+" in colour space "+format[1];
        if(compositeAlpha(compositeAlpha)!=COMPOSITE_OPAQUE)return "the window's surface cannot be opaque";
        if((usage&TerrainStructs.IMAGE_USAGE_TRANSFER_DST)==0)return "pictures cannot be copied into the window's images";
        return null;
    }

    static boolean has(int[] values,int wanted){
        if(values!=null)for(int v:values)if(v==wanted)return true;
        return false;
    }

    public static List<String> presentModeNames(int[] modes){
        List<String> out=new ArrayList<>();
        if(modes!=null)for(int m:modes)out.add(presentModeName(m));
        return out;
    }

    /**
     * {format, colorSpace}: B8G8R8A8_UNORM, then R8G8B8A8_UNORM (sRGB non-linear colour space; a clear writes the value
     * as given), then the first offered pair. A single UNDEFINED entry means "anything": B8G8R8A8_UNORM. Null when the
     * surface offers no format.
     */
    public static int[] format(int[] formats,int[] colorSpaces){
        int n=formats==null||colorSpaces==null?0:Math.min(formats.length,colorSpaces.length);
        if(n==0)return null;
        if(n==1&&formats[0]==FORMAT_UNDEFINED)return new int[]{B8G8R8A8_UNORM,SRGB_NONLINEAR};
        for(int want:new int[]{B8G8R8A8_UNORM,R8G8B8A8_UNORM})
            for(int i=0;i<n;i++)if(formats[i]==want&&colorSpaces[i]==SRGB_NONLINEAR)return new int[]{want,SRGB_NONLINEAR};
        return new int[]{formats[0],colorSpaces[0]};
    }

    /** One more than the minimum (so acquire need not wait on the presentation engine), capped by max (0 = no cap). */
    public static int imageCount(int min,int max){
        int n=Math.max(min,1)+1;
        if(max>0&&n>max)n=max;
        return n;
    }

    /** The surface's extent, or the window size clamped to the allowed range when the surface leaves it to us. */
    public static int[] extent(int curW,int curH,int minW,int minH,int maxW,int maxH,int wantW,int wantH){
        if(curW!=EXTENT_UNDEFINED)return new int[]{curW,curH};
        return new int[]{clamp(wantW,minW,maxW),clamp(wantH,minH,maxH)};
    }
    private static int clamp(int v,int lo,int hi){
        // Unsigned extents: treat a negative max as "no upper bound".
        if(hi>=0&&v>hi)v=hi;
        return Math.max(v,Math.max(lo,0));
    }

    /** OPAQUE when offered, otherwise the lowest offered bit, 0 when none. */
    public static int compositeAlpha(int supported){
        if((supported&COMPOSITE_OPAQUE)!=0)return COMPOSITE_OPAQUE;
        return Integer.lowestOneBit(supported);
    }

    /** First queue family that can both draw and present to the surface, -1 if none (V1 needs one queue for both). */
    public static int queueFamily(int[] flags,boolean[] present){
        int n=flags==null||present==null?0:Math.min(flags.length,present.length);
        for(int i=0;i<n;i++)if((flags[i]&VkStructs.QUEUE_GRAPHICS)!=0&&present[i])return i;
        return -1;
    }

    /** One physical device as seen by the presenter: family is the graphics+present family (-1 = none). */
    public record Device(int index,String name,int type,int family,boolean swapchain){
        public boolean usable(){return family>=0&&swapchain;}
    }

    /**
     * forced >= 0 picks that index if usable (else nothing: an explicit choice never silently becomes another GPU).
     * Otherwise the first usable discrete GPU, then integrated, then any usable device (ApiChoice's primary rule, limited
     * to devices that can present to the test window). Null when no device can present.
     */
    public static Device pick(List<Device> devices,int forced){
        if(forced>=0){
            for(Device d:devices)if(d.index()==forced)return d.usable()?d:null;
            return null;
        }
        for(int type:new int[]{GpuInfo.TYPE_DISCRETE,GpuInfo.TYPE_INTEGRATED})
            for(Device d:devices)if(d.usable()&&d.type()==type)return d;
        for(Device d:devices)if(d.usable())return d;
        return null;
    }

    /** What the frame loop does next after vkAcquireNextImageKHR / vkQueuePresentKHR. */
    public enum Step{
        /** Image acquired: record and submit. */ GO,
        /** Image acquired but the swapchain no longer matches: render this one, recreate after present. */ GO_STALE,
        /** Presented. */ PRESENTED,
        /** Presented, but recreate before the next frame. */ PRESENTED_STALE,
        /** Nothing acquired or presented: recreate the swapchain first. */ RECREATE,
        /** Timed out / not ready: try again (the stop flag is checked in between). */ RETRY,
        /** Any other result: stop and report. */ FAIL
    }

    public static Step acquired(int result){
        return switch(result){
            case VkStructs.SUCCESS->Step.GO;
            case VkStructs.SUBOPTIMAL->Step.GO_STALE;
            case VkStructs.ERROR_OUT_OF_DATE->Step.RECREATE;
            case VkStructs.TIMEOUT,VkStructs.NOT_READY->Step.RETRY;
            default->Step.FAIL;
        };
    }

    public static Step presented(int result){
        return switch(result){
            case VkStructs.SUCCESS->Step.PRESENTED;
            case VkStructs.SUBOPTIMAL->Step.PRESENTED_STALE;
            case VkStructs.ERROR_OUT_OF_DATE->Step.RECREATE;
            default->Step.FAIL;
        };
    }

    public static String result(int r){
        return switch(r){
            case VkStructs.SUCCESS->"VK_SUCCESS";
            case VkStructs.NOT_READY->"VK_NOT_READY";
            case VkStructs.TIMEOUT->"VK_TIMEOUT";
            case VkStructs.SUBOPTIMAL->"VK_SUBOPTIMAL_KHR";
            case VkStructs.ERROR_OUT_OF_DATE->"VK_ERROR_OUT_OF_DATE_KHR";
            case VkStructs.ERROR_SURFACE_LOST->"VK_ERROR_SURFACE_LOST_KHR";
            case VkStructs.ERROR_DEVICE_LOST->"VK_ERROR_DEVICE_LOST";
            default->"VkResult "+r;
        };
    }

    /** Nanoseconds between frames for a cap (0 or less = uncapped). */
    public static long frameInterval(int maxFps){return maxFps<=0?0:1_000_000_000L/maxFps;}

    /** A slowly cycling clear colour (RGBA) so a live window is visibly animating. */
    public static float[] clearColor(long frame){
        double t=(frame%600)/600.0*2*Math.PI;
        return new float[]{(float)(0.5+0.4*Math.sin(t)),(float)(0.5+0.4*Math.sin(t+2.094)),(float)(0.5+0.4*Math.sin(t+4.189)),1f};
    }
}
