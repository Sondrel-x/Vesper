package vesper.engine.vulkan;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The window's decisions without a window or a driver: which API, the way back, foreign shaders, present modes. Called from GpuCheck. */
final class WindowCheck{
    private WindowCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vulkan window: "+what);}

    static void run(){
        before();
        opening();
        surface();
        try{
            Path dir=Files.createTempDirectory("vesper-window-check");
            try{
                marker(dir);
                shaders(dir);
                openGl(dir);
            }finally{
                try(Stream<Path> all=Files.walk(dir)){
                    for(Path p:all.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);
                }
            }
        }catch(IOException e){
            throw new AssertionError("vulkan window: "+e,e);
        }
    }

    /**
     * The table of VULKAN-BACKEND.md, "Falling back". Bit i of `set` means that reason i holds; all 256 combinations are tried, so
     * each reason works alone, none hides behind another, and the first one is always the one given.
     */
    private static final String[] REASONS={"not asked for","left over","cannot reach the game: flip","Sodium draws the game","are on: vkterrain",
            "OpenGL itself: Xaero's Minimap","OpenGL: p1, p2, p3 and 2 more","no Vulkan loader"};
    private static WindowPlan.Facts facts(int set){
        return new WindowPlan.Facts((set&1)==0,(set&2)!=0?"left over":null,(set&4)!=0?"flip":null,(set&8)!=0?"Sodium":null,
                (set&16)!=0?List.of("vkterrain"):List.of(),(set&32)!=0?List.of("Xaero's Minimap"):List.of(),
                (set&64)!=0?List.of("p1","p2","p3","p4","p5"):List.of(),(set&128)!=0?"no Vulkan loader library":null);
    }
    private static void before(){
        check(WindowPlan.refusal(facts(0))==null&&WindowPlan.refusals(facts(0)).isEmpty(),"nothing in the way");
        for(int set=1;set<1<<REASONS.length;set++){
            List<String> all=WindowPlan.refusals(facts(set));
            check(all.size()==Integer.bitCount(set),set+": one line for each reason "+all);
            for(int i=0,k=0;i<REASONS.length;i++)if((set>>i&1)!=0)check(all.get(k++).contains(REASONS[i]),set+": reason "+i+" in its place "+all);
            check(all.getFirst().equals(WindowPlan.refusal(facts(set))),set+": the first one is given");
        }
        gpus();
    }

    private static GpuInfo gpu(String name,int type){return new GpuInfo(name,0,0,type,GpuInfo.makeVersion(1,0,0),0,List.of(),Map.of());}
    private static String listed(GpuInfo... all){return WindowPlan.gpu(ProbeResult.enumerated(0,all.length,0,List.of(all),"vulkan-1.dll",0,0,List.of()));}
    private static void gpus(){
        check(WindowPlan.gpu(null).contains("in time"),"a driver that hangs");
        check(WindowPlan.gpu(new ProbeResult(ProbeResult.NO_LOADER,"",0,List.of(),"",0,List.of())).contains("loader"),"no loader");
        check(WindowPlan.gpu(new ProbeResult(ProbeResult.NO_DRIVER,"",0,List.of(),"returned -9",0,List.of())).endsWith("returned -9"),"no driver");
        check(WindowPlan.gpu(ProbeResult.failed("boom",0,List.of())).endsWith("boom"),"a probe that failed");
        check(listed().contains("no GPU"),"no GPU");
        check(listed(gpu("llvmpipe",GpuInfo.TYPE_CPU)).endsWith("llvmpipe"),"only software");
        for(int type:new int[]{GpuInfo.TYPE_OTHER,GpuInfo.TYPE_INTEGRATED,GpuInfo.TYPE_DISCRETE,GpuInfo.TYPE_VIRTUAL})
            check(listed(gpu("llvmpipe",GpuInfo.TYPE_CPU),gpu("a GPU",type))==null,"a GPU of type "+type+", Vulkan 1.0 is enough");
    }

