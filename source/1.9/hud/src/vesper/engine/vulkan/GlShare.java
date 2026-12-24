package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import org.lwjgl.opengl.EXTMemoryObject;
import org.lwjgl.opengl.EXTMemoryObjectWin32;
import org.lwjgl.opengl.EXTSemaphore;
import org.lwjgl.opengl.EXTSemaphoreWin32;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Platform;

/**
 * The OpenGL side of SharedPresenter: imports the shared images and copies the newest finished one into a framebuffer.
 * Render thread with the game's context current. Every piece of GL state touched is put back, so the game's own state
 * cache stays true. Loaded only when the game-window output is switched on.
 */
public final class GlShare implements GlOutput{
    private final SharedImages.Exchange exchange;
    private SharedImages images;
    private final int[] memory=new int[SharedRing.SLOTS], textures=new int[SharedRing.SLOTS], ready=new int[SharedRing.SLOTS],
            released=new int[SharedRing.SLOTS];
    private int framebuffer;
    private boolean checked;
    private final int[] noBuffers=new int[0], one=new int[1], layout={EXTSemaphore.GL_LAYOUT_TRANSFER_SRC_EXT};
    private final int[] box=new int[4];
    private final SharedSync sync;

    public GlShare(SharedImages.Exchange exchange){this(exchange,UnaryOperator.identity());}
    /** `wrap` lets SharedProbe make a driver call fail. */
    GlShare(SharedImages.Exchange exchange,UnaryOperator<SharedSync.Driver> wrap){
        this.exchange=exchange;
        sync=new SharedSync(wrap.apply(new Semaphores()));
    }

    private final class Semaphores implements SharedSync.Driver{
        @Override public void signalReleased(int slot){
            one[0]=textures[slot];
            EXTSemaphore.glSignalSemaphoreEXT(released[slot],noBuffers,one,layout);
        }
        @Override public void waitReady(int slot){
            one[0]=textures[slot];
            EXTSemaphore.glWaitSemaphoreEXT(ready[slot],noBuffers,one,layout);
        }
        @Override public void flush(){GL11C.glFlush();}
        @Override public int error(){return GL11C.glGetError();}
    }

    /** Why this context cannot show Vulkan's images, or null when it can. */
    public static String problem(){
        if(Platform.get()!=Platform.WINDOWS)return "only implemented for Windows";
        GLCapabilities caps=GL.getCapabilities();
        List<String> missing=new ArrayList<>();
        if(!caps.GL_EXT_memory_object)missing.add("GL_EXT_memory_object");
        if(!caps.GL_EXT_memory_object_win32)missing.add("GL_EXT_memory_object_win32");
        if(!caps.GL_EXT_semaphore)missing.add("GL_EXT_semaphore");
        if(!caps.GL_EXT_semaphore_win32)missing.add("GL_EXT_semaphore_win32");
        return missing.isEmpty()?null:"the OpenGL driver has no "+String.join(", ",missing);
    }

    /** Which GPU and driver this context uses. */
    public static SharedPresenter.GlDevice device(){
        ByteBuffer uuid=MemoryUtil.memCalloc(SharedStructs.UUID_BYTES);
        try{
            int n=Math.min(16,GL11C.glGetInteger(EXTMemoryObject.GL_NUM_DEVICE_UUIDS_EXT));
            List<byte[]> devices=new ArrayList<>();
            for(int i=0;i<n;i++){
                EXTMemoryObject.glGetUnsignedBytei_vEXT(EXTMemoryObject.GL_DEVICE_UUID_EXT,i,uuid);
                devices.add(copy(uuid));
            }
            EXTMemoryObject.glGetUnsignedBytevEXT(EXTMemoryObject.GL_DRIVER_UUID_EXT,uuid);
            return new SharedPresenter.GlDevice(devices,copy(uuid));
        }finally{
            MemoryUtil.memFree(uuid);
        }
    }
    private static byte[] copy(ByteBuffer b){
        byte[] out=new byte[SharedStructs.UUID_BYTES];
        for(int i=0;i<out.length;i++)out[i]=b.get(i);
        return out;
    }

