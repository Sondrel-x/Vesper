package vesper.engine.vulkan;

import static vesper.engine.vulkan.Spirv.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Writes one shader stage as SPIR-V 1.0 from typed expressions in Java; GpuShaders says what the shaders compute. Types,
 * constants and variables are declared when first used. Operands of the wrong type throw here, because no SPIR-V validator is
 * at hand and a driver may accept nonsense silently.
 *
 * The two stages of a program share a Link: names of uniform blocks, textures and values handed on get their numbers there.
 */
final class ShaderCode{
    enum T{
        BOOL(1),INT(1),INT2(2),INT3(3),INT4(4),FLOAT(1),VEC2(2),VEC3(3),VEC4(4),MAT4(4);
        final int n;
        T(int n){this.n=n;}
        boolean real(){return this==FLOAT||this==VEC2||this==VEC3||this==VEC4;}
        boolean whole(){return this==INT||this==INT2||this==INT3||this==INT4;}
        static T real(int n){return values()[FLOAT.ordinal()+n-1];}
        static T whole(int n){return values()[INT.ordinal()+n-1];}
        T one(){return real()?FLOAT:whole()?INT:this;}
        T of(int size){return real()?real(size):whole(size);}
    }
    /** A value: its SPIR-V id and type. */
    record V(int id,T type){}

    record Member(String name,T type,int offset){}
    /** A uniform block as the game fills it (std140). */
    record Uniforms(String name,List<Member> members){
        /** Name, type, name, type, ...: offsets by the std140 rules. */
        static Uniforms of(String name,Object... members){
            List<Member> out=new ArrayList<>();
            int at=0;
            for(int i=0;i<members.length;i+=2){
                T t=(T)members[i+1];
                int align=t==T.MAT4||t.n>=3?16:4*t.n;
                at=(at+align-1)/align*align;
                out.add(new Member((String)members[i],t,at));
                at+=t==T.MAT4?64:4*t.n;
            }
            return new Uniforms(name,List.copyOf(out));
        }
        int index(String member){
            for(int i=0;i<members.size();i++)if(members.get(i).name().equals(member))return i;
            throw new IllegalArgumentException(name+" has no "+member);
        }
        /** Bytes up to the end of its last member. */
        int bytes(){
            Member m=members.getLast();
            return m.offset()+(m.type()==T.MAT4?64:4*m.type().n);
        }
    }

    /** What both stages agree on, and what the pipeline has to provide. */
    static final class Link{
        private record Varying(int location,T type,boolean flat){}
        final Map<String,GpuShaders.Block> blocks=new LinkedHashMap<>();
        final Map<String,GpuShaders.Texture> textures=new LinkedHashMap<>();
        final Map<String,GpuShaders.Attribute> attributes=new LinkedHashMap<>();
        private final Map<String,Varying> varyings=new HashMap<>();
        private int bindings;
        boolean flat, points;
        final GameNumbers game;
        /** The game's fragment shader that is written here, as a file. */
        final String fragment;
        Link(GameNumbers game,String fragment){
            this.game=game;
            this.fragment=fragment;
        }

        int block(Uniforms u,int stage){
            GpuShaders.Block b=blocks.get(u.name());
            b=new GpuShaders.Block(u.name(),b==null?bindings++:b.binding(),u.bytes(),stage|(b==null?0:b.stages()));
            blocks.put(u.name(),b);
            return b.binding();
        }
        int texture(String name,GpuShaders.Shape shape,int stage){
            GpuShaders.Texture t=textures.get(name);
            if(t!=null&&t.shape()!=shape)throw new IllegalArgumentException(name+" is "+t.shape()+" and "+shape);
            t=new GpuShaders.Texture(name,t==null?bindings++:t.binding(),shape,stage|(t==null?0:t.stages()));
            textures.put(name,t);
            return t.binding();
        }
    }