    /** A class file with nothing but a constant pool: a class, and one member of it. */
    private static byte[] calling(String owner,String member,String text) throws IOException{
        var bytes=new java.io.ByteArrayOutputStream();
        var out=new java.io.DataOutputStream(bytes);
        out.writeInt(0xCAFEBABE);
        out.writeInt(65);
        out.writeShort(11);
        out.writeByte(1);out.writeUTF(owner);                      // 1
        out.writeByte(7);out.writeShort(1);                        // 2
        out.writeByte(5);out.writeLong(7);                         // 3 and 4
        out.writeByte(1);out.writeUTF(member);                     // 5
        out.writeByte(1);out.writeUTF("()V");                      // 6
        out.writeByte(12);out.writeShort(5);out.writeShort(6);     // 7
        out.writeByte(10);out.writeShort(2);out.writeShort(7);     // 8
        out.writeByte(1);out.writeUTF(text);                       // 9
        out.writeByte(15);out.writeByte(6);out.writeShort(8);      // 10
        return bytes.toByteArray();
    }
    private static void openGl(Path dir) throws IOException{
        for(String[] yes:new String[][]{{"org/lwjgl/opengl/GL11","glEnable",""},{"org/lwjgl/opengl/GL","getCapabilities",""},{"com/mojang/blaze3d/opengl/GlStateManager","_enableBlend",""},
                {"org/lwjgl/glfw/GLFW","glfwSwapInterval",""},{"net/minecraft/class_10865","x",""},{"[Lnet/minecraft/class_10868;","clone",""},{"net/minecraft/class_10874$class_10929","x",""},
                {"a/B","c","Lnet/minecraft/class_10860;"},{"a/B","c","net.minecraft.class_10860"},{"a/B","c","Lcom/mojang/blaze3d/opengl/GlStateManager;"},{"a/B","c","com.mojang.blaze3d.opengl.GlStateManager"}})
            check(GlScan.use(calling(yes[0],yes[1],yes[2]))!=null,"needs OpenGL: "+List.of(yes));
        for(String[] no:new String[][]{{"org/lwjgl/glfw/GLFW","glfwGetTime",""},{"net/minecraft/class_310","x",""},{"net/minecraft/class_108","x",""},{"net/minecraft/class_108650","x",""},
                {"com/mojang/blaze3d/systems/RenderSystem","getDevice",""},{"a/B","c","org.lwjgl.opengl"},{"a/B","c","class_10865"}})
            check(GlScan.use(calling(no[0],no[1],no[2]))==null,"does not: "+List.of(no));
        Path mods=Files.createDirectory(dir.resolve("mods"));
        Files.createDirectories(mods.resolve("clean/a"));
        Files.write(mods.resolve("clean/a/B.class"),calling("a/B","c",""));
        Files.createDirectories(mods.resolve("map/x"));
        Files.write(mods.resolve("map/x/Map.class"),calling("org/lwjgl/opengl/GL11","glEnable",""));
        Files.write(Files.createDirectory(mods.resolve("odd")).resolve("C.class"),new byte[]{1,2,3,4,5,6,7,8,9,10});
        try(ZipOutputStream z=new ZipOutputStream(Files.newOutputStream(mods.resolve("jar.jar")))){
            z.putNextEntry(new ZipEntry("y/Z.class"));
            z.write(calling("org/lwjgl/opengl/GL30","glBindFramebuffer",""));
            z.closeEntry();
        }
        Map<String,List<Path>> all=new java.util.LinkedHashMap<>();
        all.put("Clean",List.of(mods.resolve("clean")));
        all.put("Map",List.of(mods.resolve("clean"),mods.resolve("map")));
        all.put("Odd",List.of(mods.resolve("odd")));
        all.put("Jar",List.of(mods.resolve("jar.jar")));
        all.put("Gone",List.of(mods.resolve("gone.jar")));
        List<String> found=GlScan.find(all);
        check(found.size()==4&&found.get(0).equals("Map (x/Map: GL11.glEnable)")&&found.get(1).startsWith("Odd (cannot be read")
                &&found.get(2).equals("Jar (y/Z: GL30.glBindFramebuffer)")&&found.get(3).startsWith("Gone (cannot be read"),"mods that call OpenGL named: "+found);
    }

