package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.LogicOp;
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import net.minecraft.class_1011;
import net.minecraft.class_10789;
import net.minecraft.class_12137;
import net.minecraft.class_290;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.system.MemoryUtil;

/**
 * What a GpuDevice has to be able to do, as small jobs that end in bytes read back from the GPU. The same code runs on the
 * game's OpenGL device and on VulkanGpu, through nothing but the game's interfaces; compare() then says where they differ.
 * Used by GpuDeviceProbe (without the game) and by the vkgpu self-test (in it).
 *
 * Left out because the game's OpenGL backend itself has no defined result: writing RED8I and three-channel pixels, and
 * reading back RED8 rows that are not a multiple of four bytes long. It cannot read depth back either (it attaches the
 * texture as a colour, GL error 1286), so depth is looked at by drawing it as a texture: 8 bits of it.
 */
public final class GpuScene{
    private GpuScene(){}

    /**
     * How two results are compared. EQUAL: every byte, up to TOLERANCE. The other two are for what neither API defines to the pixel:
     * LINES (OpenGL draws them by the Bresenham rule, Vulkan 1.0 lets the driver choose): each covered pixel has one next to it
     * in the other picture, at most a fifth more or fewer, and of those covered in both at most a fifth in clearly another colour.
     * ANISOTROPIC (which samples are taken is the driver's choice): nearer to the expected picture than half of what the same filter
     * without anisotropy is. FEW: every byte, but for the pixels at the edges of many small shapes: where an edge lies almost on the
     * middle of a pixel, the last digit of a position decides, and neither API prescribes that one. At most FEW_PIXELS.
     */
    enum Rule{EQUAL,LINES,ANISOTROPIC,FEW}
    /**
     * Bytes read back. width in pixels, for LINES. picture = more than one value must be in it, or nothing was tested. before = what was
     * there before the lines, null = one colour, that of the first pixel, which no line reaches.
     */
    public record Shot(byte[] bytes,int width,Rule rule,boolean picture,byte[] before){
        Shot(byte[] bytes,int width,Rule rule,boolean picture){this(bytes,width,rule,picture,null);}
    }
    static final int FEW_PIXELS=8;
    /** Two lines' colours at one pixel may be this far apart: a line half a pixel beside has other places between its ends. */
    private static final int LINE_COLOR=16;
    /** differs = bytes beyond the tolerance; largest = the largest difference of all; same = good enough by the shot's rule. */
    public record Difference(String name,boolean same,int differs,int of,int largest,Rule rule){
        @Override public String toString(){
            return name+": "+(largest==0?"the same "+of+" bytes":differs+" of "+of+" bytes differ by more than "+TOLERANCE+", at most by "+largest)
                    +(rule==Rule.EQUAL||largest==0?"":" (compared as "+rule+")");
        }
    }

    /** One step of 255 is what two correct roundings of a blend or filter may differ by. */
    static final int TOLERANCE=1;
    private static final String PLAIN_FILTER="samplers: LINEAR LINEAR REPEAT";
    private static final int W=64, H=48;
    private static final int TARGET=GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_RENDER_ATTACHMENT;
    private static final VertexFormat.class_5596 QUADS=VertexFormat.class_5596.field_27382, TRIANGLES=VertexFormat.class_5596.field_27379;
    private static final VertexFormat.class_5595 SHORTS=VertexFormat.class_5595.field_27372, INTS=VertexFormat.class_5595.field_27373;

    /** Runs everything on one device; an exception carries the name of the job it came from. */
    public static Map<String,Shot> run(GpuDevice device){
        Map<String,Shot> out=new LinkedHashMap<>();
        for(Map.Entry<String,Consumer<Kit>> job:jobs().entrySet()){
            try(Kit k=new Kit(device,job.getKey(),out)){
                job.getValue().accept(k);
            }catch(RuntimeException|LinkageError e){
                throw new IllegalStateException(job.getKey()+": "+(e.getMessage()!=null?e.getMessage():e),e);
            }
        }
        return out;
    }

