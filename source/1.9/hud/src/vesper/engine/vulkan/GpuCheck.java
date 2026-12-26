package vesper.engine.vulkan;

import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The parts of VulkanGpu that need no driver: struct layouts, native call names, shaders, the memory allocator, and with
 * `game` (its classes are on the class path) which pipelines are taken and how results are compared. Called from
 * EngineCheck. What a driver does with them is GpuDeviceProbe's subject.
 */
public final class GpuCheck{
    private GpuCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkgpu: "+what);}

    public static void run(boolean game){
        check(GpuStructs.problem()==null,"struct layouts: "+GpuStructs.problem());
        check(GpuCalls.resolveProblem()==null,"native calls: "+GpuCalls.resolveProblem());
        numbers();
        shaders();
        allocator();
        memoryOrder();
        memory();
        waiting();
        check(SharedImages.driverProblem("Intel","Intel(R) Arc(TM) B580 Graphics")!=null&&SharedImages.driverProblem("NVIDIA Corporation","NVIDIA GeForce RTX 5060/PCIe/SSE2")==null
                &&SharedImages.driverProblem("ATI Technologies Inc.","AMD Radeon RX 7800 XT")==null&&SharedImages.driverProblem(null,null)==null,"sharing is refused with Intel's OpenGL only");
        WindowCheck.run();
        if(game)Game.run();
    }

