package vesper.engine.vulkan;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;

/**
 * SharedProbe's third part: light, fog and chunk fade of terrain inside the frame, compared pixel by pixel with the game's
 * own terrain shader. That shader is read from the game's jar on the classpath and compiled as it is (nothing of it is kept here), so
 * the reference cannot repeat a mistake of ours. Without the jar this part is skipped, and says so.
 *
 * The light texture and fog reach Vulkan as in the game: read back from OpenGL objects (GlRead). The atlas has one colour,
 * so this says nothing about texture filtering (SharedFilterProbe does). Three sections, two of them in one region and so in one draw call, each fade
 * on their own; frames without fade values, or with those of the frame before, must show everything fully visible. All of
 * it runs twice: one draw per region, and one per section as on a GPU without the two indirect draw features.
 */
final class SharedLightProbe{
    private SharedLightProbe(){}
    private static final String SHADERS="assets/minecraft/shaders/";
    private static final int W=256, H=144, FRAMES=160, UNIT_ATLAS=0, UNIT_LIGHT=1;
    private static final byte[] ATLAS={(byte)230,(byte)200,(byte)170,(byte)255};
    private static final float MAX=Float.MAX_VALUE;
    /** Red, green, blue, strength, environmental start and end, render distance start and end. Terrain is 4 to 25 blocks away. */
    private static final float[][] FOGS={
        {0.7f,0.8f,1f,1f, MAX,MAX,MAX,MAX},
        {0.7f,0.8f,1f,1f, 5,18,MAX,MAX},
        {0.7f,0.8f,1f,1f, MAX,MAX,8,16},
        {0.2f,0.1f,0.4f,1f, 0,40,10,14},
        {0.05f,0.05f,0.3f,1f, -8,24,30,32},
        {0.9f,0.2f,0.1f,0.5f, 4,12,12,20},
        {0.9f,0.2f,0.1f,0f, 0,1,0,1},
        {0.3f,0.6f,0.3f,1f, 12,12,MAX,MAX},
        {0.3f,0.6f,0.3f,1f, 15,9,MAX,MAX},
        {0,0,0,1f, 0,6,MAX,MAX}};

    /** Section-local corners: floor, back wall, a slope in front of the wall. */
    private static final float[][][] SOLID={{{1,1,15},{15,1,15},{15,1,1},{1,1,1}},{{1,2,1},{15,2,1},{15,15,1},{1,15,1}},
            {{1,9,12},{6,9,12},{6,14,6},{1,14,6}}};
    /** Its alpha runs from 0 to 1, so the cutoff goes through the middle. */
    private static final float[][][] CUTOUT={{{7,3,10},{13,3,10},{13,8,10},{7,8,10}}};

    /** Straight ahead, its neighbour in the same region, and one in the next region. */
    private static final long[] SECTIONS={SharedFrameProbe.KEY,TerrainPlan.sectionKey(1,0,-1),TerrainPlan.sectionKey(-1,0,-1)};
    private static final float[] FADES={1,0,0.5f,0.25f,0.9f,1/3f,0.004f};
    private static final int WITHOUT=6, STALE=7;
    /** What the game would put into section s's uniforms in frame i. */
    private static float fade(int i,int s){return i%8>=WITHOUT?1:FADES[(3*i+2*s+i/7)%FADES.length];}
    /** The producer's part: sections that are not fully visible; in some frames nothing, or only the last frame's values. */
    private static void publish(TerrainFeed feed,int i,long serial){
        if(i%8==WITHOUT)return;
        long[] keys=new long[SECTIONS.length];
        float[] values=new float[SECTIONS.length];
        int n=0;
        for(int s=0;s<SECTIONS.length;s++){
            float v=i%8==STALE?0:fade(i,s);
            if(v<1){keys[n]=SECTIONS[s];values[n++]=v;}
        }
        feed.fades(i%8==STALE?serial-1:serial,java.util.Arrays.copyOf(keys,n),java.util.Arrays.copyOf(values,n),0);
    }

    private static void check(boolean ok,String what){SharedProbe.check(ok,what);}