    /** One line for every shot. */
    public static List<Difference> compare(Map<String,Shot> expected,Map<String,Shot> actual){
        if(!expected.keySet().equals(actual.keySet()))throw new IllegalStateException("not the same shots: "+expected.keySet()+" and "+actual.keySet());
        List<Difference> out=new ArrayList<>();
        expected.forEach((name,e)->out.add(difference(name,e,actual.get(name),expected.get(PLAIN_FILTER))));
        return out;
    }
    /** `plain` is the expected picture without anisotropy, for that rule only. */
    static Difference difference(String name,Shot e,Shot a,Shot plain){
        int n=e.bytes().length;
        if(n!=a.bytes().length)return new Difference(name,false,Math.max(n,a.bytes().length),n,255,e.rule());
        int differs=0, largest=0;
        for(int i=0;i<n;i++){
            int d=Math.abs((e.bytes()[i]&255)-(a.bytes()[i]&255));
            if(d>TOLERANCE)differs++;
            largest=Math.max(largest,d);
        }
        boolean same=differs==0||switch(e.rule()){
            case EQUAL->false;
            case LINES->near(e,a)&&near(a,e)&&Math.abs(covered(e)-covered(a))*5<=covered(e)&&recolored(e,a)*5<=covered(e);
            case FEW->pixels(e.bytes(),a.bytes(),TOLERANCE)<=FEW_PIXELS;
            case ANISOTROPIC->2*sum(e.bytes(),a.bytes())<sum(e.bytes(),plain.bytes());
        };
        return new Difference(name,same,differs,n,largest,e.rule());
    }
    private static long sum(byte[] a,byte[] b){
        long s=0;
        for(int i=0;i<a.length;i++)s+=Math.abs((a[i]&255)-(b[i]&255));
        return s;
    }
    private static boolean far(byte[] a,byte[] b,int pixel,int tolerance){
        for(int k=4*pixel;k<4*pixel+4;k++)if(Math.abs((a[k]&255)-(b[k]&255))>tolerance)return true;
        return false;
    }
    /** Pixels in which two pictures differ by more than that. */
    static int pixels(byte[] a,byte[] b,int tolerance){
        int n=0;
        for(int i=0;i<a.length/4;i++)if(far(a,b,i,tolerance))n++;
        return n;
    }
    /** Pixels with a line in both pictures, but in another colour. */
    private static int recolored(Shot a,Shot b){
        int n=0, w=a.width();
        for(int i=0;i<a.bytes().length/4;i++)if(covered(a,i%w,i/w)&&covered(b,i%w,i/w)&&far(a.bytes(),b.bytes(),i,LINE_COLOR))n++;
        return n;
    }
    /** True where a line was drawn. */
    private static boolean covered(Shot s,int x,int y){
        int at=4*(y*s.width()+x);
        for(int k=0;k<4;k++)if(s.bytes()[at+k]!=(s.before()==null?s.bytes()[k]:s.before()[at+k]))return true;
        return false;
    }
    private static int covered(Shot s){
        int n=0;
        for(int i=0;i<s.bytes().length/4;i++)if(covered(s,i%s.width(),i/s.width()))n++;
        return n;
    }
    /** Every pixel covered in a has a covered one at most one step away in b. */
    private static boolean near(Shot a,Shot b){
        int w=a.width(), h=a.bytes().length/4/w;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)if(covered(a,x,y)){
            boolean found=false;
            for(int v=Math.max(0,y-1);v<=Math.min(h-1,y+1);v++)for(int u=Math.max(0,x-1);u<=Math.min(w-1,x+1);u++)found|=covered(b,u,v);
            if(!found)return false;
        }
        return true;
    }
    /**
     * Wireframes only. A triangle that reaches in front of the near plane is cut there, and the cut is a new edge at depth 0. Whether a
     * driver draws it as a line can differ between its two APIs (Intel Arc: OpenGL does, Vulkan does not). True where one of two depth
     * pictures has such a line and the other nothing at all (depth 1). A line missing at any other depth is not among them, nor one that
     * is there at another depth. More than a fifth of the lines is no such edge but a mistake: then it is true nowhere.
     */
    static boolean[] cutEdges(Shot depth,Shot other){
        boolean[] at=new boolean[depth.bytes().length/4];
        int cut=0, lines=0, others=0;
        for(int i=0;i<at.length;i++){
            int a=depth.bytes()[4*i]&255, b=other.bytes()[4*i]&255;
            if(a<255)lines++;
            if(b<255)others++;
            if(at[i]=a==0&&b==255||a==255&&b==0)cut++;
        }
        return cut*5<=Math.min(lines,others)?at:new boolean[at.length];
    }
    /** The same shot, but with the other's pixels at those places: they are then left out of a comparison with it. */
    static Shot without(boolean[] at,Shot s,Shot other){
        byte[] b=s.bytes().clone();
        for(int i=0;i<at.length;i++)if(at[i])System.arraycopy(other.bytes(),4*i,b,4*i,4);
        return new Shot(b,s.width(),s.rule(),s.picture(),s.before());
    }
    /** Shots that should show something and are one flat colour: comparing them would prove nothing. */
    public static List<String> empty(Map<String,Shot> shots){
        List<String> out=new ArrayList<>();
        shots.forEach((name,s)->{if(s.picture()&&flat(s.bytes()))out.add(name);});
        return out;
    }
    static boolean flat(byte[] b){
        for(int i=4;i<b.length;i++)if(b[i]!=b[i%4])return false;
        return true;
    }

    // ---------------------------------------------------------------- the jobs

    private static Map<String,Consumer<Kit>> jobs(){
        Map<String,Consumer<Kit>> jobs=new LinkedHashMap<>();
        jobs.put("buffers",GpuScene::buffers);
        jobs.put("textures",GpuScene::textures);
        jobs.put("clears",GpuScene::clears);
        jobs.put("samplers",GpuScene::samplers);
        jobs.put("blend",GpuScene::blend);
        jobs.put("depth",GpuScene::depth);
        jobs.put("state",GpuScene::state);
        jobs.put("draws",GpuScene::draws);
        jobs.put("order",GpuScene::order);
        jobs.put("load",GpuScene::load);
        return jobs;
    }

    /** More of everything than fits into one batch of VulkanGpu: 600 uniform changes in one pass, 160 MB of uploads without a wait. */
    private static void load(Kit k){
        RenderPipeline p=textured("load",b->b.withBlend(BlendFunction.TRANSLUCENT));
        int size=1024, align=k.device.getUniformOffsetAlignment(), step=(160+align-1)/align*align, draws=600;
        GpuTexture target=k.texture("target",TextureFormat.RGBA8,W,H,1), source=k.texture("source",TextureFormat.RGBA8,size,size,1);
        ByteBuffer pixels=noise(size*size*4+160,80);
        for(int i=0;i<40;i++)k.encoder.writeToTexture(source,pixels.slice(4*i,size*size*4),class_1011.class_1012.field_4997,0,0,0,0,size,size);
        GpuBuffer ring=k.keep(k.device.createBuffer(()->"ring",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,(long)draws*step));
        for(int i=0;i<draws;i++)k.encoder.writeToBuffer(ring.slice((long)i*step,160),transform((i%30)/16f-0.9f,(i/30)/11f-0.9f,1,i/(float)draws,0.5f,0.7f));
        GpuBuffer v=k.keep(k.device.createBuffer(()->"small",GpuBuffer.USAGE_VERTEX,vertexBytes(p.getVertexFormat(),
                new float[]{-0.05f,-0.05f,0, 0.05f,-0.05f,0, 0.05f,0.05f,0, -0.05f,0.05f,0},new float[]{0,0,1,0,1,1,0,1},-1))), index=k.indices(SHORTS,0,1,2,2,3,0);
        GpuTextureView view=k.view(source,0,1);
        class_12137 s=k.sampler(AddressMode.REPEAT,FilterMode.NEAREST,FilterMode.NEAREST,1,OptionalDouble.empty());
        k.pass(k.view(target,0,1),OptionalInt.of(0xFF000000),null,OptionalDouble.empty(),r->{
            r.setPipeline(p);
            r.setUniform("Projection",k.projection);
            r.bindTexture("Sampler0",view,s);
            r.setVertexBuffer(0,v);
            r.setIndexBuffer(index,SHORTS);
            for(int i=0;i<draws;i++){
                r.setUniform("DynamicTransforms",ring.slice((long)i*step,160));
                r.drawIndexed(0,0,6,1);
            }
        });
        k.rule=Rule.FEW;
        k.shot("600 draws",target,0);
        k.part("the last upload",source,0,0,size-64,size,64);
    }

    private static void buffers(Kit k){
        int from=GpuBuffer.USAGE_COPY_SRC, both=GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_COPY_SRC;
        GpuBuffer a=k.keep(k.device.createBuffer(()->"a",from,noise(1024,1))), b=k.keep(k.device.createBuffer(()->"b",both,1024));
        k.encoder.copyToBuffer(a.slice(),b.slice());
        k.shot("whole",b,0,1024);
        k.encoder.writeToBuffer(b.slice(100,300),noise(200,2));
        k.shot("part written",b,0,1024);
        k.encoder.copyToBuffer(a.slice(512,64),b.slice(8,64));
        k.encoder.writeToBuffer(b.slice(40,8),noise(8,3));
        k.shot("part copied, then written",b,0,1024);
        GpuBuffer mapped=k.keep(k.device.createBuffer(()->"mapped",GpuBuffer.USAGE_MAP_WRITE|from,256));
        try(GpuBuffer.MappedView v=k.encoder.mapBuffer(mapped,false,true)){v.data().put(noise(256,4));}
        k.shot("mapped",mapped,0,256);
        await(k.device,k.encoder,Long.MAX_VALUE);
        try(GpuBuffer.MappedView v=k.encoder.mapBuffer(mapped.slice(64,32),false,true)){v.data().put(noise(32,5));}
        k.shot("part mapped",mapped,0,256);
    }

    private static void textures(Kit k){
        GpuTexture t=k.texture("mips",TextureFormat.RGBA8,W,H,4);
        for(int m=0;m<4;m++)k.encoder.writeToTexture(t,noise((W>>m)*(H>>m)*4,10+m),class_1011.class_1012.field_4997,m,0,0,0,W>>m,H>>m);
        for(int m=0;m<4;m++)k.shot("mip "+m,t,m);
        k.encoder.writeToTexture(t,noise(7*5*4,20),class_1011.class_1012.field_4997,1,0,9,11,7,5);
        k.shot("part written",t,1);
        k.part("part read",t,0,5,7,30,20);
        try(class_1011 image=new class_1011(W,H,false)){
            MemoryUtil.memByteBuffer(image.method_67769(),W*H*4).put(noise(W*H*4,21));
            k.encoder.writeToTexture(t,image);
            k.shot("image",t,0);
            k.encoder.writeToTexture(t,image,0,0,3,4,20,10,17,23);
            k.shot("part of an image",t,0);
        }
        GpuTexture u=k.texture("copy",TextureFormat.RGBA8,W,H,4);
        k.encoder.clearColorTexture(u,0xFF102030);
        // Mip level 0 and from the corner only: the game's OpenGL backend gets everything else wrong (GpuDeviceProbe shows it).
        k.encoder.copyTextureToTexture(t,u,0,0,0,0,0,40,20);
        k.shot("copied",u,0);
        GpuTexture red=k.texture("red",TextureFormat.RED8,W,H,1);
        k.encoder.writeToTexture(red,noise(W*H,22),class_1011.class_1012.field_4998,0,0,0,0,W,H);
        k.shot("one channel",red,0);
        GpuTexture cube=k.keep(k.device.createTexture("cube",GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_CUBEMAP_COMPATIBLE,TextureFormat.RGBA8,16,16,6,1));
        for(int side=0;side<6;side++)k.encoder.writeToTexture(cube,noise(16*16*4,30+side),class_1011.class_1012.field_4997,0,side,0,0,16,16);
        k.view(cube,0,1);
    }

    private static void clears(Kit k){
        GpuTexture c=k.texture("colour",TextureFormat.RGBA8,W,H,1), d=k.texture("depth",TextureFormat.DEPTH32,W,H,1);
        k.encoder.clearColorTexture(c,0x80FF4020);
        k.encoder.clearDepthTexture(d,0.25);
        k.flat("colour",c,0);
        k.depth("depth",d,false);
        k.encoder.clearColorAndDepthTextures(c,0x11223344,d,1.0);
        k.flat("both, colour",c,0);
        k.depth("both, depth",d,false);
        k.encoder.clearColorAndDepthTextures(c,0xFFEEDDCC,d,0.5,3,5,40,20);
        k.shot("region, colour",c,0);
        k.depth("region, depth",d,true);
        GpuTexture copy=k.texture("depth copy",TextureFormat.DEPTH32,W,H,1);
        k.encoder.copyTextureToTexture(d,copy,0,0,0,0,0,W,H);
        k.depth("depth copied",copy,true);
    }

    private static void samplers(Kit k){
        GpuTexture t=k.checked();
        RenderPipeline p=textured("sampled",b->b);
        for(FilterMode min:FilterMode.values())for(FilterMode mag:FilterMode.values())for(AddressMode a:AddressMode.values())
            k.sampled(min+" "+mag+" "+a,p,t,0,4,k.sampler(a,min,mag,1,OptionalDouble.empty()));
        k.sampled("repeat across, clamp down",p,t,0,4,k.keep(k.device.createSampler(AddressMode.REPEAT,AddressMode.CLAMP_TO_EDGE,FilterMode.NEAREST,FilterMode.NEAREST,1,OptionalDouble.empty())));
        k.sampled("no mip levels",p,t,0,4,k.sampler(AddressMode.REPEAT,FilterMode.LINEAR,FilterMode.LINEAR,1,OptionalDouble.of(0)));
        k.rule=Rule.ANISOTROPIC;
        k.sampled("anisotropic",p,t,0,4,k.sampler(AddressMode.REPEAT,FilterMode.LINEAR,FilterMode.LINEAR,Math.min(4,k.device.getMaxSupportedAnisotropy()),OptionalDouble.empty()));
        k.sampled("view of two mip levels",p,t,1,2,k.sampler(AddressMode.REPEAT,FilterMode.NEAREST,FilterMode.NEAREST,1,OptionalDouble.empty()));
    }

    private static void blend(Kit k){
        Map<String,BlendFunction> all=new LinkedHashMap<>();
        all.put("lightning",BlendFunction.LIGHTNING);
        all.put("glint",BlendFunction.GLINT);
        all.put("overlay",BlendFunction.OVERLAY);
        all.put("translucent",BlendFunction.TRANSLUCENT);
        all.put("premultiplied",BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA);
        all.put("additive",BlendFunction.ADDITIVE);
        all.put("outline",BlendFunction.ENTITY_OUTLINE_BLIT);
        all.put("invert",BlendFunction.INVERT);
        all.forEach((name,f)->k.overlapping(name,plain(name,QUADS,b->b.withBlend(f))));
        k.overlapping("none",plain("none",QUADS,b->b.withoutBlend()));
        k.overlapping("no alpha",plain("no_alpha",QUADS,b->b.withColorWrite(true,false)));
        k.overlapping("only alpha",plain("only_alpha",QUADS,b->b.withColorWrite(false,true)));
        k.overlapping("or reverse",plain("or_reverse",QUADS,b->b.withoutBlend().withColorLogic(LogicOp.OR_REVERSE)));
    }

    private static void depth(Kit k){
        for(DepthTestFunction f:DepthTestFunction.values())for(boolean write:new boolean[]{true,false})
            k.crossing(f+(write?"":", not written"),plain("depth_"+f.name().toLowerCase(java.util.Locale.ROOT)+write,QUADS,b->b.withDepthTestFunction(f).withDepthWrite(write)));
        k.crossing("bias",plain("bias",QUADS,b->b.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).withDepthWrite(true).withDepthBias(-1f,-10f)));
    }

    private static void state(Kit k){
        float[] turning={-0.9f,-0.8f,0, -0.1f,-0.7f,0, -0.5f,0.6f,0,  0.2f,-0.7f,0, 0.5f,0.8f,0, 0.9f,-0.6f,0};
        for(boolean cull:new boolean[]{true,false})
            k.simple("cull "+cull,plain("cull_"+cull,TRIANGLES,b->b.withCull(cull)),turning,(p,n)->p.draw(0,n));
        k.rule=Rule.LINES;
        k.simple("wireframe",plain("wireframe",TRIANGLES,b->b.withCull(false).withPolygonMode(PolygonMode.WIREFRAME)),turning,(p,n)->p.draw(0,n));
        RenderPipeline fill=plain("fill",TRIANGLES,b->b.withCull(false));
        int[][] scissors={{10,5,30,20},{-5,-5,40,30},{40,30,100,100},{0,0,W,H}};
        for(int[] s:scissors)k.simple("scissor "+java.util.Arrays.toString(s),fill,turning,(p,n)->{
            p.enableScissor(s[0],s[1],s[2],s[3]);
            p.draw(0,n);
        });
        k.simple("scissor off again",fill,turning,(p,n)->{
            p.enableScissor(1,1,3,3);
            p.draw(0,3);
            p.disableScissor();
            p.draw(3,3);
        });
    }

    private static void draws(Kit k){
        float[] band={-0.9f,-0.7f,0, -0.8f,0.6f,0, -0.3f,-0.5f,0, -0.2f,0.8f,0, 0.4f,-0.8f,0, 0.7f,0.5f,0};
        Map<String,VertexFormat.class_5596> modes=new LinkedHashMap<>();
        modes.put("triangles",TRIANGLES);
        modes.put("strip",VertexFormat.class_5596.field_27380);
        modes.put("fan",VertexFormat.class_5596.field_27381);
        modes.put("lines",VertexFormat.class_5596.field_29344);
        modes.put("line strip",VertexFormat.class_5596.field_29345);
        modes.forEach((name,mode)->{
            if(name.startsWith("line"))k.rule=Rule.LINES;
            k.simple(name,plain(name.replace(' ','_'),mode,b->b.withCull(false)),band,(p,n)->p.draw(0,n));
        });
        RenderPipeline p=plain("indexed",TRIANGLES,b->b.withCull(false).withBlend(BlendFunction.TRANSLUCENT));
        GpuBuffer shorts=k.indices(SHORTS,0,1,2, 2,1,3, 0,2,4), ints=k.indices(INTS,3,2,1, 0,1,2);
        k.simple("short indices",p,band,(r,n)->{r.setIndexBuffer(shorts,SHORTS);r.drawIndexed(0,0,9,1);});
        k.simple("int indices",p,band,(r,n)->{r.setIndexBuffer(ints,INTS);r.drawIndexed(0,0,6,1);});
        k.simple("first index and base vertex",p,band,(r,n)->{r.setIndexBuffer(shorts,SHORTS);r.drawIndexed(2,3,3,1);});
        k.simple("instances",p,band,(r,n)->{r.setIndexBuffer(shorts,SHORTS);r.drawIndexed(0,0,3,3);});
        k.simple("first vertex",p,band,(r,n)->r.draw(3,3));
        k.simple("many",p,band,(r,n)->{
            GpuBuffer v=k.vertices(p.getVertexFormat(),band,0x80FF8040), moved=k.transforms(0.3f,0.1f,1,1,0.5f,1);
            r.drawMultipleIndexed(List.of(new RenderPass.class_10884<Object>(0,v,null,null,0,3),
                    new RenderPass.class_10884<Object>(0,v,ints,INTS,0,3,(argument,to)->to.upload("DynamicTransforms",moved.slice())),
                    new RenderPass.class_10884<Object>(0,v,shorts,SHORTS,6,3)),shorts,SHORTS,List.of("DynamicTransforms"),"");
        });
        // Into the second mip level, and into one channel.
        GpuTexture mips=k.texture("target with mips",TextureFormat.RGBA8,W,H,2), red=k.texture("one channel",TextureFormat.RED8,W,H,1);
        for(int m=0;m<2;m++){
            k.encoder.writeToTexture(mips,noise((W>>m)*(H>>m)*4,40+m),class_1011.class_1012.field_4997,m,0,0,0,W>>m,H>>m);
        }
        GpuBuffer v=k.vertices(p.getVertexFormat(),band,0xC040FF80);
        k.pass(k.view(mips,1,1),OptionalInt.empty(),null,OptionalDouble.empty(),r->{r.setPipeline(p);k.uniforms(r);r.setVertexBuffer(0,v);r.draw(0,6);});
        k.shot("into mip 0",mips,0);
        k.shot("into mip 1",mips,1);
        k.pass(k.view(red,0,1),OptionalInt.of(0xFF300000),null,OptionalDouble.empty(),r->{r.setPipeline(p);k.uniforms(r);r.setVertexBuffer(0,v);r.draw(0,6);});
        k.shot("into one channel",red,0);
    }

    /** Things change between uses and are closed right after them: every use must see what was there at that time. */
    private static void order(Kit k){
        RenderPipeline p=textured("order",b->b.withBlend(BlendFunction.TRANSLUCENT));
        GpuTexture target=k.texture("target",TextureFormat.RGBA8,W,H,1), source=k.texture("source",TextureFormat.RGBA8,16,16,1);
        GpuTextureView view=k.view(target,0,1), from=k.view(source,0,1);
        class_12137 s=k.sampler(AddressMode.REPEAT,FilterMode.NEAREST,FilterMode.NEAREST,1,OptionalDouble.empty());
        int align=k.device.getUniformOffsetAlignment(), step=(160+align-1)/align*align;
        GpuBuffer ring=k.keep(k.device.createBuffer(()->"ring",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,3L*step));
        for(int i=0;i<3;i++){
            k.encoder.writeToTexture(source,noise(16*16*4,50+i),class_1011.class_1012.field_4997,0,0,0,0,16,16);
            k.encoder.writeToBuffer(ring.slice((long)i*step,160),transform(-0.5f+0.4f*i,0.1f*i,1,1-0.2f*i,1,0.8f));
            float q=0.5f;
            GpuBuffer v=k.device.createBuffer(()->"short-lived",GpuBuffer.USAGE_VERTEX,
                    vertexBytes(p.getVertexFormat(),new float[]{-q,-q,0, q,-q,0, q,q,0, -q,q,0},new float[]{0,0,1,0,1,1,0,1},0xFFFFFFFF));
            GpuBuffer index=k.device.createBuffer(()->"short-lived",GpuBuffer.USAGE_INDEX,indexBytes(SHORTS,0,1,2,2,3,0));
            int at=i;
            k.pass(view,i==0?OptionalInt.of(0xFF202020):OptionalInt.empty(),null,OptionalDouble.empty(),r->{
                r.pushDebugGroup(()->"one of three");
                r.setPipeline(p);
                r.setUniform("Projection",k.projection);
                r.setUniform("DynamicTransforms",ring.slice((long)at*step,160));
                r.bindTexture("Sampler0",from,s);
                r.setVertexBuffer(0,v);
                r.setIndexBuffer(index,SHORTS);
                r.drawIndexed(0,0,6,1);
                r.popDebugGroup();
            });
            v.close();
            index.close();
        }
        k.shot("three passes",target,0);
        // What was drawn, used as a texture.
        k.sampled("a drawn texture",p,target,0,1,s);
    }

    // ---------------------------------------------------------------- pipelines

    /** The game's "gui" and "position_tex_color" need no imports, so they compile before there are resource packs. */
    private static RenderPipeline plain(String name,VertexFormat.class_5596 mode,UnaryOperator<RenderPipeline.Builder> more){
        return more.apply(builder(name,"core/gui").withVertexFormat(class_290.field_1576,mode)).build();
    }
    private static RenderPipeline textured(String name,UnaryOperator<RenderPipeline.Builder> more){
        return more.apply(builder(name,"core/position_tex_color").withSampler("Sampler0").withVertexFormat(class_290.field_1575,QUADS)).build();
    }
    private static RenderPipeline.Builder builder(String name,String shader){
        return RenderPipeline.builder().withLocation("vesper_probe/"+name).withVertexShader(shader).withFragmentShader(shader)
                .withUniform("DynamicTransforms",class_10789.field_60031).withUniform("Projection",class_10789.field_60031)
                .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withCull(false);
    }

    // ---------------------------------------------------------------- data

    /** The same bytes every time for the same seed. */
    static ByteBuffer noise(int bytes,int seed){
        ByteBuffer b=direct(bytes);
        java.util.Random r=new java.util.Random(seed);
        for(int i=0;i<bytes;i++)b.put((byte)r.nextInt(256));
        return b.flip();
    }
    static ByteBuffer direct(int bytes){return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());}

    /** DynamicTransforms: model view matrix, colour, model offset, texture matrix. */
    private static ByteBuffer transform(float x,float y,float r,float g,float b,float a){
        ByteBuffer o=direct(160);
        for(int m=0;m<16;m++)o.putFloat(m*4,m%5==0?1:0);
        o.putFloat(48,x).putFloat(52,y);
        o.putFloat(64,r).putFloat(68,g).putFloat(72,b).putFloat(76,a);
        for(int m=0;m<16;m++)o.putFloat(96+m*4,m%5==0?1:0);
        return o;
    }
    /** Vertices of any of the two formats: positions, texture positions (or null), and a colour that changes from one to the next. */
    private static ByteBuffer vertexBytes(VertexFormat f,float[] xyz,float[] uv,int argb){
        int n=xyz.length/3, size=f.getVertexSize();
        ByteBuffer o=direct(n*size);
        for(int i=0;i<n;i++)for(int e=0;e<f.getElements().size();e++){
            int at=i*size+f.getOffset(f.getElements().get(e));
            switch(f.getElementAttributeNames().get(e)){
                case "Position"->o.putFloat(at,xyz[3*i]).putFloat(at+4,xyz[3*i+1]).putFloat(at+8,xyz[3*i+2]);
                case "UV0"->o.putFloat(at,uv[2*i]).putFloat(at+4,uv[2*i+1]);
                case "Color"->o.put(at,(byte)((argb>>16)-37*i)).put(at+1,(byte)((argb>>8)+29*i)).put(at+2,(byte)(argb+53*i)).put(at+3,(byte)(argb>>>24));
                default->throw new IllegalStateException("vertex format "+f);
            }
        }
        return o;
    }
    /** A white quad over the whole target. */
    private static ByteBuffer screenBytes(VertexFormat f){
        ByteBuffer o=vertexBytes(f,new float[]{-1,-1,0, 1,-1,0, 1,1,0, -1,1,0},new float[]{0,0,1,0,1,1,0,1},-1);
        int color=f.getOffset(f.getElements().get(f.getElementAttributeNames().indexOf("Color")));
        for(int i=0;i<4;i++)o.putInt(i*f.getVertexSize()+color,-1);
        return o;
    }
    private static ByteBuffer indexBytes(VertexFormat.class_5595 type,int... values){
        ByteBuffer o=direct(values.length*type.field_27375);
        for(int v:values)if(type==INTS)o.putInt(v);else o.putShort((short)v);
        return o.flip();
    }

    /** Waits for everything asked for so far. OpenGL may keep its commands to itself until it is told to send them, the fence included. */
    static boolean await(GpuDevice device,CommandEncoder encoder,long ns){
        try(GpuFence f=encoder.createFence()){
            if(!(device instanceof VulkanGpu))GL11C.glFlush();
            return f.awaitCompletion(ns);
        }
    }

    interface Draw{void on(RenderPass pass,int vertices);}

    /** One job's device, objects and results. */
    static final class Kit implements AutoCloseable{
        final GpuDevice device;
        final CommandEncoder encoder;
        final GpuBuffer projection;
        private final String job;
        private final Map<String,Shot> out;
        private final List<AutoCloseable> objects=new ArrayList<>();
        /** For the next result only. */
        Rule rule=Rule.EQUAL;
        byte[] before;

        Kit(GpuDevice device,String job,Map<String,Shot> out){
            this.device=device;
            this.job=job;
            this.out=out;
            encoder=device.createCommandEncoder();
            // Not symmetric in any direction, and w changes over the picture: turned or flattened results would show.
            float[] m={0.95f,0.05f,0.02f,0.15f, -0.04f,0.9f,0.03f,0.1f, 0.01f,0.02f,0.6f,0.05f, 0.02f,-0.03f,0.1f,1f};
            ByteBuffer b=direct(64);
            for(float f:m)b.putFloat(f);
            projection=keep(device.createBuffer(()->"projection",GpuBuffer.USAGE_UNIFORM,b.flip()));
        }
        <T extends AutoCloseable> T keep(T o){objects.add(o);return o;}

        GpuTexture texture(String name,TextureFormat f,int w,int h,int mips){return keep(device.createTexture(name,TARGET,f,w,h,1,mips));}
        GpuTextureView view(GpuTexture t,int mip,int mips){return keep(device.createTextureView(t,mip,mips));}
        class_12137 sampler(AddressMode a,FilterMode min,FilterMode mag,int anisotropy,OptionalDouble maxLod){
            return keep(device.createSampler(a,a,min,mag,anisotropy,maxLod));
        }
        GpuBuffer vertices(VertexFormat f,float[] xyz,int argb){return keep(device.createBuffer(()->"vertices",GpuBuffer.USAGE_VERTEX,vertexBytes(f,xyz,null,argb)));}
        GpuBuffer indices(VertexFormat.class_5595 type,int... values){return keep(device.createBuffer(()->"indices",GpuBuffer.USAGE_INDEX,indexBytes(type,values)));}
        GpuBuffer transforms(float x,float y,float r,float g,float b,float a){
            return keep(device.createBuffer(()->"transforms",GpuBuffer.USAGE_UNIFORM,transform(x,y,r,g,b,a)));
        }
        void uniforms(RenderPass p){
            p.setUniform("Projection",projection);
            p.setUniform("DynamicTransforms",transforms(0.02f,-0.03f,1,0.9f,0.8f,0.95f));
        }
        /** A texture whose mip levels look different: noise over a coloured checkerboard. */
        GpuTexture checked(){
            GpuTexture t=texture("checked",TextureFormat.RGBA8,32,32,4);
            for(int m=0;m<4;m++){
                int size=32>>m;
                ByteBuffer b=noise(size*size*4,60+m);
                for(int i=0;i<size*size;i++){
                    boolean dark=((i%size>>1)+(i/size>>1))%2==0;
                    b.put(4*i+m%3,(byte)(dark?20:240)).put(4*i+3,(byte)255);
                }
                encoder.writeToTexture(t,b,class_1011.class_1012.field_4997,m,0,0,0,size,size);
            }
            return t;
        }

        void pass(GpuTextureView c,OptionalInt clear,GpuTextureView d,OptionalDouble clearDepth,Consumer<RenderPass> body){
            try(RenderPass p=d==null?encoder.createRenderPass(()->job,c,clear):encoder.createRenderPass(()->job,c,clear,d,clearDepth)){body.accept(p);}
        }
        void simple(String name,RenderPipeline p,float[] xyz,Draw draw){
            GpuTexture t=texture("target",TextureFormat.RGBA8,W,H,1);
            GpuBuffer v=vertices(p.getVertexFormat(),xyz,0x90C08040);
            pass(view(t,0,1),OptionalInt.of(0xFF203040),null,OptionalDouble.empty(),r->{
                r.setPipeline(p);
                uniforms(r);
                r.setVertexBuffer(0,v);
                draw.on(r,xyz.length/3);
            });
            shot(name,t,0);
        }
        private static final int[] QUAD={0,1,2,2,3,0, 4,5,6,6,7,4};
        /** Two half transparent quads on a background that has all kinds of colours. */
        void overlapping(String name,RenderPipeline p){
            GpuTexture t=texture("target",TextureFormat.RGBA8,W,H,1);
            encoder.writeToTexture(t,noise(W*H*4,70),class_1011.class_1012.field_4997,0,0,0,0,W,H);
            GpuBuffer v=vertices(p.getVertexFormat(),new float[]{-0.8f,-0.7f,0, 0.3f,-0.6f,0, 0.4f,0.5f,0, -0.7f,0.6f,0,
                    -0.2f,-0.3f,0, 0.8f,-0.2f,0, 0.7f,0.8f,0, -0.1f,0.7f,0},0x70E0A030), i=indices(SHORTS,QUAD);
            pass(view(t,0,1),OptionalInt.empty(),null,OptionalDouble.empty(),r->{
                r.setPipeline(p);
                uniforms(r);
                r.setVertexBuffer(0,v);
                r.setIndexBuffer(i,SHORTS);
                r.drawIndexed(0,0,12,1);
            });
            shot(name,t,0);
        }
        /** Two sloped quads that go through each other, one also through the cleared depth. */
        void crossing(String name,RenderPipeline p){
            GpuTexture t=texture("target",TextureFormat.RGBA8,W,H,1), d=texture("depth",TextureFormat.DEPTH32,W,H,1);
            GpuBuffer v=vertices(p.getVertexFormat(),new float[]{-0.8f,-0.7f,-0.9f, 0.6f,-0.6f,0.9f, 0.6f,0.5f,0.9f, -0.8f,0.6f,-0.9f,
                    -0.5f,-0.8f,0.8f, 0.8f,-0.7f,-0.8f, 0.7f,0.8f,-0.7f, -0.6f,0.7f,0.7f},0xFFE0A030), i=indices(SHORTS,QUAD);
            pass(view(t,0,1),OptionalInt.of(0xFF101010),view(d,0,1),OptionalDouble.of(0.6),r->{
                r.setPipeline(p);
                uniforms(r);
                r.setVertexBuffer(0,v);
                r.setIndexBuffer(i,SHORTS);
                r.drawIndexed(0,0,12,1);
            });
            // Equal, greater and unwritten depth may rightly leave one of the two flat.
            read(name+", colour",t,0,0,0,W,H,false);
            depth(name+", depth",d,false);
        }
        /** A floor going away from the viewer: large texels in front, small ones behind. */
        void sampled(String name,RenderPipeline p,GpuTexture from,int mip,int mips,class_12137 s){
            GpuTexture t=texture("target",TextureFormat.RGBA8,W,H,1);
            GpuBuffer v=keep(device.createBuffer(()->"floor",GpuBuffer.USAGE_VERTEX,vertexBytes(p.getVertexFormat(),
                    new float[]{-0.95f,-0.9f,0, 0.9f,-0.85f,0, 0.5f,0.8f,0, -0.5f,0.9f,0},new float[]{-0.3f,-0.2f, 1.4f,-0.1f, 6.3f,9.7f, -4.6f,9.2f},0xFFFFFFFF)));
            GpuBuffer i=indices(SHORTS,0,1,2,2,3,0);
            GpuTextureView view=view(from,mip,mips);
            pass(view(t,0,1),OptionalInt.of(0),null,OptionalDouble.empty(),r->{
                r.setPipeline(p);
                uniforms(r);
                r.bindTexture("Sampler0",view,s);
                r.setVertexBuffer(0,v);
                r.setIndexBuffer(i,SHORTS);
                r.drawIndexed(0,0,6,1);
            });
            shot(name,t,0);
        }

        /** Every depth value as the red of a pixel of its own. */
        void depth(String name,GpuTexture d,boolean picture){
            int w=d.getWidth(0), h=d.getHeight(0);
            GpuTexture t=texture("depth as colour",TextureFormat.RGBA8,w,h,1);
            RenderPipeline p=textured("show_depth",b->b);
            ByteBuffer identity=direct(64);
            for(int m=0;m<16;m++)identity.putFloat(m%5==0?1:0);
            GpuBuffer whole=keep(device.createBuffer(()->"identity",GpuBuffer.USAGE_UNIFORM,identity.flip())), transforms=transforms(0,0,1,1,1,1),
                    v=keep(device.createBuffer(()->"screen",GpuBuffer.USAGE_VERTEX,screenBytes(p.getVertexFormat()))), i=indices(SHORTS,0,1,2,2,3,0);
            GpuTextureView view=view(d,0,1);
            class_12137 s=sampler(AddressMode.CLAMP_TO_EDGE,FilterMode.NEAREST,FilterMode.NEAREST,1,OptionalDouble.empty());
            pass(view(t,0,1),OptionalInt.of(0),null,OptionalDouble.empty(),r->{
                r.setPipeline(p);
                r.setUniform("Projection",whole);
                r.setUniform("DynamicTransforms",transforms);
                r.bindTexture("Sampler0",view,s);
                r.setVertexBuffer(0,v);
                r.setIndexBuffer(i,SHORTS);
                r.drawIndexed(0,0,6,1);
            });
            read(name,t,0,0,0,w,h,picture);
        }

        void shot(String name,GpuTexture t,int mip){read(name,t,mip,0,0,t.getWidth(mip),t.getHeight(mip),true);}
        void flat(String name,GpuTexture t,int mip){read(name,t,mip,0,0,t.getWidth(mip),t.getHeight(mip),false);}
        void part(String name,GpuTexture t,int mip,int x,int y,int w,int h){read(name,t,mip,x,y,w,h,true);}
        private void read(String name,GpuTexture t,int mip,int x,int y,int w,int h,boolean picture){
            int bytes=w*h*t.getFormat().pixelSize(), at=16;
            // The game's OpenGL backend asks for more room than a part of a texture takes: enough for the whole of it is enough.
            int room=at+t.getWidth(0)*t.getHeight(0)*t.getFormat().pixelSize();
            try(GpuBuffer b=device.createBuffer(()->"readback",GpuBuffer.USAGE_MAP_READ|GpuBuffer.USAGE_COPY_DST,room)){
                encoder.copyTextureToBuffer(t,b,at,()->{},mip,x,y,w,h);
                put(name,b,at,bytes,w,picture);
            }
        }
        void shot(String name,GpuBuffer from,int at,int bytes){
            try(GpuBuffer b=device.createBuffer(()->"readback",GpuBuffer.USAGE_MAP_READ|GpuBuffer.USAGE_COPY_DST,bytes)){
                encoder.copyToBuffer(from.slice(at,bytes),b.slice());
                put(name,b,0,bytes,bytes,true);
            }
        }
        private void put(String name,GpuBuffer b,int at,int bytes,int width,boolean picture){
            if(!await(device,encoder,10_000_000_000L))throw new IllegalStateException("no result within 10 s");
            byte[] data=new byte[bytes];
            try(GpuBuffer.MappedView v=encoder.mapBuffer(b.slice(at,bytes),true,false)){v.data().get(data);}
            if(out.put(job+": "+name,new Shot(data,width,rule,picture,before))!=null)throw new IllegalStateException("two shots called "+name);
            rule=Rule.EQUAL;
            before=null;
        }

        @Override public void close(){
            for(int i=objects.size()-1;i>=0;i--)try{objects.get(i).close();}catch(RuntimeException e){throw e;}catch(Exception e){throw new IllegalStateException(e);}
        }
    }
}
