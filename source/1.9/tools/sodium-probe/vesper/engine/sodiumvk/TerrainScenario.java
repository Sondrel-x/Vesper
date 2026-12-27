package vesper.engine.sodiumvk;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Random;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.gl.arena.GlBufferArena;
import net.caffeinemc.mods.sodium.client.gl.arena.GlBufferSegment;
import net.caffeinemc.mods.sodium.client.gl.arena.PendingUpload;
import net.caffeinemc.mods.sodium.client.gl.arena.staging.FallbackStagingBuffer;
import net.caffeinemc.mods.sodium.client.gl.arena.staging.StagingBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformBool;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformFloat;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformFloat2v;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformInt;
import net.caffeinemc.mods.sodium.client.gui.SodiumOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortItemsProvider;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkFogMode;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderFogComponent;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderTextureSlot;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.caffeinemc.mods.sodium.client.util.NativeBuffer;
import net.minecraft.class_1011;
import net.minecraft.class_12137;
import net.minecraft.class_4076;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;
import vesper.engine.vulkan.QuadIndices;
import vesper.engine.vulkan.SodiumTerrainGpu;
import vesper.engine.vulkan.VulkanGpu;

/**
 * The same made-up terrain, put into Sodium's region buffers by Sodium's own encoder, arenas, tables and visible lists, and drawn
 * by Sodium's own renderer and shader on OpenGL or by SodiumTerrain on Vulkan. SodiumTerrainProbe loads this once for each and
 * compares what run() returns: colour, depth and the list of draws of every picture.
 *
 * On OpenGL one method of Sodium's renderer is replaced (OpenGl.begin): where it asks the running game for textures, sizes and
 * settings, it gets the ones here. Its shader, its draw lists and its draws are untouched.
 */
public final class TerrainScenario{
    private TerrainScenario(){}

    static final int W=320, H=240, ATLAS=256, MIPS=5, SKY=0xFF8FB3E0;
    /** In place of System.currentTimeMillis in RenderRegion and DefaultChunkRenderer. */
    static long clock;
    public static long now(){return clock;}

    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    // ---------------------------------------------------------------- the two sides

    private record View(float fadeMillis,boolean supersample,float insetX,float insetY){}
    private interface Side{
        ChunkRenderer renderer();
        class_12137 sampler();
        void view(View v);
        void clear();
        byte[] color();
        byte[] depth();
        void send();
        /** first index, indices, first vertex of every draw of the regions just drawn. */
        int[] draws(List<ChunkRenderList> lists,TerrainRenderPass pass,CameraTransform camera,boolean sorted);
        void close(CommandList c);
    }

    static ByteBuffer direct(byte[] b){return ByteBuffer.allocateDirect(b.length).order(ByteOrder.nativeOrder()).put(b).flip();}
    /** Every texel of every level its own colour. Alpha: a third empty, a third full, a third anything. */
    private static byte[] atlas(int mip){
        Random r=new Random(100+mip);
        byte[] b=new byte[(ATLAS>>mip)*(ATLAS>>mip)*4];
        r.nextBytes(b);
        for(int i=3;i<b.length;i+=4)switch(r.nextInt(3)){case 0->b[i]=0;case 1->b[i]=(byte)255;default->{}}
        // One tile is white, for wall().
        int tile=16>>mip, row=(ATLAS>>mip)*4;
        for(int y=0;y<tile;y++)Arrays.fill(b,y*row,y*row+4*tile,(byte)255);
        return b;
    }
    static byte[] light(){
        byte[] b=new byte[16*16*4];
        new Random(99).nextBytes(b);
        for(int i=0;i<b.length;i++)b[i]=i%4==3?(byte)255:(byte)(96+(b[i]&127));
        return b;
    }