    /**
     * False when there is nothing to show: the target is then untouched. Throws when the driver refuses a step; these
     * images are then let go of and never shown again, because their semaphores can no longer be trusted.
     */
    @Override public boolean show(int target,OutputMode mode,int width,int height){
        try{
            return showNewest(target,mode,width,height);
        }catch(RuntimeException|LinkageError e){
            close();
            throw e;
        }
    }

    private boolean showNewest(int target,OutputMode mode,int width,int height){
        SharedImages current=exchange.current();
        if(current!=images){
            close();
            // Losing the claim means the presenter has just retired them; the next frame sees what replaced them.
            if(current!=null&&current.claim())adopt(current);
        }
        if(images==null)return false;
        sync.advance(images.ring);
        int shown=sync.shown();
        mode.box(width,height,box);
        if(shown<0||box[2]==0)return false;
        // The copy runs every game frame and asking for errors can stall the driver: only the first one of each set of
        // images is checked. The semaphores are checked every time (SharedSync).
        if(!checked)sync.drainErrors();
        blit(target,shown);
        if(!checked)sync.requireNoError("copying a shared image");
        checked=true;
        return true;
    }

    private void blit(int target,int shown){
        int read=GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING), draw=GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean scissor=GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
        try{
            if(scissor)GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER,framebuffer);
            GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER,GL30C.GL_COLOR_ATTACHMENT0,GL11C.GL_TEXTURE_2D,textures[shown],0);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER,target);
            // Row 0 is the top row in Vulkan and the bottom row in OpenGL: read it upside down.
            GL30C.glBlitFramebuffer(0,images.height,images.width,0,box[0],box[1],box[0]+box[2],box[1]+box[3],
                    GL11C.GL_COLOR_BUFFER_BIT,GL11C.GL_LINEAR);
        }finally{
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER,read);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER,draw);
            if(scissor)GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
        }
    }

    private void adopt(SharedImages s){
        sync.drainErrors();
        int bound=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        images=s;
        try{
            framebuffer=GL30C.glGenFramebuffers();
            for(int i=0;i<SharedRing.SLOTS;i++){
                memory[i]=EXTMemoryObject.glCreateMemoryObjectsEXT();
                EXTMemoryObject.glMemoryObjectParameteriEXT(memory[i],EXTMemoryObject.GL_DEDICATED_MEMORY_OBJECT_EXT,GL11C.GL_TRUE);
                EXTMemoryObjectWin32.glImportMemoryWin32HandleEXT(memory[i],s.bytes[i],EXTMemoryObjectWin32.GL_HANDLE_TYPE_OPAQUE_WIN32_EXT,s.memory[i]);
                textures[i]=GL11C.glGenTextures();
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,textures[i]);
                EXTMemoryObject.glTexStorageMem2DEXT(GL11C.GL_TEXTURE_2D,1,GL11C.GL_RGBA8,s.width,s.height,memory[i],0L);
                ready[i]=semaphore(s.ready[i]);
                released[i]=semaphore(s.released[i]);
            }
            sync.requireNoError("importing the shared images");
        }finally{
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,bound);
            s.closeHandles(Win32Handles::close);
        }
    }
    private static int semaphore(long handle){
        int s=EXTSemaphore.glGenSemaphoresEXT();
        EXTSemaphoreWin32.glImportSemaphoreWin32HandleEXT(s,EXTSemaphoreWin32.GL_HANDLE_TYPE_OPAQUE_WIN32_EXT,handle);
        return s;
    }

    /** Lets go of the imported images; a later show() imports the current ones again. */
    @Override public void close(){
        images=null;
        sync.reset();
        checked=false;
        for(int i=0;i<SharedRing.SLOTS;i++){
            if(textures[i]!=0){GL11C.glDeleteTextures(textures[i]);textures[i]=0;}
            if(memory[i]!=0){EXTMemoryObject.glDeleteMemoryObjectsEXT(memory[i]);memory[i]=0;}
            if(ready[i]!=0){EXTSemaphore.glDeleteSemaphoresEXT(ready[i]);ready[i]=0;}
            if(released[i]!=0){EXTSemaphore.glDeleteSemaphoresEXT(released[i]);released[i]=0;}
        }
        if(framebuffer!=0){GL30C.glDeleteFramebuffers(framebuffer);framebuffer=0;}
    }
}
