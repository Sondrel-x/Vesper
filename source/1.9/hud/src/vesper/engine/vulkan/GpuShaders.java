package vesper.engine.vulkan;

import static vesper.engine.vulkan.Spirv.*;

import java.util.List;
import java.util.Map;

/**
 * Vesper's own SPIR-V for game shaders, by the name a RenderPipeline gives them. The first step knows the three plainest
 * ones, which differ only in having a texture; every other name is refused by GpuPipelines. Written from the
 * SPIR-V specification and what the game's pipelines ask for (their uniform blocks, sampler and attribute names).
 *
 * Only two things differ from OpenGL. Clip-space depth runs from 0 to w instead of -w to w, so the vertex shader ends with
 * z = (z + w) / 2. And y needs nothing: row 0 of an image is y = -1 in both, so everything drawn into a texture, copied from
 * it or sampled again has the same rows as in OpenGL. Only showing a picture in a window has to turn it over.
 */
final class GpuShaders{
    private GpuShaders(){}

    /** A uniform block: its binding, how many bytes the shaders read, and which stages do. */
    record Block(String name,int binding,int bytes,int stages){}
    record Texture(String name,int binding){}
    /** The place of a vertex attribute and what it must be in the vertex format. */
    record Attribute(String name,int location,Kind kind){}
    enum Kind{FLOAT3,FLOAT2,COLOR}
    record Program(String name,int[] vertex,int[] fragment,List<Block> blocks,List<Texture> textures,List<Attribute> attributes){}

    private static final int BOTH=TerrainStructs.SHADER_STAGE_VERTEX|TerrainStructs.SHADER_STAGE_FRAGMENT;
    static final Block TRANSFORMS=new Block("DynamicTransforms",0,80,BOTH), PROJECTION=new Block("Projection",1,64,TerrainStructs.SHADER_STAGE_VERTEX);
    static final Texture TEXTURE=new Texture("Sampler0",2);

    private static final Map<String,Program> PROGRAMS=Map.of(
            "minecraft:core/position_tex_color",program("minecraft:core/position_tex_color",true),
            "minecraft:core/position_color",program("minecraft:core/position_color",false),
            "minecraft:core/gui",program("minecraft:core/gui",false));

    static java.util.Collection<Program> all(){return PROGRAMS.values();}
    /** Null when there is no Vulkan version of this pair of shaders. */
    static Program find(String vertex,String fragment){return vertex.equals(fragment)?PROGRAMS.get(vertex):null;}

    private static Program program(String name,boolean textured){
        Attribute position=new Attribute("Position",0,Kind.FLOAT3), color=new Attribute("Color",1,Kind.COLOR), uv=new Attribute("UV0",2,Kind.FLOAT2);
        return new Program(name,vertex(textured),fragment(textured),List.of(TRANSFORMS,PROJECTION),textured?List.of(TEXTURE):List.of(),
                textured?List.of(position,color,uv):List.of(position,color));
    }

