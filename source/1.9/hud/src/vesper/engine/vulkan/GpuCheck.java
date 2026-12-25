package vesper.engine.vulkan;

import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The parts of VulkanGpu that need no driver: struct layouts, native call names, shaders, the memory allocator, and with
 * `game` (its classes are on the class path) which pipelines are taken and how results are compared. Called from
 * EngineCheck. What a driver does with them is GpuDeviceProbe's subject.
 */
public final class GpuCheck{
    private GpuCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkgpu: "+what);}

    public static void run(boolean game){
        check(GpuStructs.problem()==null,"struct layouts: "+GpuStructs.problem());
        check(GpuCalls.resolveProblem()==null,"native calls: "+GpuCalls.resolveProblem());
        shaders();
        allocator();
        if(game)Game.run();
    }

    private static void shaders(){
        check(GpuShaders.all().size()==3,"three programs");
        for(GpuShaders.Program p:GpuShaders.all()){
            check(Spirv.problem(p.vertex())==null,p.name()+" vertex: "+Spirv.problem(p.vertex()));
            check(Spirv.problem(p.fragment())==null,p.name()+" fragment: "+Spirv.problem(p.fragment()));
            check(GpuShaders.find(p.name(),p.name())==p,p.name()+" is found by name");
            check(p.blocks().size()<=GpuContext.UNIFORMS_PER_SET&&p.textures().size()<=GpuContext.TEXTURES_PER_SET,p.name()+" fits a descriptor pool");
        }
        check(GpuShaders.find("minecraft:core/gui","minecraft:core/position_color")==null&&GpuShaders.find("minecraft:core/terrain","minecraft:core/terrain")==null,
                "other shaders are not known");
    }

    /** Random use against a plain list of what is taken: never two owners of a byte, always aligned, everything comes back. */
    private static void allocator(){
        FreeSpace all=new FreeSpace(1000);
        check(all.take(1001,1)<0&&all.take(1000,1)==0&&all.take(1,1)<0,"exactly what is there");
        all.give(0,1000);
        check(all.empty(),"empty again");
        Random random=new Random(7);
        FreeSpace s=new FreeSpace(1<<16);
        List<long[]> taken=new ArrayList<>();
        int refused=0;
        for(int i=0;i<20000;i++){
            if(random.nextInt(100)<55){
                long bytes=1+random.nextInt(3000), align=1L<<random.nextInt(9), at=s.take(bytes,align);
                if(at<0){refused++;continue;}
                check(at%align==0&&at+bytes<=1<<16,"aligned and inside");
                for(long[] t:taken)check(at+bytes<=t[0]||t[0]+t[1]<=at,"two owners of "+at);
                taken.add(new long[]{at,bytes});
            }else if(!taken.isEmpty()){
                long[] t=taken.remove(random.nextInt(taken.size()));
                s.give(t[0],t[1]);
            }
            check(s.empty()==taken.isEmpty(),"empty() is right");
        }
        check(refused>0,"it was full at times");
        for(long[] t:taken)s.give(t[0],t[1]);
        check(s.empty()&&s.parts()==1,"freed space grows together again: "+s.parts()+" parts");
    }

    /** Apart, so that the rest runs without the game's classes. */
    private static final class Game{
        static void run(){
            // The game's own names are VkBlendFactor's; every one has to be known.
            for(SourceFactor f:SourceFactor.values())check(GpuPipelines.factor(f)>=0,"source factor "+f);
            for(DestFactor f:DestFactor.values())check(GpuPipelines.factor(f)>=0,"target factor "+f);
            check(GpuPipelines.factor(SourceFactor.ZERO)==0&&GpuPipelines.factor(SourceFactor.SRC_ALPHA)==6&&GpuPipelines.factor(DestFactor.ONE_MINUS_SRC_ALPHA)==7,"factor values");
            comparison();
        }
        private static void comparison(){
            GpuScene.Rule equal=GpuScene.Rule.EQUAL, lines=GpuScene.Rule.LINES;
            byte[] flat=new byte[4*16*16];
            check(GpuScene.flat(flat),"flat");
            GpuScene.Shot a=shot(flat,equal), line=shot(line(5),lines);
            byte[] one=flat.clone(), two=flat.clone();
            one[9]=1;
            two[9]=2;
            check(GpuScene.difference("",a,shot(one,equal),null).same()&&!GpuScene.difference("",a,shot(two,equal),null).same(),"one step is rounding, two are not");
            check(!GpuScene.difference("",a,new GpuScene.Shot(new byte[4],1,equal,false),null).same(),"another size");
            check(GpuScene.difference("",line,shot(line(6),lines),null).same(),"a line one pixel beside");
            check(!GpuScene.difference("",line,shot(line(7),lines),null).same()&&!GpuScene.difference("",line,shot(flat,lines),null).same(),"a line two pixels beside, or none");
            check(!GpuScene.difference("",shot(line(5),equal),shot(line(6),equal),null).same(),"that rule is for lines only");
        }
        private static GpuScene.Shot shot(byte[] b,GpuScene.Rule rule){return new GpuScene.Shot(b,16,rule,true);}
        private static byte[] line(int row){
            byte[] b=new byte[4*16*16];
            for(int x=2;x<14;x++)b[4*(row*16+x)]=100;
            return b;
        }
    }
}