    /** Windows count up from 1; `log` is what happened to them. */
    private static final class Fake implements WindowPlan.Host<String>{
        final List<String> log=new ArrayList<>();
        long next=1;
        boolean noWindow, throwing;
        String device, refusal;
        @Override public long window(boolean vulkan){
            log.add(vulkan?"vulkan":"opengl");
            return vulkan&&noWindow?0:next++;
        }
        @Override public void destroy(long window){log.add("destroy "+window);}
        @Override public WindowPlan.Attempt<String> device(long window){
            if(throwing)throw new UnsatisfiedLinkError("boom");
            return new WindowPlan.Attempt<>(device,refusal);
        }
    }
    private static void opening(){
        Fake f=new Fake();
        f.device="gpu";
        var o=WindowPlan.open(null,f);
        check(o.window()==1&&"gpu".equals(o.device())&&o.reason()==null&&f.log.equals(List.of("vulkan")),"Vulkan: one window");
        f=new Fake();
        f.device="gpu";
        o=WindowPlan.open("no",f);
        check(o.window()==1&&o.device()==null&&o.reason().equals("no")&&f.log.equals(List.of("opengl")),"refused before: no Vulkan window is ever made");
        f=new Fake();
        f.refusal="no format";
        o=WindowPlan.open(null,f);
        check(o.window()==2&&o.device()==null&&o.reason().equals("no format")&&f.log.equals(List.of("vulkan","destroy 1","opengl")),"no device: a new window "+f.log);
        f=new Fake();
        f.throwing=true;
        o=WindowPlan.open(null,f);
        check(o.window()==2&&o.reason().equals("boom")&&f.log.equals(List.of("vulkan","destroy 1","opengl")),"a fault: a new window "+f.log);
        f=new Fake();
        f.noWindow=true;
        o=WindowPlan.open(null,f);
        check(o.window()==1&&o.reason()!=null&&f.log.equals(List.of("vulkan","opengl")),"no Vulkan window: nothing to destroy "+f.log);
        o=WindowPlan.open(null,new Fake());
        check(o.device()==null&&o.reason()!=null,"a device without a reason still gives one");
    }

    private static void surface(){
        int immediate=SwapchainPlan.IMMEDIATE, mailbox=SwapchainPlan.MAILBOX, fifo=SwapchainPlan.FIFO;
        int[] all={fifo,mailbox,immediate};
        check(SwapchainPlan.gameMode(all,true)==fifo&&SwapchainPlan.gameMode(all,false)==immediate,"vsync on waits, off does what OpenGL does");
        check(SwapchainPlan.gameMode(new int[]{fifo,mailbox},false)==mailbox&&SwapchainPlan.gameMode(new int[]{fifo},false)==fifo&&SwapchainPlan.gameMode(null,false)==fifo,"what is not there is not used");
        int copy=TerrainStructs.IMAGE_USAGE_TRANSFER_DST, opaque=SwapchainPlan.COMPOSITE_OPAQUE;
        int[] good={SwapchainPlan.B8G8R8A8_UNORM,SwapchainPlan.SRGB_NONLINEAR};
        check(SwapchainPlan.gameProblem(good,opaque|2,copy|16)==null&&SwapchainPlan.gameProblem(new int[]{SwapchainPlan.R8G8B8A8_UNORM,0},opaque,copy)==null,"usual surfaces");
        check(SwapchainPlan.gameProblem(null,opaque,copy)!=null&&SwapchainPlan.gameProblem(new int[]{SwapchainPlan.B8G8R8A8_SRGB,0},opaque,copy).contains("SRGB")
                &&SwapchainPlan.gameProblem(new int[]{SwapchainPlan.B8G8R8A8_UNORM,1000104002},opaque,copy)!=null,"formats that change colours");
        check(SwapchainPlan.gameProblem(good,2,copy)!=null&&SwapchainPlan.gameProblem(good,opaque,16)!=null,"not opaque, or not to be copied to");
        check(new VkLost("",VkStructs.ERROR_SURFACE_LOST).surfaceOnly&&!new VkLost("",VkStructs.ERROR_DEVICE_LOST).surfaceOnly&&!new VkLost("").surfaceOnly,"which loss it is");
        // Whether a GPU can show pictures in the window: an error is a no, a loss stays a loss.
        check(VkLost.yes(VkStructs.SUCCESS,1,"q")&&!VkLost.yes(VkStructs.SUCCESS,0,"q")&&!VkLost.yes(-1,1,"q"),"yes, no, and out of memory");
        for(int loss:new int[]{VkStructs.ERROR_DEVICE_LOST,VkStructs.ERROR_SURFACE_LOST}){
            VkLost thrown=null;
            try{VkLost.yes(loss,1,"q");}catch(VkLost e){thrown=e;}
            check(thrown!=null&&thrown.surfaceOnly==(loss==VkStructs.ERROR_SURFACE_LOST)&&thrown.getMessage().startsWith("q returned "),"a loss is not a no: "+loss);
        }
    }