    private static void shaders(){
        int programs=0;
        for(String pair:GpuShaders.names()){
            String[] names=pair.split(" ");
            // Every combination of the defines it knows; those with a value as the game uses them.
            List<String> defines=List.copyOf(GpuShaders.defines(pair));
            for(int set=0;set<1<<defines.size();set++){
                Map<String,String> values=new HashMap<>();
                Set<String> flags=new HashSet<>();
                for(int i=0;i<defines.size();i++)if((set>>i&1)!=0)switch(defines.get(i)){
                    case "ALPHA_CUTOUT"->values.put("ALPHA_CUTOUT","0.1");
                    case "PORTAL_LAYERS"->values.put("PORTAL_LAYERS","16");
                    default->flags.add(defines.get(i));
                }
                var d=new GpuShaders.Defines(values,flags);
                GpuShaders.Program p=GpuShaders.program(names[0],names[1],d,MADE_UP);
                check(GpuShaders.program(names[0],names[1],d,MADE_UP)==p,pair+" "+d+" is made once");
                check(Spirv.problem(p.vertex())==null,p.name()+" vertex: "+Spirv.problem(p.vertex()));
                check(Spirv.problem(p.fragment())==null,p.name()+" fragment: "+Spirv.problem(p.fragment()));
                long lists=p.textures().stream().filter(t->t.shape()==GpuShaders.Shape.LIST).count();
                check(p.blocks().size()<=GpuContext.UNIFORMS_PER_SET&&p.textures().size()-lists<=GpuContext.STAGE_TEXTURES&&lists<=GpuContext.LISTS_PER_SET,p.name()+" fits a descriptor pool");
                Set<Integer> bindings=new HashSet<>();
                p.blocks().forEach(b->bindings.add(b.binding()));
                p.textures().forEach(t->bindings.add(t.binding()));
                check(bindings.size()==p.blocks().size()+p.textures().size(),p.name()+": one binding for each");
                programs++;
            }
        }
        check(programs>=GpuShaders.names().size(),"programs");
        String gui="minecraft:core/gui", block="minecraft:core/block";
        check(GpuShaders.find(gui,"minecraft:core/position_tex",GpuShaders.Defines.NONE)==null&&GpuShaders.find("other:core/gui",gui,GpuShaders.Defines.NONE)==null,"other shaders are not known");
        check(GpuShaders.find(gui,gui,new GpuShaders.Defines(Map.of(),Set.of("EMISSIVE")))==null,"a define the shader does not know");
        check(GpuShaders.find(block,block,new GpuShaders.Defines(Map.of("ALPHA_CUTOUT","high"),Set.of()))==null,"a cutoff that is no number");
        // The places of a uniform block by the std140 rules, worked out by hand.
        check(GpuShaders.TRANSFORMS.bytes()==160&&GpuShaders.TRANSFORMS.members().get(3).offset()==96,"DynamicTransforms");
        check(GpuShaders.GLOBALS.members().stream().map(ShaderCode.Member::offset).toList().equals(List.of(0,16,32,40,44,48,52)),"Globals");
        check(GpuShaders.SECTION.members().stream().map(ShaderCode.Member::offset).toList().equals(List.of(0,64,72,80)),"ChunkSection");
        check(GpuShaders.LIGHTMAP.members().get(7).offset()==32&&GpuShaders.LIGHTMAP.bytes()==60,"LightmapInfo");
        check(GpuShaders.CONVOLVE.members().get(2).offset()==32&&GpuShaders.ROTSCALE.members().get(2).offset()==16&&GpuShaders.BLUR.bytes()==12,"the post effects' blocks");
        // Post effects: a radius that would make an endless shader is refused, and one of the file is used.
        String quad="minecraft:core/screenquad", outline="minecraft:post/entity_outline_box_blur";
        unread("an outline blur over",()->GpuShaders.program(quad,outline,GpuShaders.Defines.NONE,new GameNumbers(f->"float radius = 100000.0;")));
        check(GpuShaders.program(quad,outline,GpuShaders.Defines.NONE,new GameNumbers(f->"float radius = 5.0;")).fragment().length
                >GpuShaders.program(quad,outline,GpuShaders.Defines.NONE,MADE_UP).fragment().length,"a larger radius reads more texels");
        // The menu blur's radius is known only when it runs: its loop has to end at a limited number, whatever the uniforms hold.
        int[] blur=GpuShaders.program(quad,"minecraft:post/box_blur",GpuShaders.Defines.NONE,MADE_UP).fragment();
        check(loopsEndBy(blur,GpuShaders.MOST_BLUR)==1,"the blur's loop ends by "+GpuShaders.MOST_BLUR+" texels");
        check(loopsEndBy(blur,GpuShaders.MOST_BLUR-1)==0,"and that is the limit it has");
        // Mistakes in a shader are found when it is written.
        var c=new ShaderCode(new ShaderCode.Link(MADE_UP,"core/gui.fsh"),true);
        wrong("vectors of two sizes",()->c.add(c.constant(1,2),c.constant(1,2,3)));
        wrong("a fourth component of three",()->c.alpha(c.constant(1,2,3)));
        wrong("a value nobody handed on",()->c.from("nothing"));
        wrong("a uniform that is not there",()->c.uniform(GpuShaders.FOG,"FogColour"));
    }
    /** How many `a <= b` of a shader have a b that is clamped to 0..most. */
    private static int loopsEndBy(int[] w,int most){
        Set<Integer> zero=new HashSet<>(), limit=new HashSet<>(), limited=new HashSet<>();
        int found=0;
        for(int at=5;at<w.length;at+=w[at]>>>16)switch(w[at]&0xFFFF){
            case Spirv.OP_CONSTANT->{
                if(w[at+3]==Spirv.f(0))zero.add(w[at+2]);
                if(w[at+3]==Spirv.f(most))limit.add(w[at+2]);
            }
            case Spirv.OP_EXT_INST->{if(w[at+4]==Spirv.GLSL_FCLAMP&&zero.contains(w[at+6])&&limit.contains(w[at+7]))limited.add(w[at+2]);}
            case Spirv.OP_FORD_LESS_EQUAL->{if(limited.contains(w[at+4]))found++;}
            default->{}
        }
        return found;
    }
    /** Files with the names GpuShaders looks for, but other numbers than the game's: the game's jar need not be there for these checks. */
    private static final Map<String,String> FILES=Map.of(
            "post/entity_outline_box_blur.fsh","float radius = 3.0;",
            "post/entity_sobel.fsh","fragColor = vec4(outColor * 0.4, total);",
            "post/color_convolve.fsh","const vec3 Gray = vec3(0.2, 0.3, 0.4);\nconst float Saturation = 1.2;",
            "post/bits.fsh","const float Saturation = 1.3;\nfloat luma = dot(fractTexel, vec3(0.4, 0.3, 0.2));",
            "include/light.glsl","#define MINECRAFT_LIGHT_POWER   (0.25)\n#define MINECRAFT_AMBIENT_LIGHT (0.5)\n",
            "core/rendertype_lines.vsh","const float VIEW_SHRINK = 2.0 - (3.0 / 4.0);",
            "core/rendertype_clouds.vsh","const vec4[] faceColors = vec4[]("+row(24)+");",
            "core/rendertype_end_portal.fsh","const vec3[] COLORS = vec3[]("+row(48)+");\nconst mat4 SCALE_TRANSLATE = mat4("+row(16)+");\nmat4 translate = mat4("+row(18)+
                    ");\nmat2 rotate = f((layer * 5.0) * 2.0 + layer * 3.0);\nmat2 scale = mat2((1.0 - layer / 2.0) * 3.0);",
            "core/lightmap.fsh","float get_brightness(float level) { return level / (5.0 - 4.0 * level); }\nvec3 color = vec3(a, a * ((a * 0.1 + 0.2) * 0.3 + 0.4), a * (a * a * 0.5 + 0.6));\n"
                    +"color = b;\ncolor = mix(color, vec3(0.7), 0.1);\nvec3 darkened_color = color * vec3(0.1, 0.2, 0.3);\n"+"color = b;\n".repeat(5)+"color = mix(color, vec3(0.8), 0.2);");
    private static String row(int n){
        StringBuilder s=new StringBuilder("0.5");
        for(int i=1;i<n;i++)s.append(", ").append(i).append(".0");
        return s.toString();
    }
    private static final GameNumbers MADE_UP=new GameNumbers(f->FILES.getOrDefault(f,"if (color.a < 0.3) discard;"));

