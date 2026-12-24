package vesper.engine;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.class_1044;
import net.minecraft.class_1059;
import net.minecraft.class_10859;
import net.minecraft.class_10868;
import net.minecraft.class_276;
import net.minecraft.class_290;
import net.minecraft.class_310;
import net.minecraft.class_4604;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL31C;
import vesper.engine.vulkan.FrameDemand;
import vesper.engine.vulkan.GlShare;
import vesper.engine.vulkan.OutputMode;
import vesper.engine.vulkan.SharedImages;
import vesper.engine.vulkan.SharedPresenter;
import vesper.engine.vulkan.TerrainFeed;
import vesper.engine.vulkan.TerrainPlan;

/**
 * vkterrain's game-side inputs (Minecraft 1.21.11, render thread only): the culling frustum's camera-relative clip
 * matrix, the camera position, the terrain vertex format and the block atlas pixels. Kept apart from VkTerrain so the
 * unit check never loads a Minecraft or GL class. Every failure here is reported by VkTerrain and stops the module.
 */
final class VkTerrainGame{
    private VkTerrainGame(){}

    // ---- camera ----
    /** Frustum.positionProjectionMatrix (projection * view rotation; camera-relative positions to GL clip space). */
    private static Field frustumMatrix;
    private static boolean frustumFieldMissing;
    private static float[] pendingClip;

    /** WorldRenderer.updateCamera HEAD: this frame's culling frustum. */
    static void frustum(Object frustum){
        VkTerrain.cameraHooked=true;
        if(frustumFieldMissing||!(frustum instanceof class_4604))return;
        try{
            if(frustumMatrix==null){
                Field f=class_4604.class.getDeclaredField("field_40824");
                f.setAccessible(true);
                frustumMatrix=f;
            }
            Matrix4f m=(Matrix4f)frustumMatrix.get(frustum);
            if(m==null)return;
            float[] clip=new float[16];
            m.get(clip);
            pendingClip=clip;
        }catch(ReflectiveOperationException|RuntimeException e){
            frustumFieldMissing=true;
            VkTerrain.cameraStatus="frustum matrix unavailable: "+e;
        }
    }

    /**
     * WorldRenderer.renderBlockLayers HEAD: the camera position the sections are drawn relative to. False when there is no
     * camera, or (output frame) none that is exactly the one the game draws this frame with.
     */
    static boolean camera(double x,double y,double z){
        float[] clip=pendingClip;
        if(clip!=null&&VkTerrain.OUTPUT==OutputMode.FRAME)clip=drawnWith(clip);
        if(clip==null)return false;
        VkTerrain.FEED.camera(new TerrainFeed.Camera(clip,x,y,z));
        VkTerrain.cameraStatus="ok";
        return true;
    }

    /**
     * projection * view as this frame's OpenGL terrain uses them. The frustum's own matrix will not do: it is made without
     * view bobbing and with at least the field of view from the options, so its picture would not line up. The projection
     * exists only in a uniform buffer; reading it back costs a synchronous GL call per frame (not measured).
     * Null when the view is not the frustum's (a frozen debug frustum, a screen without a world camera): that frame is left out.
     */
    private static float[] drawnWith(float[] frustum){
        float[] view=new float[16];
        RenderSystem.getModelViewMatrix().get(view);
        if(!TerrainPlan.sameView(frustum,view)){
            VkTerrain.cameraStatus="the frustum belongs to another view: frame left out";
            return null;
        }
        float[] clip=TerrainPlan.mul(projection(),view);
        double[] wide=new double[16];
        for(int i=0;i<16;i++)wide[i]=clip[i];
        double[] depth=VesperHizCull.depthModel(wide);
        if(depth==null||!VesperHizCull.glDepthConvention(depth))
            throw new IllegalStateException("the game's projection is not a perspective with OpenGL's depth range");
        return clip;
    }

