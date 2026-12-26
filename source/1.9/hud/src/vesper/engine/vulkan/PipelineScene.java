package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Random;
import net.minecraft.class_1011;
import net.minecraft.class_12137;
import vesper.engine.vulkan.GpuScene.Kit;
import vesper.engine.vulkan.GpuScene.Shot;
import vesper.engine.vulkan.ShaderCode.Uniforms;

/**
 * Draws with one of the game's own pipelines, with every uniform block, texture and vertex attribute filled with values that
 * can be told apart: tilted surfaces near and far, seen from both sides, half in fog. Three times with other values. Used
 * by GpuDeviceProbe on the game's OpenGL device and on VulkanGpu; the game's shaders need their imports, so this cannot
 * run in the vkgpu self-test, which is before the resource packs are there.
 */
final class PipelineScene{
    private PipelineScene(){}

    static final int VARIANTS=3, W=160, H=120;
    private static final VertexFormat.class_5595 SHORTS=VertexFormat.class_5595.field_27372;
    /** Drawn first with the same corners where a pipeline wants equal depth, or lies on a surface. */
    private static final String BEHIND="minecraft:pipeline/entity_cutout_no_cull_z_offset";

    /** The colours each variant leaves in the target, and the depth if the pipeline writes any. */
    static Map<String,Shot> run(GpuDevice device,RenderPipeline p,List<RenderPipeline> all){return run(device,p,all,null);}
    /** `swapped`: this uniform block gets the values of the next variant (which ones does the shader really read?). */
    static Map<String,Shot> run(GpuDevice device,RenderPipeline p,List<RenderPipeline> all,String swapped){
        Map<String,Shot> out=new LinkedHashMap<>();
        for(int v=0;v<VARIANTS;v++)try(Kit k=new Kit(device,p.getLocation().method_12832()+" "+v,out)){
            draw(k,p,all.stream().filter(q->q.getLocation().toString().equals(BEHIND)).findFirst().orElseThrow(),v,swapped);
        }
        return out;
    }
    /** The pictures that must show something: colours, or depth if the pipeline writes no colours. */
    static List<Shot> telling(RenderPipeline p,Map<String,Shot> shots){
        String kind=p.isWriteColor()||p.isWriteAlpha()?"colour":"depth";
        return shots.entrySet().stream().filter(e->e.getKey().endsWith(kind)).map(Map.Entry::getValue).toList();
    }
    /** How many pixels the pipeline changed in one of them. */
    static int drawn(RenderPipeline p,Shot s){return GpuScene.pixels(s.bytes(),before(p.isWriteColor()||p.isWriteAlpha()),0);}
    /** The colours or the depth (1, shown as white) before anything is drawn. */
    private static byte[] before(boolean colour){
        byte[] b=new byte[W*H*4];
        if(colour)background().get(b);else java.util.Arrays.fill(b,(byte)255);
        return b;
    }

    /** Pixels in which two pictures differ by more than the tolerance. */
    static int pixels(Shot a,Shot b){return GpuScene.pixels(a.bytes(),b.bytes(),GpuScene.TOLERANCE);}
    /** Draws thin lines, whose pixels Vulkan leaves to the driver (GpuScene.Rule.LINES). The game's `lines` are not: those are triangles. */
    static boolean thinLines(RenderPipeline p){
        return p.getPolygonMode()!=PolygonMode.FILL||p.getVertexFormatMode()==VertexFormat.class_5596.field_29344||p.getVertexFormatMode()==VertexFormat.class_5596.field_29345;
    }
    /** pixels = the most in one picture that differ by more than the tolerance; cut = pixels of all pictures left out by GpuScene.cutEdges. */
    record Result(List<GpuScene.Difference> differences,int pixels,int cut){
        boolean same(){return differences.stream().allMatch(GpuScene.Difference::same);}
        int largest(){return differences.stream().mapToInt(GpuScene.Difference::largest).max().orElse(0);}
    }
    /** Two runs of the same pipeline. Thin lines are compared by their rule, without the edges only one API makes at the near plane. */
    static Result compare(RenderPipeline p,Map<String,Shot> expected,Map<String,Shot> actual){
        Map<String,Shot> e=new LinkedHashMap<>(expected);
        int cut=0;
        if(thinLines(p))for(String depth:expected.keySet())if(depth.endsWith(": depth")){
            boolean[] at=GpuScene.cutEdges(expected.get(depth),actual.get(depth));
            for(boolean one:at)if(one)cut++;
            for(String name:List.of(depth,depth.replace(": depth",": colour")))e.put(name,GpuScene.without(at,expected.get(name),actual.get(name)));
        }
        int pixels=e.keySet().stream().mapToInt(k->pixels(e.get(k),actual.get(k))).max().orElse(0);
        return new Result(GpuScene.compare(e,actual),pixels,cut);
    }
    /** The same pictures with every line gone from the rows in the middle, which compare() has to notice. */
    static Map<String,Shot> withLinesMissing(Map<String,Shot> shots){
        Map<String,Shot> out=new LinkedHashMap<>(shots);
        out.replaceAll((name,s)->{
            if(!name.endsWith(": colour"))return s;
            byte[] b=s.bytes().clone();
            System.arraycopy(s.before(),4*W*H/3,b,4*W*H/3,4*W*H/3);
            return new Shot(b,s.width(),s.rule(),s.picture(),s.before());
        });
        return out;
    }
    /** So many pixels of a picture may differ: where alpha is at the very limit of a cut, or a position between two texels. */
    static final int SINGLE=4;

