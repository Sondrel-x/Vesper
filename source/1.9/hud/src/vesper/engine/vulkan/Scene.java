package vesper.engine.vulkan;

/**
 * What VkPresenter draws besides its clear (vkterrain's TerrainScene; none for vkdevice). Every call runs on the
 * presenter thread, in this order: features, start, depthFormat, then per swapchain build resize (after the render pass
 * exists, before framebuffers) and releaseSize (device idle, before the swapchain objects go), per frame prepare (the
 * frame slot's fence has signalled; outside the render pass) and draw (inside it), and finally destroy (device idle,
 * before vkDestroyDevice). A thrown exception fails the presenter like any Vulkan error.
 */
public interface Scene{
    /** Resolves a Vulkan command for the instance or the device (0 if absent). */
    interface Procs{long address(String name);}

    /** Before vkCreateDevice: a VkPhysicalDeviceFeatures* to enable (0 = none). The pointer stays valid until destroy. */
    long features(long physical,Procs instanceProcs);
    /** After vkCreateDevice and vkGetDeviceQueue. */
    void start(long physical,long device,long queue,int family,Procs instanceProcs,Procs deviceProcs);
    /** Depth attachment format for the render pass (VkFormat), 0 for none. Valid after start. */
    int depthFormat();
    /**
     * Swapchain (re)built with this render pass and extent: returns the depth attachment view (0 when depthFormat is 0, or
     * when the presenter brings its own depth images).
     */
    long resize(long renderPass,int width,int height);
    /** The device is idle and the swapchain's objects are about to be destroyed. */
    void releaseSize();
    /** No surface extent. All frame fences have signalled, so mapped arenas can be updated safely. */
    default void idle(){}
    /** Frame slot `slot`'s previous submission has completed: record transfers (outside the render pass). */
    void prepare(long commandBuffer,int slot);
    /** Inside the render pass: record the draws. */
    void draw(long commandBuffer,int slot,int width,int height);
    /**
     * After draw: whether that frame holds everything solid and cutout the game itself would have drawn, so that it may be
     * shown instead of the game's own drawing. Only a scene that knows says yes.
     */
    default boolean whole(){return false;}
    /** RGBA clear colour. */
    float[] clearColor();
    /** The device is idle: release every object. Never throws. */
    void destroy();
}