    private static Field bufferId;
    private static float[] projection(){
        GpuBufferSlice slice=RenderSystem.getProjectionMatrixBuffer();
        if(slice==null||!(slice.buffer() instanceof class_10859 buffer)||slice.length()<64)
            throw new IllegalStateException("the game's projection buffer is not readable");
        int id;
        try{
            if(bufferId==null){
                Field f=class_10859.class.getDeclaredField("field_57842");
                f.setAccessible(true);
                bufferId=f;
            }
            id=bufferId.getInt(buffer);
        }catch(ReflectiveOperationException e){
            throw new IllegalStateException("the game's projection buffer has no OpenGL name: "+e);
        }
        float[] p=new float[16];
        int bound=GL11C.glGetInteger(GL31C.GL_COPY_READ_BUFFER);
        try{
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER,id);
            GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER,slice.offset(),p);
        }finally{
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER,bound);
        }
        return p;   // a refused read leaves zeros, which the depth check above does not accept
    }

    /** Output frame: into the framebuffer the game is drawing its world into. */
    static void compose(VkTerrainOutput output){
        class_276 frame=class_310.method_1551().method_1522();
        if(frame==null||!(frame.method_30277() instanceof class_10868 color)||!(frame.method_30278() instanceof class_10868 depth))
            throw new IllegalStateException("the game's framebuffer has no OpenGL colour and depth textures");
        output.compose(color.method_68427(),depth.method_68427(),color.getWidth(0),color.getHeight(0));
    }

    // ---- output in the game's window ----
    /** Render thread, game context current. Throws IllegalStateException with the reason when the driver cannot do it. */
    static void openOutput(OutputMode mode){
        String problem=GlShare.problem();
        if(problem!=null)throw new IllegalStateException(problem);
        SharedPresenter.GlDevice gpu=GlShare.device();
        SharedImages.Exchange exchange=new SharedImages.Exchange();
        long window=GLFW.glfwGetCurrentContext();
        FrameDemand demand=mode==OutputMode.FRAME?new FrameDemand():null;
        VkTerrain.startOutput(new VkTerrainOutput(mode,new GlShare(exchange),(w,h)->GLFW.glfwGetFramebufferSize(window,w,h),
                        demand,VkTerrain.waitNs()),
                (state,scene)->new SharedPresenter(VkDevice.options(),state,scene,gpu,exchange,demand)::session);
    }

    // ---- vertex format ----
    /**
     * The game's terrain vertex layout with this stride and position offset: the 1.21.11 formats with position, color,
     * uv0 and uv2 (POSITION_COLOR_TEXTURE_LIGHT and ..._NORMAL), whichever matches; null if none does.
     */
    static TerrainFeed.Layout layout(int stride,int position){
        for(VertexFormat f:new VertexFormat[]{class_290.field_20888,class_290.field_1590}){
            TerrainFeed.Layout l=layoutOf(f);
            if(l!=null&&l.stride()==stride&&l.position()==position)return l;
        }
        return null;
    }

    static TerrainFeed.Layout layoutOf(VertexFormat f){
        if(f==null)return null;
        VertexFormatElement pos=VertexFormatElement.POSITION, color=VertexFormatElement.COLOR, uv0=VertexFormatElement.UV0,
                uv2=VertexFormatElement.UV2;
        if(!f.contains(pos)||!f.contains(color)||!f.contains(uv0)||!f.contains(uv2))return null;
        if(pos.type()!=VertexFormatElement.Type.FLOAT||pos.count()!=3)return null;
        if(color.type()!=VertexFormatElement.Type.UBYTE||color.count()!=4)return null;
        if(uv0.type()!=VertexFormatElement.Type.FLOAT||uv0.count()!=2)return null;
        if(uv2.type()!=VertexFormatElement.Type.SHORT||uv2.count()!=2)return null;
        try{
            return new TerrainFeed.Layout(f.getVertexSize(),f.getOffset(pos),f.getOffset(color),f.getOffset(uv0),f.getOffset(uv2));
        }catch(IllegalArgumentException e){
            return null;
        }
    }

    // ---- block atlas ----
    static final int CHECK_EVERY=32, MAX_LEVELS=16;
    private static int atlasGlId=-1;
    static void invalidateAtlas(){atlasGlId=-1;ticks=0;}
    static boolean needsAtlas(int id){return id>0&&id!=atlasGlId;}
    static void atlasRead(int id){atlasGlId=id;}

    static boolean withinBudget(long texels){
        if(texels<=(128L<<20)/4)return true;
        VkTerrain.atlasStatus="skipped atlas exceeding 128 MiB readback budget";
        return false;
    }
    static int atlasBytes(long texels){
        if(texels<=0||texels>(128L<<20)/4)throw new IllegalArgumentException("atlas exceeds 128 MiB readback budget");
        return (int)(texels*4);
    }
    private static long ticks;

    /**
     * A recovered presenter has nothing: read the atlas again on the next check and rebuild the chunks, as F3+A does
     * (WorldRenderer.reload; Sodium hooks the same method). swapBuffers HEAD, outside world rendering.
     */
    static void resupply(){
        invalidateAtlas();
        class_310 client=class_310.method_1551();
        if(client!=null&&client.field_1687!=null&&client.field_1769!=null)client.field_1769.method_3279();
    }

    /**
     * Every CHECK_EVERY frames: if the block atlas has a GL texture the scene has not seen, read its mip chain back
     * (RGBA8) and hand it to the feed. GL state touched here (texture binding, pack buffer, pack pixel store) is
     * restored exactly, so Blaze3D's cached state stays true.
     */
    static void atlas(TerrainFeed feed){
        if(ticks++%CHECK_EVERY!=0)return;
        class_310 client=class_310.method_1551();
        if(client==null||client.method_1531()==null)return;
        class_1044 texture=client.method_1531().method_4619(class_1059.field_5275);
        if(texture==null)return;
        GpuTexture gpu=texture.method_68004();
        if(!(gpu instanceof class_10868 gl))return;
        int id=gl.method_68427();
        if(!needsAtlas(id))return;
        int boundTexture=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int packBuffer=GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        int alignment=GL11C.glGetInteger(GL11C.GL_PACK_ALIGNMENT), rowLength=GL11C.glGetInteger(GL11C.GL_PACK_ROW_LENGTH),
                skipRows=GL11C.glGetInteger(GL11C.GL_PACK_SKIP_ROWS), skipPixels=GL11C.glGetInteger(GL11C.GL_PACK_SKIP_PIXELS);
        int[] widths, heights;
        ByteBuffer pixels;
        try{
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,0);
            GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT,4);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH,0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS,0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS,0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,id);
            int maxLevel=Math.max(0,Math.min(MAX_LEVELS-1,GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D,GL12C.GL_TEXTURE_MAX_LEVEL)));
            int[] w=new int[maxLevel+1], h=new int[maxLevel+1];
            int levels=0;
            long texels=0;
            for(int level=0;level<=maxLevel;level++){
                int lw=GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D,level,GL11C.GL_TEXTURE_WIDTH);
                int lh=GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D,level,GL11C.GL_TEXTURE_HEIGHT);
                if(lw<=0||lh<=0)break;
                w[level]=lw;
                h[level]=lh;
                texels+=(long)lw*lh;
                if(!withinBudget(texels))return;
                levels++;
            }
            if(levels==0){VkTerrain.atlasStatus="atlas texture "+id+" has no level 0";return;}
            widths=java.util.Arrays.copyOf(w,levels);
            heights=java.util.Arrays.copyOf(h,levels);
            pixels=ByteBuffer.allocateDirect(atlasBytes(texels)).order(ByteOrder.nativeOrder());
            long at=0;
            for(int level=0;level<levels;level++){
                pixels.position((int)(at*4));
                GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D,level,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,pixels);
                at+=(long)widths[level]*heights[level];
            }
            pixels.position(0);
        }finally{
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,boundTexture);
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,packBuffer);
            GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT,alignment);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH,rowLength);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS,skipRows);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS,skipPixels);
        }
        feed.atlas(widths,heights,pixels);
        atlasRead(id);
        VkTerrain.atlasStatus="read "+widths[0]+"x"+heights[0]+" with "+widths.length+" level(s) from GL texture "+id;
    }
}
