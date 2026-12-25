package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL41C;

/**
 * SharedProbe's second half: terrain inside the frame (OutputMode.FRAME) on this machine's real drivers. A colour and a
 * depth texture stand in for the game's framebuffer. OpenGL draws the same geometry with the same matrix as a reference,
 * so depth, position, size and winding are compared pixel by pixel instead of at a few hand-picked spots.
 */
final class SharedFrameProbe{
    private SharedFrameProbe(){}
    static final long WAIT=5_000_000_000L;
    static final TerrainFeed.Layout LAYOUT=new TerrainFeed.Layout(28,0,12,16,24);
    static final long KEY=TerrainPlan.sectionKey(0,0,-1);
    static final double CX=8, CY=8, CZ=4;
    /** Section-local corners. SLOPE leans away from the camera; BACK is wound the other way; WATER is translucent. */
    private static final float[][] SLOPE={{9,9,12},{15,9,12},{15,15,3},{9,15,3}}, BACK={{1,1,8},{1,7,8},{7,7,8},{7,1,8}},
            WATER={{9,1,8},{15,1,8},{15,7,8},{9,7,8}};

    private static int program, matrix, color, array, buffer;

    private static void check(boolean ok,String what){SharedProbe.check(ok,what);}

    static void run(boolean validation){
        createReference();
        for(int depthFormat:new int[]{GL14C.GL_DEPTH_COMPONENT32,GL30C.GL_DEPTH_COMPONENT32F})picture(validation,depthFormat);
        late(validation);
        lost(validation);
        refused(validation);
        GL20C.glDeleteProgram(program);
        GL15C.glDeleteBuffers(buffer);
        GL30C.glDeleteVertexArrays(array);
    }

    // ---------------------------------------------------------------- the stand-in for the game

