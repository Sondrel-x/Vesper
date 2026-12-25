package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Random;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL46C;

/**
 * SharedProbe's fourth part: texture filtering and animated textures of terrain inside the frame, compared pixel by pixel
 * with the game's own terrain shader (SharedLightProbe.Reference). With the mapped game jar on the classpath the reference
 * also samples through the game's own sampler class, so neither the shader nor the sampler is a copy of ours.
 *
 * The atlas is noise that is unrelated from one mip level to the next, so a wrong level, place or weight cannot look
 * right. It is seen from close up to about twenty texels a pixel, straight and at a flat angle, with every filter setting.
 * Without anisotropy the pictures have to be equal (up to rounding, and STRAYS). With it they cannot be: neither API says which samples a driver takes, and
 * OpenGL and Vulkan differ there on the same GPU, with the same shader and sampler. That difference is measured and limited.
 *
 * Animated parts get new texels in OpenGL and reach Vulkan as in the game: read back (GlRead.parts) and sent alone.
 *
 * The picture is composed as when it replaces the game's terrain: with its own depth, and only if it is whole.
 */
final class SharedFilterProbe{
    private SharedFilterProbe(){}
    private static final int W=256, H=144, FRAMES=240, AW=256, AH=128, LEVELS=5;
    /**
     * Single pixels per frame (of more than 12000) that may be off. The game's plain filter jumps in the middle of a texel
     * that is smaller than a pixel: there the last bit of the coordinate decides, and that is not the same in both APIs.
     */
    private static final int STRAYS=12;
    private static final TerrainFeed.Filter[] FILTERS={TerrainFeed.Filter.PLAIN,new TerrainFeed.Filter(true,1),new TerrainFeed.Filter(false,2),
            new TerrainFeed.Filter(false,4),new TerrainFeed.Filter(false,8),new TerrainFeed.Filter(false,16)};
    /** x, y, width, height on level 0; the last one does not start or end on a texel of the smaller levels. */
    private static final List<int[]> SPRITES=List.of(new int[]{16,16,16,16},new int[]{96,32,64,32},new int[]{176,64,80,64},new int[]{3,101,21,9});

    private static void check(boolean ok,String what){SharedProbe.check(ok,what);}

