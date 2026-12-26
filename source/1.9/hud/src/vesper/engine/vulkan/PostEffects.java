package vesper.engine.vulkan;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.class_279;
import net.minecraft.class_283;

/**
 * Which of the game's post effects VulkanGpu can draw. The game runs them itself, through its device: each pass is a pipeline that
 * is in no list, made when the effect is loaded. So an effect is looked at once, before its first use, and everything a pass could
 * fail on is asked for then: its shaders, its inputs, its uniforms, and that the driver makes the pipeline. What does not pass is
 * left out whole. Render thread only.
 */
public final class PostEffects{
    /** Set by the game for every pass: the sizes of its textures by the pass, the others by RenderSystem.bindDefaultUniforms. */
    private static final Set<String> ALWAYS=Set.of("SamplerInfo","Projection","Fog","Globals","Lighting");

    /** The effects looked at, "" = can be drawn. The game makes new ones when its shaders are loaded again. */
    private final Map<class_279,String> known=new WeakHashMap<>();

    /** Why this device cannot draw an effect; null = it can. Throws VkLost only. */
    public String problem(VulkanGpu gpu,class_279 effect){
        String s=known.get(effect);
        if(s==null)known.put(effect,s=look(gpu,effect));
        return s.isEmpty()?null:s;
    }
    private static String look(VulkanGpu gpu,class_279 effect){
        try{
            List<?> passes=(List<?>)read(class_279.class,"field_1497",effect);
            for(Object pass:passes){
                RenderPipeline p=(RenderPipeline)read(class_283.class,"field_56811",pass);
                String why=pass(gpu,p,(Map<?,?>)read(class_283.class,"field_60123",pass));
                if(why!=null)return why;
            }
            return "";
        }catch(VkLost e){
            throw e;
        }catch(ReflectiveOperationException|RuntimeException e){
            return "it cannot be looked at: "+e;
        }
    }
    private static Object read(Class<?> of,String field,Object from) throws ReflectiveOperationException{
        Field f=of.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(from);
    }

    /** own = the uniforms the effect's file gives this pass. */
    private static String pass(VulkanGpu gpu,RenderPipeline p,Map<?,?> own){
        String why=gpu.problem(p);
        if(why!=null)return why;
        String shader=p.getFragmentShader().toString();
        GpuShaders.Program program=GpuPipelines.program(p);
        for(GpuShaders.Texture t:program.textures())if(!p.getSamplers().contains(t.name()))return shader+" needs the input "+t.name();
        for(GpuShaders.Block b:program.blocks()){
            if(own.get(b.name()) instanceof GpuBuffer u){
                if(u.size()<b.bytes())return shader+" needs "+b.bytes()+" bytes of "+b.name()+", not "+u.size();
            }else if(!ALWAYS.contains(b.name()))return shader+" needs the uniform "+b.name();
        }
        // The game's targets have depth or not, and the pass takes them as they are.
        for(boolean depth:new boolean[]{true,false})try{
            gpu.pipelines.pipeline(p,TerrainStructs.FORMAT_R8G8B8A8_UNORM,depth);
        }catch(VkLost e){
            throw e;
        }catch(RuntimeException e){
            return e.getMessage()!=null?e.getMessage():e.toString();
        }
        return null;
    }
}