    static final class Target{
        final int w, h, color, depth, framebuffer;
        Target(int w,int h,int depthFormat){
            this.w=w;
            this.h=h;
            int bound=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            color=texture(GL11C.GL_RGBA8,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE);
            depth=texture(depthFormat,GL11C.GL_DEPTH_COMPONENT,GL11C.GL_FLOAT);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,bound);
            framebuffer=GL30C.glGenFramebuffers();
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,framebuffer);
            GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER,GL30C.GL_COLOR_ATTACHMENT0,GL11C.GL_TEXTURE_2D,color,0);
            GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER,GL30C.GL_DEPTH_ATTACHMENT,GL11C.GL_TEXTURE_2D,depth,0);
            if(GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER)!=GL30C.GL_FRAMEBUFFER_COMPLETE)throw new AssertionError("stand-in frame");
        }
        private int texture(int internal,int format,int type){
            int t=GL11C.glGenTextures();
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,t);
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D,0,internal,w,h,0,format,type,(ByteBuffer)null);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D,GL11C.GL_TEXTURE_MIN_FILTER,GL11C.GL_NEAREST);
            return t;
        }
        /** A new frame: magenta "sky" at `depth`. */
        Target clear(double depth){
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,framebuffer);
            GL11C.glViewport(0,0,w,h);
            GL11C.glClearColor(1,0,1,1);
            GL11C.glClearDepth(depth);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT|GL11C.GL_DEPTH_BUFFER_BIT);
            return this;
        }
        float[] depths(){
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,framebuffer);
            FloatBuffer b=ByteBuffer.allocateDirect(w*h*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            GL11C.glReadPixels(0,0,w,h,GL11C.GL_DEPTH_COMPONENT,GL11C.GL_FLOAT,b);
            float[] out=new float[w*h];
            b.get(out);
            return out;
        }
        /** 0xRRGGBB per pixel, row 0 at the bottom. */
        int[] colors(){
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,framebuffer);
            ByteBuffer b=ByteBuffer.allocateDirect(w*h*4);
            GL11C.glReadPixels(0,0,w,h,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,b);
            int[] out=new int[w*h];
            for(int i=0;i<out.length;i++)out[i]=(b.get(4*i)&255)<<16|(b.get(4*i+1)&255)<<8|b.get(4*i+2)&255;
            return out;
        }
        boolean untouched(double depth){
            for(int c:colors())if(c!=0xFF00FF)return false;
            for(float d:depths())if(Math.abs(d-depth)>1e-6)return false;
            return true;
        }
        void delete(){
            GL30C.glDeleteFramebuffers(framebuffer);
            GL11C.glDeleteTextures(color);
            GL11C.glDeleteTextures(depth);
        }
    }

    private static void createReference(){
        int v=GL20C.glCreateShader(GL20C.GL_VERTEX_SHADER), f=GL20C.glCreateShader(GL20C.GL_FRAGMENT_SHADER);
        GL20C.glShaderSource(v,"#version 330 core\nlayout(location=0)in vec3 p;uniform mat4 m;void main(){gl_Position=m*vec4(p,1.0);}");
        GL20C.glShaderSource(f,"#version 330 core\nuniform vec4 c;out vec4 o;void main(){o=c;}");
        GL20C.glCompileShader(v);
        GL20C.glCompileShader(f);
        program=GL20C.glCreateProgram();
        GL20C.glAttachShader(program,v);
        GL20C.glAttachShader(program,f);
        GL20C.glLinkProgram(program);
        if(GL20C.glGetProgrami(program,GL20C.GL_LINK_STATUS)==0)throw new AssertionError("reference program: "+GL20C.glGetProgramInfoLog(program));
        matrix=GL20C.glGetUniformLocation(program,"m");
        color=GL20C.glGetUniformLocation(program,"c");
        array=GL30C.glGenVertexArrays();
        buffer=GL15C.glGenBuffers();
    }

    /** OpenGL draws one quad of the section, moved by dz blocks, as the game would: LEQUAL, back faces culled. */
    private static void reference(Target t,float[] clip,float[][] quad,float dz,float r,float g,float b){
        float[] v=new float[18];
        int[] order={0,1,2,2,3,0};
        for(int i=0;i<6;i++){
            float[] c=quad[order[i]];
            v[3*i]=(float)(c[0]-CX);
            v[3*i+1]=(float)(c[1]-CY);
            v[3*i+2]=(float)(c[2]-16+dz-CZ);
        }
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,t.framebuffer);
        GL11C.glViewport(0,0,t.w,t.h);
        GL11C.glEnable(GL11C.GL_DEPTH_TEST);
        GL11C.glDepthFunc(GL11C.GL_LEQUAL);
        GL11C.glEnable(GL11C.GL_CULL_FACE);
        GL20C.glUseProgram(program);
        GL20C.glUniformMatrix4fv(matrix,false,clip);
        GL20C.glUniform4f(color,r,g,b,1);
        GL30C.glBindVertexArray(array);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,buffer);
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER,v,GL15C.GL_STREAM_DRAW);
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glVertexAttribPointer(0,3,GL11C.GL_FLOAT,false,0,0);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES,0,6);
        GL30C.glBindVertexArray(0);
        GL20C.glUseProgram(0);
        GL11C.glDisable(GL11C.GL_CULL_FACE);
        GL11C.glDisable(GL11C.GL_DEPTH_TEST);
    }

    // ---------------------------------------------------------------- the Vulkan side

    private static ByteBuffer mesh(float[][]... quads){
        ByteBuffer v=ByteBuffer.allocateDirect(quads.length*4*28).order(ByteOrder.nativeOrder());
        for(float[][] quad:quads)for(float[] c:quad){
            v.putFloat(c[0]).putFloat(c[1]).putFloat(c[2]);
            v.put((byte)255).put((byte)0).put((byte)0).put((byte)255);
            v.putFloat(0.5f).putFloat(0.5f).putShort((short)240).putShort((short)240);
        }
        return v.flip();
    }
    private static void supply(TerrainFeed feed){
        feed.layout(LAYOUT);
        ByteBuffer order=ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder());
        for(int i:new int[]{0,1,2,2,3,0})order.putInt(i);
        order.flip();
        if(!feed.upload(KEY,TerrainFeed.SOLID,28,0,8,12,mesh(SLOPE,BACK),null)
                ||!feed.upload(KEY,TerrainFeed.TRANSLUCENT,28,0,4,6,mesh(WATER),order))throw new AssertionError("probe mesh refused");
        ByteBuffer white=ByteBuffer.allocateDirect(16*16*4);
        while(white.hasRemaining())white.put((byte)255);
        feed.atlas(new int[]{16},new int[]{16},white.flip());
    }

    /** The camera of frame i: it turns a little every frame. */
    private static float[] camera(int i,int w,int h){return projection(w,h).mul(view(i)).get(new float[16]);}
    static Matrix4f projection(int w,int h){return new Matrix4f().perspective((float)Math.toRadians(70),(float)w/h,0.05f,512f);}
    static Matrix4f view(int i){return new Matrix4f().rotateZ(0.02f*(i%7)).rotateX(0.03f*(i%5-2)).rotateY(0.05f*(i%9-4));}

    /** A TerrainScene that can be held up, as a busy GPU or a long upload would. */
    private static final class Slow implements Scene{
        final TerrainScene live;
        final Run run;
        Slow(TerrainScene live,Run run){this.live=live;this.run=run;}
        @Override public long features(long physical,Procs procs){return live.features(physical,procs);}
        @Override public void start(long physical,long device,long queue,int family,Procs i,Procs d){live.start(physical,device,queue,family,i,d);}
        @Override public int depthFormat(){return live.depthFormat();}
        @Override public long resize(long pass,int w,int h){return live.resize(pass,w,h);}
        @Override public void releaseSize(){live.releaseSize();}
        @Override public void idle(){live.idle();}
        @Override public void prepare(long cb,int slot){
            int ms=run.holdUpMs;
            run.holdUpMs=0;
            if(ms>0)try{Thread.sleep(ms);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            live.prepare(cb,slot);
        }
        @Override public void draw(long cb,int slot,int w,int h){live.draw(cb,slot,w,h);}
        @Override public boolean whole(){return live.whole();}
        @Override public float[] clearColor(){return live.clearColor();}
        @Override public void destroy(){live.destroy();}
    }

    static final class Run{
        final PresentState state=new PresentState(64,64);
        final SharedImages.Exchange exchange=new SharedImages.Exchange();
        final FrameDemand demand=new FrameDemand();
        final TerrainFeed feed=new TerrainFeed(1<<20);
        final GlShare share;
        final Thread thread;
        volatile int holdUpMs;
        long serial;
        Run(boolean validation,long loss,java.util.function.UnaryOperator<SharedSync.Driver> wrap){this(validation,loss,wrap,SharedFrameProbe::supply);}
        /** What ask() publishes; fades: called with the frame's serial right before its view, as a producer does. */
        long[] sections={KEY};
        java.util.function.LongConsumer fades=s->{};
        TerrainFeed.Filter filter=TerrainFeed.Filter.PLAIN;
        Run(boolean validation,long loss,java.util.function.UnaryOperator<SharedSync.Driver> wrap,java.util.function.Consumer<TerrainFeed> supply){
            this(validation,loss,wrap,supply,true);
        }
        Run(boolean validation,long loss,java.util.function.UnaryOperator<SharedSync.Driver> wrap,java.util.function.Consumer<TerrainFeed> supply,
            boolean multiDraw){
            share=new GlShare(exchange,wrap);
            supply.accept(feed);
            var options=new VkPresenter.Options("fifo",validation,0,-1,loss);
            var gpu=GlShare.device();
            thread=new Thread(new RecoveringPresenter(state,new RecoveringPresenter.Policy(3,60_000_000_000L,50_000_000L),
                    attempt->new SharedPresenter(options,state,
                            new Slow(new TerrainScene(feed,new TerrainScene.Options(16L<<20,1L<<20,true,multiDraw,true)),this),
                            gpu,exchange,demand)::session),"probe frame presenter");
            thread.setDaemon(true);
            thread.start();
            ready();
        }
        /** Until a session serves requests. */
        void ready(){
            long end=System.nanoTime()+20_000_000_000L;
            while(ask(0,64,64,WAIT)!=FrameDemand.Result.DONE){
                if(state.done||System.nanoTime()>end)throw new AssertionError("no session: "+state.status+", "+state.failure);
                try{Thread.sleep(2);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            }
        }
        /** The game's part before terrain: publish the visible sections with frame i's camera, then ask. */
        FrameDemand.Result ask(int i,int w,int h,long waitNs){return ask(i,w,h,waitNs,TerrainFeed.Light.APPROXIMATE);}
        FrameDemand.Result ask(int i,int w,int h,long waitNs,TerrainFeed.Light light){
            feed.camera(new TerrainFeed.Camera(camera(i,w,h),CX,CY,CZ,light,filter));
            fades.accept(++serial);
            feed.view(serial,sections,sections,sections);
            return demand.draw(w,h,waitNs);
        }
        boolean frame(int i,Target t){
            return ask(i,t.w,t.h,WAIT)==FrameDemand.Result.DONE&&share.compose(t.color,t.depth,t.w,t.h,false);
        }
        void stop(){
            state.stop.set(true);
            try{thread.join(10_000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            check(state.done&&"clean".equals(state.teardown)&&state.failure==null,"frame presenter stopped, teardown "+state.teardown);
            check(ask(0,64,64,WAIT)==FrameDemand.Result.NOT_READY,"no waiting for a stopped presenter");
            share.close();
        }
    }

    // ---------------------------------------------------------------- checks

    /** Compares the composed frame with OpenGL's own drawing of the same quads. Null = equal. */
    private static String compare(Target got,Target want,float[] clip,double[] worst){
        reference(want.clear(1),clip,SLOPE,0,1,0,0);
        reference(want,clip,BACK,0,1,0,0);
        float[] g=got.depths(), r=want.depths();
        int[] c=got.colors();
        int covered=0, edge=0;
        for(int i=0;i<g.length;i++){
            boolean in=r[i]<1, drawn=g[i]<1;
            if(in!=drawn){edge++;continue;}
            boolean sky=c[i]==0xFF00FF;
            if(sky==drawn)return "colour and depth disagree at pixel "+i;
            if(!in)continue;
            covered++;
            if((c[i]&0xFFFF)!=0||c[i]>>16<20)return "wrong colour 0x"+Integer.toHexString(c[i]);
            double off=Math.abs(g[i]+GlCompose.BIAS-r[i]);
            worst[0]=Math.max(worst[0],off);
            if(off>1e-6)return "depth "+g[i]+" where OpenGL has "+r[i];
        }
        worst[1]=Math.max(worst[1],edge);
        worst[2]=worst[2]==0?covered:Math.min(worst[2],covered);
        if(covered<50)return "only "+covered+" pixels of terrain";
        return edge>covered/50?edge+" pixels covered differently ("+covered+" equal)":null;
    }

    private static void picture(boolean validation,int depthFormat){
        String kind=depthFormat==GL30C.GL_DEPTH_COMPONENT32F?"32F depth":"32 bit depth";
        Run run=new Run(validation,0,d->d);
        Target t=new Target(256,144,depthFormat), want=new Target(256,144,depthFormat);
        double[] worst=new double[3];
        String problem=null;
        int frames=200;
        for(int i=0;i<frames&&problem==null;i++){
            t.clear(1);
            if(!run.frame(i,t))problem="frame "+i+" not drawn";
            else{
                problem=compare(t,want,camera(i,t.w,t.h),worst);
                if(problem!=null)problem="frame "+i+": "+problem;
            }
        }
        check(problem==null,kind+": "+(problem!=null?problem:frames+" frames with a turning camera, each matches OpenGL's drawing with that frame's camera"
                +" (largest depth difference "+worst[0]+", at most "+(int)worst[1]+" edge pixels, at least "+(int)worst[2]+" covered)"));

        // Entities and the game's own terrain, drawn by OpenGL afterwards. SLOPE's middle is inside the quad for camera 2.
        int i=2;
        float[] clip=camera(i,t.w,t.h);
        check(run.frame(i,t.clear(1)),kind+": frame for the sorting checks");
        int[] vulkan=t.colors();
        reference(t,clip,SLOPE,-1,0,1,0);
        check(Arrays.equals(vulkanOnly(t.colors(),vulkan),vulkanOnly(vulkan,vulkan)),kind+": an OpenGL surface one block behind stays hidden");
        reference(t,clip,SLOPE,0,0,0,1);
        int fought=0, total=0;
        int[] after=t.colors();
        for(int p=0;p<after.length;p++)if(vulkan[p]!=0xFF00FF){total++;if(after[p]==0x0000FF)fought++;}
        check(fought==0,kind+": the same terrain drawn again by OpenGL does not flicker through ("+fought+" of "+total+" pixels)");
        reference(t,clip,SLOPE,1,0,1,0);
        int covered=0;
        after=t.colors();
        for(int p=0;p<after.length;p++)if(vulkan[p]!=0xFF00FF&&after[p]==0x00FF00)covered++;
        check(covered>total/2,kind+": an OpenGL surface one block in front covers it ("+covered+" of "+total+" pixels)");

        check(run.frame(i,t.clear(0.5))&&t.untouched(0.5),kind+": terrain behind what is already there is not drawn");
        state(run,t);

        // Resizing: the very frame that asks for a new size gets it.
        for(int[] size:new int[][]{{200,121},{64,64},{321,180}}){
            Target other=new Target(size[0],size[1],depthFormat), ref=new Target(size[0],size[1],depthFormat);
            other.clear(1);
            check(!run.share.compose(other.color,other.depth,other.w,other.h,false)&&other.untouched(1),
                    kind+": an image of another size is not drawn into "+size[0]+"x"+size[1]);
            String wrong=run.frame(3,other)?compare(other,ref,camera(3,size[0],size[1]),worst):"not drawn";
            check(wrong==null,kind+": first frame at "+size[0]+"x"+size[1]+(wrong==null?" is right":": "+wrong));
            check(!run.share.compose(other.color,other.depth,other.w,other.h,false),kind+": the same frame is not used twice");
            other.delete();
            ref.delete();
        }
        t.delete();
        want.delete();
        run.stop();
        check(GL11C.glGetError()==GL11C.GL_NO_ERROR,kind+": no OpenGL error left behind");
    }
    /** Pixels where Vulkan drew, everything else blanked. */
    private static int[] vulkanOnly(int[] now,int[] vulkan){
        int[] out=now.clone();
        for(int i=0;i<out.length;i++)if(vulkan[i]==0xFF00FF)out[i]=0;
        return out;
    }

    /** Everything GlCompose touches, set to unusual values first. */
    private static void state(Run run,Target t){
        t.clear(1);
        int sampler=GL33C.glGenSamplers(), other=GL11C.glGenTextures();
        for(int unit=0;unit<2;unit++){
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0+unit);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,other);
            GL33C.glBindSampler(unit,sampler);
        }
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0+3);
        GL20C.glUseProgram(program);
        GL30C.glBindVertexArray(array);
        int[] caps={GL11C.GL_BLEND,GL11C.GL_CULL_FACE,GL11C.GL_SCISSOR_TEST,GL11C.GL_STENCIL_TEST,GL11C.GL_COLOR_LOGIC_OP};
        for(int cap:caps)GL11C.glEnable(cap);
        GL11C.glCullFace(GL11C.GL_FRONT_AND_BACK);
        GL11C.glScissor(0,0,1,1);
        GL11C.glDepthFunc(GL11C.GL_NEVER);
        GL11C.glDepthMask(false);
        GL11C.glColorMask(false,true,false,true);
        // Blend and colour mask exist once per draw buffer. Buffer 0 keeps the values above, every other mask differs from it.
        int buffers=GL11C.glGetInteger(GL20C.GL_MAX_DRAW_BUFFERS);
        for(int b=1;b<buffers;b++){
            if(b%2==1)GL30C.glDisablei(GL11C.GL_BLEND,b);
            GL30C.glColorMaski(b,b%2==1,false,true,b%3==0);
        }
        GL11C.glPolygonMode(GL11C.GL_FRONT_AND_BACK,GL11C.GL_LINE);
        GL11C.glViewport(1,2,3,4);
        // The same goes for viewports and their scissor tests, where the driver has several.
        int viewports=GlViewport.arrays()?GL11C.glGetInteger(GL41C.GL_MAX_VIEWPORTS):1;
        for(int v=0;v<viewports&&viewports>1;v++){
            GL41C.glViewportIndexedf(v,1+v,2.25f,3.5f,4.75f);
            if(v%2==1)GL30C.glDisablei(GL11C.GL_SCISSOR_TEST,v);
        }
        boolean drawn=run.frame(2,t);
        int[] mask=new int[4], polygon=new int[2];
        float[] viewport=new float[4];
        GL11C.glGetFloatv(GL11C.GL_VIEWPORT,viewport);
        String views=null;
        for(int v=0;v<viewports&&viewports>1&&views==null;v++){
            float[] f=new float[4];
            GL41C.glGetFloati_v(GL11C.GL_VIEWPORT,v,f);
            if(!Arrays.equals(f,new float[]{1+v,2.25f,3.5f,4.75f}))views="viewport "+v+" changed to "+Arrays.toString(f);
            else if(GL30C.glIsEnabledi(GL11C.GL_SCISSOR_TEST,v)!=(v%2==0))views="scissor test "+v+" changed";
        }
        GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK,mask);
        GL11C.glGetIntegerv(GL11C.GL_POLYGON_MODE,polygon);
        boolean kept=GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE)==GL13C.GL_TEXTURE0+3&&GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM)==program
                &&GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING)==array&&!GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST)
                &&GL11C.glGetInteger(GL11C.GL_DEPTH_FUNC)==GL11C.GL_NEVER&&!GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK)
                &&Arrays.equals(viewport,viewports>1?new float[]{1,2.25f,3.5f,4.75f}:new float[]{1,2,3,4})&&mask[0]==0&&mask[1]!=0&&mask[2]==0&&mask[3]!=0&&polygon[0]==GL11C.GL_LINE
                &&GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING)==t.framebuffer&&GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING)==t.framebuffer;
        for(int cap:caps)kept&=GL11C.glIsEnabled(cap);
        String indexed=null;
        for(int b=1;b<buffers&&indexed==null;b++){
            GL30C.glGetIntegeri_v(GL11C.GL_COLOR_WRITEMASK,b,mask);
            if(GL30C.glIsEnabledi(GL11C.GL_BLEND,b)!=(b%2==0))indexed="blend of draw buffer "+b+" changed";
            else if((mask[0]!=0)!=(b%2==1)||mask[1]!=0||mask[2]==0||(mask[3]!=0)!=(b%3==0))
                indexed="colour mask of draw buffer "+b+" changed to "+Arrays.toString(mask);
        }
        for(int unit=0;unit<2;unit++){
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0+unit);
            kept&=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D)==other&&GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING)==sampler;
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,0);
            GL33C.glBindSampler(unit,0);
        }
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        for(int cap:caps)GL11C.glDisable(cap);
        GL11C.glCullFace(GL11C.GL_BACK);
        GL11C.glDepthFunc(GL11C.GL_LESS);
        GL11C.glDepthMask(true);
        GL11C.glColorMask(true,true,true,true);
        GL11C.glPolygonMode(GL11C.GL_FRONT_AND_BACK,GL11C.GL_FILL);
        GL20C.glUseProgram(0);
        GL30C.glBindVertexArray(0);
        GL33C.glDeleteSamplers(sampler);
        GL11C.glDeleteTextures(other);
        Target want=new Target(t.w,t.h,GL30C.GL_DEPTH_COMPONENT32F);
        String wrong=drawn?compare(t,want,camera(2,t.w,t.h),new double[3]):"not drawn";
        want.delete();
        check(wrong==null&&kept,"drawn right whatever OpenGL state the game left, and that state is put back"+(wrong==null?"":": "+wrong));
        check(views==null,viewports+" viewport(s) and their scissor tests are put back exactly"+(views==null?"":": "+views));
        check(buffers>1&&indexed==null,"blend and colour mask of the other "+(buffers-1)+" draw buffers are left alone"+(indexed==null?"":": "+indexed));
    }

    /** Vulkan is too slow for one frame: that frame is left alone after the time limit, later ones are right again. */
    private static void late(boolean validation){
        Run run=new Run(validation,0,d->d);
        Target t=new Target(128,72,GL30C.GL_DEPTH_COMPONENT32F), want=new Target(128,72,GL30C.GL_DEPTH_COMPONENT32F);
        check(run.frame(1,t.clear(1)),"a frame in time");
        run.holdUpMs=400;
        t.clear(1);
        long t0=System.nanoTime();
        FrameDemand.Result r=run.ask(5,t.w,t.h,50_000_000L);
        long waited=(System.nanoTime()-t0)/1_000_000;
        check(r==FrameDemand.Result.TIMEOUT&&waited>=50&&waited<300&&t.untouched(1),"held up for 400 ms: left out at the 50 ms limit (waited "
                +waited+" ms), frame untouched");
        String wrong=run.frame(8,t)?compare(t,want,camera(8,t.w,t.h),new double[3]):"not drawn";
        check(wrong==null,"the next frame shows its own camera, not the late frame's"+(wrong==null?"":": "+wrong));
        t.delete();
        want.delete();
        run.stop();
    }

    /** The device is lost while the render thread waits: it is freed at once, and terrain is back after the recovery. */
    private static void lost(boolean validation){
        Run run=new Run(validation,20,d->d);
        Target t=new Target(128,72,GL30C.GL_DEPTH_COMPONENT32F), want=new Target(128,72,GL30C.GL_DEPTH_COMPONENT32F);
        FrameDemand.Result r=FrameDemand.Result.DONE;
        long t0=0;
        for(int i=0;i<40&&r==FrameDemand.Result.DONE;i++){
            t.clear(1);
            t0=System.nanoTime();
            r=run.ask(i,t.w,t.h,WAIT);
        }
        check(r==FrameDemand.Result.STOPPED&&System.nanoTime()-t0<WAIT/2&&t.untouched(1),"device loss: the waiting frame is freed and untouched");
        check(run.ask(0,t.w,t.h,WAIT)==FrameDemand.Result.NOT_READY||run.state.recoveries.get()>0,"no waiting while recovering");
        run.ready();
        check(run.frame(4,t.clear(1))&&t.untouched(1),"a recovered session without meshes draws nothing");
        run.feed.restart();
        supply(run.feed);
        String wrong=run.frame(6,t.clear(1))?compare(t,want,camera(6,t.w,t.h),new double[3]):"not drawn";
        check(wrong==null&&run.state.losses.get()==1&&run.state.recoveries.get()==1,"terrain is back once the meshes are"+(wrong==null?"":": "+wrong));
        t.delete();
        want.delete();
        run.stop();
    }

    /** OpenGL refuses a step: reported, nothing drawn, and Vulkan still ends cleanly. */
    private static void refused(boolean validation){
        Target t=new Target(64,64,GL30C.GL_DEPTH_COMPONENT32F);
        for(boolean signal:new boolean[]{false,true}){
            Run run=new Run(validation,0,d->new SharedProbe.Failing(d,signal,2));
            String error=null;
            for(int i=0;i<10&&error==null;i++){
                t.clear(1);
                try{if(!run.frame(i,t))error="frame not drawn";}catch(IllegalStateException e){error=e.getMessage();}
            }
            check(error!=null&&error.startsWith("OpenGL error 0x500")&&t.untouched(1),(signal?"signal":"wait")+" refused: "+error+", frame untouched");
            run.stop();
        }
        Run run=new Run(validation,0,d->d);
        String error=null;
        // Good frames first: a target that breaks later has to be noticed just the same.
        for(int i=0;i<3;i++)check(run.frame(1,t.clear(1)),"good frame "+i);
        t.clear(1);
        // A colour texture where the depth texture belongs.
        try{if(run.ask(1,64,64,WAIT)==FrameDemand.Result.DONE)run.share.compose(t.color,t.color,64,64,false);}catch(IllegalStateException e){error=e.getMessage();}
        check(error!=null&&error.contains("cannot be drawn into")&&t.untouched(1),"unusable game framebuffer: "+error+", frame untouched");
        while(GL11C.glGetError()!=GL11C.GL_NO_ERROR){}   // attaching it is an OpenGL error too on some drivers
        t.delete();
        run.stop();
    }
}
