package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.class_10789;
import net.minecraft.class_10799;
import net.minecraft.class_10865;
import net.minecraft.class_2960;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11C;

/**
 * Developer tool, never called by the game: runs GpuScene on the game's own OpenGL backend (in a hidden window) and on
 * VulkanGpu, on this machine's real drivers, and compares every byte that comes back. Then what VulkanGpu must refuse.
 *
 *   java -cp <engine classes>;<libs with the LWJGL natives>;<mapped game jar>;<game jar>;<game libraries> vesper.engine.vulkan.GpuDeviceProbe [validation]
 *
 * The game's jar is the source of the shaders its OpenGL backend compiles. Nothing of Minecraft is started.
 * Every part runs, also after one has failed; what failed is listed again at the end.
 * Exit code 0 = every check passed, 2 = no usable Vulkan here (the reason is printed), 1 = a check failed.
 */
public final class GpuDeviceProbe{
    private GpuDeviceProbe(){}

    private static final List<String> failed=new ArrayList<>();
    /** Notes a failure and goes on: the checks after it may say more. */
    private static void check(boolean ok,String what){
        System.out.println((ok?"ok   ":"FAIL ")+what);
        if(!ok)failed.add(what);
    }
    private interface Part{void run(VulkanGpu vulkan) throws Exception;}
    /** False if it could not go on to its end. */
    private static boolean part(String name,Try t){
        try{
            t.run();
            return true;
        }catch(Exception|AssertionError|LinkageError e){
            check(false,name+" stopped: "+(e instanceof AssertionError?e.getMessage():e));
            if(!(e instanceof AssertionError))e.printStackTrace(System.out);
            return false;
        }
    }