    final Link link;
    final boolean fragment;
    private final int stage, glsl, main;
    private final Builder b=new Builder();
    private final Map<String,Integer> known=new HashMap<>();
    private final Map<Integer,T> pointed=new HashMap<>();
    private final List<Integer> io=new ArrayList<>();
    /** The label of the block being written. */
    private int block;
    private boolean finished;

    ShaderCode(Link link,boolean fragment){
        this.link=link;
        this.fragment=fragment;
        stage=fragment?TerrainStructs.SHADER_STAGE_FRAGMENT:TerrainStructs.SHADER_STAGE_VERTEX;
        glsl=b.id();
        main=b.id();
        Builder.op(b.preamble,OP_CAPABILITY,CAP_SHADER);
        int tVoid=declare("void",OP_TYPE_VOID), tFn=declare("fn",OP_TYPE_FUNCTION,tVoid);
        Builder.op(b.code,OP_FUNCTION,tVoid,main,0,tFn);
        label(b.id());
    }

    /** The finished module. */
    int[] words(){
        if(finished)throw new IllegalStateException("finished twice");
        finished=true;
        Builder.op(b.code,OP_RETURN);
        Builder.op(b.code,OP_FUNCTION_END);
        Builder.op(b.preamble,OP_EXT_INST_IMPORT,cat(new int[]{glsl},string("GLSL.std.450")));
        Builder.op(b.preamble,OP_MEMORY_MODEL,ADDRESSING_LOGICAL,MEMORY_GLSL450);
        Builder.op(b.entries,OP_ENTRY_POINT,cat(new int[]{fragment?MODEL_FRAGMENT:MODEL_VERTEX,main},string("main"),io.stream().mapToInt(Integer::intValue).toArray()));
        if(fragment)Builder.op(b.modes,OP_EXECUTION_MODE,main,MODE_ORIGIN_UPPER_LEFT);
        return b.words();
    }

    private static void require(boolean ok,String what){if(!ok)throw new IllegalArgumentException("shader: "+what);}
    private void label(int id){
        Builder.op(b.code,OP_LABEL,id);
        block=id;
    }

    // ---------------------------------------------------------------- types, constants, variables

    /** A type whose result id is its first word; declared once per key. */
    private int declare(String key,int op,int... operands){
        Integer k=known.get(key);
        if(k!=null)return k;
        int id=b.id();
        Builder.op(b.globals,op,cat(new int[]{id},operands));
        known.put(key,id);
        return id;
    }
    private int type(T t){
        Integer k=known.get(t.name());
        if(k!=null)return k;
        return switch(t){
            case BOOL->declare(t.name(),OP_TYPE_BOOL);
            case INT->declare(t.name(),OP_TYPE_INT,32,1);
            case FLOAT->declare(t.name(),OP_TYPE_FLOAT,32);
            case MAT4->declare(t.name(),OP_TYPE_MATRIX,type(T.VEC4),4);
            default->declare(t.name(),OP_TYPE_VECTOR,type(t.one()),t.n);
        };
    }
    private int pointer(int storage,int type){return declare("*"+storage+" "+type,OP_TYPE_POINTER,storage,type);}
    private int constant(String key,int type,int op,int... words){
        Integer k=known.get(key);
        if(k!=null)return k;
        int id=b.id();
        Builder.op(b.globals,op,cat(new int[]{type,id},words));
        known.put(key,id);
        return id;
    }
    V f(double v){return new V(constant("f"+Spirv.f((float)v),type(T.FLOAT),OP_CONSTANT,Spirv.f((float)v)),T.FLOAT);}
    V i(int v){return new V(constant("i"+v,type(T.INT),OP_CONSTANT,v),T.INT);}
    /** A constant vector (up to 4 values), or matrix by columns (16). */
    V constant(double... v){
        if(v.length==1)return f(v[0]);
        T t=v.length==16?T.MAT4:T.real(v.length);
        int[] parts;
        if(t==T.MAT4){
            parts=new int[4];
            for(int c=0;c<4;c++)parts[c]=constant(Arrays.copyOfRange(v,4*c,4*c+4)).id();
        }else parts=Arrays.stream(v).mapToInt(x->f(x).id()).toArray();
        return new V(constant(t+Arrays.toString(parts),type(t),OP_CONSTANT_COMPOSITE,parts),t);
    }

