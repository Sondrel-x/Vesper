package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/**
 * Developer tool, never called by the game: runs the whole Vulkan-to-OpenGL hand-over on this machine's real drivers,
 * without Minecraft, and checks the pixels OpenGL ends up with. Opens one hidden window for an OpenGL 3.3 core context.
 * SharedFrameProbe, called from here, does the same for terrain drawn into the game's frame with depth, and
 * SharedLightProbe for its light and fog, SharedFilterProbe for its texture filtering and animated textures.
 *
 *   java -cp <engine classes>;<libs with the LWJGL natives>;<mapped game jar>;<game jar> vesper.engine.vulkan.SharedProbe [validation] [part...]
 *
 * Parts: copy, frame, light, filter; all of them if none is named.
 *
 * The game's jar is only the source of its terrain shader; without it the last two parts are skipped. The mapped one is the
 * source of its sampler class; without it the filtering part uses a sampler with the same values, and says so.
 *
 * Exit code 0 = every check passed, 2 = this machine cannot share images (the reason is printed), 1 = a check failed.
 * With "validation" and the Vulkan SDK installed, the validation layer prints any misuse to stdout.
 */
public final class SharedProbe{
    private SharedProbe(){}
    /** Independent of each other: may be named as arguments, and run in processes next to each other. */
    private static final java.util.List<String> PARTS=java.util.List.of("copy","frame","light","filter");
    private static final int SIZE=256;
    private static int target, texture;

