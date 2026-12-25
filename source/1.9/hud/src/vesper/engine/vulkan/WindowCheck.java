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
            }finally{
                try(Stream<Path> all=Files.walk(dir)){
                    for(Path p:all.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);
                }
            }
        }catch(IOException e){
            throw new AssertionError("vulkan window: "+e,e);
        }
    }

    private static WindowPlan.Facts facts(boolean wanted,String renderer,List<String> openGl,List<String> shaders,String unclean,boolean loader){
        return new WindowPlan.Facts(wanted,renderer,openGl,shaders,unclean,loader);
    }
    private static void before(){
        List<String> none=List.of();
        check(WindowPlan.refusal(facts(true,null,none,none,null,true))==null,"nothing in the way");
        check(WindowPlan.refusal(facts(false,"Sodium",List.of("a"),List.of("b"),"c",false)).contains("not asked for"),"the player's choice comes first");
        check(WindowPlan.refusal(facts(true,"Sodium",none,none,null,true)).startsWith("Sodium "),"another renderer is named");
        check(WindowPlan.refusal(facts(true,null,List.of("Xaero's Minimap"),none,null,true)).endsWith(": Xaero's Minimap"),"a mod that calls OpenGL is named");
        check(WindowPlan.refusal(facts(true,null,none,List.of("p1","p2","p3","p4","p5"),null,true)).endsWith(": p1, p2, p3 and 2 more"),"packs with shaders are named");
        check(WindowPlan.refusal(facts(true,null,none,none,"left over",true)).equals("left over"),"the last start");
        check(WindowPlan.refusal(facts(true,null,none,none,null,false)).contains("loader"),"no Vulkan");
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
