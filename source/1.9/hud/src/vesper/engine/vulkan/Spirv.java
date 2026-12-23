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
 * Push constants (one range, vertex + fragment, 80 bytes): mat4 clip at 0 (camera-relative clip matrix, already
 * converted to Vulkan clip space), vec4 region at 64 (xyz = region origin minus camera in blocks, w = alpha cutoff).
 *
 * Vertex (GLSL equivalent):
 *   in vec3 pos (loc 0, region-local blocks); in vec4 color (loc 1, RGBA8 unorm); in vec2 uv (loc 2);
 *   in vec2 light (loc 3, vanilla's short2 lightmap coordinate read as R16G16_UNORM)
 *   gl_Position = clip * vec4(pos + region.xyz, 1)
 *   level = 0.1 + 0.9 * min(max(light.x, light.y) * 65535/240, 1)        (approximate lightmap: no day/night)
 *   vColor = vec4(color.rgb * level, color.a); vUv = uv
 * Fragment:
 *   c = texture(atlas, vUv) * vColor; if (c.a < region.w) discard; out = c
 */
public final class Spirv{
    private Spirv(){}

    public static final int MAGIC=0x07230203, VERSION_1_0=0x00010000;
    /** Push constant block size in bytes (mat4 + vec4). */
    public static final int PUSH_BYTES=80, PUSH_REGION_OFFSET=64;

    // Opcodes (SPIR-V specification, section 3.32).
    static final int OP_EXT_INST_IMPORT=11, OP_EXT_INST=12, OP_MEMORY_MODEL=14, OP_ENTRY_POINT=15, OP_EXECUTION_MODE=16,
            OP_CAPABILITY=17, OP_TYPE_VOID=19, OP_TYPE_BOOL=20, OP_TYPE_INT=21, OP_TYPE_FLOAT=22, OP_TYPE_VECTOR=23,
            OP_TYPE_MATRIX=24, OP_TYPE_IMAGE=25, OP_TYPE_SAMPLED_IMAGE=27, OP_TYPE_STRUCT=30, OP_TYPE_POINTER=32,
            OP_TYPE_FUNCTION=33, OP_CONSTANT=43, OP_FUNCTION=54, OP_FUNCTION_END=56, OP_VARIABLE=59, OP_LOAD=61,
            OP_STORE=62, OP_ACCESS_CHAIN=65, OP_DECORATE=71, OP_MEMBER_DECORATE=72, OP_VECTOR_SHUFFLE=79,
            OP_COMPOSITE_CONSTRUCT=80, OP_COMPOSITE_EXTRACT=81, OP_IMAGE_SAMPLE_IMPLICIT_LOD=87, OP_FADD=129, OP_FMUL=133,
            OP_VECTOR_TIMES_SCALAR=142, OP_MATRIX_TIMES_VECTOR=145, OP_FORD_LESS_THAN=184, OP_SELECTION_MERGE=247,
            OP_LABEL=248, OP_BRANCH_CONDITIONAL=250, OP_KILL=252, OP_RETURN=253;
    // Enumerants.
    static final int CAP_SHADER=1, ADDRESSING_LOGICAL=0, MEMORY_GLSL450=1, MODEL_VERTEX=0, MODEL_FRAGMENT=4,
            MODE_ORIGIN_UPPER_LEFT=7, SC_UNIFORM_CONSTANT=0, SC_INPUT=1, SC_OUTPUT=3, SC_PUSH_CONSTANT=9, DEC_BLOCK=2,
            DEC_COL_MAJOR=5, DEC_MATRIX_STRIDE=7, DEC_BUILTIN=11, DEC_LOCATION=30, DEC_BINDING=33, DEC_DESCRIPTOR_SET=34,
            DEC_OFFSET=35, BUILTIN_POSITION=0, DIM_2D=1, GLSL_FMIN=37, GLSL_FMAX=40;
    /** Opcodes whose result id is word 1 (types, labels, imports); value instructions have type at 1 and result at 2. */
    static final Set<Integer> RESULT_AT_1=Set.of(OP_EXT_INST_IMPORT,OP_TYPE_VOID,OP_TYPE_BOOL,OP_TYPE_INT,OP_TYPE_FLOAT,
            OP_TYPE_VECTOR,OP_TYPE_MATRIX,OP_TYPE_IMAGE,OP_TYPE_SAMPLED_IMAGE,OP_TYPE_STRUCT,OP_TYPE_POINTER,
            OP_TYPE_FUNCTION,OP_LABEL);
    static final Set<Integer> RESULT_AT_2=Set.of(OP_EXT_INST,OP_CONSTANT,OP_FUNCTION,OP_VARIABLE,OP_LOAD,OP_ACCESS_CHAIN,
            OP_VECTOR_SHUFFLE,OP_COMPOSITE_CONSTRUCT,OP_COMPOSITE_EXTRACT,OP_IMAGE_SAMPLE_IMPLICIT_LOD,OP_FADD,OP_FMUL,
            OP_VECTOR_TIMES_SCALAR,OP_MATRIX_TIMES_VECTOR,OP_FORD_LESS_THAN);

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

    private static void head(Builder b,int glsl){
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
    }

    public static int[] terrainVertex(){
        Builder b=new Builder();
        int glsl=b.id();
        head(b,glsl);
        int tVoid=b.id(), tFn=b.id(), tFloat=b.id(), tVec2=b.id(), tVec3=b.id(), tVec4=b.id(), tMat4=b.id(), tPc=b.id(),
                pPc=b.id(), vPc=b.id(), tInt=b.id(), cI0=b.id(), cI1=b.id(), pPcMat=b.id(), pPcVec4=b.id(), pInVec3=b.id(),
                pInVec4=b.id(), pInVec2=b.id(), inPos=b.id(), inColor=b.id(), inUv=b.id(), inLight=b.id(), pOutVec4=b.id(),
                pOutVec2=b.id(), outPos=b.id(), outColor=b.id(), outUv=b.id(), cOne=b.id(), cLight=b.id(), cBase=b.id(),
                cScale=b.id(), main=b.id();
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{MODEL_VERTEX,main},string("main"),
                new int[]{inPos,inColor,inUv,inLight,outPos,outColor,outUv}));
        pushBlock(b,tPc);
        Builder.op(b.decorations,OP_DECORATE,inPos,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,inColor,DEC_LOCATION,1);
        Builder.op(b.decorations,OP_DECORATE,inUv,DEC_LOCATION,2);
        Builder.op(b.decorations,OP_DECORATE,inLight,DEC_LOCATION,3);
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
        Builder.op(g,OP_TYPE_STRUCT,tPc,tMat4,tVec4);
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
        Builder.op(g,OP_CONSTANT,tFloat,cOne,f(1f));
        Builder.op(g,OP_CONSTANT,tFloat,cLight,f(65535f/240f));
        Builder.op(g,OP_CONSTANT,tFloat,cBase,f(0.1f));
        Builder.op(g,OP_CONSTANT,tFloat,cScale,f(0.9f));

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
        int lx=b.val(OP_COMPOSITE_EXTRACT,tFloat,light,0);
        int ly=b.val(OP_COMPOSITE_EXTRACT,tFloat,light,1);
        int most=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMAX,lx,ly);
        int scaled=b.val(OP_FMUL,tFloat,most,cLight);
        int capped=b.val(OP_EXT_INST,tFloat,glsl,GLSL_FMIN,scaled,cOne);
        int ramp=b.val(OP_FMUL,tFloat,capped,cScale);
        int level=b.val(OP_FADD,tFloat,ramp,cBase);
        int rgb=b.val(OP_VECTOR_SHUFFLE,tVec3,color,color,0,1,2);
        int lit=b.val(OP_VECTOR_TIMES_SCALAR,tVec3,rgb,level);
        int alpha=b.val(OP_COMPOSITE_EXTRACT,tFloat,color,3);
        int shaded=b.val(OP_COMPOSITE_CONSTRUCT,tVec4,lit,alpha);
        Builder.op(b.code,OP_STORE,outColor,shaded);
        int uv=b.val(OP_LOAD,tVec2,inUv);
        Builder.op(b.code,OP_STORE,outUv,uv);
        Builder.op(b.code,OP_RETURN);
        Builder.op(b.code,OP_FUNCTION_END);
        return b.words();
    }

    public static int[] terrainFragment(){
        Builder b=new Builder();
        head(b,0);
        int tVoid=b.id(), tFn=b.id(), tFloat=b.id(), tVec2=b.id(), tVec4=b.id(), tMat4=b.id(), tPc=b.id(), pPc=b.id(),
                vPc=b.id(), tInt=b.id(), cI1=b.id(), pPcVec4=b.id(), tImage=b.id(), tSampled=b.id(), pSampled=b.id(),
                atlas=b.id(), pInVec4=b.id(), pInVec2=b.id(), inColor=b.id(), inUv=b.id(), pOutVec4=b.id(), outColor=b.id(),
                tBool=b.id(), main=b.id();
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{MODEL_FRAGMENT,main},string("main"),new int[]{inColor,inUv,outColor}));
        Builder.op(b.modes,OP_EXECUTION_MODE,main,MODE_ORIGIN_UPPER_LEFT);
        pushBlock(b,tPc);
        Builder.op(b.decorations,OP_DECORATE,atlas,DEC_DESCRIPTOR_SET,0);
        Builder.op(b.decorations,OP_DECORATE,atlas,DEC_BINDING,0);
        Builder.op(b.decorations,OP_DECORATE,inColor,DEC_LOCATION,0);
        Builder.op(b.decorations,OP_DECORATE,inUv,DEC_LOCATION,1);
        Builder.op(b.decorations,OP_DECORATE,outColor,DEC_LOCATION,0);
        List<Integer> g=b.globals;
        Builder.op(g,OP_TYPE_VOID,tVoid);
        Builder.op(g,OP_TYPE_FUNCTION,tFn,tVoid);
        Builder.op(g,OP_TYPE_FLOAT,tFloat,32);
        Builder.op(g,OP_TYPE_VECTOR,tVec2,tFloat,2);
        Builder.op(g,OP_TYPE_VECTOR,tVec4,tFloat,4);
        Builder.op(g,OP_TYPE_MATRIX,tMat4,tVec4,4);
        Builder.op(g,OP_TYPE_STRUCT,tPc,tMat4,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pPc,SC_PUSH_CONSTANT,tPc);
        Builder.op(g,OP_VARIABLE,pPc,vPc,SC_PUSH_CONSTANT);
        Builder.op(g,OP_TYPE_INT,tInt,32,1);
        Builder.op(g,OP_CONSTANT,tInt,cI1,1);
        Builder.op(g,OP_TYPE_POINTER,pPcVec4,SC_PUSH_CONSTANT,tVec4);
        // sampled type float, 2D, not depth, not arrayed, single-sampled, sampled=1 (with a sampler), format Unknown
        Builder.op(g,OP_TYPE_IMAGE,tImage,tFloat,DIM_2D,0,0,0,1,0);
        Builder.op(g,OP_TYPE_SAMPLED_IMAGE,tSampled,tImage);
        Builder.op(g,OP_TYPE_POINTER,pSampled,SC_UNIFORM_CONSTANT,tSampled);
        Builder.op(g,OP_VARIABLE,pSampled,atlas,SC_UNIFORM_CONSTANT);
        Builder.op(g,OP_TYPE_POINTER,pInVec4,SC_INPUT,tVec4);
        Builder.op(g,OP_TYPE_POINTER,pInVec2,SC_INPUT,tVec2);
        Builder.op(g,OP_VARIABLE,pInVec4,inColor,SC_INPUT);
        Builder.op(g,OP_VARIABLE,pInVec2,inUv,SC_INPUT);
        Builder.op(g,OP_TYPE_POINTER,pOutVec4,SC_OUTPUT,tVec4);
        Builder.op(g,OP_VARIABLE,pOutVec4,outColor,SC_OUTPUT);
        Builder.op(g,OP_TYPE_BOOL,tBool);

        Builder.op(b.code,OP_FUNCTION,tVoid,main,0,tFn);
        Builder.op(b.code,OP_LABEL,b.id());
        int sampler=b.val(OP_LOAD,tSampled,atlas);
        int uv=b.val(OP_LOAD,tVec2,inUv);
        int texel=b.val(OP_IMAGE_SAMPLE_IMPLICIT_LOD,tVec4,sampler,uv);
        int tint=b.val(OP_LOAD,tVec4,inColor);
        int color=b.val(OP_FMUL,tVec4,texel,tint);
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
        Builder.op(b.code,OP_STORE,outColor,color);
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
                    OP_TYPE_SAMPLED_IMAGE,OP_TYPE_STRUCT,OP_TYPE_POINTER,OP_TYPE_FUNCTION,OP_CONSTANT->6;
            // Global OpVariable sits with the types; one inside a function body would be section 7 (never emitted).
            case OP_VARIABLE->6;
            default->7;
        };
    }
}
