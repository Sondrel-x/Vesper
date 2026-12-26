package vesper.engine.sodiumvk;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniform;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.SortBehavior;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.caffeinemc.mods.sodium.client.util.SodiumChunkSection;
import net.minecraft.*;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;
import vesper.engine.vulkan.SodiumTerrainGpu;
import vesper.engine.vulkan.VulkanGpu;

/**
 * StartProbe's terrain: the game's own call for a group of layers (class_11532.method_72170), which Sodium's mixin takes, down to the
 * chunk renderer it has. Target, atlas, light texture and options are the game's real classes, put into the empty client; the
 * terrain in Sodium's buffers is TerrainScenario's. Nothing of Sodium's renderer is replaced, so on OpenGL its uniforms show what it makes of
 * the game's options. The OpenGL start leaves its pictures and these numbers in a file, and the Vulkan start compares its own with them.
 */
public final class GameTerrain{
    private GameTerrain(){}
    private static final int W=320, H=240, MIPS=5, SKY=0xFF8FB3E0, NEAR=1, STRAY=24;

    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }
    private static Object blank(Class<?> type) throws ReflectiveOperationException{
        Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return ((sun.misc.Unsafe)f.get(null)).allocateInstance(type);
    }
    private static Field field(Class<?> in,String name) throws ReflectiveOperationException{
        Field f=in.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    // ---------------------------------------------------------------- the game's objects

    private interface Asked{Object get() throws ReflectiveOperationException;}
    /** Puts `value` into the one field of this type that `asked` returns. */
    private static void put(Object on,Class<?> type,Object value,Asked asked) throws ReflectiveOperationException{
        for(Field f:on.getClass().getDeclaredFields())if(f.getType()==type&&!Modifier.isStatic(f.getModifiers())){
            f.setAccessible(true);
            Object old=f.get(on);
            f.set(on,value);
            if(asked.get()==value)return;
            f.set(on,old);
        }
        throw new AssertionError("no field of "+on.getClass()+" is what the game asks for");
    }

    private static final class Game{
        final class_310 client;
        final GpuDevice device=RenderSystem.getDevice();
        final class_276 main, water;
        final class_7172<Double> fade=option();
        final class_7172<class_12393> filter=option();
        final class_7172<Boolean> fabulous=option();
        final Map<class_2960,class_1044> textures=new HashMap<>();
        class_1059 atlas;
        @SuppressWarnings("unchecked")
        private static <T> class_7172<T> option(){
            try{return (class_7172<T>)blank(class_7172.class);}catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        }
        static void set(class_7172<?> option,Object value) throws ReflectiveOperationException{field(class_7172.class,"field_37868").set(option,value);}

        Game(class_310 client) throws ReflectiveOperationException{
            this.client=client;
            main=new class_6367("main",W,H,true);
            water=new class_6367("water",W,H,true);
            field(class_310.class,"field_1689").set(client,main);
            class_315 options=(class_315)blank(class_315.class);
            field(class_310.class,"field_1690").set(client,options);
            put(options,class_7172.class,fade,options::method_76253);
            put(options,class_7172.class,filter,options::method_76747);
            put(options,class_7172.class,fabulous,options::method_75337);
            set(fade,0.0);
            set(filter,class_12393.field_64663);
            set(fabulous,false);

            class_757 renderer=(class_757)blank(class_757.class);
            field(class_310.class,"field_1773").set(client,renderer);
            class_765 light=new class_765(renderer,client);
            field(class_757.class,"field_4028").set(renderer,light);
            GpuTexture own=light.method_71650().texture();
            check(own.getWidth(0)==16&&own.getHeight(0)==16&&own.getFormat()==TextureFormat.RGBA8&&(own.usage()&GpuTexture.USAGE_TEXTURE_BINDING)!=0,"the game's light texture is one SodiumTerrain can read");
            // The game draws into it, which needs a world. One like it, that takes made-up levels.
            GpuTexture levels=device.createTexture("light",GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING,TextureFormat.RGBA8,16,16,1,1);
            write(levels,0,16,16,TerrainScenario.light());
            field(class_765.class,"field_60581").set(light,device.createTextureView(levels));

            // Fabulous graphics: the world renderer's handle on the target for water.
            class_9960 targets=new class_9960();
            field(class_761.class,"field_53081").set(client.field_1769,targets);
            class_9925<class_276> handle=()->water;
            for(Field f:class_9960.class.getFields())if(f.getType()==class_9925.class&&!Modifier.isStatic(f.getModifiers())){
                Object old=f.get(targets);
                f.set(targets,handle);
                class_276 now=null;
                try{now=client.field_1769.method_29360();}catch(NullPointerException ignored){}
                if(now==water)break;
                f.set(targets,old);
            }
            check(client.field_1769.method_29360()==water,"the game has a target apart for water");

            class_1060 manager=(class_1060)blank(class_1060.class);
            field(class_1060.class,"field_5286").set(manager,textures);
            field(class_310.class,"field_1764").set(client,manager);
        }
        private void write(GpuTexture t,int mip,int w,int h,byte[] rgba){
            device.createCommandEncoder().writeToTexture(t,TerrainScenario.direct(rgba),class_1011.class_1012.field_4997,mip,0,0,0,w,h);
        }
        /** The game's own atlas class at another size, with tiles of 16 pixels full of detail and mip levels averaged from them. */
        void atlas(int w,int h) throws ReflectiveOperationException{
            if(atlas!=null)atlas.close();
            atlas=new class_1059(class_1059.field_5275);
            var make=class_1059.class.getDeclaredMethod("method_72240",int.class,int.class,int.class);
            make.setAccessible(true);
            try{make.invoke(atlas,w,h,MIPS-1);}catch(java.lang.reflect.InvocationTargetException e){throw new IllegalStateException(e.getCause());}
            GpuTexture t=atlas.method_68004();
            check(t.getWidth(0)==w&&t.getHeight(0)==h&&t.getMipLevels()==MIPS,"the game's block atlas, "+w+"x"+h+" with "+t.getMipLevels()+" levels");
            byte[] level=detail(w,h);
            for(int m=0;m<MIPS;m++){
                write(t,m,w>>m,h>>m,level);
                if(m+1<MIPS)level=half(level,w>>m,h>>m);
            }
            textures.put(class_1059.field_5275,atlas);
        }
        private static byte[] detail(int w,int h){
            Random r=new Random(31L*w+h);
            byte[] b=new byte[4*w*h];
            for(int ty=0;ty<h/16;ty++)for(int tx=0;tx<w/16;tx++){
                int[] base={40+r.nextInt(170),40+r.nextInt(170),40+r.nextInt(170)};
                int kind=r.nextInt(4), contrast=20+r.nextInt(80);
                for(int y=0;y<16;y++)for(int x=0;x<16;x++){
                    int at=4*((16*ty+y)*w+16*tx+x);
                    // Noise, bricks, planks, and leaves with holes.
                    int d=switch(kind){case 1->(y%4==0||(x+y/4%2*4)%8==0)?-contrast:contrast/4;case 2->y%5==0?-contrast:(x*7+y/5*3)%4*contrast/8;default->r.nextInt(2*contrast)-contrast;};
                    for(int k=0;k<3;k++)b[at+k]=(byte)Math.clamp(base[k]+d,0,255);
                    b[at+3]=(byte)(kind==3&&r.nextInt(3)==0?0:255);
                }
            }
            return b;
        }
        private static byte[] half(byte[] a,int w,int h){
            byte[] b=new byte[a.length/4];
            for(int y=0;y<h/2;y++)for(int x=0;x<w/2;x++)for(int k=0;k<4;k++){
                int at=4*(2*y*w+2*x)+k;
                b[4*(y*(w/2)+x)+k]=(byte)(((a[at]&255)+(a[at+4]&255)+(a[at+4*w]&255)+(a[at+4*w+4]&255)+2)/4);
            }
            return b;
        }
        byte[] picture(class_276 of){
            CommandEncoder e=device.createCommandEncoder();
            try(GpuBuffer b=device.createBuffer(()->"picture",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,4L*W*H)){
                e.copyTextureToBuffer(of.method_30277(),b,0,()->{},0);
                // The game maps such a buffer only after a fence; VulkanGpu waits by itself.
                if(!(device instanceof VulkanGpu))GL33C.glFinish();
                try(GpuBuffer.MappedView v=e.mapBuffer(b,true,false)){
                    byte[] a=new byte[4*W*H];
                    v.data().get(0,a);
                    return a;
                }
            }
        }
    }

    // ---------------------------------------------------------------- the pictures

    private static final FogParameters CLEAR=new FogParameters(0.2f,0.9f,0.1f,1f,9e5f,1e6f,9e5f,1e6f), FOG=new FogParameters(0.6f,0.7f,0.9f,1f,12f,70f,40f,90f);
    /** anisotropy above 1: the option for it, with the sampler the game makes then. */
    private record Shot(String name,boolean floor,float yaw,float pitch,FogParameters fog,double fade,long age,boolean supersample,int anisotropy,boolean fabulous,SortBehavior sorting){}
    private static Shot shot(String name,boolean floor,float yaw,float pitch){return new Shot(name,floor,yaw,pitch,CLEAR,0,5000,false,1,false,SortBehavior.DYNAMIC_DEFER_ALWAYS);}

    private static List<Shot> shots(){
        List<Shot> s=new ArrayList<>();
        for(boolean floor:new boolean[]{false,true}){
            String where=floor?"floor":"terrain";
            float yaw=floor?0.4f:2.5f, pitch=floor?0.12f:-0.3f;
            SortBehavior on=SortBehavior.DYNAMIC_DEFER_ALWAYS;
            s.add(shot(where,floor,yaw,pitch));
            s.add(new Shot(where+", four samples",floor,yaw,pitch,CLEAR,0,5000,true,1,false,on));
            for(int a:new int[]{2,4,8,16})s.add(new Shot(where+", anisotropy "+a,floor,yaw,pitch,CLEAR,0,5000,false,a,false,on));
        }
        s.add(new Shot("fog",false,1.2f,0.5f,FOG,0,5000,false,1,false,SortBehavior.DYNAMIC_DEFER_ALWAYS));
        s.add(new Shot("not sorted",false,2.5f,-0.3f,CLEAR,0,5000,false,1,false,SortBehavior.OFF));
        s.add(new Shot("Fabulous",false,2.5f,-0.3f,CLEAR,0,5000,false,1,true,SortBehavior.DYNAMIC_DEFER_ALWAYS));
        for(double fade:new double[]{0.75,2})for(long age:new long[]{0,200,500,1500})
            s.add(new Shot("fade "+fade+" s, after "+age+" ms",false,3.3f,0.2f,FOG,fade,age,false,1,false,SortBehavior.DYNAMIC_DEFER_ALWAYS));
        return s;
    }

    private static void draw(Game game,TerrainScenario.World world,SodiumWorldRenderer renderer,RenderSectionManager manager,Shot s,long built) throws ReflectiveOperationException{
        TerrainScenario.clock=built+s.age();
        Game.set(game.fade,s.fade());
        Game.set(game.filter,s.supersample()?class_12393.field_64664:s.anisotropy()>1?class_12393.field_64665:class_12393.field_64663);
        Game.set(game.fabulous,s.fabulous());
        CameraTransform camera=s.floor()?new CameraTransform(64.3,1.9,60.2):new CameraTransform(9.3,20.6,-3.2);
        List<ChunkRenderList> lists=world.lists(camera);
        var made=SortedRenderLists.class.getDeclaredConstructor(ObjectArrayList.class);
        made.setAccessible(true);
        field(RenderSectionManager.class,"renderLists").set(manager,made.newInstance(new ObjectArrayList<>(lists)));
        field(RenderSectionManager.class,"sortBehavior").set(manager,s.sorting());
        field(SodiumWorldRenderer.class,"lastFogParameters").set(renderer,s.fog());
        CommandEncoder e=game.device.createCommandEncoder();
        for(class_276 t:new class_276[]{game.main,game.water})e.clearColorAndDepthTextures(t.method_30277(),SKY,t.method_30278(),1);
        ChunkRenderMatrices m=new ChunkRenderMatrices(new Matrix4f().perspective(1.2f,(float)W/H,0.05f,600f),new Matrix4f().rotateX(s.pitch()).rotateY(s.yaw()));
        class_11532 sections=new class_11532(null,null,0,null);
        ((SodiumChunkSection)(Object)sections).sodium$setRendering(renderer,m,camera.x,camera.y,camera.z);
        // As the game's main pass does it.
        try(class_12137 sampler=game.device.createSampler(AddressMode.CLAMP_TO_EDGE,AddressMode.CLAMP_TO_EDGE,FilterMode.LINEAR,FilterMode.LINEAR,s.anisotropy(),OptionalDouble.empty())){
            for(class_11531 group:class_11531.values())sections.method_72170(group,sampler);
        }
    }

    /** What Sodium's shader was told: inset, texel size, supersampling, and the share of a fade that one millisecond is. */
    private static float[] uniforms(ShaderChunkRenderer r) throws ReflectiveOperationException{
        float[] out=null;
        for(Object p:((Map<?,?>)field(ShaderChunkRenderer.class,"programs").get(r)).values()){
            GlProgram<?> program=(GlProgram<?>)p;
            String[] names={"uniformTexCoordShrink","uniformTexelSize","uniformRGSS","uniformFadePeriod"};
            float[][] of=new float[4][2];
            for(int i=0;i<4;i++)
                GL33C.glGetUniformfv(program.handle(),field(GlUniform.class,"index").getInt(field(DefaultShaderInterface.class,names[i]).get(program.getInterface())),of[i]);
            float[] now={of[0][0],of[0][1],of[1][0],of[1][1],of[2][0],of[3][0]};
            if(out!=null&&!Arrays.equals(out,now))throw new AssertionError("two layers were told different things: "+Arrays.toString(out)+" and "+Arrays.toString(now));
            out=now;
        }
        return out;
    }
    private static byte[] bytes(float... f){
        ByteBuffer b=ByteBuffer.allocate(4*f.length);
        for(float x:f)b.putFloat(x);
        return b.array();
    }
    private static String text(byte[] b){
        float[] f=new float[b.length/4];
        for(int i=0;i<f.length;i++)f[i]=ByteBuffer.wrap(b).getFloat(4*i);
        return Arrays.toString(f);
    }

    private static TerrainScenario.World blocks(CommandList c,boolean sorting){
        TerrainScenario.World w=new TerrainScenario.World(c,sorting);
        Random r=new Random(11);
        for(int[] at:new int[][]{{0,0,0},{-1,0,0},{0,-1,-1}}){
            RenderRegion region=w.region(at[0],at[1],at[2]);
            TerrainScenario.clock+=17;
            for(int i=0;i<48;i++){
                int x=at[0]<0?7-r.nextInt(4):r.nextInt(4), y=at[1]<0?3-r.nextInt(2):r.nextInt(2), z=at[2]<0?7-r.nextInt(4):r.nextInt(4);
                for(TerrainRenderPass p:DefaultTerrainRenderPasses.ALL)w.section(region,x<<5|z<<2|y,p,r,p.isTranslucent()?16:30,new float[]{8,8,8});
            }
        }
        return w;
    }

    /** manager: Sodium's, with its chunk renderer. file: where the OpenGL start leaves its results, null = compare nothing. */
    public static void run(class_310 client,Object manager,boolean vulkan,Path file) throws Exception{
        Map<String,byte[]> out=new LinkedHashMap<>();
        Game game=new Game(client);
        RenderSectionManager sections=(RenderSectionManager)manager;
        ChunkRenderer chunks=(ChunkRenderer)field(RenderSectionManager.class,"chunkRenderer").get(sections);
        SodiumWorldRenderer renderer=new SodiumWorldRenderer(client);
        field(SodiumWorldRenderer.class,"renderSectionManager").set(renderer,sections);
        SodiumGame answers=new SodiumGame();
        SodiumTerrainGpu gpu=vulkan?new SodiumTerrainGpu((VulkanGpu)game.device):null;

        TerrainScenario.clock=1_000_000;
        TerrainScenario.World terrain, unsorted, floor;
        CommandList c;
        RenderDevice.enterManagedCode();
        try{
            c=RenderDevice.INSTANCE.createCommandList();
            terrain=blocks(c,true);
            // Sodium's setting for sorting is fixed when its manager is made, so without sorting there are no sorted indices either.
            unsorted=blocks(c,false);
            floor=new TerrainScenario.World(c,true);
            floor.floor(new Random(12),32,16);
        }finally{
            RenderDevice.exitManagedCode();
        }
        long built=TerrainScenario.clock;
        // The game's own atlas is as large as its packs need: 1024 x 1024 or more. The others are for how the inset follows from the size.
        for(int[] size:new int[][]{{1024,1024},{512,256},{2048,4096},{8192,128},{64,64}}){
            game.atlas(size[0],size[1]);
            for(Shot s:shots()){
                if(size[0]!=1024&&!s.name().equals("terrain")&&!s.name().equals("floor"))continue;
                String name=size[0]+"x"+size[1]+" "+s.name();
                draw(game,s.floor()?floor:s.sorting()==SortBehavior.OFF?unsorted:terrain,renderer,sections,s,built);
                out.put(name,game.picture(game.main));
                if(s.fabulous())out.put(name+", water",game.picture(game.water));
                float fade=answers.fadeMillis();
                if(vulkan)out.put("told: "+name,bytes(gpu.inset(size[0]),gpu.inset(size[1]),1f/size[0],1f/size[1],answers.supersample()?1:0,1/fade));
                else out.put("told: "+name,bytes(uniforms((ShaderChunkRenderer)chunks)));
            }
        }
        if(!vulkan)check(GL33C.glGetError()==GL33C.GL_NO_ERROR,"OpenGL: Sodium's own renderer drew "+out.keySet().stream().filter(k->!k.startsWith("told")).count()+" pictures through the game's call, without an OpenGL error");
        for(String k:out.keySet())if(!k.startsWith("told: ")){
            byte[] p=out.get(k);
            int drawn=0;
            for(int i=0;i<p.length;i+=4)if((p[i]&255)!=(SKY>>16&255)||(p[i+1]&255)!=(SKY>>8&255)||(p[i+2]&255)!=(SKY&255))drawn++;
            if(drawn<W*H/50)throw new AssertionError(k+": only "+drawn+" pixels drawn");
        }

        RenderDevice.enterManagedCode();
        try{
            for(TerrainScenario.World w:List.of(terrain,unsorted,floor))w.delete();
        }finally{
            RenderDevice.exitManagedCode();
        }
        if(gpu!=null)gpu.close();
        if(file==null){
            check(true,"terrain drawn, compared with nothing");
            return;
        }
        if(!vulkan){
            try(DataOutputStream d=new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))){
                d.writeInt(out.size());
                for(var e:out.entrySet()){
                    d.writeUTF(e.getKey());
                    d.writeInt(e.getValue().length);
                    d.write(e.getValue());
                }
            }
            check(true,"left "+out.size()+" results for the Vulkan start");
            return;
        }
        Map<String,byte[]> gl=new LinkedHashMap<>();
        try(DataInputStream d=new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))){
            for(int n=d.readInt();n>0;n--){
                String k=d.readUTF();
                gl.put(k,d.readNBytes(d.readInt()));
            }
        }
        compare(gl,out);
    }

    private static int far(byte[] a,byte[] b){
        int n=0;
        for(int p=0;p<a.length;p+=4){
            int most=0;
            for(int k=0;k<4;k++)most=Math.max(most,Math.abs((a[p+k]&255)-(b[p+k]&255)));
            if(most>NEAR)n++;
        }
        return n;
    }
    private static double mean(byte[] a,byte[] b){
        long sum=0;
        for(int i=0;i<a.length;i++)sum+=Math.abs((a[i]&255)-(b[i]&255));
        return sum/(double)a.length;
    }
    private static void compare(Map<String,byte[]> gl,Map<String,byte[]> vulkan){
        check(gl.keySet().equals(vulkan.keySet()),"the same "+gl.size()+" results on both");
        int wrong=0, exact=0, most=0, told=0;
        for(String k:gl.keySet()){
            byte[] a=gl.get(k), b=vulkan.get(k);
            if(k.startsWith("told: ")){
                if(!Arrays.equals(a,b))throw new AssertionError(k+": Sodium's shader "+text(a)+", Vesper's "+text(b));
                told++;
                continue;
            }
            int far=far(a,b), at=k.indexOf(", anisotropy ");
            boolean ok;
            String how=far+" pixels by more than "+NEAR+", mean "+mean(a,b);
            if(at<0){
                ok=far<=STRAY;
                exact++;
                most=Math.max(most,far);
            }else{
                double without=mean(a,gl.get(k.substring(0,at)));
                ok=2*mean(a,b)<without;
                how+=", without anisotropy "+without;
            }
            if(!ok)wrong++;
            System.out.println((ok?"     ":"DIFF ")+k+": "+how);
        }
        check(told>0,"in "+told+" pictures Vesper's shader is told the same as Sodium's: inset, texel size, supersampling and fading");
        check(wrong==0,exact+" pictures drawn through the game's own call are Sodium's, but for at most "+most+" pixels");
    }
}
