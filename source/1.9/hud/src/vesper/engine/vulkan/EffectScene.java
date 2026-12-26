package vesper.engine.vulkan;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.class_1011;
import net.minecraft.class_11278;
import net.minecraft.class_276;
import net.minecraft.class_279;
import net.minecraft.class_2960;
import net.minecraft.class_6367;
import net.minecraft.class_9909;
import net.minecraft.class_9922;
import net.minecraft.class_9925;
import net.minecraft.class_9960;
import net.minecraft.class_9962;
import vesper.engine.vulkan.GpuScene.Kit;
import vesper.engine.vulkan.GpuScene.Shot;

/**
 * Runs the game's own post effects, from the files in its jar and with its own code, on whatever device is RenderSystem's: every
 * render target an effect may read is filled with patches of colour, alpha and depth. Used by GpuDeviceProbe on the game's OpenGL
 * device and on VulkanGpu. The device has to be the game's (GpuDeviceProbe.use), because effects ask RenderSystem for it.
 */
final class EffectScene{
    private EffectScene(){}

    static final int VARIANTS=3;
    /** The sizes are not multiples of a mosaic's or a blur's step; the menu blur option goes from 1 to 10 here. */
    private static final int[][] SIZES={{160,120},{161,87},{63,130}};
    private static final int[] BLUR={5,1,10};
    private static final String FOLDER="assets/minecraft/post_effect/";

    /** The names of all effects in the game's jar. */
    static Set<String> names() throws IOException{
        URL one=EffectScene.class.getClassLoader().getResource(FOLDER+"blur.json");
        if(one==null||!(one.openConnection() instanceof JarURLConnection jar))throw new IOException("the game's jar is not on the class path");
        Set<String> out=new TreeSet<>();
        for(var e:java.util.Collections.list(jar.getJarFile().entries()))
            if(e.getName().startsWith(FOLDER)&&e.getName().endsWith(".json"))out.add(e.getName().substring(FOLDER.length(),e.getName().length()-5));
        return out;
    }
    static String file(String name) throws IOException{
        try(InputStream in=EffectScene.class.getClassLoader().getResourceAsStream(FOLDER+name+".json")){
            if(in==null)throw new IOException("no effect "+name);
            return new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }
    }

    /** What the game keeps for its device: its samplers, and the uniforms every pass gets. */
    static final class Host implements AutoCloseable{
        final class_11278 projection;
        private GpuBuffer globals;
        Host(){
            RenderSystem.getSamplerCache().method_75292();
            projection=new class_11278("effects",0.1f,1000f,false);
        }
        void blur(int radius,int w,int h){
            ByteBuffer b=GpuScene.direct(64);
            b.putFloat(offset("ScreenSize"),w).putFloat(offset("ScreenSize")+4,h).putInt(offset("MenuBlurRadius"),radius);
            if(globals!=null)globals.close();
            globals=RenderSystem.getDevice().createBuffer(()->"globals",GpuBuffer.USAGE_UNIFORM,b);
            RenderSystem.setGlobalSettingsUniform(globals);
        }
        private static int offset(String member){return GpuShaders.GLOBALS.members().get(GpuShaders.GLOBALS.index(member)).offset();}
        @Override public void close(){
            RenderSystem.setGlobalSettingsUniform(null);
            if(globals!=null)globals.close();
            projection.close();
            RenderSystem.getSamplerCache().method_75295();
        }
    }

    /** Loads an effect as the game's shader loader does. */
    static class_279 load(String name,String json,Host host) throws Exception{
        class_9962 file=class_9962.field_53111.parse(JsonOps.INSTANCE,JsonParser.parseString(json)).getOrThrow();
        Set<class_2960> targets=new HashSet<>(class_9960.field_53090);
        targets.addAll(class_9960.field_53903);
        return class_279.method_1256(file,null,targets,class_2960.method_60656(name),host.projection);
    }