    private static void numbers(){
        String text="""
                // float A = 9.0;
                const vec3 A = vec3(1.0, .5, 2.); /* A = 7 */
                #define B 0.25 // half of a half
                float x = A.x * vec2_1; x = 3.0;
                if (tex.a < 0.1) discard;
                """;
        var n=new GameNumbers(f->f.equals("there")?text:null);
        check(java.util.Arrays.equals(n.named("there","A",3),new double[]{1,0.5,2}),"numbers of a constant, not those in names and comments");
        check(n.defined("there","B")==0.25&&n.assigned("there","x",2,1)[0]==3&&n.cutoff("there")==0.1,"a define, the second assignment, a limit for alpha");
        unread("cannot be read",()->n.named("elsewhere","A",3));
        unread("has 3 numbers for A, not 4",()->n.named("there","A",4));
        unread("has no x number 3",()->n.assigned("there","x",3,1));
        unread("has no C",()->n.defined("there","C"));
        // What a shader is made of changes with the files, and without them it is refused.
        String portal="minecraft:core/rendertype_end_portal", lines="minecraft:core/rendertype_lines";
        var d=new GpuShaders.Defines(Map.of("PORTAL_LAYERS","16"),Set.of());
        var other=new GameNumbers(f->f.endsWith("portal.fsh")?FILES.get(f).replace("(0.5, 1.0, 2.0, 3.0","(0.5, 1.5, 2.0, 3.0"):"");
        check(!java.util.Arrays.equals(GpuShaders.program(portal,portal,d,MADE_UP).fragment(),GpuShaders.program(portal,portal,d,other).fragment()),"the portal's numbers are those of the file");
        unread("cannot be read",()->GpuShaders.program(portal,portal,d,new GameNumbers(f->null)));
        unread("has no VIEW_SHRINK",()->GpuShaders.program(lines,lines,GpuShaders.Defines.NONE,other));
    }
    private static void unread(String why,Runnable r){
        try{r.run();}catch(GpuContext.Refused e){
            check(e.getMessage().contains(why),"refused for another reason than \""+why+"\": "+e.getMessage());
            return;
        }
        throw new AssertionError("vkgpu: not refused: "+why);
    }

