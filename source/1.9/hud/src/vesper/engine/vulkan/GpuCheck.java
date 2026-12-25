package vesper.engine.vulkan;

import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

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
        WindowCheck.run();
        if(game)Game.run();
    }

    private static void shaders(){
        int programs=0;
        for(String pair:GpuShaders.names()){
            String[] names=pair.split(" ");
            // Every combination of the defines it knows; those with a value as the game uses them.
            List<String> defines=List.copyOf(GpuShaders.defines(pair));
            for(int set=0;set<1<<defines.size();set++){
                Map<String,String> values=new HashMap<>();
                Set<String> flags=new HashSet<>();
                for(int i=0;i<defines.size();i++)if((set>>i&1)!=0)switch(defines.get(i)){
                    case "ALPHA_CUTOUT"->values.put("ALPHA_CUTOUT","0.1");
                    case "PORTAL_LAYERS"->values.put("PORTAL_LAYERS","16");
                    default->flags.add(defines.get(i));
                }
                var d=new GpuShaders.Defines(values,flags);
                GpuShaders.Program p=GpuShaders.find(names[0],names[1],d);
                check(p!=null&&GpuShaders.find(names[0],names[1],d)==p,pair+" "+d+" is made once");
                check(Spirv.problem(p.vertex())==null,p.name()+" vertex: "+Spirv.problem(p.vertex()));
                check(Spirv.problem(p.fragment())==null,p.name()+" fragment: "+Spirv.problem(p.fragment()));
                long lists=p.textures().stream().filter(t->t.shape()==GpuShaders.Shape.LIST).count();
                check(p.blocks().size()<=GpuContext.UNIFORMS_PER_SET&&p.textures().size()-lists<=GpuContext.TEXTURES_PER_SET&&lists<=GpuContext.LISTS_PER_SET,p.name()+" fits a descriptor pool");
                Set<Integer> bindings=new HashSet<>();
                p.blocks().forEach(b->bindings.add(b.binding()));
                p.textures().forEach(t->bindings.add(t.binding()));
                check(bindings.size()==p.blocks().size()+p.textures().size(),p.name()+": one binding for each");
                programs++;
            }
        }
        check(programs>=GpuShaders.names().size(),"programs");
        String gui="minecraft:core/gui", block="minecraft:core/block";
        check(GpuShaders.find(gui,"minecraft:core/position_tex",GpuShaders.Defines.NONE)==null&&GpuShaders.find("other:core/gui",gui,GpuShaders.Defines.NONE)==null,"other shaders are not known");
        check(GpuShaders.find(gui,gui,new GpuShaders.Defines(Map.of(),Set.of("EMISSIVE")))==null,"a define the shader does not know");
        check(GpuShaders.find(block,block,new GpuShaders.Defines(Map.of("ALPHA_CUTOUT","high"),Set.of()))==null,"a cutoff that is no number");
        // The places of a uniform block by the std140 rules, worked out by hand.
        check(GpuShaders.TRANSFORMS.bytes()==160&&GpuShaders.TRANSFORMS.members().get(3).offset()==96,"DynamicTransforms");
        check(GpuShaders.GLOBALS.members().stream().map(ShaderCode.Member::offset).toList().equals(List.of(0,16,32,40,44,48,52)),"Globals");
        check(GpuShaders.SECTION.members().stream().map(ShaderCode.Member::offset).toList().equals(List.of(0,64,72,80)),"ChunkSection");
        check(GpuShaders.LIGHTMAP.members().get(7).offset()==32&&GpuShaders.LIGHTMAP.bytes()==60,"LightmapInfo");
        // Mistakes in a shader are found when it is written.
        var c=new ShaderCode(new ShaderCode.Link(),true);
        wrong("vectors of two sizes",()->c.add(c.constant(1,2),c.constant(1,2,3)));
        wrong("a fourth component of three",()->c.alpha(c.constant(1,2,3)));
        wrong("a value nobody handed on",()->c.from("nothing"));
        wrong("a uniform that is not there",()->c.uniform(GpuShaders.FOG,"FogColour"));
    }
    private static void wrong(String what,Runnable r){
        try{r.run();}catch(IllegalArgumentException e){return;}
        throw new AssertionError("vkgpu: not noticed: "+what);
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
            check(VulkanObjects.Timer.nanos(100,350,64,2f)==500&&VulkanObjects.Timer.nanos((1L<<36)-10,20,36,1f)==30&&VulkanObjects.Timer.nanos(-10,20,64,1f)==30,"timestamps that start again at 0");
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