    private static ByteBuffer background(){return GpuScene.noise(W*H*4,900);}

    private static void draw(Kit k,RenderPipeline p,RenderPipeline behind,int variant,String swapped){
        GpuTexture target=k.texture("target",TextureFormat.RGBA8,W,H,1), depth=k.texture("depth",TextureFormat.DEPTH32,W,H,1);
        k.encoder.writeToTexture(target,background(),class_1011.class_1012.field_4997,0,0,0,0,W,H);
        k.encoder.clearDepthTexture(depth,1);
        Map<String,GpuBuffer> uniforms=uniforms(k,variant,null);
        if(swapped!=null)uniforms.put(swapped,uniforms(k,(variant+1)%VARIANTS,swapped).get(swapped));
        Map<String,GpuTextureView> textures=textures(k,100*variant);
        class_12137 smooth=k.sampler(AddressMode.CLAMP_TO_EDGE,FilterMode.LINEAR,FilterMode.LINEAR,1,OptionalDouble.empty()),
                plain=k.sampler(AddressMode.REPEAT,variant==1?FilterMode.LINEAR:FilterMode.NEAREST,variant==1?FilterMode.LINEAR:FilterMode.NEAREST,1,OptionalDouble.empty());
        boolean onSurface=p.getDepthTestFunction()==DepthTestFunction.EQUAL_DEPTH_TEST||p.getDepthBiasConstant()!=0;
        k.pass(k.view(target,0,1),OptionalInt.empty(),k.view(depth,0,1),OptionalDouble.empty(),r->{
            for(RenderPipeline q:onSurface?List.of(behind,p):List.of(p)){
                r.setPipeline(q);
                uniforms.forEach(r::setUniform);
                for(String name:q.getSamplers()){
                    GpuTextureView t=textures.get(q.getFragmentShader().method_12832().equals("core/panorama")?"cube":name);
                    if(t==null)throw new IllegalStateException("no texture for "+name);
                    r.bindTexture(name,t,name.equals("Sampler2")||name.equals("Sampler1")&&t.getWidth(0)==16?smooth:plain);
                }
                shape(k,r,q,variant);
            }
        });
        boolean lines=thinLines(p);
        if(lines){k.rule=GpuScene.Rule.LINES;k.before=before(true);}
        k.shot("colour",target,0);
        if(!p.isWriteDepth()||p.getDepthTestFunction()==DepthTestFunction.NO_DEPTH_TEST)return;
        if(lines){k.rule=GpuScene.Rule.LINES;k.before=before(false);}
        k.depth("depth",depth,false);
    }

    // ---------------------------------------------------------------- uniforms and textures