    /** A uniform block of a matrix and, if asked, a vector behind it. */
    private static void block(Builder b,int struct,int variable,int binding,boolean vector){
        Builder.op(b.decorations,OP_DECORATE,struct,DEC_BLOCK);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,0,DEC_COL_MAJOR);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,0,DEC_OFFSET,0);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,0,DEC_MATRIX_STRIDE,16);
        if(vector)Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,1,DEC_OFFSET,64);
        Builder.op(b.decorations,OP_DECORATE,variable,DEC_DESCRIPTOR_SET,0);
        Builder.op(b.decorations,OP_DECORATE,variable,DEC_BINDING,binding);
    }

    /** position = projection * model view * (Position, 1), with Vulkan's depth range; colour and texture position handed on. */
    static int[] vertex(boolean textured){
        Builder b=new Builder();
        head(b,0);
        int tVoid=b.id(), tFn=b.id(), tFloat=b.id(), tVec2=b.id(), tVec3=b.id(), tVec4=b.id(), tMat4=b.id(), tInt=b.id(), cI0=b.id(),
                cOne=b.id(), cHalf=b.id(), tTransforms=b.id(), pTransforms=b.id(), transforms=b.id(), tProjection=b.id(), pProjection=b.id(),
                projection=b.id(), pMat=b.id(), pInVec3=b.id(), pInVec4=b.id(), inPos=b.id(), inColor=b.id(), pOutVec4=b.id(), outPos=b.id(),
                outColor=b.id(), pInVec2=b.id(), pOutVec2=b.id(), inUv=b.id(), outUv=b.id(), main=b.id();
        int[] io=textured?new int[]{inPos,inColor,inUv,outPos,outColor,outUv}:new int[]{inPos,inColor,outPos,outColor};
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{MODEL_VERTEX,main},string("main"),io));
        block(b,tTransforms,transforms,TRANSFORMS.binding(),true);
        block(b,tProjection,projection,PROJECTION.binding(),false);
        Builder.op(b.decorations,OP_DECORATE,outPos,DEC_BUILTIN,BUILTIN_POSITION);
        Builder.op(b.decorations,OP_DECORATE,inPos,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,inColor,DEC_LOCATION,1);
        Builder.op(b.decorations,OP_DECORATE,outColor,DEC_LOCATION,0);
        if(textured){
            Builder.op(b.decorations,OP_DECORATE,inUv,DEC_LOCATION,2);
            Builder.op(b.decorations,OP_DECORATE,outUv,DEC_LOCATION,1);
        }
        List<Integer> g=b.globals;
        types(g,tVoid,tFn,tFloat,tVec2,tVec3,tVec4,tMat4,tInt);
        Builder.op(g,OP_CONSTANT,tInt,cI0,0);
        Builder.op(g,OP_CONSTANT,tFloat,cOne,f(1f));
        Builder.op(g,OP_CONSTANT,tFloat,cHalf,f(0.5f));
        Builder.op(g,OP_TYPE_STRUCT,tTransforms,tMat4,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pTransforms,SC_UNIFORM,tTransforms);
        Builder.op(g,OP_VARIABLE,pTransforms,transforms,SC_UNIFORM);
        Builder.op(g,OP_TYPE_STRUCT,tProjection,tMat4);
        Builder.op(g,OP_TYPE_POINTER,pProjection,SC_UNIFORM,tProjection);
        Builder.op(g,OP_VARIABLE,pProjection,projection,SC_UNIFORM);
        Builder.op(g,OP_TYPE_POINTER,pMat,SC_UNIFORM,tMat4);
        Builder.op(g,OP_TYPE_POINTER,pInVec3,SC_INPUT,tVec3);
        Builder.op(g,OP_TYPE_POINTER,pInVec4,SC_INPUT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pOutVec4,SC_OUTPUT,tVec4);
        Builder.op(g,OP_VARIABLE,pInVec3,inPos,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec4,inColor,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pOutVec4,outPos,SC_OUTPUT);
        Builder.op(g,OP_VARIABLE,pOutVec4,outColor,SC_OUTPUT);
        if(textured){
            Builder.op(g,OP_TYPE_POINTER,pInVec2,SC_INPUT,tVec2);
            Builder.op(g,OP_TYPE_POINTER,pOutVec2,SC_OUTPUT,tVec2);
            Builder.op(g,OP_VARIABLE,pInVec2,inUv,SC_INPUT);
            Builder.op(g,OP_VARIABLE,pOutVec2,outUv,SC_OUTPUT);
        }
        Builder.op(b.code,OP_FUNCTION,tVoid,main,0,tFn);
        Builder.op(b.code,OP_LABEL,b.id());
        int proj=b.val(OP_LOAD,tMat4,b.val(OP_ACCESS_CHAIN,pMat,projection,cI0));
        int view=b.val(OP_LOAD,tMat4,b.val(OP_ACCESS_CHAIN,pMat,transforms,cI0));
        int both=b.val(OP_MATRIX_TIMES_MATRIX,tMat4,proj,view);
        int at=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,b.val(OP_LOAD,tVec3,inPos),cOne);
        int clip=b.val(OP_MATRIX_TIMES_VECTOR,tVec4,both,at);
        int x=b.val(OP_COMPOSITE_EXTRACT,tFloat,clip,0), y=b.val(OP_COMPOSITE_EXTRACT,tFloat,clip,1), z=b.val(OP_COMPOSITE_EXTRACT,tFloat,clip,2),
                w=b.val(OP_COMPOSITE_EXTRACT,tFloat,clip,3);
        int depth=b.val(OP_FMUL,tFloat,b.val(OP_FADD,tFloat,z,w),cHalf);
        Builder.op(b.code,OP_STORE,outPos,b.val(OP_COMPOSITE_CONSTRUCT,tVec4,x,y,depth,w));
        Builder.op(b.code,OP_STORE,outColor,b.val(OP_LOAD,tVec4,inColor));
        if(textured)Builder.op(b.code,OP_STORE,outUv,b.val(OP_LOAD,tVec2,inUv));
        Builder.op(b.code,OP_RETURN);
        Builder.op(b.code,OP_FUNCTION_END);
        return b.words();
    }

    /** Vertex colour, times the texture if there is one; nothing where that has no alpha; times the colour modulator. */
    static int[] fragment(boolean textured){
        Builder b=new Builder();
        head(b,0);
        int tVoid=b.id(), tFn=b.id(), tFloat=b.id(), tVec2=b.id(), tVec3=b.id(), tVec4=b.id(), tMat4=b.id(), tInt=b.id(), cI1=b.id(),
                cZero=b.id(), tBool=b.id(), tTransforms=b.id(), pTransforms=b.id(), transforms=b.id(), pVec4=b.id(), pInVec4=b.id(),
                inColor=b.id(), pOutVec4=b.id(), outColor=b.id(), pInVec2=b.id(), inUv=b.id(), tImage=b.id(), tSampled=b.id(), pSampled=b.id(),
                sampler=b.id(), main=b.id();
        int[] io=textured?new int[]{inColor,inUv,outColor}:new int[]{inColor,outColor};
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{MODEL_FRAGMENT,main},string("main"),io));
        Builder.op(b.modes,OP_EXECUTION_MODE,main,MODE_ORIGIN_UPPER_LEFT);
        block(b,tTransforms,transforms,TRANSFORMS.binding(),true);
        Builder.op(b.decorations,OP_DECORATE,inColor,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,outColor,DEC_LOCATION,0);
        if(textured){
            Builder.op(b.decorations,OP_DECORATE,inUv,DEC_LOCATION,1);
            texture(b,sampler,TEXTURE.binding());
        }
        List<Integer> g=b.globals;
        types(g,tVoid,tFn,tFloat,tVec2,tVec3,tVec4,tMat4,tInt);
        Builder.op(g,OP_CONSTANT,tInt,cI1,1);
        Builder.op(g,OP_CONSTANT,tFloat,cZero,f(0f));
        Builder.op(g,OP_TYPE_BOOL,tBool);
        Builder.op(g,OP_TYPE_STRUCT,tTransforms,tMat4,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pTransforms,SC_UNIFORM,tTransforms);
        Builder.op(g,OP_VARIABLE,pTransforms,transforms,SC_UNIFORM);
        Builder.op(g,OP_TYPE_POINTER,pVec4,SC_UNIFORM,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pInVec4,SC_INPUT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pOutVec4,SC_OUTPUT,tVec4);
        Builder.op(g,OP_VARIABLE,pInVec4,inColor,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pOutVec4,outColor,SC_OUTPUT);
        if(textured){
            Builder.op(g,OP_TYPE_POINTER,pInVec2,SC_INPUT,tVec2);
            Builder.op(g,OP_VARIABLE,pInVec2,inUv,SC_INPUT);
            sampled2D(g,tFloat,tImage,tSampled,pSampled,sampler);
        }
        Builder.op(b.code,OP_FUNCTION,tVoid,main,0,tFn);
        Builder.op(b.code,OP_LABEL,b.id());
        int color=b.val(OP_LOAD,tVec4,inColor);
        if(textured){
            int texel=b.val(OP_IMAGE_SAMPLE_IMPLICIT_LOD,tVec4,b.val(OP_LOAD,tSampled,sampler),b.val(OP_LOAD,tVec2,inUv));
            color=b.val(OP_FMUL,tVec4,texel,color);
        }
        int invisible=b.val(OP_FORD_EQUAL,tBool,b.val(OP_COMPOSITE_EXTRACT,tFloat,color,3),cZero);
        int kill=b.id(), merge=b.id();
        Builder.op(b.code,OP_SELECTION_MERGE,merge,0);
        Builder.op(b.code,OP_BRANCH_CONDITIONAL,invisible,kill,merge);
        Builder.op(b.code,OP_LABEL,kill);
        Builder.op(b.code,OP_KILL);
        Builder.op(b.code,OP_LABEL,merge);
        int modulator=b.val(OP_LOAD,tVec4,b.val(OP_ACCESS_CHAIN,pVec4,transforms,cI1));
        Builder.op(b.code,OP_STORE,outColor,b.val(OP_FMUL,tVec4,color,modulator));
        Builder.op(b.code,OP_RETURN);
        Builder.op(b.code,OP_FUNCTION_END);
        return b.words();
    }

    private static void types(List<Integer> g,int tVoid,int tFn,int tFloat,int tVec2,int tVec3,int tVec4,int tMat4,int tInt){
        Builder.op(g,OP_TYPE_VOID,tVoid);
        Builder.op(g,OP_TYPE_FUNCTION,tFn,tVoid);
        Builder.op(g,OP_TYPE_FLOAT,tFloat,32);
        Builder.op(g,OP_TYPE_VECTOR,tVec2,tFloat,2);
        Builder.op(g,OP_TYPE_VECTOR,tVec3,tFloat,3);
        Builder.op(g,OP_TYPE_VECTOR,tVec4,tFloat,4);
        Builder.op(g,OP_TYPE_MATRIX,tMat4,tVec4,4);
        Builder.op(g,OP_TYPE_INT,tInt,32,1);
    }
}