    /** One element of a list of constants, by a number known only when the shader runs. */
    V pick(V index,V... table){
        require(index.type()==T.INT,"index "+index);
        T t=table[0].type();
        int[] ids=Arrays.stream(table).mapToInt(V::id).toArray();
        String key="table"+Arrays.toString(ids);
        Integer variable=known.get(key);
        if(variable==null){
            int array=declare("array "+t+table.length,OP_TYPE_ARRAY,type(t),i(table.length).id());
            int values=constant("values of "+key,array,OP_CONSTANT_COMPOSITE,ids), at=pointer(SC_PRIVATE,array);
            variable=b.id();
            Builder.op(b.globals,OP_VARIABLE,at,variable,SC_PRIVATE,values);
            known.put(key,variable);
        }
        return new V(b.val(OP_LOAD,type(t),b.val(OP_ACCESS_CHAIN,pointer(SC_PRIVATE,type(t)),variable,index.id())),t);
    }

    private int variable(String key,int storage,T t){
        Integer k=known.get(key);
        if(k!=null){
            require(pointed.get(k)==t,key+" is "+pointed.get(k)+", not "+t);
            return k;
        }
        int pointer=pointer(storage,type(t)), id=b.id();
        Builder.op(b.globals,OP_VARIABLE,pointer,id,storage);
        known.put(key,id);
        pointed.put(id,t);
        io.add(id);
        return id;
    }
    private V builtin(String name,int number,T t){
        boolean first=!known.containsKey(name);
        int v=variable(name,SC_INPUT,t);
        if(first)Builder.op(b.decorations,OP_DECORATE,v,DEC_BUILTIN,number);
        return new V(b.val(OP_LOAD,type(t),v),t);
    }
    V vertexIndex(){require(!fragment,"vertex only");return builtin("vertexIndex",BUILTIN_VERTEX_INDEX,T.INT);}
    V frontFacing(){require(fragment,"fragment only");return builtin("frontFacing",BUILTIN_FRONT_FACING,T.BOOL);}
    V fragCoord(){require(fragment,"fragment only");return builtin("fragCoord",BUILTIN_FRAG_COORD,T.VEC4);}

