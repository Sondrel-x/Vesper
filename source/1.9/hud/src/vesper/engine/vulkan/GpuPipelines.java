package vesper.engine.vulkan;

import static vesper.engine.vulkan.GpuStructs.*;
import static vesper.engine.vulkan.TerrainStructs.*;
import static vesper.engine.vulkan.VkStructs.*;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.LogicOp;
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryUtil;

/**
 * Vulkan pipelines and render passes for the game's RenderPipelines, made when first used. What cannot be drawn is refused
 * with the reason (problem()), never drawn differently.
 */
final class GpuPipelines implements AutoCloseable{
    /** A shader pair's modules, descriptor layout and pipeline layout. */
    record Layout(GpuShaders.Program program,long vertex,long fragment,long set,long pipeline){}
    /** RenderPipeline has no equals: the object itself is the key, as in the game's own backend. */
    private record Key(RenderPipeline pipeline,int color,boolean depth){}
    private record Pass(int color,boolean clearColor,boolean depth,boolean clearDepth){}

    private final GpuContext gpu;
    private final Map<GpuShaders.Program,Layout> layouts=new HashMap<>();
    private final Map<Key,Long> pipelines=new HashMap<>();
    private final Map<Pass,Long> passes=new HashMap<>();
    private final long name, fnShader, fnDestroyShader, fnSetLayout, fnDestroySetLayout, fnLayout, fnDestroyLayout, fnPipelines, fnDestroyPipeline,
            fnPass, fnDestroyPass;

    GpuPipelines(GpuContext gpu){
        this.gpu=gpu;
        name=gpu.c.cstr("main");
        fnShader=gpu.fn("vkCreateShaderModule"); fnDestroyShader=gpu.fn("vkDestroyShaderModule");
        fnSetLayout=gpu.fn("vkCreateDescriptorSetLayout"); fnDestroySetLayout=gpu.fn("vkDestroyDescriptorSetLayout");
        fnLayout=gpu.fn("vkCreatePipelineLayout"); fnDestroyLayout=gpu.fn("vkDestroyPipelineLayout");
        fnPipelines=gpu.fn("vkCreateGraphicsPipelines"); fnDestroyPipeline=gpu.fn("vkDestroyPipeline");
        fnPass=gpu.fn("vkCreateRenderPass"); fnDestroyPass=gpu.fn("vkDestroyRenderPass");
    }

    static GpuShaders.Program program(RenderPipeline p){
        return GpuShaders.find(p.getVertexShader().toString(),p.getFragmentShader().toString(),defines(p));
    }
    private static GpuShaders.Defines defines(RenderPipeline p){return new GpuShaders.Defines(p.getShaderDefines().comp_3103(),p.getShaderDefines().comp_3104());}

    /** Why this device cannot draw with `p`; null = it can. */
    static String problem(RenderPipeline p,GpuContext gpu){
        String shaders=GpuShaders.problem(p.getVertexShader().toString(),p.getFragmentShader().toString(),defines(p));
        if(shaders!=null)return shaders;
        GpuShaders.Program program=program(p);
        String vertices=unreadable(p.getVertexFormat(),program);
        if(vertices!=null)return vertices;
        if(p.getColorLogic()!=LogicOp.NONE&&!gpu.logicOp)return "this GPU has no colour logic operations";
        if(p.getPolygonMode()!=PolygonMode.FILL&&!gpu.wireframe)return "this GPU cannot draw wireframes";
        if(p.getVertexFormatMode()==VertexFormat.class_5596.field_63316){
            // Without a size from the vertex shader a point has none in Vulkan.
            if(!program.points())return "the shader sets no size for points";
            if(!gpu.largePoints)return "this GPU has no points larger than a pixel";
        }
        if(gpu.maxTexels==0&&program.textures().stream().anyMatch(t->t.shape()==GpuShaders.Shape.LIST))return "this GPU has no texel buffers of bytes";
        if(program.flat()&&!gpu.lastVertex)return "this GPU cannot take a triangle's colour from its last vertex";
        return null;
    }