    private static void wrong(String what,Runnable r){
        try{r.run();}catch(IllegalArgumentException e){return;}
        throw new AssertionError("vkgpu: not noticed: "+what);
    }

    /** Random use against a plain list of what is taken: never two owners of a byte, always aligned, everything comes back. */
    private static void allocator(){
        FreeSpace all=new FreeSpace(1000);
        check(all.take(1001,1)<0&&all.take(1000,1)==0&&all.take(1,1)<0,"exactly what is there");
        all.give(0,1000);
        check(all.empty(),"empty again");
        Random random=new Random(7);
        FreeSpace s=new FreeSpace(1<<16);
        List<long[]> taken=new ArrayList<>();
        int refused=0;
        for(int i=0;i<20000;i++){
            if(random.nextInt(100)<55){
                long bytes=1+random.nextInt(3000), align=1L<<random.nextInt(9), at=s.take(bytes,align);
                if(at<0){refused++;continue;}
                check(at%align==0&&at+bytes<=1<<16,"aligned and inside");
                for(long[] t:taken)check(at+bytes<=t[0]||t[0]+t[1]<=at,"two owners of "+at);
                taken.add(new long[]{at,bytes});
            }else if(!taken.isEmpty()){
                long[] t=taken.remove(random.nextInt(taken.size()));
                s.give(t[0],t[1]);
            }
            check(s.empty()==taken.isEmpty(),"empty() is right");
        }
        check(refused>0,"it was full at times");
        for(long[] t:taken)s.give(t[0],t[1]);
        check(s.empty()&&s.parts()==1,"freed space grows together again: "+s.parts()+" parts");
    }

    // Kinds of memory: the GPU's own, seen by the CPU without flushing, read quickly by the CPU.
    private static final int LOCAL=TerrainStructs.MEMORY_DEVICE_LOCAL, SEEN=TerrainStructs.MEMORY_HOST_VISIBLE|TerrainStructs.MEMORY_HOST_COHERENT, CACHED=GpuStructs.MEMORY_HOST_CACHED;

