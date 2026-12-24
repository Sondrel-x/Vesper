package vesper.engine.vulkan;

/** Main-thread window operations for the vkdevice test window (GlfwHost live, a fake in the unit check). */
public interface TestWindowHost{
    /** Creates a window without a client API (no GL context); 0 on failure. */
    long create(int width,int height,String title);
    void destroy(long window);
    boolean closeRequested(long window);
    void framebufferSize(long window,int[] width,int[] height);
    /** Address of a function in the windowing library (glfwCreateWindowSurface etc.), 0 if absent. */
    long function(String name);
    /** What the log calls it. */
    default String label(){return "test window";}
}