    /** Why a shader cannot get its attributes from vertices of this format; null = it can. */
    static String unreadable(VertexFormat format,GpuShaders.Program program){
        int stride=format.getVertexSize();
        for(GpuShaders.Attribute a:program.attributes()){
            int at=attribute(format,a), align=a.kind().align;
            if(at<0)return "the vertex format has no "+a.name()+" as the shader needs it";
            // Vulkan's rule for every vertex, also for those after the first.
            if(at%align!=0||stride%align!=0)return a.name()+" at byte "+at+" of vertices of "+stride+" bytes is not always at a multiple of "+align;
        }
        return null;
    }

    /** Byte offset of an attribute (or that part of it) in the vertex format, -1 if it is not there in the expected form. */
    private static int attribute(VertexFormat format,GpuShaders.Attribute a){
        int i=format.getElementAttributeNames().indexOf(a.name());
        if(i<0)return -1;
        VertexFormatElement e=format.getElements().get(i);
        boolean fits=switch(a.kind()){
            case FLOAT3,BYTES_OF_3->e.type()==VertexFormatElement.Type.FLOAT&&e.count()==3;
            case FLOAT2->e.type()==VertexFormatElement.Type.FLOAT&&e.count()==2;
            case FLOAT1,BYTES_OF_1->e.type()==VertexFormatElement.Type.FLOAT&&e.count()==1;
            case COLOR->e.type()==VertexFormatElement.Type.UBYTE&&e.count()==4&&e.usage()==VertexFormatElement.Usage.COLOR;
            case SHORT2->e.type()==VertexFormatElement.Type.SHORT&&e.count()==2&&e.usage()==VertexFormatElement.Usage.UV;
            // Read as four bytes, which every GPU can; the fourth has to be the vertex's own.
            case NORMAL->e.type()==VertexFormatElement.Type.BYTE&&e.count()==3&&e.usage()==VertexFormatElement.Usage.NORMAL&&format.getOffset(e)+4<=format.getVertexSize();
        };
        return fits?format.getOffset(e)+a.from():-1;
    }

    Layout layout(GpuShaders.Program p){
        Layout l=layouts.get(p);
        if(l==null)layouts.put(p,l=createLayout(p));
        return l;
    }

    /** How many shader pairs have a layout, for the probes: they stay until the device closes, so a pair must not be made anew each time. */
    int layouts(){return layouts.size();}

    private long shader(int[] words){
        String problem=Spirv.problem(words);
        if(problem!=null)throw new IllegalStateException("shader: "+problem);
        long code=gpu.c.alloc(4L*words.length), info=gpu.struct(SMCI_SIZE,ST_SHADER_MODULE_CREATE_INFO);
        try{
            MemoryUtil.memIntBuffer(code,words.length).put(words);
            MemoryUtil.memPutLong(info+SMCI_CODE_SIZE,4L*words.length);
            MemoryUtil.memPutAddress(info+SMCI_CODE,code);
            return gpu.create(info,fnShader,"vkCreateShaderModule");
        }finally{
            gpu.c.release(info);
            gpu.c.release(code);
        }
    }

    private Layout createLayout(GpuShaders.Program p){
        int n=p.blocks().size()+p.textures().size(), i=0;
        long bindings=gpu.c.alloc((long)DSLB_SIZE*n), info=gpu.struct(DSLCI_SIZE,ST_DESCRIPTOR_SET_LAYOUT_CREATE_INFO),
                layout=gpu.struct(PLCI_SIZE,ST_PIPELINE_LAYOUT_CREATE_INFO), slot=gpu.c.alloc(8);
        long vertex=0, fragment=0, set=0;
        try{
            for(GpuShaders.Block b:p.blocks())binding(bindings+(long)DSLB_SIZE*i++,b.binding(),DESCRIPTOR_UNIFORM_BUFFER,b.stages());
            for(GpuShaders.Texture b:p.textures())
                binding(bindings+(long)DSLB_SIZE*i++,b.binding(),b.shape()==GpuShaders.Shape.LIST?DESCRIPTOR_UNIFORM_TEXEL_BUFFER:DESCRIPTOR_COMBINED_IMAGE_SAMPLER,b.stages());
            MemoryUtil.memPutInt(info+DSLCI_COUNT,n);
            MemoryUtil.memPutAddress(info+DSLCI_BINDINGS,bindings);
            vertex=shader(p.vertex());
            fragment=shader(p.fragment());
            set=gpu.create(info,fnSetLayout,"vkCreateDescriptorSetLayout");
            MemoryUtil.memPutLong(slot,set);
            MemoryUtil.memPutInt(layout+PLCI_SET_COUNT,1);
            MemoryUtil.memPutAddress(layout+PLCI_SETS,slot);
            return new Layout(p,vertex,fragment,set,gpu.create(layout,fnLayout,"vkCreatePipelineLayout"));
        }catch(RuntimeException e){
            destroy(vertex,fnDestroyShader);
            destroy(fragment,fnDestroyShader);
            destroy(set,fnDestroySetLayout);
            throw e;
        }finally{
            for(long m:new long[]{slot,layout,info,bindings})gpu.c.release(m);
        }
    }
    private static void binding(long at,int binding,int type,int stages){
        MemoryUtil.memPutInt(at+DSLB_BINDING,binding);
        MemoryUtil.memPutInt(at+DSLB_TYPE,type);
        MemoryUtil.memPutInt(at+DSLB_COUNT,1);
        MemoryUtil.memPutInt(at+DSLB_STAGES,stages);
    }
    private void destroy(long handle,long fn){if(handle!=0)gpu.c.pjpv(gpu.device,handle,0,fn);}