    private static float[] perspective(double fov,double near,double far){
        double f=1/Math.tan(Math.toRadians(fov)/2);
        return new float[]{(float)(f*H/W),0,0,0, 0,(float)f,0,0, 0,0,(float)((far+near)/(near-far)),-1, 0,0,(float)(2*far*near/(near-far)),0};
    }
    /** Turned around the vertical, then the horizontal axis; columns, as every matrix here. */
    private static float[] turned(double yaw,double pitch){
        double a=Math.cos(yaw), b=Math.sin(yaw), c=Math.cos(pitch), d=Math.sin(pitch);
        return new float[]{(float)a,(float)(d*b),(float)(-c*b),0, 0,(float)c,(float)d,0, (float)b,(float)(-d*a),(float)(c*a),0, 0,0,0,1};
    }
    private static GpuBuffer block(Kit k,Uniforms u,Object... values){
        ByteBuffer b=GpuScene.direct((u.bytes()+15)/16*16);
        for(int i=0;i<values.length;i+=2){
            int at=u.members().get(u.index((String)values[i])).offset();
            if(values[i+1] instanceof int[] whole)for(int j=0;j<whole.length;j++)b.putInt(at+4*j,whole[j]);
            else{
                float[] real=(float[])values[i+1];
                for(int j=0;j<real.length;j++)b.putFloat(at+4*j,real[j]);
            }
        }
        return k.keep(k.device.createBuffer(u::name,GpuBuffer.USAGE_UNIFORM,b));
    }
    private static float[] f(double... v){
        float[] o=new float[v.length];
        for(int i=0;i<o.length;i++)o[i]=(float)v[i];
        return o;
    }
    private static double at(int variant,double... values){return values[variant];}

    /** Every block the game's shaders have, or only the one asked for. */
    private static Map<String,GpuBuffer> uniforms(Kit k,int v,String only){
        Map<String,GpuBuffer> m=new HashMap<>();
        double yaw=at(v,0.1,-0.15,0.05), pitch=at(v,0.05,-0.08,0.1);
        double grow=at(v,1,0.7,1.8), slide=at(v,0,0.3,-0.45);
        m.put("DynamicTransforms",block(k,GpuShaders.TRANSFORMS,"ModelViewMat",turned(yaw,pitch),"ColorModulator",f(at(v,1,0.8,0.9),at(v,1,0.9,0.7),at(v,1,0.95,0.6),at(v,1,0.8,0.9)),
                "ModelOffset",f(at(v,0.2,-0.3,0),at(v,0.1,0.2,-0.2),at(v,-0.5,0.4,0.1)),
                "TextureMat",f(grow*0.98,0.17,0,0, -0.17,grow*0.98,0,0, 0,0,1,0, slide,0.1,0,1)));
        m.put("Projection",block(k,GpuShaders.PROJECTION,"ProjMat",perspective(at(v,70,60,80),at(v,1.5,1.2,1.8),at(v,60,40,100))));
        m.put("Globals",block(k,GpuShaders.GLOBALS,"CameraBlockPos",new int[]{100000+v,70,-54321},"CameraOffset",f(at(v,0.3,-0.2,0.6),0.25,at(v,-0.4,0.1,-0.7)),"ScreenSize",f(W,H),
                "GlintAlpha",f(at(v,0.75,0.5,1)),"GameTime",f(at(v,0.1,0.37,0.82)),"MenuBlurRadius",new int[]{5},"UseRgss",new int[]{v==1?1:0}));
        m.put("ChunkSection",block(k,GpuShaders.SECTION,"ModelViewMat",turned(yaw,pitch),"ChunkVisibility",f(at(v,1,0.7,0.35)),"TextureSize",new int[]{SIZE,SIZE},
                "ChunkPosition",new int[]{100000+v,70,-54321+v}));
        m.put("Fog",block(k,GpuShaders.FOG,"FogColor",f(at(v,0.7,0.2,0.9),at(v,0.8,0.1,0.5),at(v,1,0.3,0.2),at(v,1,0.8,1)),
                "FogEnvironmentalStart",f(at(v,4,0,20)),"FogEnvironmentalEnd",f(at(v,14,11,30)),"FogRenderDistanceStart",f(at(v,9,5,3)),"FogRenderDistanceEnd",f(at(v,10,6,9)),
                "FogSkyEnd",f(at(v,9,12,7)),"FogCloudsEnd",f(at(v,30,18,12))));
        m.put("Lighting",block(k,GpuShaders.LIGHTING,"Light0_Direction",f(at(v,0.16,-0.6,0),at(v,0.81,0.77,1),at(v,-0.57,0.2,0)),"Light1_Direction",f(at(v,-0.16,0.6,0.7),at(v,0.81,0.77,-0.1),at(v,0.57,-0.2,0.7))));
        double wide=at(v,1.2,1.7,0.9);
        m.put("SpriteAnimationInfo",block(k,GpuShaders.SPRITE,"ProjectionMatrix",f(1,0,0,0, 0,1,0,0, 0,0,-0.5,0, 0,0,0,1),"SpriteMatrix",f(wide,0,0,0, 0,wide,0,0, 0,0,1,0, at(v,-0.6,-0.9,-0.1),at(v,-0.5,-0.8,-0.3),0,1),
                "UPadding",f(at(v,0,0.05,0.1)),"VPadding",f(at(v,0,0.08,0.02)),"MipMapLevel",new int[]{v}));
        m.put("CloudInfo",block(k,GpuShaders.CLOUDS,"CloudColor",f(1,at(v,1,0.8,0.9),at(v,1,0.7,0.8),at(v,0.8,0.8,1)),"CloudOffset",f(at(v,-2,-1,-3),at(v,2,-3,1.5),at(v,-9,-8,-10)),"CellSize",f(2,at(v,0.8,1,0.5),2)));
        m.put("LightmapInfo",block(k,GpuShaders.LIGHTMAP,"AmbientLightFactor",f(at(v,0,0.1,0)),"SkyFactor",f(at(v,1,0,0.25)),"BlockFactor",f(at(v,1.4,1.5,1.45)),"NightVisionFactor",f(at(v,0,0.6,1)),
                "DarknessScale",f(at(v,0,0.2,0.02)),"DarkenWorldFactor",f(at(v,0,0.5,0.7)),"BrightnessFactor",f(at(v,0.5,0,1)),"SkyLightColor",f(at(v,1,0.5,0.4),at(v,1,0.6,0.4),1),"AmbientColor",f(0.6,0.5,0.7)));
        ByteBuffer faces=GpuScene.direct(3*FACES);
        Random r=new Random(40+v);
        for(int i=0;i<FACES;i++){
            int side=i%6;
            faces.put((byte)(r.nextInt(5)-2)).put((byte)(r.nextInt(3)-1)).put((byte)(side|(r.nextInt(4)==0?16:0)|(r.nextInt(4)==0?32:0)|r.nextInt(4)<<6));
        }
        m.put("CloudFaces",k.keep(k.device.createBuffer(()->"CloudFaces",GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER,faces.flip())));
        if(only!=null)m.keySet().retainAll(List.of(only));
        return m;
    }

