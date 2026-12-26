package vesper.engine.vulkan;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * vkterrain's two shaders, assembled as SPIR-V 1.0 words in plain Java (the game ships no shader compiler, and a
 * checked-in binary could not be reviewed). Written from the SPIR-V specification only.
 *
 * Push constants (one range, vertex + fragment, 128 bytes): mat4 clip at 0 (camera-relative clip matrix, already
 * converted to Vulkan clip space), vec4 region at 64 (xyz = region origin minus camera in blocks, w = alpha cutoff),
 * vec4 fogColor at 80 (a = strength), vec4 fogRange at 96 (environmental start, end, render distance start, end),
 * vec4 filter at 112 (xy = size of an atlas texel, z = 1 for supersampling).
 * Descriptors: binding 0 = block atlas (fragment), binding 1 = the 16x16 lightmap, linear and clamped (vertex).
 *
 * Vertex:
 *   in vec3 pos (loc 0, region-local blocks); in vec4 color (loc 1, RGBA8 unorm); in vec2 uv (loc 2);
 *   in vec2 light (loc 3, vanilla's short2 light coordinate, 16 per level, read as R16G16_UNORM)
 *   the vertex relative to the camera is pos + region.xyz: transformed by clip, and measured for fog in two ways,
 *   straight (vDistance.x) and as the larger of horizontal and vertical (vDistance.y)
 *   the lightmap is read at the middle of the light level's texel and tints the vertex colour
 *   in float fade (loc 4, per instance: one value per section, 1 = fully visible), handed on unchanged
 * Fragment:
 *   the atlas is sampled with a linear sampler at a moved position: inside a texel at its middle, so the texel's own colour
 *   comes back, and across an edge over the width of one screen pixel, so edges are smooth. Mip levels follow the unmoved
 *   position. With supersampling, texels smaller than a pixel (fading in from one to two texels a pixel) are the mean of
 *   four samples in a rotated grid, on the two nearest mip levels of the geometric mean of both derivatives.
 *   That colour times vertex colour; mixed with the fog colour (its strength times the texel's alpha as alpha) by how far
 *   the section has faded in; discarded below the cutoff; then blended towards the fog colour by the stronger of
 *   the two fogs, each rising linearly from start to end (0 up to start is decided first, then 1 from end on, so equal
 *   or swapped ends are defined), times the fog colour's strength. Alpha is left alone.
 * SharedLightProbe compares the result with the game's own terrain shader, pixel by pixel.
 */
public final class Spirv{
    private Spirv(){}

    public static final int MAGIC=0x07230203, VERSION_1_0=0x00010000;
    /** Push constant block in bytes (mat4 + 4 vec4); every Vulkan device allows at least 128. */
    public static final int PUSH_BYTES=128, PUSH_REGION_OFFSET=64, PUSH_FOG_OFFSET=80, PUSH_FILTER_OFFSET=112;

    // Opcodes (SPIR-V specification, section 3.32).
    static final int OP_EXT_INST_IMPORT=11, OP_EXT_INST=12, OP_MEMORY_MODEL=14, OP_ENTRY_POINT=15, OP_EXECUTION_MODE=16,
            OP_CAPABILITY=17, OP_TYPE_VOID=19, OP_TYPE_BOOL=20, OP_TYPE_INT=21, OP_TYPE_FLOAT=22, OP_TYPE_VECTOR=23,
            OP_TYPE_MATRIX=24, OP_TYPE_IMAGE=25, OP_TYPE_SAMPLED_IMAGE=27, OP_TYPE_STRUCT=30, OP_TYPE_POINTER=32,
            OP_TYPE_FUNCTION=33, OP_CONSTANT=43, OP_FUNCTION=54, OP_FUNCTION_END=56, OP_VARIABLE=59, OP_LOAD=61,
            OP_STORE=62, OP_ACCESS_CHAIN=65, OP_DECORATE=71, OP_MEMBER_DECORATE=72, OP_VECTOR_SHUFFLE=79,
            OP_COMPOSITE_CONSTRUCT=80, OP_COMPOSITE_EXTRACT=81, OP_IMAGE_SAMPLE_IMPLICIT_LOD=87,
            OP_IMAGE_SAMPLE_EXPLICIT_LOD=88, OP_FADD=129, OP_FSUB=131, OP_FMUL=133, OP_FDIV=136,
            OP_VECTOR_TIMES_SCALAR=142, OP_MATRIX_TIMES_VECTOR=145, OP_MATRIX_TIMES_MATRIX=146, OP_SELECT=169, OP_FORD_EQUAL=180, OP_FORD_LESS_THAN=184,
            OP_FORD_LESS_EQUAL=188, OP_FORD_GREATER_EQUAL=190, OP_DPDX=207, OP_DPDY=208, OP_PHI=245, OP_SELECTION_MERGE=247, OP_LABEL=248,
            OP_BRANCH=249, OP_BRANCH_CONDITIONAL=250, OP_KILL=252, OP_RETURN=253;
    // Used by ShaderCode only.
    static final int OP_TYPE_ARRAY=28, OP_CONSTANT_COMPOSITE=44, OP_IMAGE_FETCH=95, OP_IMAGE=100, OP_CONVERT_S_TO_F=111, OP_FNEGATE=127,
            OP_IADD=128, OP_ISUB=130, OP_IMUL=132, OP_SDIV=135, OP_SREM=138, OP_VECTOR_TIMES_MATRIX=144, OP_DOT=148, OP_IEQUAL=170,
            OP_SHIFT_RIGHT=195, OP_SHIFT_LEFT=196, OP_BITWISE_OR=197, OP_BITWISE_AND=199, OP_BITCAST=124, OP_LOOP_MERGE=246;
    // Enumerants.
    static final int CAP_SHADER=1, ADDRESSING_LOGICAL=0, MEMORY_GLSL450=1, MODEL_VERTEX=0, MODEL_FRAGMENT=4,
            MODE_ORIGIN_UPPER_LEFT=7, SC_UNIFORM_CONSTANT=0, SC_INPUT=1, SC_UNIFORM=2, SC_OUTPUT=3, SC_PUSH_CONSTANT=9, DEC_BLOCK=2,
            DEC_COL_MAJOR=5, DEC_MATRIX_STRIDE=7, DEC_BUILTIN=11, DEC_FLAT=14, DEC_LOCATION=30, DEC_BINDING=33, DEC_DESCRIPTOR_SET=34,
            DEC_OFFSET=35, BUILTIN_POSITION=0, DIM_2D=1, IMAGE_OPERAND_LOD=2, IMAGE_OPERAND_GRAD=4, GLSL_ROUND=1, GLSL_FABS=4,
            GLSL_FLOOR=8, GLSL_LOG2=30, GLSL_SQRT=31, GLSL_FMIN=37, GLSL_FMAX=40, GLSL_FCLAMP=43, GLSL_FMIX=46, GLSL_SMOOTHSTEP=49, GLSL_LENGTH=66;
    static final int CAP_SAMPLED_BUFFER=46, SC_PRIVATE=6,BUILTIN_POINT_SIZE=1, BUILTIN_FRAG_COORD=15, BUILTIN_FRONT_FACING=17,
            BUILTIN_VERTEX_INDEX=42, DIM_CUBE=3, DIM_BUFFER=5, GLSL_FRACT=10, GLSL_SIN=13, GLSL_COS=14, GLSL_NORMALIZE=69;
    /** Opcodes whose result id is word 1 (types, labels, imports); value instructions have type at 1 and result at 2. */
    static final Set<Integer> RESULT_AT_1=Set.of(OP_EXT_INST_IMPORT,OP_TYPE_VOID,OP_TYPE_BOOL,OP_TYPE_INT,OP_TYPE_FLOAT,
            OP_TYPE_VECTOR,OP_TYPE_MATRIX,OP_TYPE_IMAGE,OP_TYPE_SAMPLED_IMAGE,OP_TYPE_STRUCT,OP_TYPE_POINTER,
            OP_TYPE_FUNCTION,OP_TYPE_ARRAY,OP_LABEL);
    static final Set<Integer> RESULT_AT_2=Set.of(OP_EXT_INST,OP_CONSTANT,OP_FUNCTION,OP_VARIABLE,OP_LOAD,OP_ACCESS_CHAIN,
            OP_VECTOR_SHUFFLE,OP_COMPOSITE_CONSTRUCT,OP_COMPOSITE_EXTRACT,OP_IMAGE_SAMPLE_IMPLICIT_LOD,
            OP_IMAGE_SAMPLE_EXPLICIT_LOD,OP_FADD,OP_FSUB,OP_FMUL,OP_FDIV,OP_VECTOR_TIMES_SCALAR,OP_MATRIX_TIMES_VECTOR,
            OP_MATRIX_TIMES_MATRIX,OP_SELECT,OP_FORD_EQUAL,OP_FORD_LESS_THAN,OP_FORD_LESS_EQUAL,OP_FORD_GREATER_EQUAL,OP_DPDX,OP_DPDY,OP_PHI,
            OP_CONSTANT_COMPOSITE,OP_IMAGE_FETCH,OP_IMAGE,OP_CONVERT_S_TO_F,OP_FNEGATE,OP_IADD,OP_ISUB,OP_IMUL,OP_SDIV,OP_SREM,OP_VECTOR_TIMES_MATRIX,
            OP_DOT,OP_IEQUAL,OP_SHIFT_RIGHT,OP_SHIFT_LEFT,OP_BITWISE_OR,OP_BITWISE_AND,OP_BITCAST);

    /** Module builder: one word list per logical-layout section, emitted in the specification's order. */
    static final class Builder{
        private int next=1;
        final List<Integer> preamble=new ArrayList<>(), entries=new ArrayList<>(), modes=new ArrayList<>(),
                decorations=new ArrayList<>(), globals=new ArrayList<>(), code=new ArrayList<>();
        int id(){return next++;}
        static void op(List<Integer> to,int opcode,int... operands){
            to.add((operands.length+1)<<16|opcode);
            for(int o:operands)to.add(o);
        }
        /** A value instruction in the function body: allocates and returns its result id. */
        int val(int opcode,int type,int... operands){
            int r=id();
            int[] all=new int[operands.length+2];
            all[0]=type;
            all[1]=r;
            System.arraycopy(operands,0,all,2,operands.length);
            op(code,opcode,all);
            return r;
        }
        int[] words(){
            List<Integer> all=new ArrayList<>();
            all.add(MAGIC);all.add(VERSION_1_0);all.add(0);all.add(next);all.add(0);
            all.addAll(preamble);all.addAll(entries);all.addAll(modes);all.addAll(decorations);all.addAll(globals);all.addAll(code);
            int[] out=new int[all.size()];
            for(int i=0;i<out.length;i++)out[i]=all.get(i);
            return out;
        }
    }

    /** A literal string: UTF-8, NUL-terminated, zero-padded to whole little-endian words. */
    public static int[] string(String s){
        byte[] b=s.getBytes(StandardCharsets.UTF_8);
        int[] w=new int[b.length/4+1];
        for(int i=0;i<b.length;i++)w[i/4]|=(b[i]&0xFF)<<(8*(i%4));
        return w;
    }
    static int[] cat(int[]... parts){
        int n=0;
        for(int[] p:parts)n+=p.length;
        int[] out=new int[n];
        int at=0;
        for(int[] p:parts){System.arraycopy(p,0,out,at,p.length);at+=p.length;}
        return out;
    }
    static int f(float v){return Float.floatToRawIntBits(v);}

    static void head(Builder b,int glsl){
        Builder.op(b.preamble,OP_CAPABILITY,CAP_SHADER);
        if(glsl!=0)Builder.op(b.preamble,OP_EXT_INST_IMPORT,cat(new int[]{glsl},string("GLSL.std.450")));
        Builder.op(b.preamble,OP_MEMORY_MODEL,ADDRESSING_LOGICAL,MEMORY_GLSL450);
    }
    /** The push constant block's layout decorations (identical in both stages). */
    private static void pushBlock(Builder b,int struct){
        Builder.op(b.decorations,OP_DECORATE,struct,DEC_BLOCK);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,0,DEC_COL_MAJOR);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,0,DEC_OFFSET,0);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,0,DEC_MATRIX_STRIDE,16);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,1,DEC_OFFSET,PUSH_REGION_OFFSET);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,2,DEC_OFFSET,PUSH_FOG_OFFSET);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,3,DEC_OFFSET,PUSH_FOG_OFFSET+16);
        Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,4,DEC_OFFSET,PUSH_FILTER_OFFSET);
    }
    static void texture(Builder b,int variable,int binding){
        Builder.op(b.decorations,OP_DECORATE,variable,DEC_DESCRIPTOR_SET,0);
        Builder.op(b.decorations,OP_DECORATE,variable,DEC_BINDING,binding);
    }
    /** Types and the variable of a sampled 2D float texture: not depth, not arrayed, one sample, format Unknown. */
    static void sampled2D(List<Integer> g,int tFloat,int tImage,int tSampled,int pSampled,int variable){
        Builder.op(g,OP_TYPE_IMAGE,tImage,tFloat,DIM_2D,0,0,0,1,0);
        Builder.op(g,OP_TYPE_SAMPLED_IMAGE,tSampled,tImage);
        Builder.op(g,OP_TYPE_POINTER,pSampled,SC_UNIFORM_CONSTANT,tSampled);
        Builder.op(g,OP_VARIABLE,pSampled,variable,SC_UNIFORM_CONSTANT);
    }

    public static int[] terrainVertex(){
        Builder b=new Builder();
        int glsl=b.id();
        head(b,glsl);
        int tVoid=b.id(), tFn=b.id(), tFloat=b.id(), tVec2=b.id(), tVec3=b.id(), tVec4=b.id(), tMat4=b.id(), tPc=b.id(),
                pPc=b.id(), vPc=b.id(), tInt=b.id(), cI0=b.id(), cI1=b.id(), pPcMat=b.id(), pPcVec4=b.id(), pInVec3=b.id(),
                pInVec4=b.id(), pInVec2=b.id(), inPos=b.id(), inColor=b.id(), inUv=b.id(), inLight=b.id(), pOutVec4=b.id(),
                pOutVec2=b.id(), outPos=b.id(), outColor=b.id(), outUv=b.id(), outDistance=b.id(), cZero=b.id(), cOne=b.id(),
                cLight=b.id(), cFirst=b.id(), cLast=b.id(), tImage=b.id(), tSampled=b.id(), pSampled=b.id(), lightmap=b.id(),
                pInFloat=b.id(), pOutFloat=b.id(), inFade=b.id(), outFade=b.id(), main=b.id();
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{MODEL_VERTEX,main},string("main"),
                new int[]{inPos,inColor,inUv,inLight,inFade,outPos,outColor,outUv,outDistance,outFade}));
        pushBlock(b,tPc);
        texture(b,lightmap,1);
        Builder.op(b.decorations,OP_DECORATE,outDistance,DEC_LOCATION,2);
        Builder.op(b.decorations,OP_DECORATE,inPos,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,inColor,DEC_LOCATION,1);
        Builder.op(b.decorations,OP_DECORATE,inUv,DEC_LOCATION,2);
        Builder.op(b.decorations,OP_DECORATE,inLight,DEC_LOCATION,3);
        Builder.op(b.decorations,OP_DECORATE,inFade,DEC_LOCATION,4);
        Builder.op(b.decorations,OP_DECORATE,outFade,DEC_LOCATION,3);
        Builder.op(b.decorations,OP_DECORATE,outFade,DEC_FLAT);
        Builder.op(b.decorations,OP_DECORATE,outPos,DEC_BUILTIN,BUILTIN_POSITION);
        Builder.op(b.decorations,OP_DECORATE,outColor,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,outUv,DEC_LOCATION,1);
        List<Integer> g=b.globals;
        Builder.op(g,OP_TYPE_VOID,tVoid);
        Builder.op(g,OP_TYPE_FUNCTION,tFn,tVoid);
        Builder.op(g,OP_TYPE_FLOAT,tFloat,32);
        Builder.op(g,OP_TYPE_VECTOR,tVec2,tFloat,2);
        Builder.op(g,OP_TYPE_VECTOR,tVec3,tFloat,3);
        Builder.op(g,OP_TYPE_VECTOR,tVec4,tFloat,4);
        Builder.op(g,OP_TYPE_MATRIX,tMat4,tVec4,4);
        Builder.op(g,OP_TYPE_STRUCT,tPc,tMat4,tVec4,tVec4,tVec4,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pPc,SC_PUSH_CONSTANT,tPc);
        Builder.op(g,OP_VARIABLE,pPc,vPc,SC_PUSH_CONSTANT);
        Builder.op(g,OP_TYPE_INT,tInt,32,1);
        Builder.op(g,OP_CONSTANT,tInt,cI0,0);
        Builder.op(g,OP_CONSTANT,tInt,cI1,1);
        Builder.op(g,OP_TYPE_POINTER,pPcMat,SC_PUSH_CONSTANT,tMat4);
        Builder.op(g,OP_TYPE_POINTER,pPcVec4,SC_PUSH_CONSTANT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pInVec3,SC_INPUT,tVec3);
        Builder.op(g,OP_TYPE_POINTER,pInVec4,SC_INPUT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pInVec2,SC_INPUT,tVec2);
        Builder.op(g,OP_VARIABLE,pInVec3,inPos,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec4,inColor,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec2,inUv,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec2,inLight,SC_INPUT);
        Builder.op(g,OP_TYPE_POINTER,pOutVec4,SC_OUTPUT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pOutVec2,SC_OUTPUT,tVec2);
        Builder.op(g,OP_VARIABLE,pOutVec4,outPos,SC_OUTPUT);
        Builder.op(g,OP_VARIABLE,pOutVec4,outColor,SC_OUTPUT);
        Builder.op(g,OP_VARIABLE,pOutVec2,outUv,SC_OUTPUT);
        Builder.op(g,OP_VARIABLE,pOutVec2,outDistance,SC_OUTPUT);
        Builder.op(g,OP_CONSTANT,tFloat,cZero,f(0f));
        Builder.op(g,OP_CONSTANT,tFloat,cOne,f(1f));
        // Light coordinates count 16 per level and the texture has 16 levels: 256 is its whole width. Middles of its first
        // and last texel.
        Builder.op(g,OP_CONSTANT,tFloat,cLight,f(65535f/256f));
        Builder.op(g,OP_CONSTANT,tFloat,cFirst,f(0.5f/16f));
        Builder.op(g,OP_CONSTANT,tFloat,cLast,f(15.5f/16f));
        sampled2D(g,tFloat,tImage,tSampled,pSampled,lightmap);
        Builder.op(g,OP_TYPE_POINTER,pInFloat,SC_INPUT,tFloat);
        Builder.op(g,OP_TYPE_POINTER,pOutFloat,SC_OUTPUT,tFloat);
        Builder.op(g,OP_VARIABLE,pInFloat,inFade,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pOutFloat,outFade,SC_OUTPUT);

        Builder.op(b.code,OP_FUNCTION,tVoid,main,0,tFn);
        Builder.op(b.code,OP_LABEL,b.id());
        int aClip=b.val(OP_ACCESS_CHAIN,pPcMat,vPc,cI0);
        int clip=b.val(OP_LOAD,tMat4,aClip);
        int aRegion=b.val(OP_ACCESS_CHAIN,pPcVec4,vPc,cI1);
        int region4=b.val(OP_LOAD,tVec4,aRegion);
        int region=b.val(OP_VECTOR_SHUFFLE,tVec3,region4,region4,0,1,2);
        int pos=b.val(OP_LOAD,tVec3,inPos);
        int world=b.val(OP_FADD,tVec3,pos,region);
        int pos4=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,world,cOne);
        int clipPos=b.val(OP_MATRIX_TIMES_VECTOR,tVec4,clip,pos4);
        Builder.op(b.code,OP_STORE,outPos,clipPos);
        int color=b.val(OP_LOAD,tVec4,inColor);
        int light=b.val(OP_LOAD,tVec2,inLight);
        int first=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,cFirst,cFirst), last=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,cLast,cLast);
        int scaled=b.val(OP_VECTOR_TIMES_SCALAR,tVec2,light,cLight);
        int middle=b.val(OP_FADD,tVec2,scaled,first);
        int at=b.val(OP_EXT_INST,tVec2,glsl,GLSL_FCLAMP,middle,first,last);
        int sampler=b.val(OP_LOAD,tSampled,lightmap);
        int level=b.val(OP_IMAGE_SAMPLE_EXPLICIT_LOD,tVec4,sampler,at,IMAGE_OPERAND_LOD,cZero);
        int shaded=b.val(OP_FMUL,tVec4,color,level);
        Builder.op(b.code,OP_STORE,outColor,shaded);
        int uv=b.val(OP_LOAD,tVec2,inUv);
        Builder.op(b.code,OP_STORE,outUv,uv);
        int straight=b.val(OP_EXT_INST,tFloat,glsl,GLSL_LENGTH,world);
        int xz=b.val(OP_VECTOR_SHUFFLE,tVec2,world,world,0,2);
        int flat=b.val(OP_EXT_INST,tFloat,glsl,GLSL_LENGTH,xz);
        int y=b.val(OP_COMPOSITE_EXTRACT,tFloat,world,1);
        int height=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FABS,y);
        int larger=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMAX,flat,height);
        int distances=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,straight,larger);
        Builder.op(b.code,OP_STORE,outDistance,distances);
        int fade=b.val(OP_LOAD,tFloat,inFade);
        Builder.op(b.code,OP_STORE,outFade,fade);
        Builder.op(b.code,OP_RETURN);
        Builder.op(b.code,OP_FUNCTION_END);
        return b.words();
    }

    public static int[] terrainFragment(){
        Builder b=new Builder();
        int glsl=b.id();
        head(b,glsl);
        int tVoid=b.id(), tFn=b.id(), tFloat=b.id(), tVec2=b.id(), tVec3=b.id(), tVec4=b.id(), tMat4=b.id(), tPc=b.id(),
                pPc=b.id(), vPc=b.id(), tInt=b.id(), cI1=b.id(), cI2=b.id(), cI3=b.id(), pPcVec4=b.id(), tImage=b.id(),
                tSampled=b.id(), pSampled=b.id(), atlas=b.id(), pInVec4=b.id(), pInVec2=b.id(), inColor=b.id(), inUv=b.id(),
                inDistance=b.id(), pOutVec4=b.id(), outColor=b.id(), tBool=b.id(), cZero=b.id(), cOne=b.id(),
                pInFloat=b.id(), inFade=b.id(), cI4=b.id(), cHalf=b.id(), cTwo=b.id(), cQuarter=b.id(), cNear=b.id(), cFar=b.id(),
                cNearBack=b.id(), cFarBack=b.id(), main=b.id();
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{MODEL_FRAGMENT,main},string("main"),
                new int[]{inColor,inUv,inDistance,inFade,outColor}));
        Builder.op(b.modes,OP_EXECUTION_MODE,main,MODE_ORIGIN_UPPER_LEFT);
        pushBlock(b,tPc);
        texture(b,atlas,0);
        Builder.op(b.decorations,OP_DECORATE,inColor,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,inUv,DEC_LOCATION,1);
        Builder.op(b.decorations,OP_DECORATE,inDistance,DEC_LOCATION,2);
        Builder.op(b.decorations,OP_DECORATE,inFade,DEC_LOCATION,3);
        Builder.op(b.decorations,OP_DECORATE,inFade,DEC_FLAT);
        Builder.op(b.decorations,OP_DECORATE,outColor,DEC_LOCATION,0);
        List<Integer> g=b.globals;
        Builder.op(g,OP_TYPE_VOID,tVoid);
        Builder.op(g,OP_TYPE_FUNCTION,tFn,tVoid);
        Builder.op(g,OP_TYPE_FLOAT,tFloat,32);
        Builder.op(g,OP_TYPE_VECTOR,tVec2,tFloat,2);
        Builder.op(g,OP_TYPE_VECTOR,tVec3,tFloat,3);
        Builder.op(g,OP_TYPE_VECTOR,tVec4,tFloat,4);
        Builder.op(g,OP_TYPE_MATRIX,tMat4,tVec4,4);
        Builder.op(g,OP_TYPE_STRUCT,tPc,tMat4,tVec4,tVec4,tVec4,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pPc,SC_PUSH_CONSTANT,tPc);
        Builder.op(g,OP_VARIABLE,pPc,vPc,SC_PUSH_CONSTANT);
        Builder.op(g,OP_TYPE_INT,tInt,32,1);
        Builder.op(g,OP_CONSTANT,tInt,cI1,1);
        Builder.op(g,OP_CONSTANT,tInt,cI2,2);
        Builder.op(g,OP_CONSTANT,tInt,cI3,3);
        Builder.op(g,OP_TYPE_POINTER,pPcVec4,SC_PUSH_CONSTANT,tVec4);
        sampled2D(g,tFloat,tImage,tSampled,pSampled,atlas);
        Builder.op(g,OP_TYPE_POINTER,pInVec4,SC_INPUT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pInVec2,SC_INPUT,tVec2);
        Builder.op(g,OP_VARIABLE,pInVec4,inColor,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec2,inUv,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec2,inDistance,SC_INPUT);
        Builder.op(g,OP_TYPE_POINTER,pInFloat,SC_INPUT,tFloat);
        Builder.op(g,OP_VARIABLE,pInFloat,inFade,SC_INPUT);
        Builder.op(g,OP_TYPE_POINTER,pOutVec4,SC_OUTPUT,tVec4);
        Builder.op(g,OP_VARIABLE,pOutVec4,outColor,SC_OUTPUT);
        Builder.op(g,OP_TYPE_BOOL,tBool);
        Builder.op(g,OP_CONSTANT,tFloat,cZero,f(0f));
        Builder.op(g,OP_CONSTANT,tFloat,cOne,f(1f));
        Builder.op(g,OP_CONSTANT,tInt,cI4,4);
        Builder.op(g,OP_CONSTANT,tFloat,cHalf,f(0.5f));
        Builder.op(g,OP_CONSTANT,tFloat,cTwo,f(2f));
        Builder.op(g,OP_CONSTANT,tFloat,cQuarter,f(0.25f));
        Builder.op(g,OP_CONSTANT,tFloat,cNear,f(0.125f));
        Builder.op(g,OP_CONSTANT,tFloat,cFar,f(0.375f));
        Builder.op(g,OP_CONSTANT,tFloat,cNearBack,f(-0.125f));
        Builder.op(g,OP_CONSTANT,tFloat,cFarBack,f(-0.375f));

        Builder.op(b.code,OP_FUNCTION,tVoid,main,0,tFn);
        int entry=b.id();
        Builder.op(b.code,OP_LABEL,entry);
        int sampler=b.val(OP_LOAD,tSampled,atlas);
        int uv=b.val(OP_LOAD,tVec2,inUv);
        int aFilter=b.val(OP_ACCESS_CHAIN,pPcVec4,vPc,cI4), filter=b.val(OP_LOAD,tVec4,aFilter);
        int unit=b.val(OP_VECTOR_SHUFFLE,tVec2,filter,filter,0,1);   // size of one texel
        int du=b.val(OP_DPDX,tVec2,uv), dv=b.val(OP_DPDY,tVec2,uv);
        int du2=b.val(OP_FMUL,tVec2,du,du), dv2=b.val(OP_FMUL,tVec2,dv,dv), sum2=b.val(OP_FADD,tVec2,du2,dv2);
        int perPixel=b.val(OP_EXT_INST,tVec2,glsl,GLSL_SQRT,sum2);   // how far one screen pixel goes, per axis
        // Texel-edge smoothing.
        int half2=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,cHalf,cHalf), zero2=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,cZero,cZero),
                one2=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,cOne,cOne);
        int texels=b.val(OP_FDIV,tVec2,uv,unit), edge=b.val(OP_EXT_INST,tVec2,glsl,GLSL_ROUND,texels);
        int before2=b.val(OP_FSUB,tVec2,edge,half2);   // middle of the texel before the nearest edge
        int along=b.val(OP_FSUB,tVec2,texels,before2), fromEdge=b.val(OP_FSUB,tVec2,along,half2);
        int fromEdgeUv=b.val(OP_FMUL,tVec2,fromEdge,unit), pixels=b.val(OP_FDIV,tVec2,fromEdgeUv,perPixel);
        int across=b.val(OP_FADD,tVec2,pixels,half2), step=b.val(OP_EXT_INST,tVec2,glsl,GLSL_FCLAMP,across,zero2,one2);
        int movedTexels=b.val(OP_FADD,tVec2,before2,step), moved=b.val(OP_FMUL,tVec2,movedTexels,unit);
        int sharp=b.val(OP_IMAGE_SAMPLE_EXPLICIT_LOD,tVec4,sampler,moved,IMAGE_OPERAND_GRAD,du,dv);
        // Supersampling.
        int wanted=b.val(OP_COMPOSITE_EXTRACT,tFloat,filter,2), super4=b.val(OP_FORD_GREATER_EQUAL,tBool,wanted,cHalf);
        int many=b.id(), sampled=b.id();
        Builder.op(b.code,OP_SELECTION_MERGE,sampled,0);
        Builder.op(b.code,OP_BRANCH_CONDITIONAL,super4,many,sampled);
        Builder.op(b.code,OP_LABEL,many);
        int unitX=b.val(OP_COMPOSITE_EXTRACT,tFloat,unit,0), unitY=b.val(OP_COMPOSITE_EXTRACT,tFloat,unit,1);
        int unitMin=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMIN,unitX,unitY), unitTwo=b.val(OP_FMUL,tFloat,unitMin,cTwo);
        int perX=b.val(OP_COMPOSITE_EXTRACT,tFloat,perPixel,0), perY=b.val(OP_COMPOSITE_EXTRACT,tFloat,perPixel,1);
        int perMax=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMAX,perX,perY);
        int share=b.val(OP_EXT_INST,tFloat,glsl,GLSL_SMOOTHSTEP,unitMin,unitTwo,perMax);
        int duLength=b.val(OP_EXT_INST,tFloat,glsl,GLSL_LENGTH,du), dvLength=b.val(OP_EXT_INST,tFloat,glsl,GLSL_LENGTH,dv);
        int area=b.val(OP_FMUL,tFloat,duLength,dvLength), mean=b.val(OP_EXT_INST,tFloat,glsl,GLSL_SQRT,area);
        int ratio=b.val(OP_FDIV,tFloat,mean,unitMin), log=b.val(OP_EXT_INST,tFloat,glsl,GLSL_LOG2,ratio);
        int level=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMAX,cZero,log), low=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FLOOR,level);
        int high=b.val(OP_FADD,tFloat,low,cOne), between=b.val(OP_FSUB,tFloat,level,low);
        int[][] grid={{cNear,cFar},{cNearBack,cFarBack},{cFar,cNearBack},{cFarBack,cNear}};
        int[] sums=new int[2];
        for(int[] point:grid){
            int offset=b.val(OP_COMPOSITE_CONSTRUCT,tVec2,point[0],point[1]), offsetUv=b.val(OP_FMUL,tVec2,offset,unit);
            int place=b.val(OP_FADD,tVec2,uv,offsetUv);
            for(int l=0;l<2;l++){
                int s=b.val(OP_IMAGE_SAMPLE_EXPLICIT_LOD,tVec4,sampler,place,IMAGE_OPERAND_LOD,l==0?low:high);
                sums[l]=sums[l]==0?s:b.val(OP_FADD,tVec4,sums[l],s);
            }
        }
        int lowMean=b.val(OP_VECTOR_TIMES_SCALAR,tVec4,sums[0],cQuarter), highMean=b.val(OP_VECTOR_TIMES_SCALAR,tVec4,sums[1],cQuarter);
        int between4=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,between,between,between,between), share4=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,share,share,share,share);
        int smooth=b.val(OP_EXT_INST,tVec4,glsl,GLSL_FMIX,lowMean,highMean,between4);
        int mixed=b.val(OP_EXT_INST,tVec4,glsl,GLSL_FMIX,sharp,smooth,share4);
        Builder.op(b.code,OP_BRANCH,sampled);
        Builder.op(b.code,OP_LABEL,sampled);
        int texel=b.val(OP_PHI,tVec4,sharp,entry,mixed,many);
        int tint=b.val(OP_LOAD,tVec4,inColor);
        int full=b.val(OP_FMUL,tVec4,texel,tint);
        int aFog=b.val(OP_ACCESS_CHAIN,pPcVec4,vPc,cI2), fog=b.val(OP_LOAD,tVec4,aFog);
        int strength=b.val(OP_COMPOSITE_EXTRACT,tFloat,fog,3);
        int fullAlpha=b.val(OP_COMPOSITE_EXTRACT,tFloat,full,3);
        int hiddenAlpha=b.val(OP_FMUL,tFloat,strength,fullAlpha);
        int fogRgb=b.val(OP_VECTOR_SHUFFLE,tVec3,fog,fog,0,1,2);
        int hidden=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,fogRgb,hiddenAlpha);
        int fade=b.val(OP_LOAD,tFloat,inFade);
        int fade4=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,fade,fade,fade,fade);
        int color=b.val(OP_EXT_INST,tVec4,glsl,GLSL_FMIX,hidden,full,fade4);
        int aRegion=b.val(OP_ACCESS_CHAIN,pPcVec4,vPc,cI1);
        int region=b.val(OP_LOAD,tVec4,aRegion);
        int cutoff=b.val(OP_COMPOSITE_EXTRACT,tFloat,region,3);
        int alpha=b.val(OP_COMPOSITE_EXTRACT,tFloat,color,3);
        int below=b.val(OP_FORD_LESS_THAN,tBool,alpha,cutoff);
        int kill=b.id(), merge=b.id();
        Builder.op(b.code,OP_SELECTION_MERGE,merge,0);
        Builder.op(b.code,OP_BRANCH_CONDITIONAL,below,kill,merge);
        Builder.op(b.code,OP_LABEL,kill);
        Builder.op(b.code,OP_KILL);
        Builder.op(b.code,OP_LABEL,merge);
        int aRange=b.val(OP_ACCESS_CHAIN,pPcVec4,vPc,cI3), range=b.val(OP_LOAD,tVec4,aRange);
        int distances=b.val(OP_LOAD,tVec2,inDistance);
        int[] amount=new int[2];
        for(int i=0;i<2;i++){
            int d=b.val(OP_COMPOSITE_EXTRACT,tFloat,distances,i);
            int start=b.val(OP_COMPOSITE_EXTRACT,tFloat,range,2*i), end=b.val(OP_COMPOSITE_EXTRACT,tFloat,range,2*i+1);
            int past=b.val(OP_FSUB,tFloat,d,start), length=b.val(OP_FSUB,tFloat,end,start);
            int part=b.val(OP_FDIV,tFloat,past,length);
            int beyond=b.val(OP_FORD_GREATER_EQUAL,tBool,d,end), before=b.val(OP_FORD_LESS_EQUAL,tBool,d,start);
            int capped=b.val(OP_SELECT,tFloat,beyond,cOne,part);
            amount[i]=b.val(OP_SELECT,tFloat,before,cZero,capped);
        }
        int stronger=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMAX,amount[0],amount[1]);
        int blend=b.val(OP_FMUL,tFloat,stronger,strength);
        int blend3=b.val(OP_COMPOSITE_CONSTRUCT,tVec3,blend,blend,blend);
        int rgb=b.val(OP_VECTOR_SHUFFLE,tVec3,color,color,0,1,2);
        int fogged=b.val(OP_EXT_INST,tVec3,glsl,GLSL_FMIX,rgb,fogRgb,blend3);
        int result=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,fogged,alpha);
        Builder.op(b.code,OP_STORE,outColor,result);
        Builder.op(b.code,OP_RETURN);
        Builder.op(b.code,OP_FUNCTION_END);
        return b.words();
    }

    /**
     * Structural check of a module, independent of the builder: header, every instruction's word count inside the
     * module, result ids unique and below the bound, every value's type id defined earlier, the logical-layout section
     * order, exactly one entry point naming a defined function, and a body that ends in OpFunctionEnd. Null = sound.
     */
    public static String problem(int[] w){
        if(w==null||w.length<5)return "short module";
        if(w[0]!=MAGIC)return "magic "+Integer.toHexString(w[0]);
        if(w[1]!=VERSION_1_0)return "version "+Integer.toHexString(w[1]);
        int bound=w[3];
        if(w[4]!=0)return "schema "+w[4];
        Set<Integer> defined=new HashSet<>();
        int section=0, entryPoints=0, entryFunction=-1, functions=0, last=-1;
        boolean inFunction=false;
        for(int at=5;at<w.length;){
            int count=w[at]>>>16, op=w[at]&0xFFFF;
            if(count==0||at+count>w.length)return "bad word count "+count+" at word "+at;
            int s=section(op);
            if(s<section)return "opcode "+op+" out of logical order at word "+at;
            section=s;
            if(op==OP_ENTRY_POINT){entryPoints++;if(count<4)return "short OpEntryPoint";entryFunction=w[at+2];}
            if(op==OP_FUNCTION){if(inFunction)return "nested OpFunction";inFunction=true;functions++;}
            if(op==OP_FUNCTION_END){if(!inFunction)return "OpFunctionEnd outside a function";inFunction=false;}
            int result=-1;
            if(RESULT_AT_1.contains(op)){if(count<2)return "short opcode "+op;result=w[at+1];}
            else if(RESULT_AT_2.contains(op)){
                if(count<3)return "short opcode "+op;
                if(!defined.contains(w[at+1]))return "opcode "+op+" uses undefined type "+w[at+1]+" at word "+at;
                result=w[at+2];
            }
            if(result>=0){
                if(result<=0||result>=bound)return "result id "+result+" outside bound "+bound;
                if(!defined.add(result))return "result id "+result+" defined twice";
            }
            last=op;
            at+=count;
        }
        if(entryPoints!=1)return entryPoints+" entry points";
        if(!defined.contains(entryFunction))return "entry point names undefined function "+entryFunction;
        if(functions!=1||inFunction||last!=OP_FUNCTION_END)return "function body not closed";
        return null;
    }

    /** Logical-layout section of an opcode (SPIR-V 2.4): caps, imports, memory model, entry, modes, decorations, globals, code. */
    static int section(int op){
        return switch(op){
            case OP_CAPABILITY->0;
            case OP_EXT_INST_IMPORT->1;
            case OP_MEMORY_MODEL->2;
            case OP_ENTRY_POINT->3;
            case OP_EXECUTION_MODE->4;
            case OP_DECORATE,OP_MEMBER_DECORATE->5;
            case OP_TYPE_VOID,OP_TYPE_BOOL,OP_TYPE_INT,OP_TYPE_FLOAT,OP_TYPE_VECTOR,OP_TYPE_MATRIX,OP_TYPE_IMAGE,
                    OP_TYPE_SAMPLED_IMAGE,OP_TYPE_STRUCT,OP_TYPE_POINTER,OP_TYPE_FUNCTION,OP_TYPE_ARRAY,OP_CONSTANT,OP_CONSTANT_COMPOSITE->6;
            // Global OpVariable sits with the types; one inside a function body would be section 7 (never emitted).
            case OP_VARIABLE->6;
            default->7;
        };
    }
}
