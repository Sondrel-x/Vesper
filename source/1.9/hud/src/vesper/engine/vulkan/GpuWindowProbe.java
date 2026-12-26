package vesper.engine.vulkan;

import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.GpuQuery;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import net.minecraft.class_10799;
import net.minecraft.class_10865;
import net.minecraft.class_1011;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;

/**
 * Developer tool, never called by the game: opens small windows for a few seconds and shows pictures in them through VulkanGpu,
 * without OpenGL. What the window's image held is read back and compared with what the game's own OpenGL backend puts into a
 * window. Then everything that happens to a window: vsync, sizes, minimised, fullscreen (for about a second), lost surfaces and
 * devices, and the way back to OpenGL. Same class path as GpuDeviceProbe. Nothing of Minecraft is started.
 *
 *   ... vesper.engine.vulkan.GpuWindowProbe [validation] [mods=<folder>]
 *
 * mods: also lists which jars there bring shaders (by file names only). What a person has to look at is in VULKAN-BACKEND.md.
 * Exit code 0 = every check passed, 2 = no usable Vulkan here (the reason is printed), 1 = a check failed.
 */
public final class GpuWindowProbe{
    private GpuWindowProbe(){}
    private static final int W=320, H=200;
    private static final List<String> glfwErrors=new ArrayList<>();
    private static boolean validation;

    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }

    public static void main(String[] args) throws Exception{
        System.setProperty("sun.java2d.uiScale","1");   // before AWT starts: onScreen() counts real pixels
        validation=List.of(args).contains("validation");
        for(String a:args)if(a.startsWith("mods="))mods(Path.of(a.substring("mods=".length())));
        GLFWErrorCallback errors=GLFWErrorCallback.create((code,text)->glfwErrors.add("0x"+Integer.toHexString(code)+" "+MemoryUtil.memUTF8(text)));
        GLFW.glfwSetErrorCallback(errors);
        if(!GLFW.glfwInit())throw new IllegalStateException("glfwInit failed: "+glfwErrors);
        int exit=0;
        try{
            RenderSystem.initRenderThread();
            byte[] reference=openGl();
            Host host=new Host(VkPresenter::loader);
            WindowPlan.Opened<VulkanGpu> o=WindowPlan.open(null,host);
            if(o.device()==null){
                System.out.println("no Vulkan window: "+o.reason());
                GLFW.glfwDestroyWindow(o.window());
                exit=2;
            }else{
                try(VulkanGpu gpu=o.device()){
                    System.out.println("Vulkan: "+gpu.describe());
                    check(host.made==1&&GLFW.glfwGetWindowAttrib(o.window(),GLFW.GLFW_CLIENT_API)==GLFW.GLFW_NO_API&&GLFW.glfwGetCurrentContext()==0,"one window, without OpenGL, and no OpenGL context anywhere");
                    String why=gpu.refusal(class_10799.method_67886());
                    check(why==null,"all "+class_10799.method_67886().size()+" pipelines of the game can be made on it"+(why==null?"":", not "+why));
                    pictures(gpu,o.window(),reference);
                    onScreen(gpu,o.window());
                    pace(gpu,o.window());
                    sizes(gpu,o.window());
                    minimised(gpu,o.window());
                    fullscreen(gpu,o.window());
                    timers(gpu);
                    outOfDate(gpu,o.window());
                    slowShowing(gpu,o.window());
                    surfaceLost(gpu,o.window());
                    check(gpu.open()==0,"every object made on the device was closed");
                    System.out.println("Vulkan: "+gpu.describe());
                }
                deviceLost(o.window());
                GLFW.glfwDestroyWindow(o.window());
                check(glfwErrors.isEmpty(),"GLFW reported nothing "+glfwErrors);
                wayBack();
                presenter();
                hangsWhileShowing();
                check(glfwErrors.isEmpty(),"GLFW reported nothing else "+glfwErrors);
                System.out.println("Vesper window probe passed.");
            }
        }catch(AssertionError|RuntimeException e){
            System.out.println("FAIL "+(e instanceof AssertionError?e.getMessage():e)+(glfwErrors.isEmpty()?"":", GLFW: "+glfwErrors));
            if(!(e instanceof AssertionError))e.printStackTrace(System.out);
            exit=1;
        }finally{
            GLFW.glfwTerminate();
        }
        System.exit(exit);
    }

    /** File names only. Essential is left out: its files are not to be looked into. */
    private static void mods(Path folder) throws java.io.IOException{
        Map<String,List<Path>> jars=new TreeMap<>();
        try(DirectoryStream<Path> all=Files.newDirectoryStream(folder,"*.jar")){
            for(Path p:all)if(!p.getFileName().toString().startsWith("Essential"))jars.put(p.getFileName().toString(),List.of(p));
        }
        List<String> found=ShaderScan.find(jars);
        System.out.println(found.size()+" of "+jars.size()+" jars bring shaders of their own (not counting jars inside them):");
        found.forEach(s->System.out.println("     "+s));
    }

    // ---------------------------------------------------------------- windows

    /** Windows as the game would make them, but small, in front and without taking the keyboard. */
    private static final class Host implements WindowPlan.Host<VulkanGpu>{
        final LongSupplier loader;
        int made, destroyed;
        Host(LongSupplier loader){this.loader=loader;}
        @Override public long window(boolean vulkan){
            made++;
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED,GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW,GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FLOATING,GLFW.GLFW_TRUE);
            if(vulkan)GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API,GLFW.GLFW_NO_API);
            else{
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
                GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_CORE_PROFILE);
                GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT,GLFW.GLFW_TRUE);
            }
            long w=GLFW.glfwCreateWindow(W,H,"Vesper window probe",0,0);
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwPollEvents();
            return w;
        }
        @Override public void destroy(long window){
            destroyed++;
            GLFW.glfwDestroyWindow(window);
        }
        @Override public WindowPlan.Attempt<VulkanGpu> device(long window){
            VulkanGpu.Opened o=VulkanGpu.open(validation,loader,of(window,true));
            return new WindowPlan.Attempt<>(o.device(),o.refusal());
        }
    }
    private static VulkanGpu.Window of(long window,boolean vsync){
        int[] s=size(window);
        return new VulkanGpu.Window(window,s[0],s[1],vsync);
    }
    private static int[] size(long window){
        int[] w={0}, h={0};
        GLFW.glfwGetFramebufferSize(window,w,h);
        return new int[]{w[0],h[0]};
    }
    private static void until(String what,BooleanSupplier done){
        for(long end=System.nanoTime()+5_000_000_000L;!done.getAsBoolean();){
            if(System.nanoTime()>end)throw new AssertionError("did not happen within 5 s: "+what);
            GLFW.glfwWaitEventsTimeout(0.01);
        }
    }
    private static void events(double seconds){
        for(double end=GLFW.glfwGetTime()+seconds;GLFW.glfwGetTime()<end;)GLFW.glfwWaitEventsTimeout(0.01);
    }

    // ---------------------------------------------------------------- pictures

    /** Any two pixels, rows and columns differ; row 0 is the lowest, as in the game. */
    private static ByteBuffer noise(int w,int h,int seed){return GpuScene.noise(4*w*h,seed);}
    /** Lower left red, lower right green, upper left blue, upper right yellow. */
    private static ByteBuffer quarters(int w,int h){
        ByteBuffer b=ByteBuffer.allocateDirect(4*w*h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            boolean right=x>=w/2, up=y>=h/2;
            b.put((byte)(right==up?255:0)).put((byte)(right?255:0)).put((byte)(up&&!right?255:0)).put((byte)255);
        }
        return b.flip();
    }
    /** Shows a picture through the game's interface; on Vulkan also the swap. */
    private static boolean show(GpuDevice d,ByteBuffer pixels,int w,int h,long window){
        CommandEncoder e=d.createCommandEncoder();
        try(GpuTexture t=d.createTexture("picture",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING,TextureFormat.RGBA8,w,h,1,1);
            GpuTextureView v=d.createTextureView(t)){
            e.writeToTexture(t,pixels,class_1011.class_1012.field_4997,0,0,0,0,w,h);
            e.presentTexture(v);
            int[] s=size(window);
            return d instanceof VulkanGpu gpu&&gpu.flip(s[0],s[1]);
        }
    }
    /** What a window of that size has to show, topmost row first: the picture in its lower left corner, else black. */
    private static byte[] expected(ByteBuffer pixels,int w,int h,int windowW,int windowH){
        byte[] out=new byte[4*windowW*windowH];
        for(int y=0;y<windowH;y++){
            int row=windowH-1-y;
            for(int x=0;x<windowW&&row<h;x++)if(x<w)for(int c=0;c<3;c++)out[4*(y*windowW+x)+c]=pixels.get(4*(row*w+x)+c);
        }
        return out;
    }
    /** Pixels that differ; the window's alpha is not looked at by anyone. */
    private static int differing(byte[] a,byte[] b){
        if(a==null||a.length!=b.length)return Integer.MAX_VALUE;
        int n=0;
        for(int i=0;i<a.length;i+=4)if(a[i]!=b[i]||a[i+1]!=b[i+1]||a[i+2]!=b[i+2])n++;
        return n;
    }
    /** Shows noise of w x h and compares every pixel of the window's image. */
    private static void exact(VulkanGpu gpu,long window,int w,int h,int seed,String what){
        ByteBuffer pixels=noise(w,h,seed);
        gpu.swapchain.read=null;
        boolean shown=show(gpu,pixels,w,h,window);
        int[] s=size(window);
        int wrong=shown?differing(gpu.swapchain.read,expected(pixels,w,h,s[0],s[1])):-1;
        if(wrong!=0)throw new AssertionError(what+": "+(shown?wrong+" pixels differ":"not shown")+", "+gpu.describe());
    }

    /** What the game's OpenGL backend leaves in a window's back buffer, topmost row first. */
    private static byte[] openGl() throws ReflectiveOperationException{
        long window=new Host(null).window(false);
        if(window==0)throw new IllegalStateException("no OpenGL window: "+glfwErrors);
        GpuDevice gl=new class_10865(window,0,false,GpuDeviceProbe::source,false);
        GpuDeviceProbe.use(gl);
        System.out.println("OpenGL: "+gl.getRenderer()+", "+gl.getVersion());
        ByteBuffer pixels=noise(W,H,7);
        show(gl,pixels,W,H,window);
        byte[] out=backBuffer();
        check(GL11C.glGetError()==GL11C.GL_NO_ERROR&&differing(out,expected(pixels,W,H,W,H))==0,"OpenGL shows row 0 of a picture as the lowest of the window");
        GLFW.glfwMakeContextCurrent(0);
        GLFW.glfwDestroyWindow(window);
        return out;
    }
    private static byte[] backBuffer(){
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER,0);
        GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,0);
        GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH,0);
        ByteBuffer b=ByteBuffer.allocateDirect(4*W*H);
        GL11C.glReadPixels(0,0,W,H,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,b);
        byte[] out=new byte[4*W*H];
        for(int y=0;y<H;y++)b.get(4*W*(H-1-y),out,4*W*y,4*W);
        return out;
    }

    private static void pictures(VulkanGpu gpu,long window,byte[] reference){
        gpu.swapchain.reading(true);
        show(gpu,noise(W,H,7),W,H,window);
        check(differing(gpu.swapchain.read,reference)==0,"the Vulkan window holds what the OpenGL window holds, all "+W*H+" pixels");
        byte[] changed=reference.clone();
        changed[401]++;
        check(differing(gpu.swapchain.read,changed)==1,"one changed pixel is noticed");
        for(int i=0;i<8;i++)exact(gpu,window,W,H,20+i,"picture "+i);
        check(true,"8 different pictures in a row, each complete");
        exact(gpu,window,W-37,H-21,3,"smaller");
        exact(gpu,window,W+50,H+30,4,"larger");
        check(true,"a picture smaller or larger than the window sits in its lower left corner, as in OpenGL");
        int[] s=size(window);
        long shown=gpu.swapchain.shown;
        check(!gpu.flip(s[0],s[1])&&gpu.swapchain.shown==shown,"no picture given: nothing shown, no error");
        GpuTexture t=gpu.createTexture("gone",GpuTexture.USAGE_RENDER_ATTACHMENT,TextureFormat.RGBA8,W,H,1,1);
        GpuTextureView v=gpu.createTextureView(t);
        gpu.createCommandEncoder().presentTexture(v);
        v.close();
        t.close();
        check(!gpu.flip(s[0],s[1]),"a picture closed before the swap: left out");
    }

    /** The screen itself, only this window's rectangle, looked at once and not kept. */
    private static void onScreen(VulkanGpu gpu,long window){
        gpu.swapchain.reading(false);
        for(int i=0;i<4;i++)show(gpu,quarters(W,H),W,H,window);
        events(0.5);
        int[] x={0}, y={0}, seen=new int[4];
        GLFW.glfwGetWindowPos(window,x,y);
        try{
            var picture=new java.awt.Robot().createScreenCapture(new java.awt.Rectangle(x[0],y[0],W,H));
            for(int i=0;i<4;i++)seen[i]=picture.getRGB(i%2==0?W/4:3*W/4,i<2?H/4:3*H/4)&0xFFFFFF;
        }catch(java.awt.AWTException|RuntimeException|LinkageError e){
            System.out.println("SKIP the screen cannot be read: "+e);
            return;
        }
        int[] right={0x0000FF,0xFFFF00,0xFF0000,0x00FF00}, over={right[2],right[3],right[0],right[1]};
        String colours=String.format("%06x %06x / %06x %06x",seen[0],seen[1],seen[2],seen[3]);
        if(near(seen,over))throw new AssertionError("the picture is upside down on the screen: "+colours);
        if(near(seen,right))check(true,"on the screen the picture is the right way up, colours "+colours);
        else System.out.println("SKIP the screen shows something else there (covered window, HDR?): "+colours);
    }
    private static boolean near(int[] a,int[] b){
        for(int i=0;i<a.length;i++)for(int s=0;s<24;s+=8)if(Math.abs((a[i]>>s&255)-(b[i]>>s&255))>60)return false;
        return true;
    }

    // ---------------------------------------------------------------- vsync and the frame limit

    private static double frames(VulkanGpu gpu,long window,int n,Runnable after){
        ByteBuffer p=quarters(W,H);
        for(int i=0;i<5;i++)show(gpu,p,W,H,window);
        double start=GLFW.glfwGetTime();
        for(int i=0;i<n;i++){
            if(!show(gpu,p,W,H,window))throw new AssertionError("a frame was not shown: "+gpu.describe());
            GLFW.glfwPollEvents();
            after.run();
        }
        return GLFW.glfwGetTime()-start;
    }
    /** Not a benchmark: only that waiting happens where it has to. */
    private static void pace(VulkanGpu gpu,long window){
        GLFWVidMode screen=GLFW.glfwGetVideoMode(GLFW.glfwGetPrimaryMonitor());
        int hz=screen==null?60:screen.refreshRate(), n=60;
        double on=frames(gpu,window,n,()->{});
        check(gpu.swapchain.mode().equals("fifo")&&on>=0.85*n/hz,"vsync on: "+gpu.swapchain.mode()+", "+n+" frames are not faster than the screen's "+hz+" Hz");
        gpu.vsync(false);
        frames(gpu,window,n,()->{});
        check(!gpu.swapchain.mode().equals("fifo"),"vsync off: "+gpu.swapchain.mode());
        double limited=frames(gpu,window,30,()->RenderSystem.limitDisplayFPS(50));
        check(limited>=0.9*30/50,"the game's frame limit works without OpenGL (30 frames at 50 per second took "+Math.round(limited*1000)+" ms)");
        long before=gpu.swapchain.rebuilds;
        gpu.vsync(false);
        show(gpu,quarters(W,H),W,H,window);
        check(gpu.swapchain.rebuilds==before,"setting vsync to what it is already changes nothing");
        gpu.vsync(true);
        show(gpu,quarters(W,H),W,H,window);
        check(gpu.swapchain.mode().equals("fifo"),"vsync on again");
    }

    // ---------------------------------------------------------------- the window changes

    private static void sizes(VulkanGpu gpu,long window){
        gpu.swapchain.reading(true);
        int[][] all={{321,200},{320,201},{500,333},{200,150},{641,480},{W,H}};
        int held=0, oldW=W, oldH=H;
        for(int round=0;round<6;round++){
            for(int[] s:all){
                GLFW.glfwSetWindowSize(window,s[0],s[1]);
                GLFW.glfwPollEvents();
                until("window of "+s[0]+"x"+s[1],()->size(window)[0]==s[0]&&size(window)[1]==s[1]);
                exact(gpu,window,oldW,oldH,round,"still the old size");
                exact(gpu,window,s[0],s[1],round,"the new size "+s[0]+"x"+s[1]);
                if(gpu.swapchain.width()!=s[0]||gpu.swapchain.height()!=s[1])throw new AssertionError("swapchain "+gpu.describe());
                oldW=s[0];
                oldH=s[1];
            }
            if(round==0)held=gpu.gpu.c.held();
        }
        check(gpu.gpu.c.held()==held&&gpu.open()==0,6*all.length+" changes of size, every picture exact, nothing left behind ("+held+" native blocks after the first round and the last)");
    }

    private static void minimised(VulkanGpu gpu,long window){
        long left=gpu.swapchain.left;
        GLFW.glfwIconifyWindow(window);
        until("minimised",()->size(window)[0]==0);
        for(int i=0;i<5;i++)check(!show(gpu,quarters(W,H),W,H,window),"minimised: frame "+i+" left out");
        check(gpu.swapchain.left==left+5&&gpu.swapchain.losses==0,"minimised is no loss");
        GLFW.glfwRestoreWindow(window);
        until("restored",()->size(window)[0]==W&&size(window)[1]==H);
        exact(gpu,window,W,H,31,"restored");
        check(true,"restored: shown again, exact");
    }

    private static void fullscreen(VulkanGpu gpu,long window){
        long monitor=GLFW.glfwGetPrimaryMonitor();
        GLFWVidMode m=GLFW.glfwGetVideoMode(monitor);
        if(m==null){System.out.println("SKIP no screen for fullscreen");return;}
        int[] x={0}, y={0};
        GLFW.glfwGetWindowPos(window,x,y);
        int w=m.width(), h=m.height();
        // As the game does it: change, then a frame of the old size may still come.
        GLFW.glfwSetWindowMonitor(window,monitor,0,0,w,h,m.refreshRate());
        try{
            until("fullscreen",()->size(window)[0]==w&&size(window)[1]==h);
            settled(gpu,window,W,H,"the last small picture");
            for(int i=0;i<3;i++)settled(gpu,window,w,h,"fullscreen");
        }finally{
            GLFW.glfwSetWindowMonitor(window,0,x[0],y[0],W,H,GLFW.GLFW_DONT_CARE);
        }
        until("a window again",()->size(window)[0]==W&&size(window)[1]==H);
        settled(gpu,window,W,H,"a window again");
        check(gpu.swapchain.width()==W,"fullscreen "+w+"x"+h+" and back, every picture exact, "+gpu.swapchain.losses+" losses");
    }
    /** While the system changes the window a frame may be left out, but none may be wrong. */
    private static void settled(VulkanGpu gpu,long window,int w,int h,String what){
        until(what,()->show(gpu,quarters(w,h),w,h,window));
        exact(gpu,window,w,h,5,what);
    }

    // ---------------------------------------------------------------- GPU timers

    private static long time(VulkanGpu gpu,GpuTexture on,int clears){
        CommandEncoder e=gpu.createCommandEncoder();
        try(GpuQuery q=e.timerQueryBegin()){
            for(int i=0;i<clears;i++)e.clearColorTexture(on,i);
            if(q.getValue().isPresent())throw new AssertionError("a running timer has a value");
            e.timerQueryEnd(q);
            OptionalLong v=q.getValue();
            for(long end=System.nanoTime()+5_000_000_000L;v.isEmpty()&&System.nanoTime()<end;)v=q.getValue();
            if(v.isEmpty())throw new AssertionError("a GPU timer never had a value");
            if(q.getValue().getAsLong()!=v.getAsLong())throw new AssertionError("a GPU timer changed its value");
            return v.getAsLong();
        }
    }
    private static void timers(VulkanGpu gpu){
        if(gpu.gpu.timestampBits==0){System.out.println("SKIP this GPU has no timestamps");return;}
        CommandEncoder e=gpu.createCommandEncoder();
        int held=0;
        try(GpuTexture t=gpu.createTexture("t",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_DST,TextureFormat.RGBA8,2048,2048,1,1)){
            time(gpu,t,1);
            held=gpu.gpu.c.held();
            long few=time(gpu,t,2), many=time(gpu,t,400);
            check(few>=0&&many>few&&many<5_000_000_000L,"GPU timer: 400 clears take longer than 2 ("+many/1000+" and "+few/1000+" microseconds)");
            GpuQuery q=e.timerQueryBegin(), other=null;
            try{e.timerQueryBegin();throw new AssertionError("two GPU timers at once");}catch(IllegalStateException expected){}
            try{e.timerQueryEnd(other);throw new AssertionError("a timer that is not running was ended");}catch(IllegalStateException expected){}
            q.close();
            e.timerQueryEnd(q);
            time(gpu,t,1);
            check(gpu.gpu.c.held()==held,"one timer at a time; one closed while it runs does no harm");
        }
    }

    // ---------------------------------------------------------------- losses

    private static void outOfDate(VulkanGpu gpu,long window){
        GpuSwapchain s=gpu.swapchain;
        s.reading(true);
        exact(gpu,window,W,H,1,"before");
        long before=s.rebuilds;
        s.pretendAcquire=VkStructs.ERROR_OUT_OF_DATE;
        exact(gpu,window,W,H,2,"out of date when asking for an image");
        check(s.rebuilds==before+1,"out of date before drawing: rebuilt, and the same frame is shown");
        s.pretendPresent=VkStructs.ERROR_OUT_OF_DATE;
        exact(gpu,window,W,H,3,"out of date when showing");
        check(s.rebuilds==before+2,"out of date when showing: rebuilt, and the same frame is shown");
        s.pretendPresent=VkStructs.SUBOPTIMAL;
        exact(gpu,window,W,H,4,"suboptimal");
        check(s.rebuilds==before+2,"suboptimal: shown first");
        exact(gpu,window,W,H,5,"after suboptimal");
        check(s.rebuilds==before+3,"and rebuilt for the next frame");
        s.pretendAcquire=VkStructs.TIMEOUT;
        check(!show(gpu,quarters(W,H),W,H,window)&&s.timeouts==1&&s.losses==0,"no image in time: this frame is left out");
        exact(gpu,window,W,H,6,"after a timeout");
        check(s.rebuilds==before+3,"and the next one is shown");
    }

    /** Showing takes longer than the patience (pretended): told while it lasts, and the picture still comes. */
    private static void slowShowing(VulkanGpu gpu,long window){
        List<String> told=java.util.Collections.synchronizedList(new ArrayList<>());
        long patience=gpu.gpu.patience;
        gpu.whenCallsHang(told::add);
        exact(gpu,window,W,H,60,"in time");
        check(told.isEmpty(),"calls that come back are not told");
        gpu.gpu.patience=200_000_000L;
        gpu.swapchain.pretendSlowPresent=1_000_000_000L;
        try{
            exact(gpu,window,W,H,61,"late");
        }finally{
            gpu.swapchain.pretendSlowPresent=0;
            gpu.gpu.patience=patience;
        }
        check(told.size()==2&&told.get(0).startsWith("vkQueuePresentKHR has not come back")&&told.get(1)==null&&!gpu.gpu.stuck(),"showing that takes too long is told while it does, then the picture is exact: "+told);
        exact(gpu,window,W,H,62,"after that");
    }

    private static void surfaceLost(VulkanGpu gpu,long window){
        GpuSwapchain s=gpu.swapchain;
        long lost=s.losses;
        s.pretendAcquire=VkStructs.ERROR_SURFACE_LOST;
        check(!show(gpu,quarters(W,H),W,H,window)&&s.losses==lost+1,"a lost surface: this frame is left out");
        until("shown again",()->show(gpu,quarters(W,H),W,H,window));
        exact(gpu,window,W,H,8,"on the new surface");
        check(s.recoveries==1&&s.losses==lost+1,"a new surface on the same device, pictures exact ("+s.lastLoss+")");
        VkLost end=null;
        for(int i=0;i<8&&end==null;i++)try{
            s.pretendPresent=VkStructs.ERROR_SURFACE_LOST;
            until("lost once more",()->{show(gpu,quarters(W,H),W,H,window);return s.pretendPresent==0;});
        }catch(VkLost e){end=e;}
        check(end!=null&&s.losses==lost+4,"lost again and again: given up after "+s.losses+" ("+(end==null?"":end.getMessage())+")");
    }

    /** The window outlives its device: another one can take over. */
    private static void deviceLost(long window){
        VulkanGpu.Opened first=VulkanGpu.open(validation,of(window,false));
        check(first.device()!=null,"a second device on the same window after the first was closed "+first.refusal());
        try(VulkanGpu gpu=first.device()){
            show(gpu,quarters(W,H),W,H,window);
            gpu.swapchain.pretendPresent=VkStructs.ERROR_DEVICE_LOST;
            VkLost lost=null;
            try{show(gpu,quarters(W,H),W,H,window);}catch(VkLost e){lost=e;}
            check(lost!=null&&!lost.surfaceOnly,"a lost device goes to the caller ("+(lost==null?"":lost.getMessage())+")");
        }
        // The device is lost while a new surface is asked whether it can show pictures: that is no "cannot", which would be tried again.
        try(VulkanGpu gpu=VulkanGpu.open(validation,of(window,false)).device()){
            show(gpu,quarters(W,H),W,H,window);
            gpu.swapchain.pretendAcquire=VkStructs.ERROR_SURFACE_LOST;
            gpu.gpu.pretendResult=VkStructs.ERROR_DEVICE_LOST;
            gpu.gpu.pretendCall="vkGetPhysicalDeviceSurfaceSupportKHR";
            VkLost lost=null;
            try{until("the new surface",()->{show(gpu,quarters(W,H),W,H,window);return gpu.gpu.pretendCall==null;});}catch(VkLost e){lost=e;}
            check(lost!=null&&!lost.surfaceOnly&&!gpu.gpu.alive()&&gpu.swapchain.losses==1,"a device lost at the surface question goes to the caller ("+(lost==null?"":lost.getMessage())+")");
        }
        try(VulkanGpu gpu=VulkanGpu.open(validation,of(window,true)).device()){
            gpu.swapchain.reading(true);
            exact(gpu,window,W,H,9,"on a new device");
            check(true,"and a new device shows pictures in the same window");
        }
    }

    /**
     * Showing never ends (pretended), while a new swapchain or a new surface is to be made: that must reach the caller, and closing
     * must come back. Last, because these devices and windows are left to the end of the process, as in the game.
     */
    private static void hangsWhileShowing(){
        for(String when:List.of("a new swapchain","a new surface")){
            long window=new Host(null).window(true);
            VulkanGpu gpu=VulkanGpu.open(validation,of(window,true)).device();
            check(show(gpu,quarters(W,H),W,H,window),"shown before "+when);
            gpu.gpu.patience=300_000_000L;
            gpu.gpu.pretendHang=true;
            if(when.equals("a new swapchain"))gpu.swapchain.pretendAcquire=VkStructs.ERROR_OUT_OF_DATE;
            else gpu.swapchain.pretendAcquire=VkStructs.ERROR_SURFACE_LOST;
            long from=System.nanoTime();
            VkLost hung=null;
            try{show(gpu,quarters(W,H),W,H,window);}catch(VkLost e){hung=e;}
            gpu.close();
            check(hung!=null&&!hung.surfaceOnly&&System.nanoTime()-from<5_000_000_000L&&gpu.gpu.surface()!=0&&gpu.gpu.device!=0,
                    "a hang in showing before "+when+" goes to the caller and does not block closing ("+(hung==null?"":hung.getMessage())+")");
        }
    }

    // ---------------------------------------------------------------- the way back to OpenGL

    private static void wayBack() throws ReflectiveOperationException{
        Host refused=new Host(VkPresenter::loader);
        glWorks(WindowPlan.open("a pack brings shaders",refused),refused,1,0,"refused before the window");
        Host none=new Host(()->0);
        glWorks(WindowPlan.open(null,none),none,2,1,"no Vulkan loader");
        Host broken=new Host(()->{throw new UnsatisfiedLinkError("simulated");});
        glWorks(WindowPlan.open(null,broken),broken,2,1,"a loader that cannot be opened");
        // A window that already belongs to OpenGL cannot be used; GLFW reports that itself as well.
        long window=new Host(null).window(false);
        VulkanGpu.Opened o=VulkanGpu.open(validation,of(window,true));
        check(o.device()==null&&o.refusal()!=null,"a window made for OpenGL: refused ("+o.refusal()+")");
        GLFW.glfwDestroyWindow(window);
        glfwErrors.clear();
    }
    private static void glWorks(WindowPlan.Opened<VulkanGpu> o,Host host,int made,int destroyed,String what) throws ReflectiveOperationException{
        check(o.device()==null&&o.window()!=0&&host.made==made&&host.destroyed==destroyed,what+": a window for OpenGL ("+o.reason()+")");
        GpuDevice gl=new class_10865(o.window(),0,false,GpuDeviceProbe::source,false);
        GpuDeviceProbe.use(gl);
        ByteBuffer p=noise(W,H,11);
        show(gl,p,W,H,o.window());
        check(differing(backBuffer(),expected(p,W,H,W,H))==0&&GL11C.glGetError()==GL11C.GL_NO_ERROR,"and the game's OpenGL backend draws in it");
        GLFW.glfwMakeContextCurrent(0);
        GLFW.glfwDestroyWindow(o.window());
    }

    /** vkdevice's presenter shares the questions about the surface with this window: it must still work. */
    private static void presenter() throws InterruptedException{
        GlfwHost host=new GlfwHost();
        long window=host.create(W,H,"Vesper presenter probe");
        PresentState state=new PresentState(W,H);
        Thread t=new Thread(new VkPresenter(window,host.function("glfwGetRequiredInstanceExtensions"),host.function("glfwCreateWindowSurface"),
                new VkPresenter.Options("fifo",validation,0,-1,0),state),"presenter");
        t.start();
        until("30 frames of the presenter",()->state.framesPresented.get()>=30||state.done);
        GLFW.glfwSetWindowSize(window,W+80,H+40);
        until("the new size",()->size(window)[0]==W+80);
        state.windowWidth=W+80;
        state.windowHeight=H+40;
        long from=state.framesPresented.get();
        until("frames of the new size",()->state.framesPresented.get()>=from+30||state.done);
        state.stop.set(true);
        t.join(5000);
        check(!t.isAlive()&&state.failure==null&&state.teardown.equals("clean")&&state.width==W+80&&state.framesPresented.get()>=60,
                "vkdevice's presenter still works: "+state.framesPresented+" frames, "+state.swapchainRecreates+" rebuilt, teardown "+state.teardown+", failure "+state.failure);
        host.destroy(window);
    }
}