    private static final int SIZE=64, FACES=60;

    /** Noise in soft patches: every mip level another picture, alpha 0, under a tenth, between and full. */
    private static ByteBuffer picture(int size,int seed){
        ByteBuffer b=GpuScene.noise(size*size*4,seed);
        Random r=new Random(seed);
        int[] patches=new int[64];
        for(int i=0;i<64;i++)patches[i]=switch(r.nextInt(8)){case 0->0;case 1->10+r.nextInt(12);case 2->60+r.nextInt(60);case 3->135+r.nextInt(80);default->255;};
        for(int i=0;i<size*size;i++){
            int patch=(i/size)*8/size*8+(i%size)*8/size;
            for(int c=0;c<3;c++)b.put(4*i+c,(byte)(((b.get(4*i+c)&255)+(patch*(37+20*c)&255)*3)/4));
            b.put(4*i+3,(byte)patches[patch]);
        }
        return b;
    }
    private static GpuTextureView picture(Kit k,String name,int size,int mips,int seed){
        GpuTexture t=k.texture(name,TextureFormat.RGBA8,size,size,mips);
        for(int m=0;m<mips;m++)k.encoder.writeToTexture(t,picture(size>>m,seed+m),class_1011.class_1012.field_4997,m,0,0,0,size>>m,size>>m);
        return k.view(t,0,mips);
    }
    private static Map<String,GpuTextureView> textures(Kit k,int seed){
        Map<String,GpuTextureView> m=new HashMap<>();
        m.put("Sampler0",picture(k,"picture",SIZE,4,seed+500));
        m.put("Sampler1",picture(k,"overlay",16,1,seed+510));
        m.put("Sampler2",picture(k,"light",16,1,seed+520));
        // The light texture is opaque.
        GpuTexture light=m.get("Sampler2").texture();
        ByteBuffer opaque=GpuScene.noise(16*16*4,521);
        for(int i=0;i<256;i++)opaque.put(4*i+3,(byte)255);
        k.encoder.writeToTexture(light,opaque,class_1011.class_1012.field_4997,0,0,0,0,16,16);
        m.put("InSampler",picture(k,"shown",SIZE,1,seed+530));
        m.put("Sprite",picture(k,"sprite",SIZE,4,seed+540));
        m.put("CurrentSprite",picture(k,"current",SIZE,4,seed+550));
        m.put("NextSprite",picture(k,"next",SIZE,4,seed+560));
        GpuTexture cube=k.keep(k.device.createTexture("cube",GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_CUBEMAP_COMPATIBLE,TextureFormat.RGBA8,32,32,6,1));
        for(int side=0;side<6;side++)k.encoder.writeToTexture(cube,picture(32,seed+570+side),class_1011.class_1012.field_4997,0,side,0,0,32,32);
        m.put("cube",k.view(cube,0,1));
        return m;
    }