    /** Colour (and depth) in the GENERAL layout before and after; the encoder's barriers order it with everything else. */
    long pass(int color,boolean clearColor,boolean depth,boolean clearDepth){
        return passes.computeIfAbsent(new Pass(color,clearColor,depth,clearDepth),this::createPass);
    }
    private long createPass(Pass p){
        long attachments=gpu.c.alloc(2L*AD_SIZE), references=gpu.c.alloc(2L*AR_SIZE), subpass=gpu.c.alloc(SD_SIZE), info=gpu.struct(RPCI_SIZE,ST_RENDER_PASS_CREATE_INFO);
        try{
            int n=p.depth()?2:1;
            for(int i=0;i<n;i++){
                long a=attachments+(long)AD_SIZE*i;
                MemoryUtil.memPutInt(a+AD_FORMAT,i==0?p.color():FORMAT_D32_SFLOAT);
                MemoryUtil.memPutInt(a+AD_SAMPLES,SAMPLES_1);
                MemoryUtil.memPutInt(a+AD_LOAD,(i==0?p.clearColor():p.clearDepth())?LOAD_OP_CLEAR:LOAD_OP_LOAD);
                MemoryUtil.memPutInt(a+AD_STORE,STORE_OP_STORE);
                MemoryUtil.memPutInt(a+AD_STENCIL_LOAD,LOAD_OP_DONT_CARE);
                MemoryUtil.memPutInt(a+AD_STENCIL_STORE,STORE_OP_DONT_CARE);
                MemoryUtil.memPutInt(a+AD_INITIAL,LAYOUT_GENERAL);
                MemoryUtil.memPutInt(a+AD_FINAL,LAYOUT_GENERAL);
                MemoryUtil.memPutInt(references+(long)AR_SIZE*i+AR_ATTACHMENT,i);
                MemoryUtil.memPutInt(references+(long)AR_SIZE*i+AR_LAYOUT,LAYOUT_GENERAL);
            }
            MemoryUtil.memPutInt(subpass+SD_BIND_POINT,BIND_POINT_GRAPHICS);
            MemoryUtil.memPutInt(subpass+SD_COLOR_COUNT,1);
            MemoryUtil.memPutAddress(subpass+SD_COLORS,references);
            if(p.depth())MemoryUtil.memPutAddress(subpass+SD_DEPTH,references+AR_SIZE);
            MemoryUtil.memPutInt(info+RPCI_ATTACHMENT_COUNT,n);
            MemoryUtil.memPutAddress(info+RPCI_ATTACHMENTS,attachments);
            MemoryUtil.memPutInt(info+RPCI_SUBPASS_COUNT,1);
            MemoryUtil.memPutAddress(info+RPCI_SUBPASSES,subpass);
            return gpu.create(info,fnPass,"vkCreateRenderPass");
        }finally{
            for(long m:new long[]{info,subpass,references,attachments})gpu.c.release(m);
        }
    }

    long pipeline(RenderPipeline p,int color,boolean depth){
        Key key=new Key(p,color,depth);
        Long known=pipelines.get(key);
        if(known!=null)return known;
        String problem=problem(p,gpu);
        if(problem!=null)throw new GpuContext.Refused(p.getLocation()+": "+problem);
        long made=createPipeline(p,color,depth);
        pipelines.put(key,made);
        return made;
    }