    static boolean shaderPresent(){return SharedLightProbe.class.getClassLoader().getResource(SHADERS+"core/terrain.vsh")!=null;}

    static void run(boolean validation){for(boolean multiDraw:new boolean[]{true,false})run(validation,multiDraw);}

    private static void run(boolean validation,boolean multiDraw){
        if(!shaderPresent()){
            System.out.println("SKIP light and fog against the game's terrain shader: the game's jar is not on the classpath");
            return;
        }
        ByteBuffer solid=mesh(SOLID,false), cutout=mesh(CUTOUT,true);
        Reference opaque=new Reference("",solid), cut=new Reference("#define ALPHA_CUTOUT 0.5\n",cutout);
        for(Reference r:new Reference[]{opaque,cut})
            check(r.offset("FogColor")==0&&r.offset("FogEnvironmentalStart")==16&&r.offset("FogEnvironmentalEnd")==20
                    &&r.offset("FogRenderDistanceStart")==24&&r.offset("FogRenderDistanceEnd")==28,"the game's fog block has the order GlRead relies on");
        int atlas=texture(1,1,ATLAS), light=texture(16,16,new byte[TerrainFeed.Light.BYTES]);
        SharedFrameProbe.Run run=new SharedFrameProbe.Run(validation,0,d->d,feed->{
            feed.layout(SharedFrameProbe.LAYOUT);
            for(long key:SECTIONS)if(!feed.upload(key,TerrainFeed.SOLID,28,0,4*SOLID.length,6*SOLID.length,solid.duplicate(),null)
                    ||!feed.upload(key,TerrainFeed.CUTOUT,28,0,4*CUTOUT.length,6*CUTOUT.length,cutout.duplicate(),null))
                throw new AssertionError("light probe mesh refused");
            ByteBuffer pixels=ByteBuffer.allocateDirect(16*16*4);
            while(pixels.hasRemaining())pixels.put(ATLAS);
            feed.atlas(new int[]{16},new int[]{16},pixels.flip());
        },multiDraw);
        run.sections=SECTIONS;
        int fadesBefore=run.feed.fadesStale.intValue();
        SharedFrameProbe.Target got=new SharedFrameProbe.Target(W,H,GL30C.GL_DEPTH_COMPONENT32F),
                want=new SharedFrameProbe.Target(W,H,GL30C.GL_DEPTH_COMPONENT32F);
        Random random=new Random(20261224);
        int[] worst=new int[4];
        worst[2]=Integer.MAX_VALUE;
        String problem=null;
        int noticed=0, fading=0, seen=0;
        int[] before=null;
        for(int i=0;i<FRAMES&&problem==null;i++){
            // A new light texture and other fog every frame: anything left over from the frame before shows up.
            byte[] map=new byte[TerrainFeed.Light.BYTES];
            random.nextBytes(map);
            for(int t=3;t<map.length;t+=4)map[t]=(byte)255;
            fill(light,16,16,map);
            float[] fog=FOGS[i%FOGS.length];
            for(Reference r:new Reference[]{opaque,cut})r.frame(i,fog);
            int frame=i;
            run.fades=serial->publish(run.feed,frame,serial);
            want.clear(1);
            for(int s=0;s<SECTIONS.length;s++)
                for(Reference r:new Reference[]{opaque,cut})r.draw(want,atlas,light,SECTIONS[s],fade(i,s));
            TerrainFeed.Light read=new TerrainFeed.Light(GlRead.lightmap(light),
                    GlRead.floats(opaque.fogBuffer(),0,TerrainFeed.Light.FOG,"the fog block"));
            got.clear(1);
            if(run.ask(i,W,H,SharedFrameProbe.WAIT,read)!=FrameDemand.Result.DONE||!run.share.compose(got.color,got.depth,W,H,false)){
                problem="frame "+i+" not drawn";
                break;
            }
            int[] now=got.colors();
            problem=compare(now,got.depths(),want.colors(),want.depths(),worst);
            if(problem!=null)problem="frame "+i+", fog "+java.util.Arrays.toString(fog)+": "+problem;
            // The comparison has to be able to fail: the frame before had other light, fog and camera.
            if(before!=null&&compare(before,got.depths(),want.colors(),want.depths(),new int[4])!=null)noticed++;
            before=now;
            // Neither can the fades be ignored: without them the game's shader gives another picture. Counted where that has to
            // be so: the section in the middle is at most half visible, and not all of it is behind full fog (the last FOGS).
            if(fade(i,0)<=0.5f&&i%FOGS.length!=FOGS.length-1){
                fading++;
                want.clear(1);
                for(long key:SECTIONS)for(Reference r:new Reference[]{opaque,cut})r.draw(want,atlas,light,key,1);
                if(compare(now,got.depths(),want.colors(),want.depths(),new int[4])!=null)seen++;
            }
        }
        String kind=multiDraw?"one draw per region: ":"one draw per section: ";
        check(problem!=null||seen==fading&&fading>FRAMES/3,kind+seen+" of "+fading+" frames with fading sections differ from the same frame without fade");
        check(problem!=null||run.feed.fadesStale.intValue()-fadesBefore==FRAMES/8,kind+"fades of the frame before were refused in "+FRAMES/8+" frames");
        check(problem==null,kind+(problem!=null?problem:FRAMES+" frames, each with its own light texture, fog, section fades and camera, match the game's terrain shader"
                +" (largest difference "+worst[0]+" of 255, "+worst[3]+" pixels differ at all, at most "+worst[1]+" edge pixels, at least "+worst[2]+" covered)"));
        check(noticed==FRAMES-1,"the picture of the frame before is told apart every time ("+noticed+" of "+(FRAMES-1)+")");
        reading(light);
        run.stop();
        got.delete();
        want.delete();
        opaque.delete();
        cut.delete();
        GL11C.glDeleteTextures(atlas);
        GL11C.glDeleteTextures(light);
        check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"light: no OpenGL error left behind");
    }

    private static String compare(int[] got,float[] gotDepth,int[] want,float[] wantDepth,int[] worst){return compare(got,gotDepth,want,wantDepth,worst,1,0);}
    /**
     * Null = equal up to `limit` of 255, except for `strays` pixels. worst: largest colour difference, most edge pixels, fewest
     * covered pixels, pixels that differ and, if there is room, most strays.
     */
    static String compare(int[] got,float[] gotDepth,int[] want,float[] wantDepth,int[] worst,int limit,int strays){
        int covered=0, edge=0, stray=0;
        for(int i=0;i<got.length;i++){
            boolean in=wantDepth[i]<1;
            if(in!=gotDepth[i]<1){edge++;continue;}
            if(!in)continue;
            covered++;
            int off=0;
            for(int shift=0;shift<24;shift+=8)off=Math.max(off,Math.abs((got[i]>>shift&255)-(want[i]>>shift&255)));
            if(off>0)worst[3]++;
            worst[0]=Math.max(worst[0],off);
            if(off>limit&&++stray>strays)return "pixel "+i%W+","+i/W+" is 0x"+Integer.toHexString(got[i])+", the game's shader gives 0x"+Integer.toHexString(want[i]);
        }
        worst[1]=Math.max(worst[1],edge);
        worst[2]=Math.min(worst[2],covered);
        if(worst.length>4)worst[4]=Math.max(worst[4],stray);
        if(covered<2000)return "only "+covered+" pixels of terrain";
        // Where colours may differ freely, so may the alpha that the cutoff goes by.
        return edge>covered/(strays<Integer.MAX_VALUE?200:20)?edge+" pixels covered differently ("+covered+" equal)":null;
    }

    /** GlRead with unusual state around it, and with things it must refuse. */
    private static void reading(int light){
        byte[] plain=GlRead.lightmap(light);
        int pack=GL15C.glGenBuffers();
        GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,pack);
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER,pack);
        int[] names={GL11C.GL_PACK_ALIGNMENT,GL11C.GL_PACK_ROW_LENGTH,GL11C.GL_PACK_SKIP_ROWS,GL11C.GL_PACK_SKIP_PIXELS,GL11C.GL_PACK_SWAP_BYTES}, values={1,37,2,3,1};
        for(int i=0;i<names.length;i++)GL11C.glPixelStorei(names[i],values[i]);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,0);
        byte[] odd=GlRead.lightmap(light);
        boolean kept=GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING)==pack&&GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D)==0;
        for(int i=0;i<names.length;i++){
            kept&=GL11C.glGetInteger(names[i])==values[i];
            GL11C.glPixelStorei(names[i],i==0?4:0);
        }
        String refused=null;
        try{GlRead.floats(pack,0,8,"an empty buffer");}catch(IllegalStateException e){refused=e.getMessage();}
        kept&=GL11C.glGetInteger(GL31C.GL_COPY_READ_BUFFER)==pack;
        while(GL11C.glGetError()!=GL11C.GL_NO_ERROR){}   // the refused read
        GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER,0);
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER,0);
        GL15C.glDeleteBuffers(pack);
        check(java.util.Arrays.equals(plain,odd)&&kept,"the light texture reads the same whatever state the game left, and that state is put back");
        int small=texture(4,4,new byte[64]);
        String size=null;
        try{GlRead.lightmap(small);}catch(IllegalStateException e){size=e.getMessage();}
        GL11C.glDeleteTextures(small);
        check("an empty buffer is not readable".equals(refused)&&size!=null&&size.contains("4x4"),"unreadable fog and a wrong light texture are refused: "+refused+"; "+size);
    }

    // ---------------------------------------------------------------- data

    /** 28 bytes a vertex as the game's: position, colour, uv, light. Light levels include values between two levels. */
    private static ByteBuffer mesh(float[][][] quads,boolean alpha){
        int[][] light={{0,240},{240,0},{100,37},{13,200},{240,240},{0,0},{8,120},{176,88}};
        ByteBuffer v=ByteBuffer.allocateDirect(quads.length*4*28).order(ByteOrder.nativeOrder());
        int n=0;
        for(float[][] quad:quads)for(int c=0;c<4;c++,n++){
            v.putFloat(quad[c][0]).putFloat(quad[c][1]).putFloat(quad[c][2]);
            v.put((byte)(255-23*(n%5))).put((byte)(255-31*(n%3))).put((byte)(255-17*(n%7))).put((byte)(!alpha||c==1||c==2?255:0));
            v.putFloat(0.5f).putFloat(0.5f).putShort((short)light[n%8][0]).putShort((short)light[n%8][1]);
        }
        return v.flip();
    }
    static int texture(int w,int h,byte[] pixels){
        int t=GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,t);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D,GL11C.GL_TEXTURE_MIN_FILTER,GL11C.GL_LINEAR);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D,GL11C.GL_TEXTURE_MAG_FILTER,GL11C.GL_LINEAR);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D,GL11C.GL_TEXTURE_WRAP_S,GL12C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D,GL11C.GL_TEXTURE_WRAP_T,GL12C.GL_CLAMP_TO_EDGE);
        fill(t,w,h,pixels);
        return t;
    }
    private static void fill(int t,int w,int h,byte[] pixels){
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,t);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D,0,GL11C.GL_RGBA8,w,h,0,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,
                ByteBuffer.allocateDirect(pixels.length).put(pixels).flip());
    }

    // ---------------------------------------------------------------- the game's shader

    /** One variant of the game's terrain program with its uniform blocks and the mesh it draws. */
    static final class Reference{
        final int program, array, vertices, count;
        /** The atlas and its filtering; sampler 0 = the texture's own settings. */
        int atlasWidth=16, atlasHeight=16, sampler;
        boolean rgss;
        final int[] buffers;
        final ByteBuffer[] blocks;
        /** Uniform name to {block, byte offset}. */
        final Map<String,int[]> members=new TreeMap<>();

        Reference(String defines,ByteBuffer mesh){
            program=link(defines);
            count=mesh.remaining()/28/4*6;
            int n=GL20C.glGetProgrami(program,GL31C.GL_ACTIVE_UNIFORM_BLOCKS);
            buffers=new int[n];
            blocks=new ByteBuffer[n];
            for(int b=0;b<n;b++){
                blocks[b]=ByteBuffer.allocateDirect(GL31C.glGetActiveUniformBlocki(program,b,GL31C.GL_UNIFORM_BLOCK_DATA_SIZE)).order(ByteOrder.nativeOrder());
                buffers[b]=GL15C.glGenBuffers();
                GL31C.glUniformBlockBinding(program,b,b);
            }
            int uniforms=GL20C.glGetProgrami(program,GL20C.GL_ACTIVE_UNIFORMS);
            for(int u=0;u<uniforms;u++){
                int block=GL31C.glGetActiveUniformsi(program,u,GL31C.GL_UNIFORM_BLOCK_INDEX);
                if(block>=0)members.put(GL31C.glGetActiveUniformName(program,u),new int[]{block,GL31C.glGetActiveUniformsi(program,u,GL31C.GL_UNIFORM_OFFSET)});
            }
            GL20C.glUseProgram(program);
            GL20C.glUniform1i(sampler("Sampler0"),UNIT_ATLAS);
            GL20C.glUniform1i(sampler("Sampler2"),UNIT_LIGHT);
            GL20C.glUseProgram(0);

            array=GL30C.glGenVertexArrays();
            vertices=GL15C.glGenBuffers();
            GL30C.glBindVertexArray(array);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,vertices);
            GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER,mesh.duplicate(),GL15C.GL_STATIC_DRAW);
            int position=attribute("Position"), color=attribute("Color"), uv=attribute("UV0"), light=attribute("UV2");
            GL20C.glVertexAttribPointer(position,3,GL11C.GL_FLOAT,false,28,0);
            GL20C.glVertexAttribPointer(color,4,GL11C.GL_UNSIGNED_BYTE,true,28,12);
            GL20C.glVertexAttribPointer(uv,2,GL11C.GL_FLOAT,false,28,16);
            GL30C.glVertexAttribIPointer(light,2,GL11C.GL_SHORT,28,24);
            for(int a:new int[]{position,color,uv,light})GL20C.glEnableVertexAttribArray(a);
            int indices=GL15C.glGenBuffers();
            GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER,indices);
            int[] order=new int[count];
            for(int i=0;i<count;i++)order[i]=i/6*4+new int[]{0,1,2,2,3,0}[i%6];
            GL15C.glBufferData(GL15C.GL_ELEMENT_ARRAY_BUFFER,order,GL15C.GL_STATIC_DRAW);
            GL30C.glBindVertexArray(0);
            GL15C.glDeleteBuffers(indices);   // the vertex array keeps it alive
        }
        private int sampler(String name){return found(GL20C.glGetUniformLocation(program,name),name);}
        private int attribute(String name){return found(GL20C.glGetAttribLocation(program,name),name);}
        private static int found(int at,String name){
            if(at<0)throw new AssertionError("the game's terrain shader has no "+name);
            return at;
        }
        private int[] member(String name){
            int[] m=members.get(name);
            if(m==null)throw new AssertionError("the game's terrain shader has no "+name+", only "+members.keySet());
            return m;
        }
        int offset(String name){return member(name)[1];}
        int buffer(String member){return buffers[member(member)[0]];}
        int fogBuffer(){return buffer("FogColor");}
        private void put(String name,float... values){
            int[] m=member(name);
            for(int i=0;i<values.length;i++)blocks[m[0]].putFloat(m[1]+4*i,values[i]);
        }
        private void put(String name,int... values){
            int[] m=member(name);
            for(int i=0;i<values.length;i++)blocks[m[0]].putInt(m[1]+4*i,values[i]);
        }

        /** What the game would put into its uniform blocks for camera i; everything not named here stays 0. */
        void frame(int i,float[] fog){
            put("ProjMat",SharedFrameProbe.projection(W,H).get(new float[16]));
            put("ModelViewMat",SharedFrameProbe.view(i).get(new float[16]));
            put("TextureSize",atlasWidth,atlasHeight);
            put("UseRgss",rgss?1:0);
            // Whole blocks, so the offset inside the camera's block is 0.
            put("CameraBlockPos",(int)SharedFrameProbe.CX,(int)SharedFrameProbe.CY,(int)SharedFrameProbe.CZ);
            put("FogColor",fog[0],fog[1],fog[2],fog[3]);
            put("FogEnvironmentalStart",fog[4]);
            put("FogEnvironmentalEnd",fog[5]);
            put("FogRenderDistanceStart",fog[6]);
            put("FogRenderDistanceEnd",fog[7]);
        }
        void draw(SharedFrameProbe.Target t,int atlas,int light,long section,float visibility){
            put("ChunkPosition",16*TerrainPlan.keyX(section),16*TerrainPlan.keyY(section),16*TerrainPlan.keyZ(section));
            put("ChunkVisibility",visibility);
            for(int b=0;b<buffers.length;b++){
                GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER,buffers[b]);
                GL15C.glBufferData(GL31C.GL_UNIFORM_BUFFER,blocks[b],GL15C.GL_STREAM_DRAW);
            }
            GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER,0);
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER,t.framebuffer);
            GL11C.glViewport(0,0,t.w,t.h);
            GL11C.glEnable(GL11C.GL_DEPTH_TEST);
            GL11C.glDepthFunc(GL11C.GL_LEQUAL);
            GL11C.glEnable(GL11C.GL_CULL_FACE);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0+UNIT_LIGHT);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,light);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0+UNIT_ATLAS);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,atlas);
            GL33C.glBindSampler(UNIT_ATLAS,sampler);
            GL20C.glUseProgram(program);
            for(int b=0;b<buffers.length;b++)GL30C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER,b,buffers[b]);
            GL30C.glBindVertexArray(array);
            GL11C.glDrawElements(GL11C.GL_TRIANGLES,count,GL11C.GL_UNSIGNED_INT,0);
            GL30C.glBindVertexArray(0);
            GL20C.glUseProgram(0);
            GL33C.glBindSampler(UNIT_ATLAS,0);
            GL11C.glDisable(GL11C.GL_CULL_FACE);
            GL11C.glDisable(GL11C.GL_DEPTH_TEST);
        }
        void delete(){
            GL20C.glDeleteProgram(program);
            GL30C.glDeleteVertexArrays(array);
            GL15C.glDeleteBuffers(vertices);
            GL15C.glDeleteBuffers(buffers);
        }
    }

    private static final Pattern IMPORT=Pattern.compile("\\s*#moj_import\\s*<(?:minecraft:)?([a-z0-9_/]+\\.glsl)>\\s*");

    private static String text(String path){
        try(InputStream in=SharedLightProbe.class.getClassLoader().getResourceAsStream(SHADERS+path)){
            if(in==null)throw new AssertionError("the game's jar has no "+path);
            return new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }catch(IOException e){
            throw new AssertionError(path+": "+e);
        }
    }
    /** The file with its imports in place, as the game assembles it: one #version line, at the top. */
    private static String body(String path){
        StringBuilder out=new StringBuilder();
        for(String line:text(path).split("\\R")){
            if(line.startsWith("#version"))continue;
            Matcher m=IMPORT.matcher(line);
            out.append(m.matches()?body("include/"+m.group(1)):line).append('\n');
        }
        return out.toString();
    }
    private static int link(String defines){
        int v=compile(GL20C.GL_VERTEX_SHADER,defines+body("core/terrain.vsh")), f=compile(GL20C.GL_FRAGMENT_SHADER,defines+body("core/terrain.fsh"));
        int p=GL20C.glCreateProgram();
        GL20C.glAttachShader(p,v);
        GL20C.glAttachShader(p,f);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(v);
        GL20C.glDeleteShader(f);
        if(GL20C.glGetProgrami(p,GL20C.GL_LINK_STATUS)==0)throw new AssertionError("the game's terrain program: "+GL20C.glGetProgramInfoLog(p));
        return p;
    }
    private static int compile(int type,String source){
        int s=GL20C.glCreateShader(type);
        GL20C.glShaderSource(s,"#version 330 core\n"+source);
        GL20C.glCompileShader(s);
        if(GL20C.glGetShaderi(s,GL20C.GL_COMPILE_STATUS)==0)throw new AssertionError("the game's terrain shader: "+GL20C.glGetShaderInfoLog(s));
        return s;
    }
}
