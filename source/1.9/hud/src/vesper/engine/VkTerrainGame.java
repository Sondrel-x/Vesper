package vesper.engine;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.class_1044;
import net.minecraft.class_1058;
import net.minecraft.class_1059;
import net.minecraft.class_11515;
import net.minecraft.class_11531;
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
import vesper.engine.bridge.TerrainHandover;
import vesper.engine.vulkan.FrameDemand;
import vesper.engine.vulkan.GlRead;
import vesper.engine.vulkan.GlShare;
import vesper.engine.vulkan.OutputMode;
import vesper.engine.vulkan.SharedImages;
import vesper.engine.vulkan.SharedPresenter;
import vesper.engine.vulkan.TerrainFeed;
import vesper.engine.vulkan.TerrainPlan;

/**
 * vkterrain's game-side inputs (Minecraft 1.21.11, render thread only): the culling frustum's camera-relative clip
 * matrix, the camera position, the light texture and fog, the terrain vertex format and the block atlas pixels.
 * Kept apart from VkTerrain so the unit check never loads a Minecraft or GL class. Every failure here is reported by
 * VkTerrain and stops the module.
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
        boolean exact=VkTerrain.OUTPUT==OutputMode.FRAME;
        if(clip!=null&&exact)clip=drawnWith(clip);
        if(clip==null)return false;
        // Before the frame's lists are published: the picture has to show the animation frames the game draws with.
        if(exact)animation(VkTerrain.FEED);
        VkTerrain.FEED.camera(new TerrainFeed.Camera(clip,x,y,z,exact?light():TerrainFeed.Light.APPROXIMATE,exact?filter():TerrainFeed.Filter.PLAIN));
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

    /**
     * The light texture and fog this frame's OpenGL terrain is about to be drawn with. The game has drawn the light texture
     * (time of day, night vision, darkness, flicker) at the start of the frame. Both are read back every frame, because
     * nothing outside the game's classes says when they change; what that costs has not been measured. The fog uniforms
     * start with the colour and the four distances, in TerrainFeed.Light's order.
     */
    private static TerrainFeed.Light light(){
        GpuTextureView view=class_310.method_1551().field_1773.method_22974().method_71650();
        if(view==null||!(view.texture() instanceof class_10868 texture))
            throw new IllegalStateException("the game's light texture is not an OpenGL texture");
        return new TerrainFeed.Light(GlRead.lightmap(texture.method_68427()),
                floats(RenderSystem.getShaderFog(),TerrainFeed.Light.FOG,"the game's fog buffer"));
    }

    /** The game's texture filtering: supersampling as this frame's shader is told, anisotropy as its terrain sampler gets it. */
    private static TerrainFeed.Filter filter(){
        GpuBuffer globals=RenderSystem.getGlobalSettingsUniform();
        if(globals==null)throw new IllegalStateException("the game's globals buffer does not exist");
        float rgss=floats(globals.slice(GlRead.USE_RGSS,4),1,"the game's globals buffer")[0];
        return new TerrainFeed.Filter(Float.floatToRawIntBits(rgss)!=0,class_310.method_1551().field_1690.method_76248());
    }

    private static float[] projection(){return floats(RenderSystem.getProjectionMatrixBuffer(),16,"the game's projection buffer");}

    private static Field bufferId;
    private static float[] floats(GpuBufferSlice slice,int count,String what){
        if(slice==null||!(slice.buffer() instanceof class_10859 buffer)||slice.length()<4L*count)
            throw new IllegalStateException(what+" is not readable");
        int id;
        try{
            if(bufferId==null){
                Field f=class_10859.class.getDeclaredField("field_57842");
                f.setAccessible(true);
                bufferId=f;
            }
            id=bufferId.getInt(buffer);
        }catch(ReflectiveOperationException e){
            throw new IllegalStateException(what+" has no OpenGL name: "+e);
        }
        return GlRead.floats(id,slice.offset(),count,what);
    }

    /** The terrain layers of a group, as TerrainHandover bits; 0 if it has neither solid nor cutout. */
    static int layers(Object group){
        class_11531 g=(class_11531)group;
        int layers=0;
        for(class_11515 l:g.method_72167())
            layers|=l==class_11515.field_60923?TerrainHandover.SOLID:l==class_11515.field_60925?TerrainHandover.CUTOUT:TerrainHandover.OTHER;
        if((layers&(TerrainHandover.SOLID|TerrainHandover.CUTOUT))==0)return 0;
        return g.method_72168()==class_310.method_1551().method_1522()?layers:layers|TerrainHandover.OTHER;
    }

    /** Output frame: into the framebuffer the game is drawing its world into. True = the picture is in it. */
    static boolean compose(VkTerrainOutput output,boolean alone){
        class_276 frame=class_310.method_1551().method_1522();
        if(frame==null||!(frame.method_30277() instanceof class_10868 color)||!(frame.method_30278() instanceof class_10868 depth))
            throw new IllegalStateException("the game's framebuffer has no OpenGL colour and depth textures");
        return output.compose(color.method_68427(),depth.method_68427(),color.getWidth(0),color.getHeight(0),alone);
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
    static void invalidateAtlas(){
        atlasGlId=-1;
        ticks=0;
        atlasVersion=0;
        animatedRects=new int[0];
        heldAnimation=null;
    }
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
        class_1044 texture=atlasTexture();
        int id=glId(texture);
        if(!needsAtlas(id))return;
        int[] widths, heights;
        ByteBuffer pixels;
        try(GlRead.Pack pack=new GlRead.Pack(id)){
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
        }
        atlasVersion=feed.atlas(widths,heights,pixels);
        atlasRead(id);
        animatedRects=TerrainFeed.animationRects(animatedSprites(texture,widths[0],heights[0]),widths,heights);
        heldAnimation=null;
        animationDrawn=false;   // what is drawn so far is in the readback
        VkTerrain.atlasStatus="read "+widths[0]+"x"+heights[0]+" with "+widths.length+" level(s) from GL texture "+id
                +", animated parts "+animatedRects.length/TerrainFeed.Animation.INTS;
    }
    private static class_1044 atlasTexture(){
        class_310 client=class_310.method_1551();
        return client==null||client.method_1531()==null?null:client.method_1531().method_4619(class_1059.field_5275);
    }
    /** 0 = none (not made yet, or not an OpenGL texture). */
    private static int glId(class_1044 texture){
        if(texture==null)return 0;
        GpuTexture gpu=texture.method_68004();
        return gpu instanceof class_10868 gl?gl.method_68427():0;
    }
    /** The atlas the game draws with now is the one the feed was given (after a reload it is not, until the next readback). */
    static boolean atlasCurrent(){return atlasGlId>0&&glId(atlasTexture())==atlasGlId;}

    // ---- animated textures ----
    /** The feed's version of the last readback, the animated parts on every mip level, and what they held when last sent. */
    private static long atlasVersion;
    private static int[] animatedRects=new int[0];
    private static ByteBuffer heldAnimation;
    private static boolean animationDrawn;
    private static Field atlasSprites, spritePadding;
    private static java.lang.reflect.Method spriteAnimated;

    /** The game has drawn animation frames into an atlas. */
    static void animated(Object atlas){if(atlas==atlasTexture())animationDrawn=true;}

    /**
     * The animated parts of the atlas as the game has just drawn them (it blends some between two frames, so they are read
     * back, not worked out again). Nothing is read while nothing was drawn, and nothing is sent when nothing changed.
     */
    static void animation(TerrainFeed feed){
        if(!animationDrawn||atlasVersion==0||animatedRects.length==0||!atlasCurrent())return;
        animationDrawn=false;
        ByteBuffer now=GlRead.parts(atlasGlId,animatedRects);
        if(now.equals(heldAnimation))return;
        heldAnimation=now;
        feed.animation(atlasVersion,animatedRects,now);
    }

    /** {x, y, width, height} on level 0 of every animated sprite with its padding: the game draws that border as well. */
    private static List<int[]> animatedSprites(class_1044 atlas,int width,int height){
        List<int[]> out=new ArrayList<>();
        try{
            if(atlasSprites==null){
                Field sprites=class_1059.class.getDeclaredField("field_5280"), padding=class_1058.class.getDeclaredField("field_64248");
                sprites.setAccessible(true);
                padding.setAccessible(true);
                java.lang.reflect.Method moves=class_1058.class.getDeclaredMethod("method_76321");
                moves.setAccessible(true);
                spriteAnimated=moves;
                spritePadding=padding;
                atlasSprites=sprites;
            }
            for(Object o:((Map<?,?>)atlasSprites.get(atlas)).values()){
                if(!(o instanceof class_1058 s)||!(boolean)spriteAnimated.invoke(s))continue;
                int pad=spritePadding.getInt(s);
                int x0=Math.min(s.method_35806(),Math.round(s.method_4594()*width)-pad), x1=Math.round(s.method_4577()*width)+pad;
                int y0=Math.min(s.method_35807(),Math.round(s.method_4593()*height)-pad), y1=Math.round(s.method_4575()*height)+pad;
                x0=Math.max(0,x0);
                y0=Math.max(0,y0);
                out.add(new int[]{x0,y0,Math.min(width,x1)-x0,Math.min(height,y1)-y0});
            }
        }catch(ReflectiveOperationException e){
            throw new IllegalStateException("the block atlas does not say which textures are animated: "+e);
        }
        return out;
    }
}