    static int topology(VertexFormat.class_5596 mode){
        // LINES and QUADS come with an index buffer that makes triangles of them, as in the game's OpenGL backend.
        return switch(mode){
            case field_27377,field_27379,field_27382->TOPOLOGY_TRIANGLE_LIST;
            case field_29344->TOPOLOGY_LINE_LIST;
            case field_29345->TOPOLOGY_LINE_STRIP;
            case field_63316->TOPOLOGY_POINT_LIST;
            case field_27380->TOPOLOGY_TRIANGLE_STRIP;
            case field_27381->TOPOLOGY_TRIANGLE_FAN;
        };
    }
    static int compare(DepthTestFunction f){
        return switch(f){
            case NO_DEPTH_TEST->0;
            case EQUAL_DEPTH_TEST->COMPARE_EQUAL;
            case LEQUAL_DEPTH_TEST->COMPARE_LESS_OR_EQUAL;
            case LESS_DEPTH_TEST->COMPARE_LESS;
            case GREATER_DEPTH_TEST->COMPARE_GREATER;
        };
    }
    /** VkBlendFactor by the name both of the game's enums use. */
    static int factor(Enum<?> f){
        int i=List.of("ZERO","ONE","SRC_COLOR","ONE_MINUS_SRC_COLOR","DST_COLOR","ONE_MINUS_DST_COLOR","SRC_ALPHA","ONE_MINUS_SRC_ALPHA",
                "DST_ALPHA","ONE_MINUS_DST_ALPHA","CONSTANT_COLOR","ONE_MINUS_CONSTANT_COLOR","CONSTANT_ALPHA","ONE_MINUS_CONSTANT_ALPHA",
                "SRC_ALPHA_SATURATE").indexOf(f.name());
        if(i<0)throw new GpuContext.Refused("blend factor "+f);
        return i;
    }