    static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }

    public static void main(String[] args){
        java.util.List<String> asked=new java.util.ArrayList<>(java.util.List.of(args));
        boolean validation=asked.remove("validation");
        if(!PARTS.containsAll(asked))throw new IllegalArgumentException("parts: "+PARTS+", not "+asked);
        java.util.List<String> parts=asked.isEmpty()?PARTS:asked;
        if(!GLFW.glfwInit())throw new IllegalStateException("glfwInit failed");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_CORE_PROFILE);
        long window=GLFW.glfwCreateWindow(64,64,"Vesper shared image probe",0,0);
        if(window==0)throw new IllegalStateException("no OpenGL window");
        int exit=0;
        try{
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            System.out.println("OpenGL: "+GL11C.glGetString(GL11C.GL_RENDERER)+", "+GL11C.glGetString(GL11C.GL_VERSION));
            String problem=GlShare.problem();
            if(problem!=null){
                System.out.println("cannot share images: "+problem);
                exit=2;
            }else{
                if(parts.contains("copy")){
                    createTarget();
                    picture(validation);
                    recovery(validation);
                    refusedSync(validation,false,1);
                    refusedSync(validation,false,5);
                    refusedSync(validation,true,3);
                    refusedCopy(validation);
                    wrongGpu(validation);
                }
                if(parts.contains("frame"))SharedFrameProbe.run(validation);
                if(parts.contains("light"))SharedLightProbe.run(validation);
                if(parts.contains("filter"))SharedFilterProbe.run(validation);
                check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"no OpenGL error left behind");
                System.out.println("Vesper shared image probe passed: "+String.join(", ",parts)+".");
            }
        }catch(AssertionError e){
            System.out.println("FAIL "+e.getMessage());
            exit=1;
        }finally{
            GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
        }
        System.exit(exit);
    }

    /** A framebuffer standing in for the game window (a hidden window's own pixels are undefined). */
    private static void createTarget(){
        texture=GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,texture);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D,0,GL11C.GL_RGBA8,SIZE,SIZE,0,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,(ByteBuffer)null);
        target=GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,target);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER,GL30C.GL_COLOR_ATTACHMENT0,GL11C.GL_TEXTURE_2D,texture,0);
        check(GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER)==GL30C.GL_FRAMEBUFFER_COMPLETE,"stand-in framebuffer");
    }

    /** One red quad in the upper right quarter (OpenGL's y-up), sky everywhere else. */
    private static TerrainFeed terrain(){
        TerrainFeed feed=new TerrainFeed(1<<20);
        feed.layout(new TerrainFeed.Layout(28,0,12,16,24));
        ByteBuffer v=ByteBuffer.allocateDirect(4*28).order(ByteOrder.nativeOrder());
        float[][] corners={{2,2},{14,2},{14,14},{2,14}};
        for(float[] c:corners){
            v.putFloat(c[0]).putFloat(c[1]).putFloat(0);
            v.put((byte)255).put((byte)0).put((byte)0).put((byte)255);
            v.putFloat(0.5f).putFloat(0.5f).putShort((short)240).putShort((short)240);
        }
        v.flip();
        long key=TerrainPlan.sectionKey(0,0,0);
        if(!feed.upload(key,TerrainFeed.SOLID,28,0,4,6,v,null))throw new AssertionError("probe mesh refused");
        float[] clip=new float[16];
        clip[0]=clip[5]=clip[10]=1f/16;
        clip[15]=1;
        feed.camera(new TerrainFeed.Camera(clip,0,0,0));
        feed.view(1,new long[]{key},null,null);
        ByteBuffer white=ByteBuffer.allocateDirect(16*16*4);
        while(white.hasRemaining())white.put((byte)255);
        white.flip();
        feed.atlas(new int[]{16},new int[]{16},white);
        return feed;
    }

    /** One presenter run with its OpenGL side. */
    private static final class Run{
        final PresentState state=new PresentState(SIZE,SIZE);
        final SharedImages.Exchange exchange=new SharedImages.Exchange();
        final GlShare share;
        final Thread thread;
        Run(TerrainFeed feed,SharedPresenter.GlDevice gpu,boolean validation,long loss){this(feed,gpu,validation,loss,d->d);}
        Run(TerrainFeed feed,SharedPresenter.GlDevice gpu,boolean validation,long loss,java.util.function.UnaryOperator<SharedSync.Driver> wrap){
            share=new GlShare(exchange,wrap);
            var options=new VkPresenter.Options("fifo",validation,240,-1,loss);
            thread=new Thread(new RecoveringPresenter(state,new RecoveringPresenter.Policy(3,60_000_000_000L,50_000_000L),
                    attempt->new SharedPresenter(options,state,new TerrainScene(feed,new TerrainScene.Options(16L<<20,1L<<20,false,true)),
                            gpu,exchange)::session),"probe presenter");
            thread.setDaemon(true);
            thread.start();
        }
        /** Shows frames until `done`, as the game's render loop would. */
        void until(OutputMode mode,java.util.function.BooleanSupplier done,String what){
            long end=System.nanoTime()+20_000_000_000L;
            while(true){
                clear();
                boolean shown=share.show(target,mode,SIZE,SIZE);
                if(shown&&done.getAsBoolean()||!shown&&state.done)break;
                if(System.nanoTime()>end)throw new AssertionError("timed out: "+what+" (status "+state.status+")");
                try{Thread.sleep(2);}catch(InterruptedException e){break;}
            }
            if(state.failure!=null)throw new AssertionError(what+": "+state.failure);
            check(true,what);
        }
        void stop(){
            state.stop.set(true);
            try{thread.join(10_000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            check(state.done&&"clean".equals(state.teardown)&&state.failure==null,"presenter stopped, teardown "+state.teardown);
            check(!share.show(target,OutputMode.FULL,SIZE,SIZE),"nothing shown after the presenter stopped");
            share.close();
        }
    }

    private static void clear(){
        GL11C.glClearColor(1,0,1,1);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
    }
    private static int[] pixel(int x,int y){
        ByteBuffer b=ByteBuffer.allocateDirect(4);
        GL11C.glReadPixels(x,y,1,1,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,b);
        return new int[]{b.get(0)&255,b.get(1)&255,b.get(2)&255,b.get(3)&255};
    }
    private static boolean near(int[] p,int r,int g,int b){
        return Math.abs(p[0]-r)<=2&&Math.abs(p[1]-g)<=2&&Math.abs(p[2]-b)<=2;
    }
    private static boolean sky(int[] p){
        float[] s=TerrainScene.SKY;
        return near(p,Math.round(s[0]*255),Math.round(s[1]*255),Math.round(s[2]*255));
    }
    private static boolean magenta(int[] p){return near(p,255,0,255);}
    private static boolean quad(int[] p){return p[0]>20&&p[1]<=2&&p[2]<=2;}
    private static String text(int[] p){return java.util.Arrays.toString(p);}

    private static void picture(boolean validation){
        Run run=new Run(terrain(),GlShare.device(),validation,0);
        // Terrain appears once mesh, atlas and camera have been taken.
        run.until(OutputMode.FULL,()->quad(pixel(192,192)),"Vulkan terrain arrives in OpenGL");
        System.out.println("Vulkan: "+run.state.gpu+", validation "+run.state.validation+", quad "+text(pixel(192,192))+", sky "+text(pixel(64,64)));
        check(sky(pixel(64,64))&&sky(pixel(192,64))&&sky(pixel(64,192)),"right way up: terrain only in the upper right quarter");

        run.until(OutputMode.INSET,()->true,"inset");
        int third=SIZE/3, x=SIZE-third-OutputMode.MARGIN, y=x;
        check(quad(pixel(x+third*3/4,y+third*3/4))&&sky(pixel(x+third/4,y+third/4)),"inset holds the whole picture");
        check(magenta(pixel(x-2,y+third/2))&&magenta(pixel(x+third/2,y-2))&&magenta(pixel(10,10))&&magenta(pixel(SIZE-2,SIZE-2)),
                "the rest of the frame is untouched");

        // State the game relies on.
        GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
        GL11C.glScissor(0,0,1,1);
        boolean shown=run.share.show(target,OutputMode.FULL,SIZE,SIZE);
        check(shown&&sky(pixel(64,64))&&GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST)
                &&GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING)==target&&GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING)==target
                &&GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D)==texture,"scissor, framebuffer and texture bindings restored");
        if(GlViewport.arrays()){
            GL30C.glDisablei(GL11C.GL_SCISSOR_TEST,1);
            check(run.share.show(target,OutputMode.FULL,SIZE,SIZE)&&GL30C.glIsEnabledi(GL11C.GL_SCISSOR_TEST,0)
                    &&!GL30C.glIsEnabledi(GL11C.GL_SCISSOR_TEST,1),"scissor tests of other viewports left alone");
        }
        GL11C.glDisable(GL11C.GL_SCISSOR_TEST);

        long from=run.state.framesPresented.get();
        run.until(OutputMode.FULL,()->run.state.framesPresented.get()>=from+300,"300 more frames handed over");
        run.state.windowWidth=200;
        run.state.windowHeight=120;
        run.until(OutputMode.FULL,()->run.state.width==200&&run.state.swapchainRecreates.get()==1&&run.exchange.current()!=null
                &&run.exchange.current().width==200&&quad(pixel(170,192)),"resized to 200x120, still drawn");
        // OpenGL not taking frames must not stop Vulkan or break the semaphores.
        long idle=run.state.framesPresented.get();
        long end=System.nanoTime()+5_000_000_000L;
        while(run.state.framesPresented.get()<idle+20&&System.nanoTime()<end)try{Thread.sleep(2);}catch(InterruptedException e){break;}
        check(run.state.framesPresented.get()>=idle+20,"Vulkan keeps drawing while OpenGL shows nothing new");
        run.until(OutputMode.FULL,()->quad(pixel(170,192)),"and OpenGL picks up again");
        run.stop();
    }

    private static void recovery(boolean validation){
        Run run=new Run(new TerrainFeed(1<<20),GlShare.device(),validation,20);
        run.until(OutputMode.FULL,()->run.state.recoveries.get()==1&&run.state.framesPresented.get()>40&&sky(pixel(64,64)),
                "shown again after a simulated device loss");
        check(run.state.losses.get()==1,"exactly one loss");
        run.stop();
    }

    /** Real semaphore calls, but call number `failAt` also leaves a real OpenGL error behind (an invalid enum). */
    static final class Failing implements SharedSync.Driver{
        final SharedSync.Driver live;
        final boolean signal;
        int left;
        Failing(SharedSync.Driver live,boolean signal,int failAt){this.live=live;this.signal=signal;left=failAt;}
        private void count(){if(--left==0)GL11C.glEnable(-1);}
        @Override public void signalReleased(int slot){live.signalReleased(slot);if(signal)count();}
        @Override public void waitReady(int slot){live.waitReady(slot);if(!signal)count();}
        @Override public void flush(){live.flush();}
        @Override public int error(){return live.error();}
    }

    /** A refused semaphore call: reported before anything is copied, never shown again, and Vulkan still stops cleanly. */
    private static void refusedSync(boolean validation,boolean signal,int failAt){
        String what=(signal?"signal ":"wait ")+failAt+" refused";
        Run run=new Run(new TerrainFeed(1<<20),GlShare.device(),validation,0,d->new Failing(d,signal,failAt));
        String error=null;
        long end=System.nanoTime()+20_000_000_000L;
        while(error==null&&!run.state.done&&System.nanoTime()<end){
            clear();
            try{
                run.share.show(target,OutputMode.FULL,SIZE,SIZE);
                Thread.sleep(2);
            }catch(IllegalStateException e){
                error=e.getMessage();
            }catch(InterruptedException e){break;}
        }
        check(error!=null&&error.startsWith("OpenGL error 0x500")&&magenta(pixel(64,64)),what+": "+error+", nothing copied");
        check(!run.share.show(target,OutputMode.FULL,SIZE,SIZE)&&magenta(pixel(64,64)),what+": not shown again");
        run.stop();
    }

    /** The copy works at first and fails later, here because the target is gone: noticed with the next Vulkan frame. */
    private static void refusedCopy(boolean validation){
        Run run=new Run(terrain(),GlShare.device(),validation,0);
        run.until(OutputMode.FULL,()->quad(pixel(192,192)),"copies that work");
        String error=null;
        long end=System.nanoTime()+20_000_000_000L;
        while(error==null&&System.nanoTime()<end)try{
            run.share.show(999_999,OutputMode.FULL,SIZE,SIZE);
            Thread.sleep(2);
        }catch(IllegalStateException e){
            error=e.getMessage();
        }catch(InterruptedException e){break;}
        clear();
        check(error!=null&&error.endsWith("while copying a shared image"),"a later copy that fails: "+error);
        check(!run.share.show(target,OutputMode.FULL,SIZE,SIZE)&&magenta(pixel(192,192)),"and nothing is shown any more");
        run.stop();
    }

    /** Another GPU's identity: refused with a reason, nothing shown. */
    private static void wrongGpu(boolean validation){
        var other=new SharedPresenter.GlDevice(java.util.List.of(new byte[16]),GlShare.device().driver());
        Run run=new Run(new TerrainFeed(1<<20),other,validation,0);
        try{run.thread.join(10_000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        check(run.state.done&&run.state.failure!=null&&run.state.failure.startsWith("no Vulkan device is the one OpenGL")
                &&"clean".equals(run.state.teardown),"another GPU is refused: "+run.state.failure);
        check(!run.share.show(target,OutputMode.FULL,SIZE,SIZE),"and nothing is shown");
    }
}
