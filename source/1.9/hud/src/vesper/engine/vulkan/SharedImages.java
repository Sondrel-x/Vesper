package vesper.engine.vulkan;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One size's worth of images shared from Vulkan to OpenGL: SharedRing.SLOTS RGBA8 images (TRANSFER_SRC layout when handed
 * over, row 0 at the top) and two semaphores each, as Windows NT handles. With `depth`, every slot also has a D32_SFLOAT
 * image of the same size (DEPTH_STENCIL_READ_ONLY layout when handed over) that the same two semaphores cover.
 *
 * The handles must be closed exactly once, after which each API keeps its own reference to the memory. Whoever wins
 * claim() closes them: OpenGL after importing, or the presenter when it retires images that were never imported.
 */
public final class SharedImages{
    public final int width, height;
    public final boolean depth;
    /** VkMemoryAllocateInfo.allocationSize of each image (OpenGL must import with the same size). */
    public final long[] bytes=new long[SharedRing.SLOTS], depthBytes=new long[SharedRing.SLOTS];
    public final long[] memory=new long[SharedRing.SLOTS], depthMemory=new long[SharedRing.SLOTS],
            ready=new long[SharedRing.SLOTS], released=new long[SharedRing.SLOTS];
    public final SharedRing ring=new SharedRing();
    private final AtomicBoolean claimed=new AtomicBoolean();

    public SharedImages(int width,int height,boolean depth){this.width=width;this.height=height;this.depth=depth;}

    /**
     * Why images are not shared with this OpenGL driver although it has the extensions; null = nothing is known against it. Intel's
     * reads other depths and pixels from them than Vulkan wrote (seen on an Arc GPU, Windows).
     */
    static String driverProblem(String vendor,String renderer){
        boolean intel=(vendor+" "+renderer).toLowerCase(java.util.Locale.ROOT).contains("intel");
        return intel?"Intel's OpenGL driver reads wrong depth and pixels from images shared with Vulkan ("+renderer+")":null;
    }

    /** True for exactly one caller, which must then closeHandles(). */
    public boolean claim(){return claimed.compareAndSet(false,true);}

    /** Closes one OS handle. */
    public interface Closer{void close(long handle);}
    public void closeHandles(Closer closer){
        for(long[] handles:new long[][]{memory,depthMemory,ready,released})for(int i=0;i<handles.length;i++)if(handles[i]!=0){
            closer.close(handles[i]);
            handles[i]=0;
        }
    }

    /** The hand-over point: the images OpenGL should be showing now, null while the presenter has none. */
    public static final class Exchange{
        private final AtomicReference<SharedImages> current=new AtomicReference<>();
        /** Presenter: these images are complete and may be imported. */
        public void offer(SharedImages images){current.set(images);}
        /** Presenter: stop showing them. Handles nobody imported are closed here. */
        public void retire(SharedImages images,Closer closer){
            if(images==null)return;
            current.compareAndSet(images,null);
            if(images.claim())images.closeHandles(closer);
        }
        public SharedImages current(){return current.get();}
    }
}