    public static void main(String[] args) throws Exception{
        boolean validation=List.of(args).contains("validation");
        if(!GLFW.glfwInit())throw new IllegalStateException("glfwInit failed");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT,GLFW.GLFW_TRUE);
        long window=GLFW.glfwCreateWindow(64,64,"Vesper GpuDevice probe",0,0);
        if(window==0)throw new IllegalStateException("no OpenGL window");
        int exit=0;
        try{
            RenderSystem.initRenderThread();
            GpuDevice gl=new class_10865(window,0,false,GpuDeviceProbe::source,false);
            use(gl);
            System.out.println("OpenGL: "+gl.getRenderer()+", "+gl.getVersion());
            VulkanGpu.Opened opened=VulkanGpu.open(validation);
            if(opened.device()==null){
                System.out.println("no Vulkan device: "+opened.refusal());
                exit=2;
            }else{
                onOneDevice(gl,opened.device(),validation);
                part("objects left open",()->forgotten(validation));
                part("a batch the driver refuses",()->refusedByTheDriver(validation));
                part("a device lost while recording",()->lostWhileRecording(validation));
                part("a hang while opening",()->hangsWhileOpening(validation));
                part("hangs",()->hangs(validation));
                part("without Vulkan",()->withoutVulkan(gl));
                check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"no OpenGL error left behind");
                System.out.println(failed.isEmpty()?"Vesper GpuDevice probe passed.":"Vesper GpuDevice probe FAILED, all parts were run. "+failed.size()+" failed:");
                for(String f:failed)System.out.println("     "+f);
                if(!failed.isEmpty())exit=1;
            }
        }catch(AssertionError|RuntimeException e){
            System.out.println("FAIL "+(e instanceof AssertionError?e.getMessage():e));
            if(!(e instanceof AssertionError))e.printStackTrace(System.out);
            exit=1;
        }finally{
            GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
        }
        System.exit(exit);
    }

    /** The parts that share a device. One that stops half way may leave something open or a device that is lost, so the next gets a new one. */
    private static void onOneDevice(GpuDevice gl,VulkanGpu vulkan,boolean validation) throws ReflectiveOperationException{
        System.out.println("Vulkan: "+vulkan.getImplementationInformation()+", "+vulkan.describe());
        Map<String,Part> parts=new java.util.LinkedHashMap<>();
        parts.put("the scene",v->compare(gl,v));
        parts.put("copies away from the corner",v->offsetCopy(gl,v));
        parts.put("refusals",v->refusals(gl,v));
        parts.put("depth",GpuDeviceProbe::depth);
        parts.put("as the game's device",v->asTheGamesDevice(gl,v));
        parts.put("callbacks that record",GpuDeviceProbe::callbacksThatRecord);
        parts.put("the format of lines",v->lineFormat());
        parts.put("pipelines",v->pipelines(gl,v));
        parts.put("the driver's own lines",v->driversOwnLines(gl,v));
        parts.put("post effects",v->effects(gl,v));
        parts.put("large blurs",v->largeBlurs(gl,v));
        parts.put("effects left out",v->leftOut(gl,v));
        parts.put("many textures",v->manyTextures(gl,v));
        for(var p:parts.entrySet()){
            VulkanGpu now=vulkan;
            if(part(p.getKey(),()->p.getValue().run(now)))continue;
            use(gl);
            part("closing the device after that",now::close);
            vulkan=VulkanGpu.open(validation).device();
            if(vulkan==null){
                check(false,"no new Vulkan device after that: the parts after \""+p.getKey()+"\" that share one were not run");
                return;
            }
        }
        check(vulkan.open()==0,"every object made on the Vulkan device was closed");
        System.out.println("Vulkan: "+vulkan.describe());
        part("closing the device",vulkan::close);
    }

    /** What the game's device would be; there is no setter. */
    static void use(GpuDevice d) throws ReflectiveOperationException{
        var f=RenderSystem.class.getDeclaredField("DEVICE");
        f.setAccessible(true);
        f.set(null,d);
    }

    private static final Pattern IMPORT=Pattern.compile("\\s*#moj_import\\s*<(?:minecraft:)?([a-z0-9_/]+\\.glsl)>\\s*");
    /** Shaders from the game's jar, read when its OpenGL backend compiles them; each import once, in its first place. */
    static String source(class_2960 id,ShaderType type){
        String text=text("assets/"+id.method_12836()+"/shaders/"+id.method_12832()+(type==ShaderType.VERTEX?".vsh":".fsh"));
        if(text==null)return null;
        StringBuilder out=new StringBuilder();
        Set<String> imported=new HashSet<>();
        for(String line:text.split("\\R")){
            Matcher m=IMPORT.matcher(line);
            if(!m.matches())out.append(line).append('\n');
            else if(imported.add(m.group(1))){
                String part=text("assets/minecraft/shaders/include/"+m.group(1));
                if(part==null)return null;
                out.append(part.replaceAll("(?m)^#version.*$","")).append('\n');
            }
        }
        return out.toString();
    }
    private static String text(String path){
        try(InputStream in=GpuDeviceProbe.class.getClassLoader().getResourceAsStream(path)){
            return in==null?null:new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }catch(IOException e){
            return null;
        }
    }

    private static void compare(GpuDevice gl,VulkanGpu vulkan){
        Map<String,GpuScene.Shot> expected=GpuScene.run(gl), again=GpuScene.run(gl), actual=GpuScene.run(vulkan);
        check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"the scene is valid OpenGL");
        List<String> empty=GpuScene.empty(expected);
        check(empty.isEmpty(),"every OpenGL picture shows something"+(empty.isEmpty()?"":", not: "+empty));
        for(GpuScene.Difference d:GpuScene.compare(expected,again))
            if(d.largest()!=0)throw new AssertionError("OpenGL differs from itself: "+d);
        int wrong=0;
        for(GpuScene.Difference d:GpuScene.compare(expected,actual)){
            System.out.println((d.same()?"ok   ":"DIFF ")+d);
            if(!d.same())wrong++;
        }
        check(wrong==0,expected.size()+" results from the Vulkan device compared with OpenGL, "+wrong+" differ");
        // The comparison itself: a changed picture must be found.
        GpuScene.Shot some=expected.get("draws: triangles");
        byte[] changed=some.bytes().clone();
        changed[400]+=9;
        check(!GpuScene.difference("",some,new GpuScene.Shot(changed,some.width(),some.rule(),true),null).same(),"one changed byte is noticed");
    }

    /**
     * A rectangle copied away from the corner. By the names and bounds checks of the contract it is w x h pixels; the game's
     * OpenGL backend hands x, y, w, h to a call that takes two corners, so it copies another one, and always mip level 0. The
     * game itself only copies whole depth textures. VulkanGpu does what the contract says.
     */
    private static void offsetCopy(GpuDevice gl,VulkanGpu vulkan){
        for(int mip=0;mip<2;mip++){
            check(copied(vulkan,mip)==20*20,"a copy away from the corner of mip level "+mip+" has the right size and place");
            System.out.println("     the game's OpenGL backend copies "+copied(gl,mip)+" pixels there instead of "+20*20+" (a size taken for a corner would give "+17*16+")");
        }
    }
    /** Copies 20x20 pixels at 3,4 to the same place; how many arrived, -1 if one outside was touched or came wrong. */
    private static int copied(GpuDevice d,int mip){
        CommandEncoder e=d.createCommandEncoder();
        int all=GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_RENDER_ATTACHMENT, n=32;
        try(GpuTexture a=d.createTexture("a",all,TextureFormat.RGBA8,n<<mip,n<<mip,1,mip+1);GpuTexture c=d.createTexture("c",all,TextureFormat.RGBA8,n<<mip,n<<mip,1,mip+1);
            GpuBuffer b=d.createBuffer(()->"b",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,4*n*n)){
            var from=GpuScene.noise(4*n*n,1);
            e.writeToTexture(a,from,net.minecraft.class_1011.class_1012.field_4997,mip,0,0,0,n,n);
            e.writeToTexture(c,java.nio.ByteBuffer.allocateDirect(4*n*n),net.minecraft.class_1011.class_1012.field_4997,mip,0,0,0,n,n);
            e.copyTextureToTexture(a,c,mip,3,4,3,4,20,20);
            e.copyTextureToBuffer(c,b,0,()->{},mip);
            GpuScene.await(d,e,5_000_000_000L);
            int count=0;
            try(GpuBuffer.MappedView v=e.mapBuffer(b,true,false)){
                var now=v.data().order(java.nio.ByteOrder.nativeOrder());
                for(int i=0;i<n*n;i++){
                    int is=now.getInt(4*i);
                    if(is==0)continue;
                    if(is!=from.order(java.nio.ByteOrder.nativeOrder()).getInt(4*i)||i%n<3||i%n>=23||i/n<4||i/n>=24)return -1;
                    count++;
                }
            }
            return count;
        }
    }

    private interface Try{void run() throws Exception;}
    private static void refused(String what,Try t){
        try{
            t.run();
        }catch(IllegalArgumentException|IllegalStateException|UnsupportedOperationException|GpuContext.Refused e){
            System.out.println("ok   refused: "+what+" ("+e.getMessage()+")");
            return;
        }catch(Exception e){
            check(false,what+" failed with "+e);
            return;
        }
        check(false,"not refused: "+what);
    }

    private static void refusals(GpuDevice gl,VulkanGpu vulkan){
        CommandEncoder e=vulkan.createCommandEncoder();
        try(GpuBuffer plain=vulkan.createBuffer(()->"plain",GpuBuffer.USAGE_COPY_SRC,64);
            GpuTexture t=vulkan.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,8,8,1,1);
            GpuTextureView v=vulkan.createTextureView(t);
            GpuBuffer foreign=gl.createBuffer(()->"foreign",GpuBuffer.USAGE_COPY_SRC,64)){
            refused("writing to a buffer not made for it",()->e.writeToBuffer(plain.slice(),GpuScene.noise(8,1)));
            refused("mapping a buffer not made for it",()->e.mapBuffer(plain,true,false));
            refused("a buffer of the OpenGL device",()->e.copyToBuffer(foreign.slice(),plain.slice()));
            refused("writing to a texture not made for it",()->e.writeToTexture(t,GpuScene.noise(256,1),net.minecraft.class_1011.class_1012.field_4997,0,0,0,0,8,8));
            refused("a texture with too many mip levels",()->vulkan.createTexture("x",1,TextureFormat.RGBA8,8,8,1,5));
            refused("a texture larger than the GPU allows",()->vulkan.createTexture("x",1,TextureFormat.RGBA8,vulkan.getMaxTextureSize()+1,8,1,1));
            refused("a cube map with one layer",()->vulkan.createTexture("x",1|GpuTexture.USAGE_CUBEMAP_COMPATIBLE,TextureFormat.RGBA8,8,8,1,1));
            refused("showing a picture without a window",()->e.presentTexture(v));
            // Each of these would read memory that is not the caller's, or end the process.
            var rgba=net.minecraft.class_1011.class_1012.field_4997;
            var heap=java.nio.ByteBuffer.allocate(256);
            refused("a new buffer from the Java heap",()->vulkan.createBuffer(()->"x",GpuBuffer.USAGE_COPY_SRC,heap));
            try(GpuBuffer to=vulkan.createBuffer(()->"to",GpuBuffer.USAGE_COPY_DST,256);GpuTexture into=vulkan.createTexture("into",GpuTexture.USAGE_COPY_DST,TextureFormat.RGBA8,8,8,1,1);
                var image=new net.minecraft.class_1011(8,8,true)){
                refused("writing to a buffer from the Java heap",()->e.writeToBuffer(to.slice(),heap));
                refused("writing to a texture from the Java heap",()->e.writeToTexture(into,heap,rgba,0,0,0,0,8,8));
                refused("too few bytes for a texture",()->e.writeToTexture(into,GpuScene.noise(255,1),rgba,0,0,0,0,8,8));
                refused("a size whose bytes overflow",()->e.writeToTexture(into,GpuScene.noise(256,1),rgba,0,0,0,0,Integer.MAX_VALUE,Integer.MAX_VALUE));
                refused("an image's columns whose end overflows",()->e.writeToTexture(into,image,0,0,0,0,8,8,Integer.MAX_VALUE,0));
                refused("an image's rows whose end overflows",()->e.writeToTexture(into,image,0,0,0,0,8,8,0,Integer.MAX_VALUE));
                refused("a place in a texture whose end overflows",()->e.writeToTexture(into,image,0,0,Integer.MAX_VALUE,0,8,8,0,0));
                e.writeToTexture(into,image);   // the whole of it is fine
                image.close();
                refused("a closed image",()->e.writeToTexture(into,image));
            }
            refused("mip levels whose end overflows",()->vulkan.createTextureView(t,1,Integer.MAX_VALUE));
            try(GpuTexture own=vulkan.createTexture("own",GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_COPY_DST,TextureFormat.RGBA8,8,8,1,1)){
                refused("a copy onto itself within a texture",()->e.copyTextureToTexture(own,own,0,2,0,0,0,4,4));
                e.copyTextureToTexture(own,own,0,4,0,0,0,4,4);   // beside each other is fine
            }
            RenderPipeline unknown=other("core/gui","core/position_tex"), defined=other("core/block","core/block","VESPER_UNKNOWN");
            refused("a define the Vulkan shader does not know",()->{String why=vulkan.problem(defined);if(why!=null)throw new IllegalStateException(why);});
            check(!vulkan.precompilePipeline(unknown,null).isValid(),"a pipeline without a Vulkan shader is reported as not valid");
            RenderPass p=e.createRenderPass(()->"refusals",v,OptionalInt.of(0));
            refused("a pipeline without a Vulkan shader",()->p.setPipeline(unknown));
            refused("a draw without a pipeline",()->p.draw(0,3));
            refused("a second render pass",()->e.createRenderPass(()->"second",v,OptionalInt.empty()));
            refused("a copy inside a render pass",()->e.clearColorTexture(t,0));
            p.close();
            refused("a draw after the render pass",()->p.draw(0,3));
        }
    }

    /** Depth as it is, which the game's OpenGL backend cannot read back: only against what was asked for. */
    private static void depth(VulkanGpu vulkan){
        CommandEncoder e=vulkan.createCommandEncoder();
        try(GpuTexture c=vulkan.createTexture("c",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,8,8,1,1);
            GpuTexture d=vulkan.createTexture("d",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_SRC,TextureFormat.DEPTH32,8,8,1,1);
            GpuBuffer b=vulkan.createBuffer(()->"b",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,256)){
            e.clearDepthTexture(d,0.3);
            e.clearColorAndDepthTextures(c,0,d,0.7,2,1,3,4);
            e.copyTextureToBuffer(d,b,0,()->{},0);
            boolean right=true;
            try(GpuBuffer.MappedView v=e.mapBuffer(b,true,false)){
                var f=v.data().order(java.nio.ByteOrder.nativeOrder());
                for(int i=0;i<64;i++)right&=f.getFloat(4*i)==(i%8>=2&&i%8<5&&i/8>=1&&i/8<5?0.7f:0.3f);
            }
            check(right,"depth read back directly holds the exact values it was cleared to");
        }
    }

    /** RenderSystem runs a readback's callback for its own device, a few frames later. */
    private static void asTheGamesDevice(GpuDevice gl,VulkanGpu vulkan) throws ReflectiveOperationException{
        use(vulkan);
        try(GpuTexture t=vulkan.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_SRC,TextureFormat.RGBA8,8,8,1,1);
            GpuBuffer b=vulkan.createBuffer(()->"b",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,256)){
            CommandEncoder e=vulkan.createCommandEncoder();
            int[] seen={0,0};
            e.clearColorTexture(t,0xFF336699);
            e.copyTextureToBuffer(t,b,0,()->{
                try(GpuBuffer.MappedView v=e.mapBuffer(b,true,false)){seen[1]=v.data().get(2)&255;}
                seen[0]++;
            },0);
            for(long end=System.nanoTime()+5_000_000_000L;seen[0]==0&&System.nanoTime()<end;)RenderSystem.executePendingTasks();
            check(seen[0]==1&&seen[1]==0x99,"RenderSystem runs a readback's callback on the Vulkan device, with the pixels there");
        }finally{
            use(gl);
        }
    }

    /**
     * Readbacks whose callback records the next one, while the ring of batches is used up and used again: the callback then runs
     * inside the wait for the batch that is to be recorded next. Nothing recorded there may be lost.
     */
    private static void callbacksThatRecord(VulkanGpu vulkan){
        CommandEncoder e=vulkan.createCommandEncoder();
        int rounds=3*GpuContext.BATCHES, read=GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ;
        int[] ran={0};
        try(GpuTexture t=vulkan.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_SRC,TextureFormat.RGBA8,8,8,1,1);
            GpuTexture late=vulkan.createTexture("late",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_SRC,TextureFormat.RGBA8,8,8,1,1);
            GpuBuffer first=vulkan.createBuffer(()->"first",read,256);GpuBuffer all=vulkan.createBuffer(()->"all",read,256L*rounds)){
            for(int i=0;i<rounds;i++){
                int round=i;
                e.clearColorTexture(t,0xFF000000|i+1);
                e.copyTextureToBuffer(t,first,0,()->{
                    ran[0]++;
                    e.clearColorTexture(late,0xFF000000|100+round);
                    e.copyTextureToBuffer(late,all,256L*round,()->{},0);
                },0);
                vulkan.gpu.submit();
            }
            vulkan.gpu.idle();   // runs the callbacks that are left
            vulkan.gpu.idle();   // finishes what those recorded
            int right=0;
            try(GpuBuffer.MappedView v=e.mapBuffer(all,true,false)){
                for(int i=0;i<rounds;i++)if((v.data().get(256*i+2)&255)==100+i)right++;
            }
            check(ran[0]==rounds&&right==rounds,rounds+" readbacks whose callbacks record new work: "+ran[0]+" ran, the work of "+right+" arrived");
        }
    }

    /** Where the attributes of the game's lines are: not where Vulkan could read real numbers. */
    private static void lineFormat(){
        var f=net.minecraft.class_290.field_63455;
        StringBuilder s=new StringBuilder();
        for(int i=0;i<f.getElements().size();i++)s.append(i==0?"":", ").append(f.getElementAttributeNames().get(i)).append(" at ").append(f.getOffset(f.getElements().get(i)));
        System.out.println("     vertices of lines: "+f.getVertexSize()+" bytes, "+s);
    }

    /** The rule for thin lines on lines that really are others: those this driver draws when it is not asked for OpenGL's pixels. */
    private static void driversOwnLines(GpuDevice gl,VulkanGpu vulkan){
        boolean had=vulkan.gpu.bresenham;
        if(!had){System.out.println("     this driver only has its own lines: compared above");return;}
        List<RenderPipeline> all=class_10799.method_67886();
        vulkan.pipelines.clear();
        vulkan.gpu.bresenham=false;
        try{
            int differs=0, pictures=0, wrong=0, cut=0;
            for(RenderPipeline p:all)if(PipelineScene.thinLines(p)){
                PipelineScene.Result r=PipelineScene.compare(p,PipelineScene.run(gl,p,all),PipelineScene.run(vulkan,p,all));
                cut+=r.cut();
                for(GpuScene.Difference d:r.differences()){
                    pictures++;
                    if(d.differs()>0)differs++;
                    if(!d.same()){
                        wrong++;
                        System.out.println("DIFF this driver's own lines: "+d);
                    }
                }
            }
            check(pictures>0&&wrong==0,pictures+" pictures of thin lines drawn by this driver's own rule: "+differs+" are not OpenGL's, "+wrong+" do not pass as lines"+cut(cut));
        }finally{
            vulkan.gpu.bresenham=true;
            vulkan.pipelines.clear();
        }
    }

    private static String cut(int pixels){return pixels==0?"":", "+pixels+" pixels left out: edges cut at the near plane that only one API draws";}

    private static RenderPipeline other(String vertex,String fragment,String... flags){
        RenderPipeline.Builder b=RenderPipeline.builder().withLocation("vesper_probe/other").withVertexShader(vertex).withFragmentShader(fragment)
                .withUniform("DynamicTransforms",class_10789.field_60031).withUniform("Projection",class_10789.field_60031)
                .withVertexFormat(net.minecraft.class_290.field_1590,com.mojang.blaze3d.vertex.VertexFormat.class_5596.field_27382);
        for(String f:flags)b=b.withShaderDefine(f);
        return b.build();
    }

    /** Every pipeline of the game's own list, drawn by the game's shaders on OpenGL and by Vesper's on Vulkan. */
    private static void pipelines(GpuDevice gl,VulkanGpu vulkan){
        List<RenderPipeline> all=class_10799.method_67886(), sorted=new ArrayList<>(all);
        sorted.sort(Comparator.comparing((RenderPipeline p)->p.getFragmentShader().toString()).thenComparing(p->p.getLocation().toString()));
        int identical=0, near=0, lines=0, single=0, differ=0, missing=0, cut=0;
        List<String> silent=new ArrayList<>();
        for(RenderPipeline p:sorted){
            String name=p.getLocation().method_12832()+" ("+p.getFragmentShader().method_12832()+")", why=vulkan.problem(p);
            if(why!=null){
                missing++;
                System.out.println("MISSING    "+name+": "+why);
                continue;
            }
            Map<String,GpuScene.Shot> expected=PipelineScene.run(gl,p,all);
            if(GL11C.glGetError()!=GL11C.GL_NO_ERROR)throw new AssertionError(name+": OpenGL error in the reference");
            // A picture that shows nothing, or the same for all values, would prove nothing.
            List<GpuScene.Shot> pictures=PipelineScene.telling(p,expected);
            int least=pictures.stream().mapToInt(s->PipelineScene.drawn(p,s)).min().orElse(0);
            if(least<150)silent.add(name+": OpenGL changed only "+least+" pixels");
            for(int i=0;i<pictures.size();i++)for(int j=0;j<i;j++)if(java.util.Arrays.equals(pictures.get(i).bytes(),pictures.get(j).bytes()))silent.add(name+": two sets of values, one picture");
            Map<String,GpuScene.Shot> actual;
            try{
                actual=PipelineScene.run(vulkan,p,all);
            }catch(VkLost e){
                throw e;
            }catch(RuntimeException|LinkageError e){
                differ++;
                System.out.println("DIFFERS    "+name+": "+e);
                continue;
            }
            PipelineScene.Result r=PipelineScene.compare(p,expected,actual);
            int largest=r.largest(), pixels=r.pixels();
            boolean same=r.same(), few=pixels<=PipelineScene.SINGLE, moved=same&&(pixels>0||r.cut()>0);
            cut+=r.cut();
            if(moved)lines++;else if(largest==0)identical++;else if(same)near++;else if(few)single++;else differ++;
            System.out.println((moved?"as lines   ":largest==0?"identical  ":same?"within "+GpuScene.TOLERANCE+"   ":few?pixels+" pixel(s) ":"DIFFERS    ")+name+", "+least+" pixels or more"+(moved||!same&&!few?", "+pixels+" differ":"")+cut(r.cut()));
            for(GpuScene.Difference x:r.differences())if(!x.same())System.out.println("             "+x);
            if(PipelineScene.thinLines(p))
                check(PipelineScene.compare(p,expected,PipelineScene.withLinesMissing(actual)).differences().stream().filter(x->!x.same()).count()==PipelineScene.VARIANTS,"lines missing from the middle of "+name+" are noticed in every picture");
            // Blocks a pipeline does not declare although its shader reads them: does OpenGL see them?
            for(GpuShaders.Block b:GpuPipelines.program(p).blocks())if(p.getUniforms().stream().noneMatch(u->u.name().equals(b.name()))){
                boolean seen=GpuScene.compare(expected,PipelineScene.run(gl,p,all,b.name())).stream().anyMatch(x->x.largest()>0);
                System.out.println("             the pipeline does not declare "+b.name()+"; the game's OpenGL backend "+(seen?"uses it all the same":"does not use what is set"));
            }
        }
        check(silent.isEmpty(),"every OpenGL picture of a pipeline shows something of its own"+(silent.isEmpty()?"":", not: "+silent));
        check(differ==0&&missing==0,all.size()+" pipelines of the game: "+identical+" identical, "+near+" within "+GpuScene.TOLERANCE+" of 255, "
                +lines+" with other thin lines, "+single+" with up to "+PipelineScene.SINGLE+" single pixels beyond that, "+differ+" differ, "+missing+" missing"+cut(cut));
    }

    /** Every post effect in the game's jar, run by the game's own code: with its shaders on OpenGL, with Vesper's on Vulkan. */
    private static void effects(GpuDevice gl,VulkanGpu vulkan) throws Exception{
        Set<String> names=EffectScene.names();
        int[] found=new int[3];   // identical, within the tolerance, differ
        int broken=0;
        for(String name:names)if(!part("post effect "+name,()->found[effect(gl,vulkan,name)]++)){
            broken++;
            if(!vulkan.gpu.alive())throw new AssertionError("the Vulkan device was lost");
        }
        check(found[2]==0&&broken==0&&names.size()>=6,names.size()+" post effects of the game: "+found[0]+" identical, "+found[1]+" within "+GpuScene.TOLERANCE+" of 255, "+found[2]+" differ, "+broken+" could not be compared");
    }
    /** 0 = the same bytes, 1 = within the tolerance, 2 = differs. */
    private static int effect(GpuDevice gl,VulkanGpu vulkan,String name) throws Exception{
        Map<String,GpuScene.Shot> untouched, expected, actual;
        try(var host=new EffectScene.Host();var effect=EffectScene.load(name,EffectScene.file(name),host)){
            untouched=EffectScene.run(gl,name,effect,host,true);
            expected=EffectScene.run(gl,name,effect,host,false);
        }
        if(GL11C.glGetError()!=GL11C.GL_NO_ERROR)throw new AssertionError("OpenGL error in the reference");
        use(vulkan);
        try(var host=new EffectScene.Host();var effect=EffectScene.load(name,EffectScene.file(name),host)){
            String why=new PostEffects().problem(vulkan,effect);
            if(why!=null)throw new AssertionError("it is left out: "+why);
            actual=EffectScene.run(vulkan,name,effect,host,false);
        }finally{
            use(gl);
        }
        // An effect that changes nothing on OpenGL would prove nothing.
        int least=Integer.MAX_VALUE;
        for(int v=0;v<EffectScene.VARIANTS;v++){
            String at=name+" "+v+": "+(name.equals("entity_outline")?"outline":"main");
            least=Math.min(least,GpuScene.pixels(untouched.get(at).bytes(),expected.get(at).bytes(),GpuScene.TOLERANCE));
        }
        if(least<1000)throw new AssertionError("OpenGL changed only "+least+" pixels");
        List<GpuScene.Difference> d=GpuScene.compare(expected,actual);
        int largest=d.stream().mapToInt(GpuScene.Difference::largest).max().orElseThrow();
        boolean same=d.stream().allMatch(GpuScene.Difference::same);
        System.out.println((largest==0?"identical  ":same?"within "+GpuScene.TOLERANCE+"   ":"DIFFERS    ")+"post effect "+name+", "+least+" pixels or more changed");
        for(GpuScene.Difference x:d)if(!x.same())System.out.println("             "+x+", "+GpuScene.pixels(expected.get(x.name()).bytes(),actual.get(x.name()).bytes(),GpuScene.TOLERANCE)+" pixels");
        return largest==0?0:same?1:2;
    }

    /**
     * Blurs of any radius end, as if they had the largest one allowed; that one is still OpenGL's. Only Vulkan draws the others: the
     * game's own loop might not end either.
     */
    private static void largeBlurs(GpuDevice gl,VulkanGpu vulkan) throws Exception{
        int most=GpuShaders.MOST_BLUR;
        Map<String,GpuScene.Shot> expected=blurred(gl,most+".0",0), largest;
        use(vulkan);
        try{
            largest=blurred(vulkan,most+".0",0);
            check(GpuScene.compare(expected,largest).stream().allMatch(GpuScene.Difference::same),"a blur over "+most+" texels is OpenGL's");
            for(String radius:List.of("65.0","67108864.0","1.0e30"))
                check(GpuScene.compare(largest,blurred(vulkan,radius,0)).stream().allMatch(d->d.largest()==0),"a blur over "+radius+" texels ends and is one over "+most);
            for(int option:new int[]{67108864,Integer.MAX_VALUE})
                check(GpuScene.compare(largest,blurred(vulkan,"0.0",option)).stream().allMatch(d->d.largest()==0),"so does one by a menu option of "+option);
            check(GpuScene.compare(blurred(vulkan,"0.0",0),blurred(vulkan,"0.0",-5)).stream().allMatch(d->d.largest()==0),"a menu option below 0 is 0");
        }finally{
            use(gl);
        }
    }
    /** The game's menu blur with a radius in its file (0 = the option's). */
    private static Map<String,GpuScene.Shot> blurred(GpuDevice d,String radius,int option) throws Exception{
        String file=EffectScene.file("blur"), changed=file.replaceAll("(\"type\": \"float\",\\s*\"value\": )0\\.0","$1"+radius);
        if(!radius.equals("0.0")&&changed.equals(file))throw new AssertionError("the game's file is written otherwise: blur");
        try(var host=new EffectScene.Host();var effect=EffectScene.load("blur",changed,host)){
            return EffectScene.run(d,"blur",effect,host,false,new int[]{option,option,option});
        }
    }

    /** Effects Vulkan cannot draw, as a pack might bring them: a reason for each, and nothing thrown. */
    private static void leftOut(GpuDevice gl,VulkanGpu vulkan) throws Exception{
        String invert=EffectScene.file("invert");
        Map<String,String> changed=new java.util.LinkedHashMap<>();
        changed.put("no Vulkan version of the shaders",invert.replace("minecraft:post/invert","vesper_probe:post/unknown"));
        changed.put("needs the input InSampler",invert.replace("\"In\"","\"Out\""));
        changed.put("needs the uniform InvertConfig",invert.replace("\"InvertConfig\"","\"OtherConfig\""));
        changed.put("bytes of BlitConfig",invert.replace("\"vec4\"","\"vec2\"").replace("[ 1.0, 1.0, 1.0, 1.0 ]","[ 1.0, 1.0 ]"));
        use(vulkan);
        try(var host=new EffectScene.Host()){
            for(var e:changed.entrySet()){
                if(e.getValue().equals(invert))throw new AssertionError("the game's file is written otherwise: "+e.getKey());
                try(var effect=EffectScene.load("changed",e.getValue(),host)){
                    PostEffects known=new PostEffects();
                    String why=known.problem(vulkan,effect);
                    check(why!=null&&why.contains(e.getKey())&&why.equals(known.problem(vulkan,effect)),"a post effect that cannot be drawn is left out: "+why);
                }
            }
        }finally{
            use(gl);
        }
    }

    /** More textures in one batch than a descriptor pool has, by the effect that has 12 in one pass. */
    private static void manyTextures(GpuDevice gl,VulkanGpu vulkan) throws Exception{
        int pools=vulkan.gpu.pools(), sets=GpuContext.SETS*GpuContext.TEXTURES_PER_SET/12+10;
        long layout=vulkan.pipelines.layout(GpuShaders.find("minecraft:core/screenquad","minecraft:post/transparency",GpuShaders.Defines.NONE)).set();
        Set<Long> made=new HashSet<>();
        for(int i=0;i<sets;i++)made.add(vulkan.gpu.descriptorSet(layout,12));
        check(made.size()==sets&&!made.contains(0L)&&vulkan.gpu.pools()>pools,sets+" sets of 12 textures in one batch take a second pool instead of too much of the first");
        vulkan.gpu.submit();
    }

    /** Without Vulkan there is a reason instead of a device or an exception, and OpenGL works on. */
    private static void withoutVulkan(GpuDevice gl){
        VulkanGpu.Opened none=VulkanGpu.open(false,()->0,null), broken=VulkanGpu.open(false,()->{throw new UnsatisfiedLinkError("simulated");},null);
        check(none.device()==null&&none.refusal().equals("no Vulkan loader library"),"no loader: refused ("+none.refusal()+")");
        check(broken.device()==null&&broken.refusal().equals("simulated"),"a loader that cannot be opened: refused ("+broken.refusal()+")");
        check(copied(gl,0)>0,"OpenGL still draws");
    }

    /** Closing the device with objects still open frees them; and a second device works after the first. */
    private static void forgotten(boolean validation){
        VulkanGpu d=VulkanGpu.open(validation).device();
        GpuTexture t=d.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,8,8,1,1);
        d.createTextureView(t);
        d.createCommandEncoder().clearColorTexture(t,-1);
        check(d.open()==2,"two objects left open");
        d.close();
        d.close();
        check(d.open()==0&&t.isClosed(),"closing the device closes them");
    }

    private static VkLost loss(Runnable r){
        try{r.run();}catch(VkLost e){return e;}
        return null;
    }
    /** A batch that cannot be ended or sent off (pretended): the device says so from then on, never tries again, and still closes. */
    private static void refusedByTheDriver(boolean validation){
        for(String what:List.of("vkEndCommandBuffer","vkQueueSubmit")){
            VulkanGpu d=VulkanGpu.open(validation).device();
            GpuContext gpu=d.gpu;
            CommandEncoder e=d.createCommandEncoder();
            GpuTexture t=d.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,512,512,1,1);
            for(int i=0;i<200;i++)e.clearColorTexture(t,i);
            gpu.submit();   // a good one, probably still at the GPU when the next one fails
            e.clearColorTexture(t,-1);
            if(what.equals("vkQueueSubmit"))gpu.pretendSubmit=VkStructs.ERROR_DEVICE_LOST;else gpu.pretendEnd=-1;
            VkLost first=loss(gpu::submit);
            check(first!=null&&first.getMessage().startsWith(what+" returned "),"a batch that fails goes to the caller ("+(first==null?"":first.getMessage())+")");
            // From here on the driver would take anything: whoever tries again is found out.
            gpu.pretendSubmit=gpu.pretendEnd=0;
            long given=gpu.attempts;
            List<VkLost> later=java.util.Arrays.asList(loss(gpu::submit),loss(gpu::idle),loss(()->e.clearColorTexture(t,0)),loss(e::createFence),loss(()->d.createTexture("u",1,TextureFormat.RGBA8,8,8,1,1)));
            check(later.stream().allMatch(l->l!=null&&l.getMessage().contains(first.getMessage())),"after that nothing is recorded, sent off or made, always with the first reason");
            d.close();
            check(gpu.attempts==given&&d.open()==0&&t.isClosed()&&gpu.device==0,"closing sends nothing off again and destroys everything");
        }
    }
    /**
     * The device is lost in a call that only makes an object, while a batch is being recorded (pretended): that batch must not be sent
     * off any more, whether something else is tried first or the device is closed at once, and with a render pass open as well.
     */
    private static void lostWhileRecording(boolean validation){
        RenderPipeline any=class_10799.method_67886().iterator().next();
        for(String what:List.of("vkAllocateMemory","vkMapMemory","vkCreateGraphicsPipelines","vkCreateImageView"))for(boolean atOnce:new boolean[]{true,false}){
            VulkanGpu d=VulkanGpu.open(validation).device();
            GpuContext gpu=d.gpu;
            CommandEncoder e=d.createCommandEncoder();
            GpuTexture t=d.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,512,512,1,1);
            GpuTextureView v=d.createTextureView(t);
            for(int i=0;i<200;i++)e.clearColorTexture(t,i);
            gpu.submit();   // a good one, probably still at the GPU
            e.clearColorTexture(t,-1);
            RenderPass pass=what.equals("vkCreateGraphicsPipelines")?e.createRenderPass(()->"open",v,OptionalInt.empty()):null;
            long given=gpu.attempts, recording=gpu.number();
            check(gpu.last()==recording,"a batch is being recorded when "+what+" fails"+(pass==null?"":", with a render pass open"));
            gpu.pretendResult=VkStructs.ERROR_DEVICE_LOST;
            gpu.pretendCall=what;
            VkLost first=loss(()->{
                switch(what){
                    // Too large for a shared block, so that the driver is really asked for memory; the CPU sees it, so it is mapped too.
                    case "vkAllocateMemory","vkMapMemory"->d.createBuffer(()->"large",GpuBuffer.USAGE_MAP_WRITE|GpuBuffer.USAGE_COPY_SRC,GpuMemory.OWN+1);
                    case "vkCreateGraphicsPipelines"->pass.setPipeline(any);
                    default->d.createTextureView(t);
                }
            });
            check(gpu.pretendCall==null&&first!=null&&first.getMessage().startsWith(what+" ")&&!gpu.alive()&&gpu.last()==recording-1,
                    "a device lost in "+what+" is remembered and the batch given up ("+(first==null?"no loss":first.getMessage())+")");
            if(!atOnce){
                if(pass!=null){
                    check(loss(()->pass.setPipeline(any))!=null,"nothing more goes into the open render pass");
                    pass.close();
                }
                List<VkLost> later=java.util.Arrays.asList(loss(gpu::submit),loss(gpu::idle),loss(()->e.clearColorTexture(t,0)),loss(e::createFence));
                check(later.stream().allMatch(l->l!=null&&l.getMessage().contains(first.getMessage())),"after that nothing is recorded or sent off, always with the first reason");
            }
            d.close();
            check(gpu.attempts==given&&d.open()==0&&t.isClosed()&&gpu.device==0,"closing "+(atOnce?"at once":"later")+" sends nothing off again and destroys everything");
        }
    }
    /** The driver hangs while the device is made: heard while it does, and also that it came back. */
    private static void hangsWhileOpening(boolean validation){
        List<String> told=java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        var heard=new java.util.concurrent.CountDownLatch(1);
        long usual=GpuContext.startPatience;
        GpuContext.startPatience=50_000_000L;
        VulkanGpu.Opened o;
        try{
            o=VulkanGpu.open(validation,()->{
                // Comes back only once the listener has heard of it, or the test has failed.
                try{heard.await(10,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException e){throw new IllegalStateException(e);}
                return VkPresenter.loader();
            },null,what->{
                told.add(String.valueOf(what));
                heard.countDown();
            });
        }finally{
            GpuContext.startPatience=usual;
        }
        try(VulkanGpu d=o.device()){
            check(d!=null&&told.size()>=2&&told.get(0).startsWith("loading the Vulkan library has not come back")&&told.get(1).equals("null"),
                    "a call that hangs while the device is made is told while it does, and that it came back: "+told);
        }
    }
    /** The device never gets idle, or never takes a batch (pretended): noticed after the time limit, and nothing is destroyed. These devices stay until the process ends. */
    private static void hangs(boolean validation){
        VulkanGpu s=VulkanGpu.open(validation).device();
        GpuTexture on=s.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,8,8,1,1);
        s.createCommandEncoder().clearColorTexture(on,-1);
        s.gpu.patience=300_000_000L;
        s.gpu.pretendSubmitHang=true;
        long start=System.nanoTime();
        VkLost e1=loss(s.gpu::submit), e2=loss(s.gpu::submit), e3=loss(()->s.createCommandEncoder().clearColorTexture(on,0));
        s.close();
        check(e1!=null&&e2!=null&&e3!=null&&e1.getMessage().startsWith("vkQueueSubmit did not come back")&&e1.getMessage().equals(e3.getMessage())&&System.nanoTime()-start<5_000_000_000L
                &&s.gpu.attempts==1&&s.gpu.stuck()&&s.gpu.device!=0&&!on.isClosed(),"a batch the driver never takes: told once in time, not tried again, nothing destroyed ("+(e1==null?"":e1.getMessage())+")");
        for(boolean before:new boolean[]{true,false}){
            VulkanGpu d=VulkanGpu.open(validation).device();
            GpuTexture t=d.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,8,8,1,1);
            d.createCommandEncoder().clearColorTexture(t,-1);
            d.gpu.patience=300_000_000L;
            d.gpu.pretendHang=true;
            long from=System.nanoTime();
            if(before){
                VkLost e=loss(d.gpu::idle);
                check(e!=null&&d.gpu.stuck()&&loss(d.gpu::submit)!=null,"a device that never gets idle counts as hung ("+(e==null?"":e.getMessage())+")");
            }
            d.close();
            check(System.nanoTime()-from<5_000_000_000L&&d.gpu.stuck()&&d.gpu.device!=0&&!t.isClosed(),"closing it "+(before?"after that":"without having noticed before")+" comes back in time and destroys nothing");
        }
    }
}
