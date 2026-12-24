package vesper.engine.vulkan;

import org.lwjgl.system.JNI;
import org.lwjgl.system.SharedLibrary;

/** kernel32 CloseHandle, for the NT handles exported from Vulkan. Windows only; loaded only when one must be closed. */
final class Win32Handles{
    private Win32Handles(){}
    private static final long CLOSE=find();

    private static long find(){
        try{
            SharedLibrary lib=(SharedLibrary)Class.forName("org.lwjgl.system.APIUtil").getMethod("apiCreateLibrary",String.class).invoke(null,"kernel32");
            return lib.getFunctionAddress("CloseHandle");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            return 0;
        }
    }
    /** Without CloseHandle the handle stays open until the process exits. */
    static void close(long handle){
        if(handle!=0&&CLOSE!=0)JNI.callPI(handle,CLOSE);
    }
}