    static void run(boolean validation){
        if(!SharedLightProbe.shaderPresent()){
            System.out.println("SKIP texture filtering against the game's terrain shader: the game's jar is not on the classpath");
            return;
        }
        ByteBuffer solid=mesh(SOLID), cutout=mesh(CUTOUT);
        var opaque=new SharedLightProbe.Reference("",solid);
        var cut=new SharedLightProbe.Reference("#define ALPHA_CUTOUT 0.5\n",cutout);
        SharedLightProbe.Reference[] both={opaque,cut};
        for(var r:both){
            r.atlasWidth=AW;
            r.atlasHeight=AH;
            check(r.offset("UseRgss")==GlRead.USE_RGSS,"the game's globals block has UseRgss where GlRead looks for it");
        }
        int[] samplers=new int[FILTERS.length];
        String[] whose=new String[1];
        for(int i=0;i<samplers.length;i++)samplers[i]=sampler(FILTERS[i].anisotropy(),whose);
        System.out.println("Sampler: "+whose[0]+", min filter 0x"+Integer.toHexString(GL33C.glGetSamplerParameteri(samplers[0],GL11C.GL_TEXTURE_MIN_FILTER))
                +", mag filter 0x"+Integer.toHexString(GL33C.glGetSamplerParameteri(samplers[0],GL11C.GL_TEXTURE_MAG_FILTER)));

        Random random=new Random(20261225);
        int[] widths=new int[LEVELS], heights=new int[LEVELS];
        for(int l=0;l<LEVELS;l++){widths[l]=AW>>l;heights[l]=AH>>l;}
        int atlas=GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,atlas);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D,GL12C.GL_TEXTURE_MAX_LEVEL,LEVELS-1);
        ByteBuffer whole=ByteBuffer.allocateDirect((int)TerrainFeed.texels(TerrainFeed.animationRects(List.of(new int[]{0,0,AW,AH}),widths,heights))*4);
        for(int l=0;l<LEVELS;l++){
            ByteBuffer level=noise(random,widths[l]*heights[l]);
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D,l,GL11C.GL_RGBA8,widths[l],heights[l],0,GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,level.duplicate());
            whole.put(level);
        }
        whole.flip();
        byte[] white=new byte[TerrainFeed.Light.BYTES];
        Arrays.fill(white,(byte)255);
        float none=Float.MAX_VALUE;
        float[] fog={0,0,0,0,none,none,none,none};
        TerrainFeed.Light light=new TerrainFeed.Light(white,fog);
        int lightmap=SharedLightProbe.texture(16,16,white);
        int[] rects=TerrainFeed.animationRects(SPRITES,widths,heights);
        long[] version=new long[1];

        var run=new SharedFrameProbe.Run(validation,0,d->d,feed->{
            feed.layout(SharedFrameProbe.LAYOUT);
            if(!feed.upload(SharedFrameProbe.KEY,TerrainFeed.SOLID,28,0,4*SOLID.length,6*SOLID.length,solid.duplicate(),null)
                    ||!feed.upload(SharedFrameProbe.KEY,TerrainFeed.CUTOUT,28,0,4*CUTOUT.length,6*CUTOUT.length,cutout.duplicate(),null))
                throw new AssertionError("filter probe mesh refused");
            version[0]=feed.atlas(widths,heights,whole);
        });
        run.fades=serial->run.feed.complete(serial);
        var got=new SharedFrameProbe.Target(W,H,GL30C.GL_DEPTH_COMPONENT32F);
        var want=new SharedFrameProbe.Target(W,H,GL30C.GL_DEPTH_COMPONENT32F);
        int[][] worst=new int[FILTERS.length][];
        for(int f=0;f<FILTERS.length;f++)worst[f]=new int[]{0,0,Integer.MAX_VALUE,0,0};
        String problem=null;
        int moved=0, movedSeen=0, filtered=0, filterSeen=0;
        double depthOff=0;
        // Summed mean differences to the game's picture: ours, and the plain filter's.
        double[] off=new double[FILTERS.length], without=new double[FILTERS.length];
        int[] before=null;
        for(int i=0;i<FRAMES&&problem==null;i++){
            // Two frames in a row differ in the animated parts only; then the filter changes, then the camera.
            int f=i/2%FILTERS.length, camera=i/(2*FILTERS.length);
            boolean animate=i%2==1||i%8==0;
            if(animate){
                ByteBuffer drawn=animate(random,atlas,rects);
                ByteBuffer read=GlRead.parts(atlas,rects);
                if(!read.equals(drawn)){problem="frame "+i+": the animated parts read back differently";break;}
                run.feed.animation(version[0],rects,read);
            }
            for(var r:both){
                r.rgss=FILTERS[f].supersample();
                r.sampler=samplers[f];
                r.frame(camera,fog);
            }
            draw(both,want.clear(1),atlas,lightmap);
            if(Float.floatToRawIntBits(GlRead.floats(opaque.buffer("UseRgss"),GlRead.USE_RGSS,1,"the globals block")[0])!=(FILTERS[f].supersample()?1:0)){
                problem="UseRgss read back wrong";
                break;
            }
            run.filter=FILTERS[f];
            got.clear(1);
            if(run.ask(camera,W,H,SharedFrameProbe.WAIT,light)!=FrameDemand.Result.DONE||!run.demand.whole()
                    ||!run.share.compose(got.color,got.depth,W,H,true)){problem="frame "+i+" not drawn whole";break;}
            int[] now=got.colors(), right=want.colors();
            float[] depth=got.depths(), rightDepth=want.depths();
            boolean exact=FILTERS[f].anisotropy()==1;
            problem=SharedLightProbe.compare(now,depth,right,rightDepth,worst[f],2,exact?STRAYS:Integer.MAX_VALUE);
            if(problem!=null)problem="frame "+i+", "+FILTERS[f]+": "+problem;
            off[f]+=mean(now,depth,right,rightDepth);
            if(exact)for(int p=0;p<depth.length;p++)if(depth[p]<1&&rightDepth[p]<1)depthOff=Math.max(depthOff,Math.abs(depth[p]-rightDepth[p]));
            // The comparison has to be able to fail for each of the two things.
            if(i%2==1&&exact){
                moved++;
                if(SharedLightProbe.compare(before,depth,right,rightDepth,new int[5],2,STRAYS)!=null)movedSeen++;
            }
            if(f!=0){
                filtered++;
                for(var r:both){r.rgss=false;r.sampler=samplers[0];r.frame(camera,fog);}
                draw(both,want.clear(1),atlas,lightmap);
                int[] plain=want.colors();
                if(SharedLightProbe.compare(now,depth,plain,want.depths(),new int[5],2,STRAYS)!=null)filterSeen++;
                without[f]+=mean(plain,want.depths(),right,rightDepth);
            }
            before=now;
        }
        check(problem==null,problem!=null?"filtering: "+problem:FRAMES+" frames of a detailed atlas with changing animated parts drawn; without anisotropy they match the game's terrain shader");
        for(int f=0;f<FILTERS.length;f++){
            int n=FRAMES/FILTERS.length;
            System.out.println("     "+FILTERS[f]+": largest difference "+worst[f][0]+" of 255, mean "+two(off[f]/n)+(f==0?"":" (plain filter instead: "+two(without[f]/n)+")")
                    +", "+worst[f][3]+" pixels differ at all; in one frame at most "+worst[f][4]+" by more than 2 and "+worst[f][1]+" covered differently, at least "+worst[f][2]+" covered");
            // How samples are spread along the long side is left to the driver, by OpenGL and by Vulkan. Noise shows that at its worst.
            if(FILTERS[f].anisotropy()>1)check(off[f]<without[f]/2,FILTERS[f]+": nearer to the game's picture than half of what leaving it out would cost");
        }
        check(movedSeen==moved,"the animated parts of the frame before are told apart every time ("+movedSeen+" of "+moved+")");
        check(filterSeen==filtered,"the plain filter is told apart from every other setting ("+filterSeen+" of "+filtered+")");
        check(depthOff<1e-6,"the depth is the game's own when the picture replaces its terrain (largest difference "+depthOff+")");
        whole(run,light);
        run.stop();
        got.delete();
        want.delete();
        opaque.delete();
        cut.delete();
        GL11C.glDeleteTextures(atlas);
        GL11C.glDeleteTextures(lightmap);
        for(int s:samplers)GL33C.glDeleteSamplers(s);
        check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"filtering: no OpenGL error left behind");
    }

    private static String two(double v){return String.format(java.util.Locale.ROOT,"%.2f",v);}
    /** Mean over the pixels both cover of the largest channel difference. */
    private static double mean(int[] a,float[] aDepth,int[] b,float[] bDepth){
        long sum=0;
        int n=0;
        for(int i=0;i<a.length;i++)if(aDepth[i]<1&&bDepth[i]<1){
            int d=0;
            for(int s=0;s<24;s+=8)d=Math.max(d,Math.abs((a[i]>>s&255)-(b[i]>>s&255)));
            sum+=d;
            n++;
        }
        return n==0?0:(double)sum/n;
    }

    /** Only a picture that lacks nothing may stand in for the game's terrain. */
    private static void whole(SharedFrameProbe.Run run,TerrainFeed.Light light){
        long[] all=run.sections;
        check(asked(run,light)&&run.demand.whole(),"a complete list with every mesh is whole");
        run.fades=serial->{};
        check(asked(run,light)&&!run.demand.whole(),"not whole if the producer did not vouch for its lists");
        run.fades=serial->run.feed.complete(serial-1);
        check(asked(run,light)&&!run.demand.whole(),"not whole if it vouched for another frame");
        run.fades=serial->run.feed.complete(serial);
        run.sections=new long[]{all[0],TerrainPlan.sectionKey(1,0,-1)};
        check(asked(run,light)&&!run.demand.whole(),"not whole while a visible section has no mesh");
        run.sections=all;
        check(asked(run,light)&&run.demand.whole(),"and whole again");
        run.feed.drop(all[0],TerrainFeed.CUTOUT);
        check(asked(run,light)&&!run.demand.whole(),"not whole once a cutout mesh is gone");
        run.sections=new long[0];
        check(asked(run,light)&&run.demand.whole(),"nothing to draw is whole too");
    }
    private static boolean asked(SharedFrameProbe.Run run,TerrainFeed.Light light){
        return run.ask(0,W,H,SharedFrameProbe.WAIT,light)==FrameDemand.Result.DONE;
    }

    private static void draw(SharedLightProbe.Reference[] both,SharedFrameProbe.Target t,int atlas,int light){
        for(var r:both)r.draw(t,atlas,light,SharedFrameProbe.KEY,1);
    }

    // ---------------------------------------------------------------- data

    /** x, y, z and u, v per corner. */
    private static float[][] wall(float x0,float y0,float x1,float y1,float z,float u0,float v0,float u1,float v1){
        return new float[][]{{x0,y0,z,u0,v1},{x1,y0,z,u1,v1},{x1,y1,z,u1,v0},{x0,y1,z,u0,v0}};
    }
    private static final float[][][] SOLID={
        {{1,1,15,0,0},{15,1,15,1,0},{15,1,1,1,1},{1,1,1,0,1}},              // floor at a flat angle, whole atlas
        {{1,14,1,0.1f,0.9f},{15,14,1,0.1f,0.1f},{15,14,15,0.9f,0.1f},{1,14,15,0.9f,0.9f}}, // ceiling, atlas turned by 90 degrees
        wall(1,2,5,6,1,0,0,1,1),                                              // far, whole atlas
        wall(5,2,7,4,1,0,0,1,1),                                              // farther than its smallest level is made for
        wall(7,2,11,6,1,0.0625f,0.125f,0.125f,0.25f),                         // one animated sprite, larger than life
        wall(11,2,15,6,1,0.375f,0.25f,0.625f,0.5f),                           // another at about its size
        wall(1,7,6,12,2,0.013f,0.777f,0.019f,0.801f),                         // two texels, edges in view
        {{7,7,3,0.6f,1},{14,7,3,1,1},{14,12,1,1,0.4f},{7,12,1,0.6f,0.4f}}};   // leaning
    /** The noise has every alpha, so the cutoff falls between texels, levels and samples. */
    private static final float[][][] CUTOUT={wall(4,3,8,7,10,0.3f,0.3f,0.36f,0.42f),wall(9,3,13,7,8,0.1f,0.1f,0.8f,0.8f)};

    private static ByteBuffer mesh(float[][][] quads){
        ByteBuffer v=ByteBuffer.allocateDirect(quads.length*4*28).order(ByteOrder.nativeOrder());
        for(float[][] quad:quads)for(float[] c:quad){
            v.putFloat(c[0]).putFloat(c[1]).putFloat(c[2]).putInt(-1).putFloat(c[3]).putFloat(c[4]);
            v.putShort((short)240).putShort((short)240);
        }
        return v.flip();
    }
    private static ByteBuffer noise(Random random,int texels){
        byte[] b=new byte[4*texels];
        random.nextBytes(b);
        return ByteBuffer.allocateDirect(b.length).put(b).flip();
    }
    /** New noise into these parts of the texture; returns it in the order of rects. */
    private static ByteBuffer animate(Random random,int texture,int[] rects){
        ByteBuffer all=noise(random,(int)TerrainFeed.texels(rects));
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,texture);
        int at=0;
        for(int i=0;i<rects.length;i+=TerrainFeed.Animation.INTS){
            int bytes=4*rects[i+3]*rects[i+4];
            GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D,rects[i],rects[i+1],rects[i+2],rects[i+3],rects[i+4],GL11C.GL_RGBA,GL11C.GL_UNSIGNED_BYTE,all.slice(at,bytes));
            at+=bytes;
        }
        return all;
    }

    /** What the game samples its terrain with: made by its own class if that is there, else with the same values by hand. */
    private static int sampler(int anisotropy,String[] whose){
        try{
            Class<?> type=Class.forName("net.minecraft.class_12134"), address=Class.forName("com.mojang.blaze3d.textures.AddressMode"),
                    filter=Class.forName("com.mojang.blaze3d.textures.FilterMode");
            Object clamp=constant(address,"CLAMP_TO_EDGE"), linear=constant(filter,"LINEAR");
            var make=type.getDeclaredConstructor(address,address,filter,filter,int.class,OptionalDouble.class);
            make.setAccessible(true);
            var id=type.getDeclaredMethod("method_75285");
            id.setAccessible(true);
            int s=(int)id.invoke(make.newInstance(clamp,clamp,linear,linear,anisotropy,OptionalDouble.empty()));
            whose[0]="the game's own class";
            return s;
        }catch(ReflectiveOperationException|LinkageError|RuntimeException e){
            Throwable why=e instanceof java.lang.reflect.InvocationTargetException t&&t.getCause()!=null?t.getCause():e;
            whose[0]="made by hand, linear with linear mip levels ("+why+")";
            int s=GL33C.glGenSamplers();
            GL33C.glSamplerParameteri(s,GL11C.GL_TEXTURE_MIN_FILTER,GL11C.GL_LINEAR_MIPMAP_LINEAR);
            GL33C.glSamplerParameteri(s,GL11C.GL_TEXTURE_MAG_FILTER,GL11C.GL_LINEAR);
            GL33C.glSamplerParameteri(s,GL11C.GL_TEXTURE_WRAP_S,GL12C.GL_CLAMP_TO_EDGE);
            GL33C.glSamplerParameteri(s,GL11C.GL_TEXTURE_WRAP_T,GL12C.GL_CLAMP_TO_EDGE);
            if(anisotropy>1)GL33C.glSamplerParameterf(s,GL46C.GL_TEXTURE_MAX_ANISOTROPY,anisotropy);
            return s;
        }
    }
    private static Object constant(Class<?> type,String name) throws ReflectiveOperationException{
        for(Object o:type.getEnumConstants())if(((Enum<?>)o).name().equals(name))return o;
        throw new NoSuchFieldException(type.getName()+"."+name);
    }
}