    private static void marker(Path dir){
        var m=new WindowPlan.Marker(dir.resolve("vesper-vulkan-running"));
        check(m.left()==null&&m.begin()==null&&m.left().contains("vesper-vulkan-running"),"a start that has not ended");
        m.end();
        m.end();
        check(m.left()==null,"a clean end");
        check(new WindowPlan.Marker(dir.resolve("missing").resolve("x")).begin()!=null,"a marker that cannot be written");
    }

    private static Path zip(Path file,String... names) throws IOException{
        try(ZipOutputStream z=new ZipOutputStream(Files.newOutputStream(file))){
            for(String n:names){z.putNextEntry(new ZipEntry(n));z.closeEntry();}
        }
        return file;
    }
    private static void shaders(Path dir) throws IOException{
        for(String yes:List.of("assets/minecraft/shaders/core/gui.fsh","assets/other/shaders/include/x.glsl","overlay_1/assets/minecraft/shaders/core/gui.vsh",
                "assets/minecraft/post_effect/blur.json","resourcepacks/inside/assets/minecraft/shaders/a"))check(ShaderScan.shader(yes),yes);
        for(String no:List.of("assets/minecraft/textures/shaders.png","assets/minecraft/shaders","shaders/core/gui.fsh","assets/minecraft/textures/shaders/x.png","data/x/shaders/a","myassets/a/shaders/b"))
            check(!ShaderScan.shader(no),no);
        Path packs=Files.createDirectory(dir.resolve("resourcepacks"));
        zip(packs.resolve("plain.zip"),"pack.mcmeta","assets/minecraft/textures/block/dirt.png");
        zip(packs.resolve("shiny.zip"),"pack.mcmeta","assets/minecraft/shaders/core/gui.fsh");
        zip(packs.resolve("unused.zip"),"assets/minecraft/shaders/core/gui.fsh");
        Files.writeString(packs.resolve("broken.zip"),"no zip");
        Files.writeString(Files.createDirectories(packs.resolve("folder/assets/minecraft/post_effect")).resolve("blur.json"),"{}");
        check(ShaderScan.packs(dir).isEmpty(),"no options.txt yet");
        Path options=dir.resolve("options.txt");
        Files.writeString(options,"version:1\nresourcePacks:[\"vanilla\",\"fabric\",\"file/plain.zip\",\"file/gone.zip\"]\n");
        check(ShaderScan.packs(dir).size()==1&&ShaderScan.find(ShaderScan.packs(dir)).isEmpty(),"a pack without shaders");
        Files.writeString(options,"resourcePacks:[\"file/plain.zip\",\"file/shiny.zip\",\"file/folder\",\"file/broken.zip\"]\n");
        List<String> found=ShaderScan.find(ShaderScan.packs(dir));
        check(found.size()==3&&found.get(0).equals("resource pack shiny.zip (assets/minecraft/shaders/core/gui.fsh)")
                &&found.get(1).startsWith("resource pack folder (")&&found.get(2).startsWith("resource pack broken.zip (cannot be read"),"three packs named: "+found);
        check(ShaderScan.find(Map.of("two roots",List.of(packs.resolve("plain.zip"),packs.resolve("shiny.zip")))).size()==1,"every root of a mod");
        Files.writeString(options,"resourcePacks:[broken\n");
        try{
            ShaderScan.packs(dir);
        }catch(IOException e){return;}
        throw new AssertionError("vulkan window: a broken list of packs was not noticed");
    }
}