    /** The targets the effect changes or could change, after it ran: colours of all, depth of the world's. `before`: without running it. */
    static Map<String,Shot> run(GpuDevice device,String name,class_279 effect,Host host,boolean before){return run(device,name,effect,host,before,BLUR);}
    /** menuBlur = the option's value for each variant. */
    static Map<String,Shot> run(GpuDevice device,String name,class_279 effect,Host host,boolean before,int[] menuBlur){
        Map<String,Shot> out=new LinkedHashMap<>();
        for(int v=0;v<VARIANTS;v++){
            Map<class_2960,class_276> targets=new LinkedHashMap<>();
            try(Kit k=new Kit(device,name+" "+v,out)){
                int w=SIZES[v][0], h=SIZES[v][1];
                host.blur(menuBlur[v],w,h);
                int seed=1000*v;
                for(class_2960 id:List.of(class_9960.field_53083,class_9960.field_53089,class_9960.field_53084,class_9960.field_53085,class_9960.field_53086,class_9960.field_53087,class_9960.field_53088)){
                    class_6367 t=new class_6367(id.method_12832(),w,h,true);
                    targets.put(id,t);
                    fill(k,t,w,h,seed+=10,id.equals(class_9960.field_53083));
                }
                if(!before){
                    class_9909 graph=new class_9909();
                    Map<class_2960,class_9925<class_276>> handles=new LinkedHashMap<>();
                    targets.forEach((id,t)->handles.put(id,graph.method_61914(id.toString(),t)));
                    effect.method_62234(graph,w,h,new class_279.class_9961(){
                        @Override public class_9925<class_276> method_62224(class_2960 id){return handles.get(id);}
                        @Override public void method_62225(class_2960 id,class_9925<class_276> to){handles.put(id,to);}
                    });
                    graph.method_61909(class_9922.field_52741);
                }
                k.shot("main",targets.get(class_9960.field_53083).method_30277(),0);
                k.shot("outline",targets.get(class_9960.field_53089).method_30277(),0);
                k.depth("depth",targets.get(class_9960.field_53083).method_30278(),true);
            }finally{
                targets.values().forEach(class_276::method_1238);
            }
        }
        return out;
    }

    /** Patches of a few depths, so that layers often have the same; over them others with alpha 0, some and full, each with its noise. */
    private static void fill(Kit k,class_276 t,int w,int h,int seed,boolean solid){
        Random r=new Random(seed);
        double[] depths={0.25,0.5,0.75,1};
        k.encoder.clearColorAndDepthTextures(t.method_30277(),0,t.method_30278(),1);
        int across=7, down=5;
        for(int y=0;y<down;y++)for(int x=0;x<across;x++){
            int left=x*w/across, low=y*h/down;
            k.encoder.clearColorAndDepthTextures(t.method_30277(),0,t.method_30278(),depths[r.nextInt(depths.length)],left,low,(x+1)*w/across-left,(y+1)*h/down-low);
        }
        int[] alphas=new int[64], colors=new int[64];
        for(int i=0;i<64;i++){
            alphas[i]=solid?255:switch(r.nextInt(4)){case 0,1->0;case 2->40+r.nextInt(180);default->255;};
            colors[i]=r.nextInt(0x1000000);
        }
        ByteBuffer b=GpuScene.noise(4*w*h,seed+1);
        for(int i=0;i<w*h;i++){
            int patch=(i/w)*8/h*8+(i%w)*8/w;
            // Empty places keep some colour: an effect must go by alpha.
            for(int c=0;c<3;c++)b.put(4*i+c,(byte)(((b.get(4*i+c)&255)+3*(colors[patch]>>8*c&255))/4));
            b.put(4*i+3,(byte)alphas[patch]);
        }
        k.encoder.writeToTexture(t.method_30277(),b,class_1011.class_1012.field_4997,0,0,0,0,w,h);
    }
}