    private static final class OpenGl extends DefaultChunkRenderer implements Side{
        private final int framebuffer=GL33C.glGenFramebuffers(), color=GL33C.glGenTextures(), depth=GL33C.glGenTextures(), atlas=GL33C.glGenTextures(), light=GL33C.glGenTextures(),
                smooth=GL33C.glGenSamplers(), flat=GL33C.glGenSamplers();
        private View view;
        OpenGl(){
            super(RenderDevice.INSTANCE,ChunkMeshFormats.COMPACT);
            GL33C.glActiveTexture(GL33C.GL_TEXTURE0);
            image(color,GL33C.GL_RGBA8,W,H,0,GL33C.GL_RGBA,GL33C.GL_UNSIGNED_BYTE,null);
            image(depth,GL33C.GL_DEPTH_COMPONENT32F,W,H,0,GL33C.GL_DEPTH_COMPONENT,GL33C.GL_FLOAT,null);
            for(int m=0;m<MIPS;m++)image(atlas,GL33C.GL_RGBA8,ATLAS>>m,ATLAS>>m,m,GL33C.GL_RGBA,GL33C.GL_UNSIGNED_BYTE,direct(atlas(m)));
            GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D,GL33C.GL_TEXTURE_MAX_LEVEL,MIPS-1);
            image(light,GL33C.GL_RGBA8,16,16,0,GL33C.GL_RGBA,GL33C.GL_UNSIGNED_BYTE,direct(light()));
            GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D,GL33C.GL_TEXTURE_MAX_LEVEL,0);
            for(int s:new int[]{smooth,flat}){
                GL33C.glSamplerParameteri(s,GL33C.GL_TEXTURE_WRAP_S,GL33C.GL_CLAMP_TO_EDGE);
                GL33C.glSamplerParameteri(s,GL33C.GL_TEXTURE_WRAP_T,GL33C.GL_CLAMP_TO_EDGE);
                GL33C.glSamplerParameteri(s,GL33C.GL_TEXTURE_MAG_FILTER,GL33C.GL_LINEAR);
                GL33C.glSamplerParameteri(s,GL33C.GL_TEXTURE_MIN_FILTER,GL33C.GL_LINEAR_MIPMAP_LINEAR);
            }
            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER,framebuffer);
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER,GL33C.GL_COLOR_ATTACHMENT0,GL33C.GL_TEXTURE_2D,color,0);
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER,GL33C.GL_DEPTH_ATTACHMENT,GL33C.GL_TEXTURE_2D,depth,0);
            check(GL33C.glCheckFramebufferStatus(GL33C.GL_FRAMEBUFFER)==GL33C.GL_FRAMEBUFFER_COMPLETE,"OpenGL framebuffer");
        }
        private static void image(int t,int format,int w,int h,int mip,int channels,int type,ByteBuffer data){
            GL33C.glBindTexture(GL33C.GL_TEXTURE_2D,t);
            GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D,mip,format,w,h,0,channels,type,data);
        }
        private static Object field(Object of,Class<?> in,String name){
            try{
                var f=in.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(of);
            }catch(ReflectiveOperationException e){
                throw new IllegalStateException(e);
            }
        }
        private static int factor(Enum<?> f){
            return switch(f.name()){
                case "ZERO"->GL33C.GL_ZERO;
                case "ONE"->GL33C.GL_ONE;
                case "SRC_ALPHA"->GL33C.GL_SRC_ALPHA;
                case "ONE_MINUS_SRC_ALPHA"->GL33C.GL_ONE_MINUS_SRC_ALPHA;
                default->throw new IllegalStateException("blend factor "+f);
            };
        }
        private static void enable(int what,boolean on){if(on)GL33C.glEnable(what);else GL33C.glDisable(what);}

        @Override protected void begin(TerrainRenderPass pass,FogParameters fog,class_12137 sampler){
            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER,framebuffer);
            GL33C.glViewport(0,0,W,H);
            RenderPipeline p=pass.getPipeline();
            check(p.getDepthTestFunction()==DepthTestFunction.LEQUAL_DEPTH_TEST,"depth test "+p.getDepthTestFunction());
            GL33C.glEnable(GL33C.GL_DEPTH_TEST);
            GL33C.glDepthFunc(GL33C.GL_LEQUAL);
            GL33C.glDepthMask(p.isWriteDepth());
            GL33C.glColorMask(p.isWriteColor(),p.isWriteColor(),p.isWriteColor(),p.isWriteAlpha());
            enable(GL33C.GL_CULL_FACE,p.isCull());
            enable(GL33C.GL_BLEND,p.getBlendFunction().isPresent());
            p.getBlendFunction().ifPresent(f->GL33C.glBlendFuncSeparate(factor(f.sourceColor()),factor(f.destColor()),factor(f.sourceAlpha()),factor(f.destAlpha())));
            activeProgram=compileProgram(new ChunkShaderOptions(ChunkFogMode.SMOOTH,pass,vertexType));
            activeProgram.bind();
            Object s=activeProgram.getInterface();
            Class<?> in=DefaultShaderInterface.class;
            for(ChunkShaderTextureSlot slot:ChunkShaderTextureSlot.values()){
                GL33C.glActiveTexture(GL33C.GL_TEXTURE0+slot.ordinal());
                GL33C.glBindTexture(GL33C.GL_TEXTURE_2D,slot==ChunkShaderTextureSlot.BLOCK?atlas:light);
                GL33C.glBindSampler(slot.ordinal(),slot==ChunkShaderTextureSlot.BLOCK?smooth:flat);
                ((GlUniformInt)((Map<?,?>)field(s,in,"uniformTextures")).get(slot)).setInt(slot.ordinal());
            }
            ((GlUniformFloat2v)field(s,in,"uniformTexCoordShrink")).set(view.insetX(),view.insetY());
            ((GlUniformFloat2v)field(s,in,"uniformTexelSize")).set(1f/ATLAS,1f/ATLAS);
            ((GlUniformBool)field(s,in,"uniformRGSS")).setBool(view.supersample());
            ((GlUniformFloat)field(s,in,"uniformFadePeriod")).setFloat(view.fadeMillis()==0?1e6f:1/view.fadeMillis());   // the share of one millisecond
            ((ChunkShaderFogComponent)field(s,in,"fogShader")).setup(fog);
        }
        @Override public ChunkRenderer renderer(){return this;}
        @Override public class_12137 sampler(){return null;}
        @Override public void view(View v){view=v;}
        @Override public void clear(){
            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER,framebuffer);
            GL33C.glDepthMask(true);
            GL33C.glColorMask(true,true,true,true);
            GL33C.glClearColor((SKY>>16&255)/255f,(SKY>>8&255)/255f,(SKY&255)/255f,1);
            GL33C.glClearDepth(1);
            GL33C.glClear(GL33C.GL_COLOR_BUFFER_BIT|GL33C.GL_DEPTH_BUFFER_BIT);
        }
        private byte[] read(int format,int type){
            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER,framebuffer);
            GL33C.glBindBuffer(GL33C.GL_PIXEL_PACK_BUFFER,0);
            ByteBuffer b=ByteBuffer.allocateDirect(4*W*H);
            GL33C.glReadPixels(0,0,W,H,format,type,b);
            byte[] a=new byte[b.capacity()];
            b.get(0,a);
            return a;
        }
        @Override public byte[] color(){return read(GL33C.GL_RGBA,GL33C.GL_UNSIGNED_BYTE);}
        @Override public byte[] depth(){return read(GL33C.GL_DEPTH_COMPONENT,GL33C.GL_FLOAT);}
        @Override public void send(){GL33C.glFlush();}
        @Override public int[] draws(List<ChunkRenderList> lists,TerrainRenderPass pass,CameraTransform camera,boolean sorted){
            List<Integer> all=new ArrayList<>();
            for(ChunkRenderList l:lists){
                if(l.getRegion().getStorage(pass)==null)continue;
                MultiDrawBatch b=l.getRegion().getCachedBatch(pass);
                for(int i=0;i<b.size;i++){
                    all.add(Math.toIntExact(MemoryUtil.memGetAddress(b.pElementPointer+8L*i)/4));
                    all.add(MemoryUtil.memGetInt(b.pElementCount+4L*i));
                    all.add(MemoryUtil.memGetInt(b.pBaseVertex+4L*i));
                }
            }
            return all.stream().mapToInt(Integer::intValue).toArray();
        }
        @Override public void close(CommandList c){
            delete(c);
            GL33C.glDeleteFramebuffers(framebuffer);
            for(int t:new int[]{color,depth,atlas,light})GL33C.glDeleteTextures(t);
            for(int s:new int[]{smooth,flat}){GL33C.glBindSampler(0,0);GL33C.glBindSampler(1,0);GL33C.glDeleteSamplers(s);}
        }
    }

    private static byte[] picture(VulkanGpu gpu,GpuTexture t){
        CommandEncoder encoder=gpu.createCommandEncoder();
        try(GpuBuffer b=gpu.createBuffer(()->"picture",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,4L*W*H)){
            encoder.copyTextureToBuffer(t,b,0,()->{},0);
            try(GpuBuffer.MappedView v=encoder.mapBuffer(b,true,false)){
                byte[] a=new byte[4*W*H];
                v.data().get(0,a);
                return a;
            }
        }
    }

    private static final class Vulkan implements Side,SodiumTerrain.Surroundings{
        private final VulkanGpu gpu;
        private final CommandEncoder encoder;
        private final Runnable send;
        private final String fault;
        private final List<AutoCloseable> own=new ArrayList<>();
        private final GpuTexture color, depth;
        private final SodiumTerrainGpu.Target target;
        private final SodiumTerrainGpu.Textures textures;
        private final class_12137 sampler;
        private final SodiumTerrain renderer;
        private View view;
        Vulkan(VulkanGpu gpu,Runnable send,CommandList c,String fault){
            this.gpu=gpu;
            this.send=send;
            this.fault=fault;
            encoder=gpu.createCommandEncoder();
            int to=GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_RENDER_ATTACHMENT, from=GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING;
            color=keep(gpu.createTexture("color",to,TextureFormat.RGBA8,W,H,1,1));
            depth=keep(gpu.createTexture("depth",to,TextureFormat.DEPTH32,W,H,1,1));
            target=new SodiumTerrainGpu.Target(view(color),view(depth));
            GpuTexture atlas=keep(gpu.createTexture("atlas",from,TextureFormat.RGBA8,ATLAS,ATLAS,1,MIPS)), light=keep(gpu.createTexture("light",from,TextureFormat.RGBA8,16,16,1,1));
            for(int m=0;m<MIPS;m++)encoder.writeToTexture(atlas,direct(atlas(m)),class_1011.class_1012.field_4997,m,0,0,0,ATLAS>>m,ATLAS>>m);
            encoder.writeToTexture(light,direct(light()),class_1011.class_1012.field_4997,0,0,0,0,16,16);
            sampler=keep(gpu.createSampler(AddressMode.CLAMP_TO_EDGE,AddressMode.CLAMP_TO_EDGE,FilterMode.LINEAR,FilterMode.LINEAR,1,OptionalDouble.empty()));
            textures=new SodiumTerrainGpu.Textures(view(atlas),sampler,view(light),sampler);
            renderer=new SodiumTerrain(gpu,this,c);
        }
        private <T extends AutoCloseable> T keep(T t){own.add(t);return t;}
        private GpuTextureView view(GpuTexture t){return keep(gpu.createTextureView(t));}
        @Override public RenderPipeline state(TerrainRenderPass pass){return (fault.equals("blending")?DefaultTerrainRenderPasses.CUTOUT:pass).getPipeline();}
        @Override public SodiumTerrainGpu.Target target(TerrainRenderPass pass){return target;}
        @Override public SodiumTerrainGpu.Textures textures(TerrainRenderPass pass,class_12137 given){
            check(given==sampler,"the sampler Sodium hands over");
            return textures;
        }
        @Override public float fadeMillis(){return view.fadeMillis()*(fault.equals("fade")?2:1);}
        @Override public boolean supersample(){return view.supersample();}
        @Override public boolean leaveOutHiddenSides(){return SodiumClientMod.options().performance.useBlockFaceCulling;}
        @Override public long now(){return clock;}
        @Override public ChunkRenderer renderer(){return renderer;}
        @Override public class_12137 sampler(){return sampler;}
        @Override public void view(View v){view=v;}
        @Override public void clear(){encoder.clearColorAndDepthTextures(color,SKY,depth,1);}
        @Override public byte[] color(){return picture(gpu,color);}
        @Override public byte[] depth(){return picture(gpu,depth);}
        @Override public void send(){send.run();}
        @Override public int[] draws(List<ChunkRenderList> lists,TerrainRenderPass pass,CameraTransform camera,boolean sorted){
            int[] all={};
            for(ChunkRenderList l:lists){
                SectionRenderDataStorage s=l.getRegion().getStorage(pass);
                if(s==null)continue;
                renderer.collect(l,l.getRegion(),s,camera,pass.isTranslucent(),pass.isTranslucent()&&sorted);
                int[] more=renderer.lastDraws();
                int at=all.length;
                all=Arrays.copyOf(all,at+more.length);
                System.arraycopy(more,0,all,at,more.length);
            }
            return all;
        }
        @Override public void close(CommandList c){
            renderer.delete(c);
            for(AutoCloseable a:own)try{a.close();}catch(Exception e){throw new IllegalStateException(e);}
        }
    }

    // ---------------------------------------------------------------- the terrain

    private static final int[][] AXES={{1,0,0},{0,1,0},{0,0,1}};
    /** One block's side: counter-clockwise from the front. */
    private static ChunkVertexEncoder.Vertex[] quad(Random r,int side,boolean anywhere){
        ChunkVertexEncoder.Vertex[] q=ChunkVertexEncoder.Vertex.uninitializedQuad();
        float[] at=new float[3];
        for(int k=0;k<3;k++)at[k]=r.nextInt(16)+(anywhere?r.nextInt(16)/16f:0);
        float[] u, v;
        if(side<6){
            int n=side%3;
            int[] a=AXES[(n+1)%3], b=AXES[(n+2)%3];
            if(side<3)at[n]+=1;
            else{int[] t=a;a=b;b=t;}
            u=new float[]{a[0],a[1],a[2]};
            v=new float[]{b[0],b[1],b[2]};
        }else{   // leaning, as plants have it
            u=r.nextBoolean()?new float[]{1,0,1}:new float[]{1,0.3f,-1};
            v=new float[]{0,1,0};
        }
        float tu=r.nextInt(16)/16f, tv=r.nextInt(16)/16f;
        for(int i=0;i<4;i++){
            int a=i==1||i==2?1:0, b=i>1?1:0;
            ChunkVertexEncoder.Vertex x=q[i];
            x.x=at[0]+a*u[0]+b*v[0];
            x.y=at[1]+a*u[1]+b*v[1];
            x.z=at[2]+a*u[2]+b*v[2];
            x.u=tu+a/16f;
            x.v=tv+b/16f;
            x.color=0xFF000000|r.nextInt(0x1000000)|0x404040;
            x.ao=0.5f+r.nextInt(128)/256f;
            x.light=r.nextInt(241)|r.nextInt(241)<<16;
        }
        return q;
    }
    private static float distance(ChunkVertexEncoder.Vertex[] q,float[] eye){
        float d=0, n=0;
        for(int k=0;k<3;k++){
            float middle=0;
            for(var x:q)middle+=(k==0?x.x:k==1?x.y:x.z)/4;
            n=middle-eye[k];
            d+=n*n;
        }
        return d;
    }

    static final class World{
        boolean alreadyBuilt;
        final CommandList c;
        final StagingBuffer staging;
        final List<RenderRegion> regions=new ArrayList<>();
        final List<List<Integer>> visible=new ArrayList<>();
        final boolean sorting;
        int frame;
        /** sorting: whether water gets indices, as with Sodium's setting. Without them it is drawn in the order it was built in. */
        World(CommandList c,boolean sorting){
            this.c=c;
            this.sorting=sorting;
            staging=new FallbackStagingBuffer(c);
        }
        /** A floor of 128 x 128 blocks at y=0, each block with a tile of its own out of tilesX x tilesY. */
        void floor(Random r,int tilesX,int tilesY){
            RenderRegion region=region(0,-1,0);
            for(int section=0;section<256;section++){
                if((section&3)!=3)continue;   // the highest row of sections
                ByteBuffer data=ByteBuffer.allocateDirect(80*256).order(ByteOrder.nativeOrder());
                long to=MemoryUtil.memAddress(data);
                for(int i=0;i<256;i++){
                    ChunkVertexEncoder.Vertex[] q=ChunkVertexEncoder.Vertex.uninitializedQuad();
                    int tx=r.nextInt(tilesX), ty=r.nextInt(tilesY);
                    for(int k=0;k<4;k++){
                        int a=k==1||k==2?1:0, b=k>1?1:0;
                        q[k].x=(i&15)+b;
                        q[k].y=16;
                        q[k].z=(i>>4)+a;
                        q[k].u=(tx+a)/(float)tilesX;
                        q[k].v=(ty+b)/(float)tilesY;
                        q[k].color=-1;
                        q[k].ao=1;
                        q[k].light=0xF000F0;
                    }
                    to=ChunkMeshFormats.COMPACT.getEncoder().write(to,0,q,section);
                }
                List<GlBufferSegment> at=new ArrayList<>();
                if(upload(region.getResources().getGeometryArena(),data,at))region.refreshTesselation(c);
                region.getStorage(DefaultTerrainRenderPasses.SOLID).setVertexData(section,at.getFirst(),new int[]{1024,1,0,0,0,2,0,3,0,4,0,5,0,6});
                region.getResources().writeMeshTimes(section,Math.toIntExact(clock-region.getCreationTime()));
                visible.getFirst().add(section);
            }
        }
        private boolean upload(GlBufferArena arena,ByteBuffer data,List<GlBufferSegment> at){
            NativeBuffer n=NativeBuffer.copy(data);
            PendingUpload u=new PendingUpload(n);
            boolean replaced=arena.upload(c,java.util.stream.Stream.of(u),2f);
            n.free();
            at.add(u.getResult());
            return replaced;
        }
        RenderRegion region(int x,int y,int z){
            RenderRegion r=new RenderRegion(x,y,z,staging);
            r.createResources(c);
            for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)r.createStorage(p);
            regions.add(r);
            visible.add(new ArrayList<>());
            return r;
        }
        /** Some quads for each side of one section in one layer. eye = where water is sorted for. */
        void section(RenderRegion region,int section,TerrainRenderPass pass,Random r,int perSide,float[] eye){
            boolean water=pass.isTranslucent();
            int kind=water?section%3:0;   // 0: shared indices, 1: one order for all of it, 2: an order for each side
            List<ChunkVertexEncoder.Vertex[]> quads=new ArrayList<>();
            int[] sides=new int[14];
            List<Integer> starts=new ArrayList<>();
            List<Integer> order=new ArrayList<>(List.of(0,1,2,3,4,5,6));
            if(kind==0)Collections.shuffle(order,r);
            for(int i=0;i<7;i++){
                int side=order.get(i), n=kind==1?side==6?6*perSide:0:r.nextInt(5)==0?0:1+r.nextInt(perSide);
                sides[2*i]=4*n;
                sides[2*i+1]=side;
                starts.add(quads.size());
                for(int k=0;k<n;k++)quads.add(quad(r,kind==1?r.nextInt(6):side,pass!=DefaultTerrainRenderPasses.SOLID));
            }
            if(quads.isEmpty())return;
            ByteBuffer data=ByteBuffer.allocateDirect(80*quads.size()).order(ByteOrder.nativeOrder());
            long to=MemoryUtil.memAddress(data);
            for(int i=0;i<quads.size();i++)
                to=ChunkMeshFormats.COMPACT.getEncoder().write(to,pass==DefaultTerrainRenderPasses.CUTOUT?i&7:water?2:0,quads.get(i),section);
            var res=region.getResources();
            var storage=region.getStorage(pass);
            storage.removeData(section);
            List<GlBufferSegment> at=new ArrayList<>();
            if(upload(res.getGeometryArena(),data,at))region.refreshTesselation(c);
            storage.setVertexData(section,at.getFirst(),sides);
            if(!alreadyBuilt)res.writeMeshTimes(section,Math.toIntExact(clock-region.getCreationTime()));
            if(water&&sorting){
                boolean changed=false;
                if(kind==0)storage.setSharedIndexUsage(section,quads.size());
                else{
                    storage.setSharedIndexUsage(section,0);
                    ByteBuffer indices=ByteBuffer.allocateDirect(24*quads.size()).order(ByteOrder.nativeOrder());
                    for(int i=0;i<7;i++){
                        int first=starts.get(i), n=sides[2*i]/4;
                        List<Integer> far=new ArrayList<>();
                        for(int q=0;q<n;q++)far.add(q);
                        far.sort(Comparator.comparingDouble(q->-distance(quads.get(first+q),eye)));
                        for(int q:far)for(int k:new int[]{0,1,2,2,3,0})indices.putInt(4*q+k);
                    }
                    at.clear();
                    changed=upload(res.getIndexArena(),indices.flip(),at);
                    storage.setIndexData(section,at.getFirst());
                }
                if(storage.needsSharedIndexUpdate())changed|=storage.updateSharedIndexData(c,res.getIndexArena(),2f);
                if(changed)region.refreshIndexedTesselation(c);
            }
            for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)region.clearCachedBatchFor(p);
            List<Integer> seen=visible.get(regions.indexOf(region));
            if(!seen.contains(section))seen.add(section);
        }
        /** Water with shared indices, four quads for each of so many sides: up, +z, -z, +x. */
        void water(RenderRegion region,int section,Random r,int used){
            int[] order={1,2,5,0,3,4,6}, sides=new int[14];
            for(int i=0;i<7;i++){
                sides[2*i]=i<used?16:0;
                sides[2*i+1]=order[i];
            }
            ByteBuffer data=ByteBuffer.allocateDirect(80*4*used).order(ByteOrder.nativeOrder());
            long to=MemoryUtil.memAddress(data);
            for(int i=0;i<4*used;i++)to=ChunkMeshFormats.COMPACT.getEncoder().write(to,2,quad(r,order[i/4],true),section);
            var res=region.getResources();
            var storage=region.getStorage(DefaultTerrainRenderPasses.TRANSLUCENT);
            List<GlBufferSegment> at=new ArrayList<>();
            if(upload(res.getGeometryArena(),data,at))region.refreshTesselation(c);
            storage.setVertexData(section,at.getFirst(),sides);
            res.writeMeshTimes(section,Math.toIntExact(clock-region.getCreationTime()));
            storage.setSharedIndexUsage(section,4*used);
            if(storage.needsSharedIndexUpdate()&&storage.updateSharedIndexData(c,res.getIndexArena(),2f))region.refreshIndexedTesselation(c);
            visible.get(regions.indexOf(region)).add(section);
        }
        /** Eight strips, one for each material, whose alpha goes from 0 on the left to 1 on the right. */
        void wall(){
            RenderRegion region=region(0,0,0);
            ByteBuffer data=ByteBuffer.allocateDirect(80*8).order(ByteOrder.nativeOrder());
            long to=MemoryUtil.memAddress(data);
            for(int m=0;m<8;m++){
                ChunkVertexEncoder.Vertex[] q=ChunkVertexEncoder.Vertex.uninitializedQuad();
                for(int i=0;i<4;i++){
                    int a=i==1||i==2?1:0, b=i>1?1:0;
                    q[i].x=-2+12*a;
                    q[i].y=m+b;
                    q[i].z=4;
                    q[i].u=(4+8*a)/(float)ATLAS;
                    q[i].v=(4+8*b)/(float)ATLAS;
                    q[i].color=a==1?-1:0xFFFFFF;
                    q[i].ao=1;
                    q[i].light=0xF000F0;
                }
                to=ChunkMeshFormats.COMPACT.getEncoder().write(to,m,q,0);
            }
            List<GlBufferSegment> at=new ArrayList<>();
            if(upload(region.getResources().getGeometryArena(),data,at))region.refreshTesselation(c);
            region.getStorage(DefaultTerrainRenderPasses.CUTOUT).setVertexData(0,at.getFirst(),new int[]{32,6,0,0,0,1,0,2,0,3,0,4,0,5});
            region.getResources().writeMeshTimes(0,Math.toIntExact(clock-region.getCreationTime()));
            visible.getFirst().add(0);
        }
        /** Sodium's visible lists for this camera, regions near to far. */
        List<ChunkRenderList> lists(CameraTransform camera){
            List<RenderRegion> near=new ArrayList<>(regions);
            near.sort(Comparator.comparingDouble(r->Math.hypot(Math.hypot(r.getOriginX()+64-camera.x,r.getOriginY()+32-camera.y),r.getOriginZ()+64-camera.z)));
            List<ChunkRenderList> out=new ArrayList<>();
            int[][] scratch={new int[RenderRegion.REGION_SIZE]};
            SortItemsProvider items=new SortItemsProvider(){
                @Override public int[] getCachedSortItems(){return scratch[0];}
                @Override public void setCachedSortItems(int[] a){scratch[0]=a;}
            };
            frame++;
            for(RenderRegion r:near){
                r.clearAllCachedBatches();
                ChunkRenderList l=r.getRenderList();
                l.reset(frame,false);
                for(int s:visible.get(regions.indexOf(r)))l.add(s,-1);
                l.prepareForRender(class_4076.method_18676(camera.intX>>4,camera.intY>>4,camera.intZ>>4),items);
                out.add(l);
            }
            return out;
        }
        void delete(){
            for(RenderRegion r:regions)r.delete(c);
            regions.clear();
            visible.clear();
            staging.delete(c);
        }
    }

    // ---------------------------------------------------------------- the pictures

    private record Shot(String name,double x,double y,double z,float yaw,float pitch,FogParameters fog,View view,boolean sorted,boolean sides,long later,List<TerrainRenderPass> passes){}

    private static final FogParameters NEAR=new FogParameters(0.6f,0.7f,0.9f,1f,12f,70f,40f,90f), CLEAR=new FogParameters(0.2f,0.9f,0.1f,1f,9e5f,1e6f,9e5f,1e6f),
            THIN=new FogParameters(0.9f,0.1f,0.3f,0.4f,-8f,48f,20f,21f);
    /** What Sodium works out for an atlas of this size on a GPU whose filter knows 256 steps from texel to texel (measured by GameTerrain). */
    private static final float INSET=1f/(1<<15)-1f/(ATLAS*256);
    private static final View PLAIN=new View(0,false,INSET,INSET), MANY=new View(0,true,INSET,INSET);

    private static List<Shot> shots(double x,double y,double z,String where){
        List<TerrainRenderPass> all=List.of(DefaultTerrainRenderPasses.SOLID,DefaultTerrainRenderPasses.CUTOUT,DefaultTerrainRenderPasses.TRANSLUCENT);
        List<Shot> s=new ArrayList<>();
        s.add(new Shot(where+"solid",x,y,z,0.4f,0.2f,CLEAR,PLAIN,true,true,5000,List.of(all.get(0))));
        s.add(new Shot(where+"cutout",x,y,z,0.4f,0.2f,CLEAR,PLAIN,true,true,5000,List.of(all.get(1))));
        s.add(new Shot(where+"translucent",x,y,z,0.4f,0.2f,CLEAR,PLAIN,true,true,5000,List.of(all.get(2))));
        s.add(new Shot(where+"all layers",x,y,z,2.5f,-0.3f,CLEAR,PLAIN,true,true,5000,all));
        s.add(new Shot(where+"all sides sent",x,y,z,2.5f,-0.3f,CLEAR,PLAIN,true,false,5000,all));
        s.add(new Shot(where+"seen from the side",x,y,z,4.1f,0.1f,CLEAR,PLAIN,true,true,5000,all));
        s.add(new Shot(where+"fog",x,y,z,1.2f,0.5f,NEAR,PLAIN,true,true,5000,all));
        s.add(new Shot(where+"thin fog",x,y,z,5.2f,-0.6f,THIN,PLAIN,true,true,5000,all));
        s.add(new Shot(where+"four samples",x,y,z,0.4f,0.2f,CLEAR,MANY,true,true,5000,all));
        for(int t:new int[]{0,150,600,1000})s.add(new Shot(where+"fading, "+t+" ms",x,y,z,3.3f,0.2f,NEAR,new View(1000,false,INSET,INSET),true,true,t,all));
        s.add(new Shot(where+"another place",x+31.7,y-9.2,z+14.4,5.9f,0.7f,NEAR,MANY,true,true,5000,all));
        return s;
    }

    private static void draw(Side side,World world,CommandList c,Shot s,Map<String,byte[]> out,boolean list){
        SodiumClientMod.options().performance.useBlockFaceCulling=s.sides();
        clock=built+s.later();
        CameraTransform camera=new CameraTransform(s.x(),s.y(),s.z());
        List<ChunkRenderList> lists=world.lists(camera);
        List<ChunkRenderList> back=new ArrayList<>(lists);
        Collections.reverse(back);
        boolean wrongOrder=side instanceof Vulkan v&&v.fault.equals("order");
        ChunkRenderListIterable given=backwards->(backwards&&!wrongOrder?back:lists).iterator();
        ChunkRenderMatrices m=new ChunkRenderMatrices(new Matrix4f().translation(2*shiftX/W,2*shiftY/H,0).perspective(1.2f,(float)W/H,0.05f,600f),new Matrix4f().rotateX(s.pitch()).rotateY(s.yaw()));
        side.view(s.view());
        side.clear();
        for(TerrainRenderPass p:s.passes())side.renderer().render(m,c,given,p,camera,s.fog(),s.sorted(),side.sampler());
        if(list)for(TerrainRenderPass p:s.passes()){
            int[] d=side.draws(p.isTranslucent()?back:lists,p,camera,s.sorted());
            ByteBuffer b=ByteBuffer.allocate(4*d.length);
            for(int i:d)b.putInt(i);
            out.put(s.name()+"/draws of "+List.of(DefaultTerrainRenderPasses.ALL).indexOf(p),b.array());
        }
    }
    private static void keep(Side side,Shot s,Map<String,byte[]> out){
        out.put(s.name()+"/colour",side.color());
        out.put(s.name()+"/depth",side.depth());
    }
    private static long built;

    /** In pixels: how far the whole picture is moved. */
    private static float shiftX, shiftY;
    /** The same picture moved by a small part of a pixel in eight directions, for SodiumTerrainProbe to see which pixels lie on an edge. */
    private static void shifted(Side side,World world,CommandList c,Shot s,Map<String,byte[]> out){
        try{
            for(int part:new int[]{1024,512,256})for(int i=0;i<9;i++)if(i!=4){
                shiftX=(i%3-1f)/part;
                shiftY=(i/3-1f)/part;
                draw(side,world,c,s,out,false);
                out.put("own: "+s.name()+"/moved 1/"+part+" "+i,side.color());
            }
        }finally{
            shiftX=shiftY=0;
        }
    }

    /**
     * device: null = Sodium's own renderer on the OpenGL context of this thread. fault: what is wrong on purpose on Vulkan, "" = nothing:
     * "vertex" (one byte of one vertex), "order" (water's regions from near to far), "fade" (half as fast), "blending" (none).
     */
    public static Map<String,byte[]> run(VulkanGpu device,Runnable send,String fault) throws Exception{
        var options=SodiumClientMod.class.getDeclaredField("OPTIONS");
        options.setAccessible(true);
        options.set(null,SodiumOptions.defaults());
        Map<String,byte[]> out=new LinkedHashMap<>();
        clock=1_000_000;
        RenderDevice.enterManagedCode();
        try{
            CommandList c=RenderDevice.INSTANCE.createCommandList();
            Side side=device==null?new OpenGl():new Vulkan(device,send,c,fault);
            World world=new World(c,true);
            Random r=new Random(11);
            float[] eye={8,8,8};
            for(int[] at:new int[][]{{0,0,0},{-1,0,0},{0,-1,-1}}){
                RenderRegion region=world.region(at[0],at[1],at[2]);
                clock+=17;   // regions do not all begin at the same time
                for(int i=0;i<48;i++){
                    int x=at[0]<0?7-r.nextInt(4):r.nextInt(4), y=at[1]<0?3-r.nextInt(2):r.nextInt(2), z=at[2]<0?7-r.nextInt(4):r.nextInt(4), section=x<<5|z<<2|y;
                    clock+=3;
                    for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)world.section(region,section,p,r,p.isTranslucent()?16:30,eye);
                }
            }
            built=clock;
            if(fault.equals("vertex")){
                // The highest bits of one corner's place, in a section that is seen.
                var region=world.regions.getFirst();
                ByteBuffer wrong=direct(new byte[]{0x3F});
                var geometry=(GlMutableBuffer)region.getResources().getGeometryBuffer();
                long vertex=MemoryUtil.memGetInt(region.getStorage(DefaultTerrainRenderPasses.SOLID).getDataPointer(world.visible.getFirst().getFirst())+4)&0xFFFFFFFFL;
                c.uploadDataToOffset(geometry,Math.toIntExact(vertex*SodiumTerrainGpu.STRIDE+3),MemoryUtil.memAddress(wrong),1);
            }
            for(Shot s:shots(9.3,20.6,-3.2,"")){
                draw(side,world,c,s,out,true);
                keep(side,s,out);
                if(fault.isEmpty())shifted(side,world,c,s,out);
            }
            if(fault.isEmpty()){
                lifetime(side,world,c,r,eye,out);
                far(side,c,out);
                walls(side,c,out);
                unsorted(side,c,out);
            }
            world.delete();
            side.close(c);
            side.send();
        }finally{
            RenderDevice.exitManagedCode();
        }
        return out;
    }

    /**
     * What SodiumTerrainGpu must not draw, on Vulkan only: each has to be refused, with this in the message, before anything is recorded, so
     * that the picture stays empty. The same draw without a mistake is refused by nothing and changes the picture. Returns how many were refused.
     * other: a second device, whose objects must not be used on the first.
     */
    public static int refusals(VulkanGpu gpu,Runnable send,VulkanGpu other) throws Exception{
        List<AutoCloseable> own=new ArrayList<>();
        SodiumTerrainGpu terrain=new SodiumTerrainGpu(gpu);
        int refused=0;
        try{
            CommandEncoder encoder=gpu.createCommandEncoder();
            int to=GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_RENDER_ATTACHMENT, from=GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING;
            GpuTexture color=open(own,gpu.createTexture("color",to,TextureFormat.RGBA8,W,H,1,1)), depth=open(own,gpu.createTexture("depth",to,TextureFormat.DEPTH32,W,H,1,1)),
                    small=open(own,gpu.createTexture("small depth",to,TextureFormat.DEPTH32,W/2,H,1,1)), white=open(own,gpu.createTexture("white",from,TextureFormat.RGBA8,16,16,1,1));
            GpuTextureView colorView=open(own,gpu.createTextureView(color)), depthView=open(own,gpu.createTextureView(depth)), smallView=open(own,gpu.createTextureView(small)),
                    whiteView=open(own,gpu.createTextureView(white));
            byte[] full=new byte[16*16*4];
            Arrays.fill(full,(byte)255);
            encoder.writeToTexture(white,direct(full),class_1011.class_1012.field_4997,0,0,0,0,16,16);
            class_12137 sampler=open(own,gpu.createSampler(AddressMode.CLAMP_TO_EDGE,AddressMode.CLAMP_TO_EDGE,FilterMode.LINEAR,FilterMode.LINEAR,1,OptionalDouble.empty()));

            // One quad across the view, seen from its front.
            ByteBuffer data=ByteBuffer.allocateDirect(80).order(ByteOrder.nativeOrder());
            ChunkVertexEncoder.Vertex[] q=ChunkVertexEncoder.Vertex.uninitializedQuad();
            for(int i=0;i<4;i++){
                int a=i==1||i==2?1:0, b=i>1?1:0;
                q[i].x=2+4*a;
                q[i].y=2+4*b;
                q[i].z=4;
                q[i].u=a;
                q[i].v=b;
                q[i].color=-1;
                q[i].ao=1;
                q[i].light=0xF000F0;
            }
            ChunkMeshFormats.COMPACT.getEncoder().write(MemoryUtil.memAddress(data),0,q,0);
            ByteBuffer order=ByteBuffer.allocateDirect(48).order(ByteOrder.nativeOrder());
            for(int i=0;i<12;i++)order.putInt(new int[]{0,1,2,2,3,0}[i%6]+i/6*4);   // a second quad, for which there are no vertices
            GpuBuffer vertices=open(own,gpu.createBuffer(()->"vertices",GpuBuffer.USAGE_VERTEX|GpuBuffer.USAGE_COPY_DST,data)),
                    indices=open(own,gpu.createBuffer(()->"indices",GpuBuffer.USAGE_INDEX|GpuBuffer.USAGE_COPY_DST,order.flip())),
                    fades=open(own,gpu.createBuffer(()->"fades",GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER|GpuBuffer.USAGE_COPY_DST,direct(new byte[1024]))),
                    few=open(own,gpu.createBuffer(()->"few",GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER|GpuBuffer.USAGE_COPY_DST,direct(new byte[1020]))),
                    closed=gpu.createBuffer(()->"closed",GpuBuffer.USAGE_VERTEX|GpuBuffer.USAGE_COPY_DST,80L);
            closed.close();
            QuadIndices known=new QuadIndices(indices), unknown=new QuadIndices(indices), far=indices(own,gpu,20,21,22,22,23,20), mixed=indices(own,gpu,0,1,2,2,3,4), huge=indices(own,gpu,0,1,2,2,-1,0);
            known.written(0,MemoryUtil.memAddress(order),48);
            // As good as the ones above, but of the other device.
            GpuBuffer strange=open(own,other.createBuffer(()->"other",GpuBuffer.USAGE_VERTEX|GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER|GpuBuffer.USAGE_COPY_DST,4096L));
            QuadIndices strangeIndices=indices(own,other,0,1,2,2,3,0);
            GpuTexture strangeColor=open(own,other.createTexture("other",to,TextureFormat.RGBA8,W,H,1,1)), strangeWhite=open(own,other.createTexture("other",from,TextureFormat.RGBA8,16,16,1,1));
            GpuTextureView strangeColorView=open(own,other.createTextureView(strangeColor)), strangeWhiteView=open(own,other.createTextureView(strangeWhite));
            class_12137 strangeSampler=open(own,other.createSampler(AddressMode.CLAMP_TO_EDGE,AddressMode.CLAMP_TO_EDGE,FilterMode.LINEAR,FilterMode.LINEAR,1,OptionalDouble.empty()));

            RenderPipeline solid=DefaultTerrainRenderPasses.SOLID.getPipeline();
            SodiumTerrainGpu.Target target=new SodiumTerrainGpu.Target(colorView,depthView);
            SodiumTerrainGpu.Textures textures=new SodiumTerrainGpu.Textures(whiteView,sampler,whiteView,sampler);
            SodiumTerrainGpu.Look look=new SodiumTerrainGpu.Look(new Matrix4f().perspective(1.2f,(float)W/H,0.05f,600f),new Matrix4f(),0,0,0,1,9e5f,1e6f,9e5f,1e6f,0,false);
            java.util.function.BiFunction<GpuBuffer,int[],SodiumTerrainGpu.Region> region=(v,d)->new SodiumTerrainGpu.Region(v,known,fades,-4,-4,-10,0,d,1);
            java.util.function.Function<QuadIndices,SodiumTerrainGpu.Region> with=i->new SodiumTerrainGpu.Region(vertices,i,fades,-4,-4,-10,0,new int[]{0,6,0},1);
            SodiumTerrainGpu.Region right=region.apply(vertices,new int[]{0,6,0});
            encoder.clearColorAndDepthTextures(color,SKY,depth,1);

            Map<String,Runnable> wrong=new LinkedHashMap<>();
            Map<String,SodiumTerrainGpu.Region> regions=new LinkedHashMap<>();
            regions.put("outside the index buffer",region.apply(vertices,new int[]{7,6,0}));
            regions.put("indices from -1",region.apply(vertices,new int[]{-1,6,0}));
            regions.put("-6 indices",region.apply(vertices,new int[]{0,-6,0}));
            regions.put("from vertex 1 ",region.apply(vertices,new int[]{0,6,1}));   // begins inside, ends outside
            regions.put("of 12 indices",region.apply(vertices,new int[]{0,12,0}));
            regions.put("from vertex -4 ",region.apply(vertices,new int[]{0,6,-4}));
            regions.put("2 draws in a list of 3",new SodiumTerrainGpu.Region(vertices,known,fades,0,0,0,0,new int[]{0,6,0},2));
            // The draw is right in every number, only what the indices say is not.
            regions.put("6 indices from vertex 0 are outside the vertex buffer of 4",with.apply(far));
            regions.put("6 indices from 0 are not known as whole quads",with.apply(mixed));
            regions.put(" from 0 are not known as whole quads",with.apply(huge));
            regions.put("are not known as whole quads",with.apply(unknown));
            regions.put("not a Vulkan buffer",with.apply(null));
            regions.put("buffer of another Vulkan device",region.apply(strange,new int[]{0,6,0}));
            regions.put("buffer of another Vulkan",with.apply(strangeIndices));
            regions.put("buffer of another",new SodiumTerrainGpu.Region(vertices,known,strange,0,0,0,0,new int[]{0,6,0},1));
            regions.put("too few for the times",new SodiumTerrainGpu.Region(vertices,known,few,0,0,0,0,new int[]{0,6,0},1));
            regions.put("not made for vertices",region.apply(indices,new int[]{0,6,0}));
            regions.put("buffer is closed",region.apply(closed,new int[]{0,6,0}));
            // After a right one, which must not be drawn either.
            regions.forEach((why,r)->wrong.put(why,()->terrain.draw(solid,false,target,textures,look,List.of(right,r))));
            wrong.put("depth texture is smaller",()->terrain.draw(solid,false,new SodiumTerrainGpu.Target(colorView,smallView),textures,look,List.of(right)));
            wrong.put("not made for drawing into",()->terrain.draw(solid,false,new SodiumTerrainGpu.Target(whiteView,depthView),textures,look,List.of(right)));
            wrong.put("was not made for this",()->terrain.draw(solid,false,target,new SodiumTerrainGpu.Textures(colorView,sampler,whiteView,sampler),look,List.of(right)));
            wrong.put("not an open Vulkan sampler",()->terrain.draw(solid,false,target,new SodiumTerrainGpu.Textures(whiteView,null,whiteView,sampler),look,List.of(right)));
            wrong.put("texture of another Vulkan device: other",()->terrain.draw(solid,false,new SodiumTerrainGpu.Target(strangeColorView,depthView),textures,look,List.of(right)));
            wrong.put("texture of another Vulkan device",()->terrain.draw(solid,false,target,new SodiumTerrainGpu.Textures(strangeWhiteView,sampler,whiteView,sampler),look,List.of(right)));
            wrong.put("sampler of another Vulkan device",()->terrain.draw(solid,false,target,new SodiumTerrainGpu.Textures(whiteView,sampler,whiteView,strangeSampler),look,List.of(right)));
            // The same for what the game and Sodium's uploads go through.
            GpuBuffer source=open(own,gpu.createBuffer(()->"source",GpuBuffer.USAGE_COPY_SRC|GpuBuffer.USAGE_COPY_DST,4096L));
            Map<String,Runnable> outside=new LinkedHashMap<>();   // by itself: some of these messages are among the ones above
            outside.put("buffer of another Vulkan device",()->encoder.writeToBuffer(strange.slice(),direct(new byte[16])));
            outside.put("buffer of another Vulkan",()->encoder.copyToBuffer(source.slice(),strange.slice()));
            outside.put("texture of another Vulkan",()->encoder.clearColorTexture(strangeColor,0));
            outside.put("texture of another",()->gpu.createTextureView(strangeColor));
            outside.put("buffer of another",()->vesper.engine.vulkan.GpuProgress.awaitUnused(gpu,strange));
            wrong.put("colour logic",()->terrain.draw(state("logic",b->b.withColorLogic(com.mojang.blaze3d.platform.LogicOp.OR_REVERSE)),false,target,textures,look,List.of(right)));
            wrong.put("polygon mode",()->terrain.draw(state("lines",b->b.withPolygonMode(com.mojang.blaze3d.platform.PolygonMode.WIREFRAME)),false,target,textures,look,List.of(right)));
            wrong.put("depth bias",()->terrain.draw(state("bias",b->b.withDepthBias(-1f,-10f)),false,target,textures,look,List.of(right)));
            for(var all:List.of(wrong,outside))for(var w:all.entrySet()){
                refuses(w.getKey(),w.getValue());
                refused++;
            }
            byte[] sky=picture(gpu,color);
            for(int i=0;i<sky.length;i++)check(sky[i]==sky[i%4],"a refused draw left something in the picture");
            terrain.draw(solid,false,target,textures,look,List.of(right));
            check(!Arrays.equals(sky,picture(gpu,color)),"the draw without a mistake is seen");
            terrain.close();
            refuses("renderer is closed",()->terrain.draw(solid,false,target,textures,look,List.of(right)));
            refused++;
        }finally{
            terrain.close();
            for(AutoCloseable a:own)a.close();
            send.run();
        }
        return refused;
    }
    private static <T extends AutoCloseable> T open(List<AutoCloseable> own,T t){own.add(t);return t;}
    /** A buffer with these indices, and what is known of it. */
    private static QuadIndices indices(List<AutoCloseable> own,VulkanGpu gpu,int... i){
        ByteBuffer data=ByteBuffer.allocateDirect(4*i.length).order(ByteOrder.nativeOrder());
        data.asIntBuffer().put(i);
        QuadIndices q=new QuadIndices(open(own,gpu.createBuffer(()->"indices",GpuBuffer.USAGE_INDEX|GpuBuffer.USAGE_COPY_DST,data)));
        q.written(0,MemoryUtil.memAddress(data),4L*i.length);
        return q;
    }

    // ---------------------------------------------------------------- what goes wrong around the drawing

    private static byte[] seen(Side side,World world,CommandList c,Shot s){
        draw(side,world,c,s,new LinkedHashMap<>(),false);
        return side.color();
    }
    private interface Damage{void to(long table);}

    /**
     * On Vulkan only: a section whose table or indices are broken is left out and nothing else, a region older than 32 bits of milliseconds is
     * drawn as any old one, and making the renderer again and again leaves nothing behind. Returns lines for the log.
     */
    public static List<String> limits(VulkanGpu gpu,Runnable send) throws Exception{
        List<String> out=new ArrayList<>();
        clock=1_000_000;
        RenderDevice.enterManagedCode();
        try{
            CommandList c=RenderDevice.INSTANCE.createCommandList();
            Vulkan side=new Vulkan(gpu,send,c,"");
            World world=new World(c,true);
            Random r=new Random(21);
            RenderRegion region=world.region(0,0,0);
            // Stage 2: placing blocks in previously empty, already built sections.
            // No mesh times are written. Simulate reused device memory with future times.
            world.alreadyBuilt=true;
            var times=SodiumObjects.stored(region.getResources().prepareChunkData(c)).memory();
            ByteBuffer stale=ByteBuffer.allocateDirect((int)times.size()).order(ByteOrder.nativeOrder());
            while(stale.hasRemaining())stale.putInt(600_000);
            gpu.createCommandEncoder().writeToBuffer(times.slice(),stale.flip());
            // Floor and wall first, then rebuild the same solid section alongside cutouts.
            world.section(region,0,DefaultTerrainRenderPasses.SOLID,new Random(21),30,new float[]{8,8,8});
            for(int x=0;x<4;x++)for(int z=0;z<3;z++)for(int y=0;y<2;y++)
                for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)world.section(region,x<<5|z<<2|y,p,r,p.isTranslucent()?16:30,new float[]{8,8,8});
            built=clock;
            Shot shot=new Shot("limits",9.3,20.6,-3.2,2.5f,-0.3f,CLEAR,PLAIN,true,true,5000,List.of(DefaultTerrainRenderPasses.ALL));
            byte[] whole=seen(side,world,c,shot);
            Shot rebuilt=new Shot("rebuilt",9.3,20.6,-3.2,2.5f,-0.3f,CLEAR,new View(750,false,INSET,INSET),true,true,5000,shot.passes());
            check(Arrays.equals(whole,seen(side,world,c,rebuilt)),"already built sections disappeared with fading enabled");
            world.alreadyBuilt=false;
            check(side.renderer.leftOut()==0,"sections were left out with nothing broken");

            int broken=0;
            for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)for(int kind=0;kind<(p.isTranslucent()?3:1);kind++){
                // A section that is seen, with at least one side in use.
                int section=-1;
                byte[] without=null;
                for(int s:world.visible.getFirst())if(section<0&&(!p.isTranslucent()||s%3==kind)){
                    long table=region.getStorage(p).getDataPointer(s);
                    int mask=MemoryUtil.memGetInt(table+16);
                    MemoryUtil.memPutInt(table+16,0);
                    byte[] now=seen(side,world,c,shot);
                    MemoryUtil.memPutInt(table+16,mask);
                    if(Arrays.equals(now,whole))continue;
                    section=s;
                    without=now;
                }
                check(section>=0,"no section of kind "+kind+" is seen");
                long table=region.getStorage(p).getDataPointer(section);
                int used=0;
                while(MemoryUtil.memGetInt(table+20+4L*used)==0)used++;
                int side1=used, room=Math.toIntExact(((GlMutableBuffer)region.getResources().getGeometryBuffer()).getSize()/SodiumTerrainGpu.STRIDE);
                Map<String,Damage> all=new LinkedHashMap<>();
                all.put("half a quad",t->MemoryUtil.memPutInt(t+20+4L*side1,MemoryUtil.memGetInt(t+20+4L*side1)+2));
                all.put("as many vertices as 32 bits hold",t->MemoryUtil.memPutInt(t+20+4L*side1,-4));
                all.put("more vertices than the buffer has",t->MemoryUtil.memPutInt(t+20+4L*side1,room/4*4+4));
                all.put("four sides whose sum does not fit 32 bits",t->{for(int i=0;i<4;i++)MemoryUtil.memPutInt(t+20+4L*i,1<<30);});
                all.put("a first vertex near the end of the buffer",t->MemoryUtil.memPutInt(t+4,room-2));
                all.put("a first vertex below 0",t->MemoryUtil.memPutInt(t+4,-4));
                boolean own=p.isTranslucent()&&kind>0;
                if(!own)all.put("a side there is not",t->MemoryUtil.memPutByte(t+8+side1,(byte)9));
                if(p.isTranslucent()){
                    all.put("a first index below 0",t->MemoryUtil.memPutInt(t,-6));
                    all.put("a first index inside a quad",t->MemoryUtil.memPutInt(t,MemoryUtil.memGetInt(t)+1));
                    all.put("a first index behind the buffer",t->MemoryUtil.memPutInt(t,1<<30));
                }
                byte[] saved=new byte[48];
                MemoryUtil.memByteBuffer(table,48).get(0,saved);
                for(var d:all.entrySet()){
                    int before=side.renderer.leftOut();
                    d.getValue().to(table);
                    byte[] now;
                    try{
                        now=seen(side,world,c,shot);
                    }finally{
                        MemoryUtil.memByteBuffer(table,48).put(0,saved);
                    }
                    check(side.renderer.leftOut()==before+1,d.getKey()+" was not noticed, layer "+p.getPipeline().getLocation()+", kind "+kind);
                    check(Arrays.equals(now,without),d.getKey()+": more or less than that section was left out");
                    broken++;
                }
                if(own){
                    GlMutableBuffer indices=(GlMutableBuffer)region.getResources().getIndexBuffer();
                    int first=MemoryUtil.memGetInt(table), count=0;
                    for(int i=0;i<7;i++)count+=MemoryUtil.memGetInt(table+20+4L*i)/4*6;
                    ByteBuffer right=ByteBuffer.allocateDirect(4*count).order(ByteOrder.nativeOrder()), wrong=ByteBuffer.allocateDirect(4*count).order(ByteOrder.nativeOrder());
                    ((SodiumCommands)c).read(indices,4L*first,right);
                    int middle=count/12*6;
                    // One index by itself, then a whole quad behind the vertex buffer, then one just behind the section's vertices.
                    for(int quad:new int[]{-1,1_000_000,count/6}){
                        wrong.put(0,right,0,4*count);
                        if(quad<0){
                            wrong.putInt(0,4_000_000);
                            c.uploadDataToOffset(indices,4*(first+middle),MemoryUtil.memAddress(wrong),4);
                        }else{
                            for(int k=0;k<6;k++)wrong.putInt(4*(middle+k),4*quad+new int[]{0,1,2,2,3,0}[k]);
                            c.uploadDataToOffset(indices,4*first,MemoryUtil.memAddress(wrong),4*count);
                        }
                        int before=side.renderer.leftOut();
                        byte[] now=seen(side,world,c,shot);
                        check(side.renderer.leftOut()==before+1&&Arrays.equals(now,without),"wrong indices, quad "+quad+", kind "+kind+": the section was not left out, or more than that");
                        c.uploadDataToOffset(indices,4*first,MemoryUtil.memAddress(right),4*count);
                        check(Arrays.equals(seen(side,world,c,shot),whole),"right indices written again are not drawn");
                        broken++;
                    }
                }
                check(Arrays.equals(seen(side,world,c,shot),whole),"after the damage the picture is not the old one");
            }
            out.add(broken+" broken tables and indices of Sodium's sections: each time that section is left out, and only that");

            // Every way Sodium writes sorted indices ends in this method of its own (tools/interop-scan, uses).
            ByteBuffer its=ByteBuffer.allocateDirect(24*50).order(ByteOrder.nativeOrder());
            var ints=its.asIntBuffer();
            for(int q=0;q<50;q++)net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.data.TranslucentData.writeQuadVertexIndexes(ints,(q*37+11)%50);
            QuadIndices sorted=new QuadIndices(null);
            sorted.written(0,MemoryUtil.memAddress(its),its.capacity());
            check(sorted.reach(0,300)==200&&sorted.reach(0,6)==48,"the indices Sodium itself writes are not known");
            out.add("the indices Sodium's own sorting writes are known as whole quads");

            for(long[] a:new long[][]{{0,0},{Integer.MAX_VALUE,Integer.MAX_VALUE},{1L<<31,-1},{1L<<32,-1},{(1L<<32)+5,-1},{-1,0},{Long.MIN_VALUE,0}})
                check(SodiumTerrain.age(a[0])==a[1],"the age of a region after "+a[0]+" ms is "+SodiumTerrain.age(a[0]));
            View fading=new View(1000,false,INSET,INSET);
            Shot young=new Shot("young",9.3,20.6,-3.2,2.5f,-0.3f,NEAR,fading,true,true,5000,shot.passes()), appearing=new Shot("appearing",9.3,20.6,-3.2,2.5f,-0.3f,NEAR,fading,true,true,300,shot.passes());
            byte[] shown=seen(side,world,c,young);
            check(!Arrays.equals(shown,seen(side,world,c,appearing)),"sections that appear look like old ones");
            long[] ages={Integer.MAX_VALUE-10_000L,(1L<<31)-1,1L<<31,(1L<<31)+300,(1L<<32)-1,1L<<32,(1L<<32)+300,400L*86_400_000};
            for(long later:ages)
                check(Arrays.equals(shown,seen(side,world,c,new Shot("old",9.3,20.6,-3.2,2.5f,-0.3f,NEAR,fading,true,true,later,shot.passes()))),"a region of "+later+" ms is not drawn as an old one");
            out.add("regions of "+ages.length+" ages from 24.8 to 400 days are drawn, all as old ones");

            // A change of world and F3+A make a new renderer.
            clock=built+5000;
            int[] first=null, last=null;
            for(int i=0;i<205;i++){
                SodiumTerrain again=new SodiumTerrain(gpu,side,c);
                CameraTransform camera=new CameraTransform(shot.x(),shot.y(),shot.z());
                List<ChunkRenderList> lists=world.lists(camera);
                side.view(PLAIN);
                side.clear();
                for(TerrainRenderPass p:shot.passes())again.render(new ChunkRenderMatrices(new Matrix4f().perspective(1.2f,(float)W/H,0.05f,600f),new Matrix4f().rotateX(shot.pitch()).rotateY(shot.yaw())),
                        c,backwards->lists.iterator(),p,camera,CLEAR,true,side.sampler());
                if(i%50==4)check(Arrays.equals(side.color(),whole),"renderer "+i+" draws something else");
                again.delete(c);
                send.run();
                if(i==4)first=vesper.engine.vulkan.TerrainLimits.kept(gpu);
                last=vesper.engine.vulkan.TerrainLimits.kept(gpu);
            }
            check(Arrays.equals(first,last),"200 more renderers leave something: shader layouts, native memory, open objects "+Arrays.toString(first)+" -> "+Arrays.toString(last));
            out.add("200 renderers made, drawn with and deleted leave nothing: "+last[0]+" shader layouts, "+last[1]+" pieces of native memory, "+last[2]+" open objects before and after");
            world.delete();
            for(int used:new int[]{3,4})split(side,c,used);
            out.add("a hidden side in the middle of a section: an index that is only right from the section's first vertex is noticed in the draw behind that side, also with another hidden side at the end");
            side.close(c);
            send.run();
        }finally{
            RenderDevice.exitManagedCode();
        }
        return out;
    }

    /**
     * A side in the middle of a section faces away: the sides behind it get a draw of their own, which reads the same shared indices from a
     * later first vertex. An index that is right for the section as a whole can then lie behind the section's end. The section is left out.
     * used: 3 = the second draw goes to the section's end, 4 = one more hidden side comes after it.
     */
    private static void split(Vulkan side,CommandList c,int used){
        World world=new World(c,true);
        Random r=new Random(23);
        RenderRegion region=world.region(0,0,0);
        int section=1<<5|1, quads=4*used;
        TerrainRenderPass water=DefaultTerrainRenderPasses.TRANSLUCENT;
        world.water(region,section,r,used);
        world.section(region,2<<5|1,water,r,16,new float[]{8,8,8});   // has an order of its own, and stays
        built=clock;
        Shot hidden=new Shot("middle hidden",9.3,20.6,-3.2,2.5f,-0.3f,CLEAR,PLAIN,true,true,5000,List.of(water)),
                all=new Shot("all sides",9.3,20.6,-3.2,2.5f,-0.3f,CLEAR,PLAIN,true,false,5000,List.of(water));
        long table=region.getStorage(water).getDataPointer(section);
        int first=MemoryUtil.memGetInt(table), base=MemoryUtil.memGetInt(table+4), mask=MemoryUtil.memGetInt(table+16), before=side.renderer.leftOut();
        byte[] whole=seen(side,world,c,hidden);
        CameraTransform camera=new CameraTransform(hidden.x(),hidden.y(),hidden.z());
        SodiumClientMod.options().performance.useBlockFaceCulling=true;
        int[] draws=side.draws(world.lists(camera),water,camera,true);
        check(has(draws,first,24,base)&&has(draws,first,24,base+32)&&draws.length>6&&!has(draws,first,6*quads,base),"the hidden side does not split the section into two draws: "+Arrays.toString(draws));
        MemoryUtil.memPutInt(table+16,0);
        byte[] without=seen(side,world,c,hidden);
        MemoryUtil.memPutInt(table+16,mask);
        check(!Arrays.equals(whole,without),"the section with the hidden side is not seen");
        check(side.renderer.leftOut()==before,"a section was left out with nothing broken");

        // The second quad's six indices: of quad 3, which both draws have, and of the last but two, which is inside the section only from its first vertex.
        order(region,c,first,quads,3);
        seen(side,world,c,hidden);
        check(side.renderer.leftOut()==before,"indices inside of both draws are refused");
        order(region,c,first,quads,quads-3);
        seen(side,world,c,all);
        check(side.renderer.leftOut()==before,"indices inside of the whole section are refused when it is one draw");
        byte[] now=seen(side,world,c,hidden);
        check(side.renderer.leftOut()==before+1,"an index behind the section's end, read from a later first vertex, was not noticed");
        check(Arrays.equals(now,without),"more or less than that section was left out");
        order(region,c,first,quads,1);
        check(Arrays.equals(seen(side,world,c,hidden),whole)&&side.renderer.leftOut()==before+1,"right indices written again are not drawn");
        world.delete();
    }
    private static boolean has(int[] draws,int first,int count,int vertex){
        for(int i=0;i<draws.length;i+=3)if(draws[i]==first&&draws[i+1]==count&&draws[i+2]==vertex)return true;
        return false;
    }
    /** Writes the shared indices of so many quads again, in their order but for the second one. */
    private static void order(RenderRegion region,CommandList c,int first,int quads,int second){
        ByteBuffer b=ByteBuffer.allocateDirect(24*quads).order(ByteOrder.nativeOrder());
        for(int q=0;q<quads;q++)for(int k:new int[]{0,1,2,2,3,0})b.putInt(4*(q==1?second:q)+k);
        c.uploadDataToOffset((GlMutableBuffer)region.getResources().getIndexBuffer(),4*first,MemoryUtil.memAddress(b.flip()),24*quads);
    }
    private static RenderPipeline state(String name,java.util.function.UnaryOperator<RenderPipeline.Builder> more){
        return more.apply(RenderPipeline.builder().withLocation("vesper_probe/"+name).withVertexShader("core/gui").withFragmentShader("core/gui")
                .withVertexFormat(net.minecraft.class_290.field_1576,com.mojang.blaze3d.vertex.VertexFormat.class_5596.field_27382)).build();
    }
    private static void refuses(String why,Runnable draw){
        try{
            draw.run();
        }catch(RuntimeException e){
            check(String.valueOf(e.getMessage()).contains(why),"refused for another reason than \""+why+"\": "+e);
            return;
        }
        throw new AssertionError("was drawn, but should be refused: "+why);
    }

    /** Buffers replaced, moved and deleted right after they were drawn from, with nothing sent off in between: the picture is of what they held. */
    private static void lifetime(Side side,World world,CommandList c,Random r,float[] eye,Map<String,byte[]> out){
        List<Shot> all=shots(9.3,20.6,-3.2,"");
        Shot before=all.get(3);
        Shot again=new Shot("drawn again",before.x(),before.y(),before.z(),before.yaw(),before.pitch(),before.fog(),before.view(),true,true,5000,before.passes());
        draw(side,world,c,again,out,true);
        keep(side,again,out);
        shifted(side,world,c,again,out);
        // Only new times for the sections, while they fade: without fading the times would not count. SodiumTerrainProbe does not hold these
        // three against OpenGL: as it is, with new times written after drawing, and drawn once more with those.
        View fading=new View(1000,false,INSET,INSET);
        for(String name:new String[]{"own: fading","own: drawn, then new times","own: new times, then drawn"}){
            Shot times=new Shot(name,before.x(),before.y(),before.z(),before.yaw(),before.pitch(),before.fog(),fading,true,true,600,before.passes());
            draw(side,world,c,times,out,false);
            if(name.endsWith("then new times"))for(RenderRegion x:world.regions){
                for(int s:world.visible.get(world.regions.indexOf(x)))x.getResources().writeMeshTimes(s,Math.toIntExact(clock-x.getCreationTime()));
                x.getResources().prepareChunkData(c);
            }
            keep(side,times,out);
        }
        clock=built;   // the new sections are to be as old as the others
        for(RenderRegion x:world.regions)for(int s:world.visible.get(world.regions.indexOf(x)))x.getResources().writeMeshTimes(s,Math.toIntExact(clock-x.getCreationTime()));
        draw(side,world,c,new Shot("drawn, then replaced",before.x(),before.y(),before.z(),before.yaw(),before.pitch(),before.fog(),before.view(),true,true,5000,before.passes()),out,true);
        RenderRegion first=world.regions.getFirst();
        Object old=first.getResources().getGeometryBuffer();
        clock=built;
        for(int i=0;i<64;i++)for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)world.section(first,r.nextInt(256),p,r,200,eye);
        check(old!=first.getResources().getGeometryBuffer(),"the vertex buffer was replaced");
        out.put("drawn, then replaced/colour",side.color());
        out.put("drawn, then replaced/depth",side.depth());
        built=clock;
        Shot after=new Shot("after growing",before.x(),before.y(),before.z(),before.yaw(),before.pitch(),NEAR,PLAIN,true,true,5000,before.passes());
        draw(side,world,c,after,out,true);
        keep(side,after,out);
        shifted(side,world,c,after,out);
        Shot last=new Shot("drawn, then deleted",before.x(),before.y(),before.z(),0.4f,0.2f,NEAR,MANY,true,true,5000,before.passes());
        shifted(side,world,c,last,out);   // before: afterwards there is nothing left to draw
        draw(side,world,c,last,out,true);
        for(RenderRegion x:world.regions)x.delete(c);
        world.regions.clear();
        world.visible.clear();
        side.send();
        keep(side,last,out);
    }

    /** Where alpha is cut, and what a fading section is mixed with. */
    private static void walls(Side side,CommandList c,Map<String,byte[]> out){
        World world=new World(c,true);
        world.wall();
        built=clock;
        for(FogParameters fog:new FogParameters[]{CLEAR,THIN,NEAR})for(int t:new int[]{0,300,500,1000}){
            Shot s=new Shot("wall, fog "+(fog==CLEAR?"clear":fog==THIN?"thin":"near")+", "+t+" ms",4,4,12,0,0,fog,new View(1000,false,INSET,INSET),true,true,t,List.of(DefaultTerrainRenderPasses.CUTOUT));
            draw(side,world,c,s,out,true);
            keep(side,s,out);
        }
        world.delete();
    }

    /** Water without indices of its own, as with sorting switched off. */
    private static void unsorted(Side side,CommandList c,Map<String,byte[]> out){
        World world=new World(c,false);
        Random r=new Random(13);
        for(int[] at:new int[][]{{0,0,0},{-1,0,0}}){
            RenderRegion region=world.region(at[0],at[1],at[2]);
            for(int i=0;i<32;i++){
                int section=(at[0]==0?r.nextInt(3):7-r.nextInt(3))<<5|r.nextInt(4)<<2|r.nextInt(3);
                for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)world.section(region,section,p,r,p.isTranslucent()?16:30,new float[]{8,8,8});
            }
        }
        built=clock;
        for(float yaw:new float[]{2.5f,4.1f}){
            Shot s=new Shot("unsorted, yaw "+yaw,9.3,20.6,-3.2,yaw,0.1f,NEAR,PLAIN,false,true,5000,List.of(DefaultTerrainRenderPasses.ALL));
            draw(side,world,c,s,out,true);
            keep(side,s,out);
            shifted(side,world,c,s,out);
        }
        world.delete();
    }

    /** Far from the middle of the world,where a float has no room for fractions of a block. */
    private static void far(Side side,CommandList c,Map<String,byte[]> out){
        World world=new World(c,true);
        Random r=new Random(12);
        for(int[] at:new int[][]{{230_000,1,-199_000},{229_999,1,-199_000}}){
            RenderRegion region=world.region(at[0],at[1],at[2]);
            for(int i=0;i<32;i++){
                int section=(at[0]==230_000?r.nextInt(3):7-r.nextInt(3))<<5|r.nextInt(3)<<2|r.nextInt(3);
                for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)world.section(region,section,p,r,p.isTranslucent()?16:30,new float[]{8,8,8});
            }
        }
        built=clock;
        for(Shot s:shots(230_000*128+5.37,64+22.81,-199_000*128+19.03,"far out: ").subList(3,7)){
            draw(side,world,c,s,out,true);
            keep(side,s,out);
            shifted(side,world,c,s,out);
        }
        world.delete();
    }
}
