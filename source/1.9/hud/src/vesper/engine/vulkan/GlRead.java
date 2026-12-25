package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.util.Arrays;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

/**
 * Small reads of the game's OpenGL objects by name. Each waits until OpenGL has finished writing the object (cost not
 * measured). State touched is put back. A read the driver refuses leaves its marker values behind and is reported as an
 * IllegalStateException; asking for the OpenGL error instead would take errors the game wants to see. Render thread only.
 */
public final class GlRead{
    private GlRead(){}
    /** Byte offset of UseRgss (an int) in the game's Globals block; SharedLightProbe checks it against the game's shader. */
    public static final int USE_RGSS=52;

    /** Tightly packed reads into memory while open. */
    public static final class Pack implements AutoCloseable{
        private static final int[] NAMES={GL11C.GL_PACK_ALIGNMENT,GL11C.GL_PACK_ROW_LENGTH,GL11C.GL_PACK_SKIP_ROWS,
                GL11C.GL_PACK_SKIP_PIXELS,GL11C.GL_PACK_SWAP_BYTES};
        private final int buffer=GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING), texture=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        private final int[] old=new int[NAMES.length];
        /** Also binds `texture` to the active unit. */
        public Pack(int texture){
            for(int i=0;i<NAMES.length;i++)old[i]=GL11C.glGetInteger(NAMES[i]);
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,0);
            for(int name:NAMES)GL11C.glPixelStorei(name,name==GL11C.GL_PACK_ALIGNMENT?4:0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,texture);
        }
        @Override public void close(){
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,texture);
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,buffer);
            for(int i=0;i<NAMES.length;i++)GL11C.glPixelStorei(NAMES[i],old[i]);
        }
    }

    /** The game's 16x16 light texture as TerrainFeed.Light wants it. */
    public static byte[] lightmap(int texture){
        byte[] out=new byte[TerrainFeed.Light.BYTES];
        ByteBuffer pixels=MemoryUtil.memCalloc(out.length);
        try(Pack pack=new Pack(texture)){
            int w=GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D,0,GL11C.GL_TEXTURE_WIDTH), h=GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D,0,GL11C.GL_TEXTURE_HEIGHT);
            if(w!=TerrainFeed.Light.SIZE||h!=TerrainFeed.Light.SIZE)throw new IllegalStateException("the game's light texture is "+w+"x"+h+", not 16x16");
            GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D,0,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,pixels);
            pixels.get(0,out);
        }finally{
            MemoryUtil.memFree(pixels);
        }
        // Its alpha is 1 everywhere, so all zero means nothing was written.
        if(Arrays.equals(out,new byte[out.length]))throw new IllegalStateException("the game's light texture is not readable");
        return out;
    }

    /**
     * Parts of an RGBA texture: rects = {mip level, x, y, width, height} each, the result their texels in that order, tightly
     * packed. All parts are copied into one buffer first, so OpenGL is waited for once, not once per part.
     */
    public static ByteBuffer parts(int texture,int[] rects){
        int bytes=Math.toIntExact(TerrainFeed.texels(rects)*4);
        ByteBuffer out=ByteBuffer.allocateDirect(bytes).order(java.nio.ByteOrder.nativeOrder());
        MemoryUtil.memSet(MemoryUtil.memAddress(out),MARKER,bytes);
        int read=GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING), framebuffer=GL30C.glGenFramebuffers(), buffer=GL15C.glGenBuffers();
        try(Pack pack=new Pack(GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D))){
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,buffer);
            GL15C.glBufferData(GL21C.GL_PIXEL_PACK_BUFFER,out,GL15C.GL_STREAM_READ);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER,framebuffer);
            int level=-1;
            long at=0;
            for(int i=0;i<rects.length;i+=TerrainFeed.Animation.INTS){
                if(rects[i]!=level){
                    level=rects[i];
                    GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER,GL30C.GL_COLOR_ATTACHMENT0,GL11C.GL_TEXTURE_2D,texture,level);
                    if(GL30C.glCheckFramebufferStatus(GL30C.GL_READ_FRAMEBUFFER)!=GL30C.GL_FRAMEBUFFER_COMPLETE)
                        throw new IllegalStateException("level "+level+" of the block atlas is not readable");
                }
                GL11C.glReadPixels(rects[i+1],rects[i+2],rects[i+3],rects[i+4],GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,at);
                at+=4L*rects[i+3]*rects[i+4];
            }
            GL15C.glGetBufferSubData(GL21C.GL_PIXEL_PACK_BUFFER,0,out);
        }finally{
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER,read);
            GL30C.glDeleteFramebuffers(framebuffer);
            GL15C.glDeleteBuffers(buffer);
        }
        for(int i=0;i<bytes;i++)if(out.get(i)!=MARKER)return out;
        throw new IllegalStateException("the animated parts of the block atlas are not readable");
    }
    private static final byte MARKER=(byte)0xA7;

    /** `count` floats at byte `offset` of a buffer object. */
    public static float[] floats(int buffer,long offset,int count,String what){
        float[] out=new float[count];
        Arrays.fill(out,Float.NaN);
        int bound=GL11C.glGetInteger(GL31C.GL_COPY_READ_BUFFER);
        try{
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER,buffer);
            GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER,offset,out);
        }finally{
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER,bound);
        }
        for(float f:out)if(Float.isNaN(f))throw new IllegalStateException(what+" is not readable");
        return out;
    }
}