    /** Memory that is only numbers: block n is at address n * 2^32. */
    private static final class Fake implements GpuMemory.Driver{
        final long[] room;
        final List<Integer> asked=new ArrayList<>();
        final Map<Long,long[]> held=new HashMap<>();
        boolean mapFails;
        private long next=1;
        /** room = bytes left of each type. */
        Fake(long... room){this.room=room;}
        @Override public long allocate(long bytes,int type){
            asked.add(type);
            if(room[type]<bytes)return 0;
            room[type]-=bytes;
            held.put(next,new long[]{bytes,type});
            return next++;
        }
        @Override public long map(long memory){return mapFails?0:memory<<32;}
        @Override public void free(long memory){
            long[] m=held.remove(memory);
            check(m!=null,"memory freed twice");
            room[(int)m[1]]+=m[0];
        }
    }
    private static void memoryOrder(){
        GpuMemory.Use gpu=GpuMemory.Use.GPU, write=GpuMemory.Use.WRITE, read=GpuMemory.Use.READ;
        // As on a card of its own, on a GPU that shares the CPU's memory, and with a type that needs a feature (AMD's 0x40).
        int[] card={0,LOCAL,SEEN,SEEN|CACHED,LOCAL|SEEN}, shared={LOCAL,LOCAL|SEEN,LOCAL|SEEN|CACHED}, amd={LOCAL|0x40,LOCAL,SEEN|0x40,SEEN};
        check(GpuMemory.order(card,-1,gpu).equals(List.of(1,4,0,2,3))&&GpuMemory.order(card,-1,write).equals(List.of(2,3,4))&&GpuMemory.order(card,-1,read).equals(List.of(3,2,4)),"every type once, the best first");
        check(GpuMemory.order(shared,-1,gpu).equals(List.of(0,1,2))&&GpuMemory.order(shared,-1,write).equals(List.of(1,2))&&GpuMemory.order(shared,-1,read).equals(List.of(2,1)),"shared memory");
        check(GpuMemory.order(card,0b10100,gpu).equals(List.of(4,2)),"only types the object allows");
        check(GpuMemory.order(amd,-1,gpu).equals(List.of(1,3))&&GpuMemory.order(amd,-1,write).equals(List.of(3)),"no type that needs a feature");
    }
    private static void memory(){
        GpuMemory.Use gpu=GpuMemory.Use.GPU, write=GpuMemory.Use.WRITE, read=GpuMemory.Use.READ;
        long block=GpuMemory.BLOCK;
        // One type for everything: a buffer for the GPU makes the block, one for the CPU gets a piece of the same. Its address must be there.
        Fake one=new Fake(4*block);
        GpuMemory m=new GpuMemory(new int[]{LOCAL|SEEN|CACHED},one);
        GpuMemory.Span a=m.take(1000,256,1,false,gpu), b=m.take(1000,256,1,false,write), c=m.take(1000,256,1,false,read);
        check(a.block()==b.block()&&b.block()==c.block()&&m.allocations==1,"one block for all three");
        for(GpuMemory.Span s:List.of(b,c))check(s.mapped()==(s.block().memory<<32)+s.offset()&&s.offset()>=1000,"the CPU's address of a piece of a block the GPU asked for first: "+s.mapped());
        GpuMemory.Span image=m.take(1000,256,1,true,gpu);
        check(image.block()!=a.block()&&image.mapped()==0,"images have blocks of their own, not mapped");
        // Large ones have memory of their own, which goes back at once.
        GpuMemory.Span large=m.take(GpuMemory.OWN+1,256,1,false,write);
        check(large.block()!=a.block()&&large.mapped()!=0&&one.held.size()==3,"a large one has its own memory");
        m.give(large);
        check(one.held.size()==2,"which is freed with it");
        m.close();
        check(one.held.isEmpty()&&one.room[0]==4*block,"everything freed");

        // The best type is full: each other one is tried once, in order, until one has room.
        Fake full=new Fake(0,0,0,block);
        m=new GpuMemory(new int[]{LOCAL,LOCAL|SEEN,0,SEEN},full);
        GpuMemory.Span s=m.take(1000,256,-1,true,gpu);
        check(s.block().type==3&&full.asked.equals(List.of(0,1,2,3)),"the next types when the best are full: "+full.asked);
        GpuMemory last=m;
        nothing("no type has room",()->last.take(GpuMemory.OWN+1,256,-1,false,gpu));
        nothing("the object allows none that the CPU sees",()->last.take(1000,256,0b101,false,write));
        m.close();

        // Memory the driver will not map is no memory for the CPU, but still some for the GPU.
        Fake blind=new Fake(4*block);
        blind.mapFails=true;
        GpuMemory unmapped=new GpuMemory(new int[]{LOCAL|SEEN},blind);
        check(unmapped.take(1000,256,1,false,gpu).mapped()==0,"for the GPU without an address");
        nothing("mapping fails",()->unmapped.take(1000,256,1,false,write));
        check(blind.held.size()==1,"and the block that could not be mapped is freed");
        unmapped.close();
    }
    private static void nothing(String what,Runnable r){
        try{r.run();}catch(IllegalStateException e){
            check(e.getMessage().startsWith("no Vulkan memory"),what+": "+e.getMessage());
            return;
        }
        throw new AssertionError("vkgpu: memory although "+what);
    }