    /** A vertex attribute. */
    V in(String name,GpuShaders.Kind kind){return in(name,kind,0);}
    private V in(String name,GpuShaders.Kind kind,int from){
        require(!fragment,"attributes are for the vertex shader");
        String key=from==0?name:name+"+"+from;
        boolean first=!known.containsKey("in "+key);
        int v=variable("in "+key,SC_INPUT,kind.type);
        if(first){
            var a=new GpuShaders.Attribute(name,link.attributes.size(),kind,from);
            require(link.attributes.put(key,a)==null,"two "+key);
            Builder.op(b.decorations,OP_DECORATE,v,DEC_LOCATION,a.location());
        }
        return new V(b.val(OP_LOAD,type(kind.type),v),kind.type);
    }
    /**
     * An attribute of real numbers that may lie anywhere: Vulkan reads a real number only from a multiple of 4 bytes, but
     * single bytes from everywhere. Put together again they are the same number to the last bit.
     */
    V inBytes(String name,GpuShaders.Kind kind){
        int n=switch(kind){
            case BYTES_OF_1->1;
            case BYTES_OF_3->3;
            default->throw new IllegalArgumentException("shader: "+kind+" is not read as bytes");
        };
        V[] parts=new V[n];
        for(int k=0;k<n;k++){
            V four=in(name,kind,4*k), bits=left(get(four,3),i(24));
            for(int j=0;j<3;j++)bits=or(bits,left(and(get(four,j),i(255)),i(8*j)));
            parts[k]=new V(b.val(OP_BITCAST,type(T.FLOAT),bits.id()),T.FLOAT);
        }
        return n==1?parts[0]:join(parts);
    }
    /** Hands a value to the fragment shader. flat: that of the triangle's last vertex, as in OpenGL. */
    void out(String name,V value,boolean flat){
        require(!fragment&&value.type().real(),"handed on: "+name);
        var v=new Link.Varying(link.varyings.size(),value.type(),flat);
        require(link.varyings.put(name,v)==null,"handed on twice: "+name);
        link.flat|=flat;
        int to=variable("out "+name,SC_OUTPUT,value.type());
        Builder.op(b.decorations,OP_DECORATE,to,DEC_LOCATION,v.location());
        store(to,value);
    }
    void out(String name,V value){out(name,value,false);}
    /** What the vertex shader handed on. */
    V from(String name){
        Link.Varying v=link.varyings.get(name);
        require(fragment&&v!=null,"not handed on: "+name);
        boolean first=!known.containsKey("from "+name);
        int at=variable("from "+name,SC_INPUT,v.type());
        if(first){
            Builder.op(b.decorations,OP_DECORATE,at,DEC_LOCATION,v.location());
            if(v.flat())Builder.op(b.decorations,OP_DECORATE,at,DEC_FLAT);
        }
        return new V(b.val(OP_LOAD,type(v.type()),at),v.type());
    }
    private void store(int to,V value){Builder.op(b.code,OP_STORE,to,value.id());}

    /**
     * The vertex's place, given in OpenGL's clip space: only depth changes, from -w..w to 0..w. Not marked Invariant, although some
     * pipelines draw where depth is equal to what another shader wrote: the game's shaders are not either, and on NVIDIA the
     * mark moves single pixels away from OpenGL's. GpuDeviceProbe draws those pipelines over the other shader's depth.
     */
    void position(V clip){
        require(!fragment&&clip.type()==T.VEC4,"position");
        int v=variable("position",SC_OUTPUT,T.VEC4);
        Builder.op(b.decorations,OP_DECORATE,v,DEC_BUILTIN,BUILTIN_POSITION);
        V w=get(clip,3);
        store(v,join(get(clip,0),get(clip,1),mul(add(get(clip,2),w),f(0.5)),w));
    }
    void pointSize(V size){
        require(!fragment&&size.type()==T.FLOAT,"point size");
        int v=variable("pointSize",SC_OUTPUT,T.FLOAT);
        Builder.op(b.decorations,OP_DECORATE,v,DEC_BUILTIN,BUILTIN_POINT_SIZE);
        link.points=true;
        store(v,size);
    }
    /** The pixel's colour. */
    void color(V rgba){
        require(fragment&&rgba.type()==T.VEC4,"colour");
        int v=variable("color",SC_OUTPUT,T.VEC4);
        Builder.op(b.decorations,OP_DECORATE,v,DEC_LOCATION,0);
        store(v,rgba);
    }