    // ---------------------------------------------------------------- vertices

    private static final class Corners{
        final List<float[]> at=new ArrayList<>(), uv=new ArrayList<>(), normal=new ArrayList<>();
        void add(double x,double y,double z,double u,double v,float[] n){
            at.add(f(x,y,z));
            uv.add(f(u,v));
            normal.add(n);
        }
    }

    /** Sets buffers and draws; the same corners for every pipeline with the same mode. */
    private static void shape(Kit k,RenderPass r,RenderPipeline p,int variant){
        VertexFormat format=p.getVertexFormat();
        VertexFormat.class_5596 mode=p.getVertexFormatMode();
        if(format.getElements().isEmpty()){
            if(mode==VertexFormat.class_5596.field_27382){
                r.setIndexBuffer(quads(k,FACES),SHORTS);
                r.drawIndexed(0,0,6*FACES,1);
            }else if(p.getVertexShader().method_12832().equals("core/animate_sprite"))r.draw(8*new int[]{250,0,999}[variant],6);
            else r.draw(0,3);
            return;
        }
        Random q=new Random(7+variant);
        Corners c=new Corners();
        int[] index=null;
        switch(mode){
            case field_27382->{
                for(int i=0;i<12;i++)surface(c,q,i,i%3==2);
                index=QUAD;
            }
            case field_27377->{
                for(int i=0;i<14;i++){
                    double[] a=place(q,3+i*0.6), b=place(q,3+i*0.5);
                    double l=Math.sqrt((b[0]-a[0])*(b[0]-a[0])+(b[1]-a[1])*(b[1]-a[1])+(b[2]-a[2])*(b[2]-a[2]));
                    float[] n=f((b[0]-a[0])/l,(b[1]-a[1])/l,(b[2]-a[2])/l);
                    for(double[] e:new double[][]{a,a,b,b})c.add(e[0],e[1],e[2],0,0,n);
                }
                index=new int[]{0,1,2,3,2,1};
            }
            case field_27379->{
                for(int i=0;i<12;i++){
                    double z=3+i*0.8;
                    double[][] e={place(q,z),place(q,z+0.7),place(q,z-0.4)};
                    // Mostly turned to the viewer, or culling leaves too little.
                    double area=(e[1][0]/e[1][2]-e[0][0]/e[0][2])*(e[2][1]/e[2][2]-e[0][1]/e[0][2])-(e[2][0]/e[2][2]-e[0][0]/e[0][2])*(e[1][1]/e[1][2]-e[0][1]/e[0][2]);
                    if(area<0&&i%4!=0){double[] t=e[1];e[1]=e[2];e[2]=t;}
                    for(double[] a:e)c.add(a[0],a[1],a[2],q.nextDouble(),q.nextDouble(),normal(q));
                }
            }
            case field_27380->{
                for(int i=0;i<10;i++)for(int s=0;s<2;s++)c.add((i-4.5)*0.8,(s-0.5)*(1.5+0.3*i)+0.4*Math.sin(i),-4-0.6*i,i/3.0,s,normal(q));
            }
            case field_27381->{
                double z=4+variant;
                c.add(0.1,0.2,-z,0.5,0.5,normal(q));
                for(int i=0;i<=10;i++)c.add(3*Math.cos(i*Math.PI/5),2.4*Math.sin(i*Math.PI/5),-z-0.35*i,q.nextDouble(),q.nextDouble(),normal(q));
            }
            case field_63316->{
                for(int i=0;i<16;i++){
                    double[] a=place(q,3+i*0.5);
                    c.add(a[0],a[1],a[2],0,0,normal(q));
                }
            }
            default->throw new IllegalStateException("mode "+mode);
        }
        int n=c.at.size();
        r.setVertexBuffer(0,k.keep(k.device.createBuffer(()->"corners",GpuBuffer.USAGE_VERTEX,bytes(format,c,variant))));
        if(index==null){r.draw(0,n);return;}
        r.setIndexBuffer(index==QUAD?quads(k,n/4):indices(k,index,n/4),SHORTS);
        r.drawIndexed(0,0,n/4*6,1);
    }
    private static final int[] QUAD={0,1,2,2,3,0};
    private static GpuBuffer quads(Kit k,int n){return indices(k,QUAD,n);}
    private static GpuBuffer indices(Kit k,int[] pattern,int n){
        int[] all=new int[6*n];
        for(int i=0;i<all.length;i++)all[i]=pattern[i%6]+i/6*4;
        return k.indices(SHORTS,all);
    }