    /** Batches that take a given time each, and a clock that moves only while they are waited for. */
    private static void waiting(){
        final class Gpu implements GpuWait.Queue{
            final long[] takes;
            long now, done;
            Gpu(long... takes){this.takes=takes;}
            @Override public long done(){return done;}
            @Override public boolean empty(){return done==takes.length;}
            @Override public boolean finishOldest(long ns){
                long needs=takes[(int)done];
                if(needs>ns){
                    now+=ns;
                    takes[(int)done]-=ns;
                    return false;
                }
                now+=needs;
                done++;
                return true;
            }
            GpuWait.End upTo(long n,long limit){return GpuWait.upTo(n,limit,100,this,()->now);}
        }
        Gpu slow=new Gpu(80,80,80,80);
        check(slow.upTo(4,100)==GpuWait.End.DONE&&slow.now==320,"four slow batches are not a hang");
        Gpu hangs=new Gpu(60,Long.MAX_VALUE);
        check(hangs.upTo(2,100)==GpuWait.End.HUNG&&hangs.now==160,"a batch that never ends is one, also after another that did");
        check(new Gpu(Long.MAX_VALUE).upTo(1,Long.MAX_VALUE)==GpuWait.End.HUNG,"however long the caller would wait");
        Gpu later=new Gpu(30,30,30);
        check(later.upTo(3,50)==GpuWait.End.NOT_YET&&later.now==50&&later.done==1,"a short limit is for all batches together, and no hang");
        check(later.upTo(3,0)==GpuWait.End.NOT_YET&&later.now==50&&later.upTo(1,0)==GpuWait.End.DONE,"0 only asks");
        check(later.upTo(2,50)==GpuWait.End.DONE&&later.done==2,"no longer than for the batch asked for");

        // A call without a time limit: its result, its error, or nothing in time; never a wait without end.
        long minute=60_000_000_000L;
        var helper=new GpuWait.Helper();
        var threads=new HashSet<Thread>();
        for(int i=0;i<3;i++)check(helper.within(minute,()->{threads.add(Thread.currentThread());return -4;}).getAsInt()==-4,"the result of a call that comes back");
        check(threads.size()==1&&!threads.contains(Thread.currentThread()),"every call on the same thread, not on the caller's");
        try{
            helper.within(minute,()->{throw new IllegalStateException("boom");});
            throw new AssertionError("vkgpu: the error of a call is swallowed");
        }catch(IllegalStateException e){check(e.getMessage().equals("boom"),"the error of a call: "+e);}
        var end=new java.util.concurrent.CountDownLatch(1);
        var thread=new java.util.concurrent.atomic.AtomicReference<Thread>();
        java.util.function.IntSupplier hanging=()->{
            thread.set(Thread.currentThread());
            for(;;)try{end.await();return 0;}catch(InterruptedException ignored){}
        };
        long from=System.nanoTime();
        check(helper.within(50_000_000L,hanging).isEmpty()&&System.nanoTime()-from<minute/2,"a call that hangs is left behind");
        helper.close();
        check(thread.get()!=null&&thread.get().isDaemon()&&thread.get()!=Thread.currentThread(),"on a thread that does not keep the process alive");
        Thread.currentThread().interrupt();
        var second=new GpuWait.Helper();
        boolean waited=second.within(minute,()->7).getAsInt()==7&&second.within(50_000_000L,hanging).isEmpty();
        check(Thread.interrupted()&&waited,"an interrupt neither ends the wait nor is lost");
        second.close();
        end.countDown();
        watching();
    }
    /** Calls that stay on their thread: told while they hang, and when they come back; a quick one is never told. */
    private static void watching(){
        var told=java.util.Collections.synchronizedList(new ArrayList<String>());
        long[] patience={60_000_000_000L};
        try(var watch=new GpuWatch(()->patience[0])){
            watch.listener(told::add);
            Thread here=Thread.currentThread();
            check(watch.call("quick",()->Thread.currentThread()==here)&&told.isEmpty(),"a watched call stays on its thread");
            patience[0]=1_000_000L;
            int result=watch.call("slow",()->{
                for(long end=System.nanoTime()+30_000_000_000L;told.isEmpty()&&System.nanoTime()<end;)java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                return told.size();
            });
            check(result==1&&told.equals(java.util.Arrays.asList("slow has not come back for 1 ms",null)),"told once while it hangs, and when it is back: "+told);
            told.clear();
            patience[0]=60_000_000_000L;
            try{
                watch.call("fails",()->{throw new IllegalStateException("boom");});
                throw new AssertionError("vkgpu: the error of a watched call is swallowed");
            }catch(IllegalStateException e){check(e.getMessage().equals("boom")&&told.isEmpty(),"the error of a watched call: "+e);}
        }
    }