    V uniform(Uniforms u,String member){
        Integer v=known.get("block "+u.name());
        if(v==null){
            int[] types=u.members().stream().mapToInt(m->type(m.type())).toArray();
            int struct=declare("struct "+u.name(),OP_TYPE_STRUCT,types);
            Builder.op(b.decorations,OP_DECORATE,struct,DEC_BLOCK);
            for(int i=0;i<types.length;i++){
                Member m=u.members().get(i);
                Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,i,DEC_OFFSET,m.offset());
                if(m.type()!=T.MAT4)continue;
                Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,i,DEC_COL_MAJOR);
                Builder.op(b.decorations,OP_MEMBER_DECORATE,struct,i,DEC_MATRIX_STRIDE,16);
            }
            int pointer=pointer(SC_UNIFORM,struct);
            v=b.id();
            Builder.op(b.globals,OP_VARIABLE,pointer,v,SC_UNIFORM);
            Spirv.texture(b,v,link.block(u,stage));   // descriptor set and binding
            known.put("block "+u.name(),v);
        }
        int i=u.index(member);
        T t=u.members().get(i).type();
        return new V(b.val(OP_LOAD,type(t),b.val(OP_ACCESS_CHAIN,pointer(SC_UNIFORM,type(t)),v,i(i).id())),t);
    }

    // ---------------------------------------------------------------- arithmetic

    /** Two operands of one type; a single number is repeated to fit a vector. */
    private V both(V a,V c,int real,int whole){
        if(a.type()!=c.type()){
            if(a.type()==c.type().one())a=repeat(a,c.type().n);
            else if(c.type()==a.type().one())c=repeat(c,a.type().n);
        }
        require(a.type()==c.type()&&(a.type().real()&&real!=0||a.type().whole()&&whole!=0),"operands "+a.type()+" and "+c.type());
        return new V(b.val(a.type().real()?real:whole,type(a.type()),a.id(),c.id()),a.type());
    }
    V add(V a,V c){return both(a,c,OP_FADD,OP_IADD);}
    V sub(V a,V c){return both(a,c,OP_FSUB,OP_ISUB);}
    V div(V a,V c){return both(a,c,OP_FDIV,OP_SDIV);}
    V rest(V a,V c){return both(a,c,0,OP_SREM);}
    V or(V a,V c){return both(a,c,0,OP_BITWISE_OR);}
    V and(V a,V c){return both(a,c,0,OP_BITWISE_AND);}
    V left(V a,V c){return both(a,c,0,OP_SHIFT_LEFT);}
    V right(V a,V c){return both(a,c,0,OP_SHIFT_RIGHT);}
    /** Of matrices and vectors as in GLSL: a vector on the left is a row. Otherwise component by component. */
    V mul(V a,V c){
        if(a.type()!=T.MAT4&&c.type()!=T.MAT4)return both(a,c,OP_FMUL,OP_IMUL);
        require((a.type()==T.MAT4||a.type()==T.VEC4)&&(c.type()==T.MAT4||c.type()==T.VEC4),"product of "+a.type()+" and "+c.type());
        T t=a.type()==c.type()?T.MAT4:T.VEC4;
        return new V(b.val(a.type()==T.VEC4?OP_VECTOR_TIMES_MATRIX:c.type()==T.VEC4?OP_MATRIX_TIMES_VECTOR:OP_MATRIX_TIMES_MATRIX,type(t),a.id(),c.id()),t);
    }
    V mul(V first,V... more){
        for(V m:more)first=mul(first,m);
        return first;
    }
    V minus(V a){
        require(a.type().real(),"minus "+a.type());
        return new V(b.val(OP_FNEGATE,type(a.type()),a.id()),a.type());
    }
    V dot(V a,V c){
        require(a.type()==c.type()&&a.type().real()&&a.type().n>1,"dot product");
        return new V(b.val(OP_DOT,type(T.FLOAT),a.id(),c.id()),T.FLOAT);
    }
    /** Whole numbers as real ones. */
    V real(V a){
        require(a.type().whole(),"already real");
        T t=T.real(a.type().n);
        return new V(b.val(OP_CONVERT_S_TO_F,type(t),a.id()),t);
    }

    /** Some components, in the order asked for. */
    V get(V v,int... at){
        require((v.type().real()||v.type().whole())&&v.type().n>1&&Arrays.stream(at).allMatch(i->i>=0&&i<v.type().n),"components "+Arrays.toString(at)+" of "+v.type());
        T t=v.type().of(at.length);
        return new V(at.length==1?b.val(OP_COMPOSITE_EXTRACT,type(t),v.id(),at[0]):b.val(OP_VECTOR_SHUFFLE,type(t),cat(new int[]{v.id(),v.id()},at)),t);
    }
    /** One number of a uniform matrix. */
    V cell(V matrix,int column,int row){
        require(matrix.type()==T.MAT4,"a cell of "+matrix.type());
        return new V(b.val(OP_COMPOSITE_EXTRACT,type(T.FLOAT),matrix.id(),column,row),T.FLOAT);
    }
    /** Numbers and vectors put together into one vector. */
    V join(V... parts){
        int n=Arrays.stream(parts).mapToInt(p->p.type().n).sum();
        T one=parts[0].type().one();
        require((one==T.FLOAT||one==T.INT)&&n>=2&&n<=4&&Arrays.stream(parts).allMatch(p->p.type().one()==one),"vector of "+Arrays.toString(parts));
        T t=one.of(n);
        return new V(b.val(OP_COMPOSITE_CONSTRUCT,type(t),Arrays.stream(parts).mapToInt(V::id).toArray()),t);
    }
    V repeat(V one,int n){
        if(n==1)return one;
        V[] all=new V[n];
        Arrays.fill(all,one);
        return join(all);
    }
    V rgb(V color){return get(color,0,1,2);}
    V alpha(V color){return get(color,3);}

    /** A function of GLSL.std.450 whose arguments all have the result's type; single numbers are repeated. */
    private V call(int number,V... args){
        T t=args[0].type();
        for(V a:args)if(a.type().n>t.n)t=a.type();
        require(t.real(),"function of "+t);
        int[] words=new int[args.length+2];
        words[0]=glsl;
        words[1]=number;
        for(int i=0;i<args.length;i++){
            V a=args[i].type()==T.FLOAT?repeat(args[i],t.n):args[i];
            require(a.type()==t,"argument "+a.type()+" for "+t);
            words[i+2]=a.id();
        }
        return new V(b.val(OP_EXT_INST,type(t),words),t);
    }
    V min(V a,V c){return call(GLSL_FMIN,a,c);}
    V max(V a,V c){return call(GLSL_FMAX,a,c);}
    V clamp(V v,double from,double to){return call(GLSL_FCLAMP,v,f(from),f(to));}
    V mix(V a,V c,V share){return call(GLSL_FMIX,a,c,share);}
    V abs(V a){return call(GLSL_FABS,a);}
    V floor(V a){return call(GLSL_FLOOR,a);}
    V fract(V a){return call(GLSL_FRACT,a);}
    V round(V a){return call(GLSL_ROUND,a);}
    V sqrt(V a){return call(GLSL_SQRT,a);}
    V log2(V a){return call(GLSL_LOG2,a);}
    V sin(V a){return call(GLSL_SIN,a);}
    V cos(V a){return call(GLSL_COS,a);}
    V normalize(V a){return call(GLSL_NORMALIZE,a);}
    V smoothstep(V from,V to,V at){return call(GLSL_SMOOTHSTEP,from,to,at);}
    V length(V a){
        require(a.type().real()&&a.type().n>1,"length of "+a.type());
        return new V(b.val(OP_EXT_INST,type(T.FLOAT),glsl,GLSL_LENGTH,a.id()),T.FLOAT);
    }
    /** How much a value changes to the next pixel. */
    V across(V a){require(fragment&&a.type().real(),"derivative");return new V(b.val(OP_DPDX,type(a.type()),a.id()),a.type());}
    V down(V a){require(fragment&&a.type().real(),"derivative");return new V(b.val(OP_DPDY,type(a.type()),a.id()),a.type());}

    // ---------------------------------------------------------------- decisions

    private V compare(V a,V c,int real,int whole){
        require(a.type()==c.type()&&(a.type()==T.FLOAT&&real!=0||a.type()==T.INT&&whole!=0),"comparison of "+a.type()+" and "+c.type());
        return new V(b.val(a.type()==T.FLOAT?real:whole,type(T.BOOL),a.id(),c.id()),T.BOOL);
    }
    V less(V a,V c){return compare(a,c,OP_FORD_LESS_THAN,0);}
    V atMost(V a,V c){return compare(a,c,OP_FORD_LESS_EQUAL,0);}
    V atLeast(V a,V c){return compare(a,c,OP_FORD_GREATER_EQUAL,0);}
    V equal(V a,V c){return compare(a,c,OP_FORD_EQUAL,OP_IEQUAL);}
    /** One of two values; both are computed. */
    V choose(V condition,V yes,V no){
        require(condition.type()==T.BOOL&&yes.type()==no.type()&&yes.type()!=T.MAT4,"choice between "+yes.type()+" and "+no.type());
        int c=condition.id(), n=yes.type().n;
        if(n>1){
            int[] all=new int[n];
            Arrays.fill(all,c);
            c=b.val(OP_COMPOSITE_CONSTRUCT,declare("bool"+n,OP_TYPE_VECTOR,type(T.BOOL),n),all);
        }
        return new V(b.val(OP_SELECT,type(yes.type()),c,yes.id(),no.id()),yes.type());
    }
    /** One of two values; only that one is computed. */
    V branch(V condition,Supplier<V> yes,Supplier<V> no){
        require(condition.type()==T.BOOL,"condition "+condition.type());
        int a=b.id(), c=b.id(), end=b.id();
        Builder.op(b.code,OP_SELECTION_MERGE,end,0);
        Builder.op(b.code,OP_BRANCH_CONDITIONAL,condition.id(),a,c);
        label(a);
        V first=yes.get();
        int firstEnd=block;
        Builder.op(b.code,OP_BRANCH,end);
        label(c);
        V second=no.get();
        int secondEnd=block;
        Builder.op(b.code,OP_BRANCH,end);
        label(end);
        require(first.type()==second.type(),"branches of "+first.type()+" and "+second.type());
        return new V(b.val(OP_PHI,type(first.type()),first.id(),firstEnd,second.id(),secondEnd),first.type());
    }
    /**
     * The sum of `each` for from, from+step, ... as long as that is at most `last`: vectors of four numbers, zero for none.
     * `from` and `last` must be limited by the caller: from 2^24 on, adding a small step changes nothing and the loop never ends.
     */
    V sum(V from,V last,V step,UnaryOperator<V> each){
        require(from.type()==T.FLOAT&&last.type()==T.FLOAT&&step.type()==T.FLOAT,"a loop counts in single real numbers");
        V zero=constant(0,0,0,0);
        int head=b.id(), test=b.id(), body=b.id(), again=b.id(), end=b.id(), nextAt=b.id(), nextSum=b.id(), before=block;
        Builder.op(b.code,OP_BRANCH,head);
        label(head);
        V at=new V(b.val(OP_PHI,type(T.FLOAT),from.id(),before,nextAt,again),T.FLOAT);
        V sum=new V(b.val(OP_PHI,type(T.VEC4),zero.id(),before,nextSum,again),T.VEC4);
        Builder.op(b.code,OP_LOOP_MERGE,end,again,0);
        Builder.op(b.code,OP_BRANCH,test);
        label(test);
        Builder.op(b.code,OP_BRANCH_CONDITIONAL,atMost(at,last).id(),body,end);
        label(body);
        V one=each.apply(at);
        require(one.type()==T.VEC4,"sum of "+one.type());
        Builder.op(b.code,OP_FADD,type(T.VEC4),nextSum,sum.id(),one.id());
        Builder.op(b.code,OP_BRANCH,again);
        label(again);
        Builder.op(b.code,OP_FADD,type(T.FLOAT),nextAt,at.id(),step.id());
        Builder.op(b.code,OP_BRANCH,head);
        label(end);
        return sum;
    }
    /** Draws nothing at this pixel if the condition holds. */
    void discard(V condition){
        require(fragment&&condition.type()==T.BOOL,"discard");
        int kill=b.id(), on=b.id();
        Builder.op(b.code,OP_SELECTION_MERGE,on,0);
        Builder.op(b.code,OP_BRANCH_CONDITIONAL,condition.id(),kill,on);
        Builder.op(b.code,OP_LABEL,kill);
        Builder.op(b.code,OP_KILL);
        label(on);
    }

    // ---------------------------------------------------------------- textures

    private int image(GpuShaders.Shape s){
        return switch(s){
            case FLAT->declare("image 2D",OP_TYPE_IMAGE,type(T.FLOAT),DIM_2D,0,0,0,1,0);
            case CUBE->declare("image cube",OP_TYPE_IMAGE,type(T.FLOAT),DIM_CUBE,0,0,0,1,0);
            case LIST->declare("image list",OP_TYPE_IMAGE,type(T.INT),DIM_BUFFER,0,0,0,1,0);
        };
    }
    /** What a shader reads a texture through: with its sampler, except for a LIST, which has none. */
    private int texture(String name,GpuShaders.Shape s){
        int image=image(s), t=s==GpuShaders.Shape.LIST?image:declare("sampled "+s,OP_TYPE_SAMPLED_IMAGE,image);
        Integer v=known.get("texture "+name);
        if(v==null){
            if(s==GpuShaders.Shape.LIST)Builder.op(b.preamble,OP_CAPABILITY,CAP_SAMPLED_BUFFER);
            int pointer=pointer(SC_UNIFORM_CONSTANT,t);
            v=b.id();
            Builder.op(b.globals,OP_VARIABLE,pointer,v,SC_UNIFORM_CONSTANT);
            known.put("texture "+name,v);
            Spirv.texture(b,v,link.texture(name,s,stage));
        }
        return b.val(OP_LOAD,t,v);
    }
    /** Filtered, with the mip level the picture needs; a vertex shader has only the first. */
    V sample(String name,V at){
        if(!fragment)return sample(name,at,f(0));
        require(at.type()==T.VEC2||at.type()==T.VEC3,"texture position "+at.type());
        return new V(b.val(OP_IMAGE_SAMPLE_IMPLICIT_LOD,type(T.VEC4),texture(name,at.type()==T.VEC3?GpuShaders.Shape.CUBE:GpuShaders.Shape.FLAT),at.id()),T.VEC4);
    }
    V sample(String name,V at,V level){
        require(at.type()==T.VEC2&&level.type()==T.FLOAT,"texture position "+at.type()+", level "+level.type());
        return new V(b.val(OP_IMAGE_SAMPLE_EXPLICIT_LOD,type(T.VEC4),texture(name,GpuShaders.Shape.FLAT),at.id(),IMAGE_OPERAND_LOD,level.id()),T.VEC4);
    }
    V sample(String name,V at,V across,V down){
        require(at.type()==T.VEC2&&across.type()==T.VEC2&&down.type()==T.VEC2,"texture position and derivatives");
        return new V(b.val(OP_IMAGE_SAMPLE_EXPLICIT_LOD,type(T.VEC4),texture(name,GpuShaders.Shape.FLAT),at.id(),IMAGE_OPERAND_GRAD,across.id(),down.id()),T.VEC4);
    }
    /** One texel of the first mip level, unfiltered. */
    V texel(String name,V at){
        require(at.type()==T.INT2,"texel "+at.type());
        int image=b.val(OP_IMAGE,image(GpuShaders.Shape.FLAT),texture(name,GpuShaders.Shape.FLAT));
        return new V(b.val(OP_IMAGE_FETCH,type(T.VEC4),image,at.id(),IMAGE_OPERAND_LOD,i(0).id()),T.VEC4);
    }
    /** One whole number of a texel buffer. */
    V number(String name,V at){
        require(at.type()==T.INT,"element "+at.type());
        return get(new V(b.val(OP_IMAGE_FETCH,type(T.INT4),texture(name,GpuShaders.Shape.LIST),at.id()),T.INT4),0);
    }
}
