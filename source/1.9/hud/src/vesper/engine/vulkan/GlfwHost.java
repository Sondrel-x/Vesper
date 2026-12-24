package vesper.engine.vulkan;

import org.lwjgl.glfw.GLFW;

/**
 * The GLFW side of the vkdevice test window, main thread only (GLFW's rule for window creation, destruction and size
 * queries). Uses the game's own LWJGL GLFW binding and GLFW instance, which Minecraft initialised before its window.
 * Only loaded on the live path: the unit check drives VkDevice through a fake host.
 */
public final class GlfwHost implements TestWindowHost{
    @Override public long create(int width,int height,String title){
        // Minecraft sets its own hints right before its window; reset to defaults before and after ours.
        GLFW.glfwDefaultWindowHints();
        try{
            GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API,GLFW.GLFW_NO_API);
            GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE,GLFW.GLFW_TRUE);
            // Do not take keyboard focus from the game window.
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED,GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW,GLFW.GLFW_FALSE);
            return GLFW.glfwCreateWindow(width,height,title,0L,0L);
        }finally{
            GLFW.glfwDefaultWindowHints();
        }
    }
    @Override public void destroy(long window){GLFW.glfwDestroyWindow(window);}
    @Override public boolean closeRequested(long window){return GLFW.glfwWindowShouldClose(window);}
    @Override public void framebufferSize(long window,int[] w,int[] h){GLFW.glfwGetFramebufferSize(window,w,h);}
    @Override public long function(String name){return GLFW.getLibrary().getFunctionAddress(name);}
}