    private long createPipeline(RenderPipeline p,int color,boolean depth){
        Layout l=layout(program(p));
        List<GpuShaders.Attribute> attributes=l.program().attributes();
        int n=attributes.size();
        long stages=gpu.c.alloc(2L*PSS_SIZE), binding=gpu.c.alloc(VIB_SIZE), attrs=gpu.c.alloc((long)VIA_SIZE*Math.max(1,n)), vi=gpu.struct(PVI_SIZE,ST_PIPELINE_VERTEX_INPUT),
                ia=gpu.struct(PIA_SIZE,ST_PIPELINE_INPUT_ASSEMBLY), vp=gpu.struct(PVS_SIZE,ST_PIPELINE_VIEWPORT), rs=gpu.struct(PRS_SIZE,ST_PIPELINE_RASTERIZATION),
                ms=gpu.struct(PMS_SIZE,ST_PIPELINE_MULTISAMPLE), ds=gpu.struct(PDS_SIZE,ST_PIPELINE_DEPTH_STENCIL), blend=gpu.c.alloc(PCBA_SIZE),
                cb=gpu.struct(PCB_SIZE,ST_PIPELINE_COLOR_BLEND), states=gpu.c.alloc(8), dynamic=gpu.struct(PDY_SIZE,ST_PIPELINE_DYNAMIC),
                info=gpu.struct(GPCI_SIZE,ST_GRAPHICS_PIPELINE_CREATE_INFO), out=gpu.c.alloc(8), provoking=gpu.struct(PVS2_SIZE,ST_PROVOKING_STATE),
                lines=gpu.struct(LRS_SIZE,ST_LINE_STATE);
        try{
            for(int i=0;i<2;i++){
                long s=stages+(long)PSS_SIZE*i;
                MemoryUtil.memPutInt(s,ST_PIPELINE_SHADER_STAGE);
                MemoryUtil.memPutInt(s+PSS_STAGE,i==0?SHADER_STAGE_VERTEX:SHADER_STAGE_FRAGMENT);
                MemoryUtil.memPutLong(s+PSS_MODULE,i==0?l.vertex():l.fragment());
                MemoryUtil.memPutAddress(s+PSS_NAME,name);
            }
            MemoryUtil.memPutInt(binding+VIB_STRIDE,p.getVertexFormat().getVertexSize());
            MemoryUtil.memPutInt(binding+VIB_RATE,INPUT_RATE_VERTEX);
            for(int i=0;i<n;i++){
                GpuShaders.Attribute a=attributes.get(i);
                long at=attrs+(long)VIA_SIZE*i;
                MemoryUtil.memPutInt(at+VIA_LOCATION,a.location());
                MemoryUtil.memPutInt(at+VIA_FORMAT,switch(a.kind()){
                    case FLOAT3->FORMAT_R32G32B32_SFLOAT;
                    case FLOAT2->FORMAT_R32G32_SFLOAT;
                    case FLOAT1->FORMAT_R32_SFLOAT;
                    case COLOR->FORMAT_R8G8B8A8_UNORM;
                    case SHORT2->FORMAT_R16G16_SINT;
                    case NORMAL->FORMAT_R8G8B8A8_SNORM;
                    case BYTES_OF_1,BYTES_OF_3->FORMAT_R8G8B8A8_SINT;
                });
                MemoryUtil.memPutInt(at+VIA_OFFSET,attribute(p.getVertexFormat(),a));
            }
            // Some shaders make their vertices from the vertex number alone.
            MemoryUtil.memPutInt(vi+PVI_BINDING_COUNT,n>0?1:0);
            MemoryUtil.memPutAddress(vi+PVI_BINDINGS,binding);
            MemoryUtil.memPutInt(vi+PVI_ATTRIBUTE_COUNT,n);
            MemoryUtil.memPutAddress(vi+PVI_ATTRIBUTES,attrs);
            MemoryUtil.memPutInt(ia+PIA_TOPOLOGY,topology(p.getVertexFormatMode()));
            MemoryUtil.memPutInt(vp+PVS_VIEWPORT_COUNT,1);
            MemoryUtil.memPutInt(vp+PVS_SCISSOR_COUNT,1);
            MemoryUtil.memPutInt(rs+PRS_POLYGON,p.getPolygonMode()==PolygonMode.FILL?POLYGON_FILL:POLYGON_LINE);
            MemoryUtil.memPutInt(rs+PRS_CULL,p.isCull()?CULL_BACK:CULL_NONE);
            // OpenGL's counter-clockwise. The rows are the same (GpuShaders), but Vulkan counts them downwards and so sees it turn the other way.
            MemoryUtil.memPutInt(rs+PRS_FRONT,FRONT_CW);
            if(p.getDepthBiasConstant()!=0||p.getDepthBiasScaleFactor()!=0){
                MemoryUtil.memPutInt(rs+PRS_BIAS,VK_TRUE);
                MemoryUtil.memPutFloat(rs+PRS_BIAS_CONSTANT,p.getDepthBiasConstant());
                MemoryUtil.memPutFloat(rs+PRS_BIAS_SLOPE,p.getDepthBiasScaleFactor());
            }
            long last=rs;
            if(l.program().flat()){
                MemoryUtil.memPutInt(provoking+PVS2_MODE,PROVOKING_LAST);
                MemoryUtil.memPutAddress(last+NEXT,provoking);
                last=provoking;
            }
            int topology=topology(p.getVertexFormatMode());
            // OpenGL's rule for which pixels a thin line covers. Without the extension the driver has its own, a pixel beside at most.
            if(gpu.bresenham&&(p.getPolygonMode()!=PolygonMode.FILL||topology==TOPOLOGY_LINE_LIST||topology==TOPOLOGY_LINE_STRIP)){
                MemoryUtil.memPutInt(lines+LRS_MODE,LINES_BRESENHAM);
                MemoryUtil.memPutAddress(last+NEXT,lines);
            }
            MemoryUtil.memPutFloat(rs+PRS_LINE_WIDTH,1f);
            MemoryUtil.memPutInt(ms+PMS_SAMPLES,SAMPLES_1);
            // Without a test nothing is written either, in both APIs.
            if(p.getDepthTestFunction()!=DepthTestFunction.NO_DEPTH_TEST){
                MemoryUtil.memPutInt(ds+PDS_TEST,VK_TRUE);
                MemoryUtil.memPutInt(ds+PDS_WRITE,p.isWriteDepth()?VK_TRUE:0);
                MemoryUtil.memPutInt(ds+PDS_COMPARE,compare(p.getDepthTestFunction()));
            }
            MemoryUtil.memPutFloat(ds+PDS_MAX_BOUNDS,1f);
            MemoryUtil.memPutInt(blend+PCBA_WRITE_MASK,(p.isWriteColor()?0x7:0)|(p.isWriteAlpha()?0x8:0));
            if(p.getBlendFunction().isPresent()){
                BlendFunction f=p.getBlendFunction().get();
                MemoryUtil.memPutInt(blend+PCBA_ENABLE,VK_TRUE);
                MemoryUtil.memPutInt(blend+PCBA_SRC_COLOR,factor(f.sourceColor()));
                MemoryUtil.memPutInt(blend+PCBA_DST_COLOR,factor(f.destColor()));
                MemoryUtil.memPutInt(blend+PCBA_SRC_ALPHA,factor(f.sourceAlpha()));
                MemoryUtil.memPutInt(blend+PCBA_DST_ALPHA,factor(f.destAlpha()));
            }
            if(p.getColorLogic()!=LogicOp.NONE){
                MemoryUtil.memPutInt(cb+PCB_LOGIC_ENABLE,VK_TRUE);
                MemoryUtil.memPutInt(cb+PCB_LOGIC_OP,LOGIC_OP_OR_REVERSE);
            }
            MemoryUtil.memPutInt(cb+PCB_ATTACHMENT_COUNT,1);
            MemoryUtil.memPutAddress(cb+PCB_ATTACHMENTS,blend);
            MemoryUtil.memPutInt(states,DYNAMIC_VIEWPORT);
            MemoryUtil.memPutInt(states+4,DYNAMIC_SCISSOR);
            MemoryUtil.memPutInt(dynamic+PDY_COUNT,2);
            MemoryUtil.memPutAddress(dynamic+PDY_STATES,states);
            MemoryUtil.memPutInt(info+GPCI_STAGE_COUNT,2);
            MemoryUtil.memPutAddress(info+GPCI_STAGES,stages);
            MemoryUtil.memPutAddress(info+GPCI_VERTEX_INPUT,vi);
            MemoryUtil.memPutAddress(info+GPCI_INPUT_ASSEMBLY,ia);
            MemoryUtil.memPutAddress(info+GPCI_VIEWPORT,vp);
            MemoryUtil.memPutAddress(info+GPCI_RASTERIZATION,rs);
            MemoryUtil.memPutAddress(info+GPCI_MULTISAMPLE,ms);
            MemoryUtil.memPutAddress(info+GPCI_DEPTH_STENCIL,ds);
            MemoryUtil.memPutAddress(info+GPCI_COLOR_BLEND,cb);
            MemoryUtil.memPutAddress(info+GPCI_DYNAMIC,dynamic);
            MemoryUtil.memPutLong(info+GPCI_LAYOUT,l.pipeline());
            // Fits every pass with the same formats, whether that clears or not.
            MemoryUtil.memPutLong(info+GPCI_RENDER_PASS,pass(color,false,depth,false));
            MemoryUtil.memPutInt(info+GPCI_BASE_INDEX,-1);
            gpu.check(gpu.result("vkCreateGraphicsPipelines",()->gpu.t.pjipppi(gpu.device,0,1,info,0,out,fnPipelines)),"vkCreateGraphicsPipelines ("+p.getLocation()+")");
            return MemoryUtil.memGetLong(out);
        }finally{
            for(long m:new long[]{lines,provoking,out,info,dynamic,states,cb,blend,ds,ms,rs,vp,ia,vi,attrs,binding,stages})gpu.c.release(m);
        }
    }

    /** Forgets every pipeline (the game does this when its shaders are loaded again). */
    void clear(){
        List<Long> old=List.copyOf(pipelines.values());
        pipelines.clear();
        gpu.later(()->old.forEach(p->destroy(p,fnDestroyPipeline)));
    }

    @Override public void close(){
        clear();
        List<Layout> old=List.copyOf(layouts.values());
        List<Long> oldPasses=List.copyOf(passes.values());
        layouts.clear();
        passes.clear();
        gpu.later(()->{
            for(Layout l:old){
                destroy(l.pipeline(),fnDestroyLayout);
                destroy(l.set(),fnDestroySetLayout);
                destroy(l.vertex(),fnDestroyShader);
                destroy(l.fragment(),fnDestroyShader);
            }
            oldPasses.forEach(p->destroy(p,fnDestroyPass));
        });
    }
}