    /** Somewhere in view, that far in front. */
    private static double[] place(Random r,double distance){
        return new double[]{(r.nextDouble()-0.5)*1.4*distance,(r.nextDouble()-0.5)*1.05*distance,-distance};
    }
    private static float[] normal(Random r){
        double a=r.nextDouble()*2*Math.PI, y=r.nextDouble()*2-1, s=Math.sqrt(1-y*y);
        return f(s*Math.cos(a),y,s*Math.sin(a));
    }
    /** A tilted, uneven quad: 12 of them in three rows, overlapping, some seen from behind; texels from large to much smaller than a pixel. */
    private static void surface(Corners c,Random r,int i,boolean behind){
        double distance=3+0.7*i, x=(i%4-1.5)*0.42, y=(i/4-1)*0.4, size=0.27+0.06*r.nextDouble(), tilt=(r.nextDouble()-0.5)*1.2, u=r.nextDouble(), v=r.nextDouble(), span=0.12*Math.pow(1.5,i);
        float[] n=normal(r);
        int[][] corners={{-1,-1},{1,-1},{1,1},{-1,1}};
        for(int j=0;j<4;j++){
            int[] k=corners[behind?3-j:j];
            double z=distance+tilt*k[0]+0.4*k[1]*tilt;
            c.add((x+size*k[0]*(1+0.1*r.nextDouble()))*z,(y+size*k[1]*0.9)*z,-z,u+span*(k[0]+1)/2,v+span*(k[1]+1)/2+0.03*k[0],n);
        }
    }

    private static ByteBuffer bytes(VertexFormat f,Corners c,int variant){
        int size=f.getVertexSize(), n=c.at.size();
        ByteBuffer o=GpuScene.direct(n*size);
        Random r=new Random(77+variant);
        for(int i=0;i<n;i++){
            // The same numbers for a corner whatever the format has.
            int color=r.nextInt(), alpha=r.nextInt(6)==0?r.nextInt(60):150+r.nextInt(106), light=r.nextInt(256), overlay=r.nextInt(256);
            float width=1+r.nextInt(12);
            for(int e=0;e<f.getElements().size();e++){
                int at=i*size+f.getOffset(f.getElements().get(e));
                switch(f.getElementAttributeNames().get(e)){
                    case "Position"->{for(int j=0;j<3;j++)o.putFloat(at+4*j,c.at.get(i)[j]);}
                    case "Color"->o.putInt(at,color&0xFFFFFF|alpha<<24);
                    case "UV0"->o.putFloat(at,c.uv.get(i)[0]).putFloat(at+4,c.uv.get(i)[1]);
                    case "UV1"->o.putShort(at,(short)(overlay&15)).putShort(at+2,(short)(overlay>>4));
                    case "UV2"->o.putShort(at,(short)((light&15)*16)).putShort(at+2,(short)((light>>4)*16));
                    case "Normal"->{for(int j=0;j<3;j++)o.put(at+j,(byte)Math.round(c.normal.get(i)[j]*127));}
                    case "LineWidth"->o.putFloat(at,width);
                    default->throw new IllegalStateException("vertex format "+f);
                }
            }
        }
        return o;
    }
}