    /** Apart, so that the rest runs without the game's classes. */
    private static final class Game{
        static void run(){
            // The game's own names are VkBlendFactor's; every one has to be known.
            for(SourceFactor f:SourceFactor.values())check(GpuPipelines.factor(f)>=0,"source factor "+f);
            for(DestFactor f:DestFactor.values())check(GpuPipelines.factor(f)>=0,"target factor "+f);
            check(GpuPipelines.factor(SourceFactor.ZERO)==0&&GpuPipelines.factor(SourceFactor.SRC_ALPHA)==6&&GpuPipelines.factor(DestFactor.ONE_MINUS_SRC_ALPHA)==7,"factor values");
            comparison();
            vertices();
            sources();
            check(VulkanObjects.Timer.nanos(100,350,64,2f)==500&&VulkanObjects.Timer.nanos((1L<<36)-10,20,36,1f)==30&&VulkanObjects.Timer.nanos(-10,20,64,1f)==30,"timestamps that start again at 0");
        }
        /** Where uploads read from: only native memory, and only inside what was given. */
        private static void sources(){
            check(VulkanGpu.textureLevels(16,16,6)==5&&VulkanGpu.textureLevels(1,1,2)==1,"animated sprite reload stops at 1x1");
            check(VulkanGpu.textureLevels(16,32,6)==6&&VulkanGpu.textureLevels(16,16,3)==3,"valid mip chains stay unchanged");
            check(VulkanEncoder.fits(0,8,8)&&VulkanEncoder.fits(8,0,8)&&VulkanEncoder.fits(3,5,8)&&!VulkanEncoder.fits(4,5,8)&&!VulkanEncoder.fits(9,0,8)
                    &&!VulkanEncoder.fits(-1,2,8)&&!VulkanEncoder.fits(1,-1,8),"a part inside, and outside");
            check(!VulkanEncoder.fits(Integer.MAX_VALUE,8,8)&&!VulkanEncoder.fits(8,Integer.MAX_VALUE,8)&&!VulkanEncoder.fits(Long.MAX_VALUE,8,8)&&!VulkanEncoder.fits(8,Long.MAX_VALUE,8),"sums that overflow");
            java.nio.ByteBuffer heap=java.nio.ByteBuffer.allocate(16);
            for(java.nio.ByteBuffer b:List.of(heap,heap.slice(4,8),heap.asReadOnlyBuffer()))
                try{
                    VulkanEncoder.address(b);
                    throw new AssertionError("vkgpu: a buffer on the Java heap was given an address");
                }catch(IllegalArgumentException e){check(e.getMessage().contains("Java heap"),"refused for that reason: "+e.getMessage());}
        }
        private static void comparison(){
            GpuScene.Rule equal=GpuScene.Rule.EQUAL, lines=GpuScene.Rule.LINES;
            byte[] flat=new byte[4*16*16];
            check(GpuScene.flat(flat),"flat");
            GpuScene.Shot a=shot(flat,equal), line=shot(line(5),lines);
            byte[] one=flat.clone(), two=flat.clone();
            one[9]=1;
            two[9]=2;
            check(GpuScene.difference("",a,shot(one,equal),null).same()&&!GpuScene.difference("",a,shot(two,equal),null).same(),"one step is rounding, two are not");
            check(!GpuScene.difference("",a,new GpuScene.Shot(new byte[4],1,equal,false),null).same(),"another size");
            check(GpuScene.difference("",line,shot(line(6),lines),null).same(),"a line one pixel beside");
            check(!GpuScene.difference("",line,shot(line(7),lines),null).same()&&!GpuScene.difference("",line,shot(flat,lines),null).same(),"a line two pixels beside, or none");
            check(!GpuScene.difference("",shot(line(5),equal),shot(line(6),equal),null).same(),"that rule is for lines only");
            // The same on a background of all colours, where only what was there before tells what a line is.
            byte[] noise=new byte[4*16*16];
            new Random(3).nextBytes(noise);
            GpuScene.Shot on=over(noise,5,100);
            check(GpuScene.difference("",on,over(noise,6,100),null).same()&&!GpuScene.difference("",on,over(noise,7,100),null).same(),"lines on noise: one pixel beside, two");
            check(!GpuScene.difference("",on,over(noise,5,200),null).same()&&!GpuScene.difference("",on,new GpuScene.Shot(noise,16,lines,true,noise),null).same(),"lines on noise: another colour, none");
            // The edge of a triangle cut at the near plane, which one API draws and the other does not: a line in row 5 at that depth
            // (255: none), with as many lines behind it at depth 200, from row 8.
            java.util.function.BiFunction<Integer,Integer,GpuScene.Shot> depth=(value,behind)->{
                byte[] b=new byte[4*16*16];
                java.util.Arrays.fill(b,(byte)255);
                for(int x=2;x<14;x++){
                    b[4*(5*16+x)]=(byte)(int)value;
                    for(int row=8;row<8+behind;row++)b[4*(row*16+x)]=(byte)200;
                }
                return shot(b,lines);
            };
            GpuScene.Shot none=shot(flat,lines), edge=depth.apply(0,5), without=depth.apply(255,5);
            boolean[] cut=GpuScene.cutEdges(edge,without);
            int left=0;
            for(boolean b:cut)if(b)left++;
            check(left==12&&java.util.Arrays.equals(cut,GpuScene.cutEdges(without,edge)),"an edge at the near plane that one of two has: "+left+" pixels");
            check(!GpuScene.difference("",line,none,null).same()&&GpuScene.difference("",GpuScene.without(cut,line,none),none,null).same(),"such an edge is left out");
            // Farther away, in both, in both but at another depth, and too much of the picture.
            for(boolean[] at:List.of(GpuScene.cutEdges(depth.apply(1,5),without),GpuScene.cutEdges(edge,edge),GpuScene.cutEdges(edge,depth.apply(100,5)),
                    GpuScene.cutEdges(depth.apply(0,4),depth.apply(255,4))))
                check(!GpuScene.difference("",GpuScene.without(at,line,none),none,null).same(),"any other missing line is not");
            byte[] few=flat.clone(), many=flat.clone();
            for(int i=0;i<GpuScene.FEW_PIXELS;i++)few[4*20*i]=90;
            for(int i=0;i<=GpuScene.FEW_PIXELS;i++)many[4*20*i]=90;
            GpuScene.Shot edges=shot(flat,GpuScene.Rule.FEW);
            check(GpuScene.difference("",edges,shot(few,GpuScene.Rule.FEW),null).same()&&!GpuScene.difference("",edges,shot(many,GpuScene.Rule.FEW),null).same(),"a few pixels, one more");
        }
        private static GpuScene.Shot over(byte[] noise,int row,int color){
            byte[] b=noise.clone();
            for(int i=4*(row*16+2);i<4*(row*16+14);i++)b[i]=(byte)color;
            return new GpuScene.Shot(b,16,GpuScene.Rule.LINES,true,noise);
        }
        /** The game packs a line's vertex into 23 bytes: Vulkan may not read its real numbers as such. */
        private static void vertices(){
            var format=net.minecraft.class_290.field_63455;
            String lines="minecraft:core/rendertype_lines";
            GpuShaders.Program real=GpuShaders.program(lines,lines,GpuShaders.Defines.NONE,MADE_UP);
            check(GpuPipelines.unreadable(format,real)==null,"the line shader reads every vertex: "+GpuPipelines.unreadable(format,real));
            var plain=new GpuShaders.Program("",real.vertex(),real.fragment(),real.blocks(),real.textures(),List.of(new GpuShaders.Attribute("LineWidth",0,GpuShaders.Kind.FLOAT1,0)),false,false);
            String why=GpuPipelines.unreadable(format,plain);
            check(why!=null&&why.startsWith("LineWidth at byte 19 of vertices of 23 bytes"),"a real number at an odd place is refused: "+why);
        }
        private static GpuScene.Shot shot(byte[] b,GpuScene.Rule rule){return new GpuScene.Shot(b,16,rule,true);}
        private static byte[] line(int row){
            byte[] b=new byte[4*16*16];
            for(int x=2;x<14;x++)b[4*(row*16+x)]=100;
            return b;
        }
    }
}
