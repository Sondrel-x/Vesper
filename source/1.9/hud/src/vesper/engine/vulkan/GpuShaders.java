package vesper.engine.vulkan;

import static vesper.engine.vulkan.ShaderCode.T.*;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import vesper.engine.vulkan.ShaderCode.Link;
import vesper.engine.vulkan.ShaderCode.Uniforms;
import vesper.engine.vulkan.ShaderCode.V;

/**
 * Vesper's own versions of the game's shaders, as SPIR-V, found by the names and defines a RenderPipeline gives them. What is
 * not here is refused by GpuPipelines. The game's shader files are not contained in this: these are written to give the same
 * picture from the same uniform blocks, textures and attributes, and GpuDeviceProbe compares them. The numbers that make the
 * game's look come from the installed game's files (GameNumbers); a shader whose numbers cannot be read is refused.
 *
 * Most of the game's shaders are one shader with parts left out: Surface. The others follow it.
 *
 * Two things differ from OpenGL. Clip-space depth runs from 0 to w instead of -w to w (ShaderCode.position). And y needs
 * nothing: row 0 of an image is y = -1 in both, so everything drawn into a texture, copied from it or sampled again has the same
 * rows as in OpenGL. Only showing a picture in a window has to turn it over.
 */
final class GpuShaders{
    private GpuShaders(){}

    /** A uniform block: its binding, how many bytes it has, and which stages read it. */
    record Block(String name,int binding,int bytes,int stages){}
    /** FLAT = an ordinary texture, CUBE = a cube map, LIST = a texel buffer of bytes. */
    enum Shape{FLAT,CUBE,LIST}
    record Texture(String name,int binding,Shape shape,int stages){}
    /** The place of a vertex attribute and what it must be in the vertex format. from = bytes into it, for one read in parts. */
    record Attribute(String name,int location,Kind kind,int from){}
    enum Kind{
        FLOAT3(VEC3,4),FLOAT2(VEC2,4),FLOAT1(FLOAT,4),COLOR(VEC4,1),
        /** Two whole numbers of 16 bits. */
        SHORT2(INT2,2),
        /** Three signed bytes for -1 to 1. */
        NORMAL(VEC3,1),
        /** FLOAT1 and FLOAT3 where they may not be a multiple of 4 bytes into the buffer (ShaderCode.inBytes): four bytes of it. */
        BYTES_OF_1(INT4,1),BYTES_OF_3(INT4,1);
        final ShaderCode.T type;
        /** Its address has to be a multiple of this many bytes: the size of one component. */
        final int align;
        Kind(ShaderCode.T type,int align){
            this.type=type;
            this.align=align;
        }
    }
    /** flat = a value handed on is that of a triangle's last vertex, which Vulkan has to be told. points = it sets the size of points. */
    record Program(String name,int[] vertex,int[] fragment,List<Block> blocks,List<Texture> textures,List<Attribute> attributes,boolean flat,boolean points){}

    /** The defines of a pipeline: names with a value and names without. */
    record Defines(Map<String,String> values,Set<String> flags){
        static final Defines NONE=new Defines(Map.of(),Set.of());
        boolean has(String flag){return flags.contains(flag);}
        /** NaN if it is not defined. */
        float number(String name){
            String v=values.get(name);
            return v==null?Float.NaN:Float.parseFloat(v);
        }
    }

    // ---------------------------------------------------------------- uniform blocks of the game

    static final Uniforms TRANSFORMS=Uniforms.of("DynamicTransforms","ModelViewMat",MAT4,"ColorModulator",VEC4,"ModelOffset",VEC3,"TextureMat",MAT4),
            PROJECTION=Uniforms.of("Projection","ProjMat",MAT4),
            GLOBALS=Uniforms.of("Globals","CameraBlockPos",INT3,"CameraOffset",VEC3,"ScreenSize",VEC2,"GlintAlpha",FLOAT,"GameTime",FLOAT,"MenuBlurRadius",INT,"UseRgss",INT),
            SECTION=Uniforms.of("ChunkSection","ModelViewMat",MAT4,"ChunkVisibility",FLOAT,"TextureSize",INT2,"ChunkPosition",INT3),
            FOG=Uniforms.of("Fog","FogColor",VEC4,"FogEnvironmentalStart",FLOAT,"FogEnvironmentalEnd",FLOAT,"FogRenderDistanceStart",FLOAT,"FogRenderDistanceEnd",FLOAT,
                    "FogSkyEnd",FLOAT,"FogCloudsEnd",FLOAT),
            LIGHTING=Uniforms.of("Lighting","Light0_Direction",VEC3,"Light1_Direction",VEC3),
            SPRITE=Uniforms.of("SpriteAnimationInfo","ProjectionMatrix",MAT4,"SpriteMatrix",MAT4,"UPadding",FLOAT,"VPadding",FLOAT,"MipMapLevel",INT),
            CLOUDS=Uniforms.of("CloudInfo","CloudColor",VEC4,"CloudOffset",VEC3,"CellSize",VEC3),
            LIGHTMAP=Uniforms.of("LightmapInfo","AmbientLightFactor",FLOAT,"SkyFactor",FLOAT,"BlockFactor",FLOAT,"NightVisionFactor",FLOAT,"DarknessScale",FLOAT,
                    "DarkenWorldFactor",FLOAT,"BrightnessFactor",FLOAT,"SkyLightColor",VEC3,"AmbientColor",VEC3);
    /** Those of the post effects. The game adds one size for each further input to the first; no shader reads them. */
    static final Uniforms SIZES=Uniforms.of("SamplerInfo","OutSize",VEC2,"InSize",VEC2),
            BLUR=Uniforms.of("BlurConfig","BlurDir",VEC2,"Radius",FLOAT),
            CONVOLVE=Uniforms.of("ColorConfig","RedMatrix",VEC3,"GreenMatrix",VEC3,"BlueMatrix",VEC3),
            BITS=Uniforms.of("BitsConfig","Resolution",FLOAT,"MosaicSize",FLOAT),
            BLIT=Uniforms.of("BlitConfig","ColorModulate",VEC4),
            INVERT=Uniforms.of("InvertConfig","InverseAmount",FLOAT),
            ROTSCALE=Uniforms.of("RotScaleConfig","InScale",VEC2,"InOffset",VEC2,"InRotation",FLOAT),
            SPIDER=Uniforms.of("SpiderConfig","Scissor",VEC4,"Vignette",VEC4);

    // ---------------------------------------------------------------- the list

    private interface Stage{void write(ShaderCode c,Defines d);}
    /** defines = every define it knows; a pipeline with another one is refused. */
    private record Recipe(Set<String> defines,Stage vertex,Stage fragment){}

    private static final Map<String,Recipe> RECIPES=new HashMap<>();
    private static final String CUTOFF="ALPHA_CUTOUT", LIGHT="include/light.glsl", LINES="core/rendertype_lines.vsh", CLOUD="core/rendertype_clouds.vsh",
            PORTAL="core/rendertype_end_portal.fsh", LIGHTS="core/lightmap.fsh";
    /** A limit for alpha that stands in the game's shader. */
    private static final float GAMES=Float.NEGATIVE_INFINITY;

    private static void add(String vertex,String fragment,Set<String> defines,Stage v,Stage f){
        RECIPES.put("minecraft:"+path(vertex)+" minecraft:"+path(fragment),new Recipe(defines,v,f));
    }
    /** The game keeps those of the post effects in a folder of their own. */
    private static String path(String name){return name.startsWith("post/")?name:"core/"+name;}
    /** A pass of a post effect: one triangle over the target, its colours made from the input textures. */
    private static void post(String fragment,Consumer<ShaderCode> f){add("screenquad","post/"+fragment,Set.of(),(c,d)->wholeTarget(c),(c,d)->f.accept(c));}
    private static void add(String name,Set<String> defines,Function<Defines,Surface> s){add(name,name,defines,(c,d)->s.apply(d).vertex(c),(c,d)->s.apply(d).fragment(c));}
    private static void add(String name,Surface s){add(name,Set.of(),d->s);}
    private static void add(String name,Stage v,Stage f){add(name,name,Set.of(),v,f);}

    static{
        // Terrain, blocks and entities.
        add("terrain","terrain",Set.of(CUTOFF),(c,d)->terrain(c),(c,d)->terrain(c,d.number(CUTOFF)));
        add("block",Set.of(CUTOFF),d->new Surface().color().light(Light.SMOOTH).texture().offset().cut(Cut.ALL,d.number(CUTOFF)).fog(Fog.BLEND));
        add("rendertype_translucent_moving_block",new Surface().color().light(Light.LEVEL).texture().fog(Fog.BLEND));
        add("rendertype_crumbling",new Surface().color().texture().cut(Cut.TINTED,GAMES).fog(Fog.BLEND));
        add("entity","entity",Set.of(CUTOFF,"PER_FACE_LIGHTING","NO_CARDINAL_LIGHTING","NO_OVERLAY","EMISSIVE","APPLY_TEXTURE_MATRIX"),GpuShaders::entityVertex,GpuShaders::entityFragment);
        add("rendertype_entity_decal",GpuShaders::decalVertex,GpuShaders::decalFragment);
        add("rendertype_entity_alpha",(c,d)->new Surface().color().texture().vertex(c),(c,d)->alphaMask(c));
        add("rendertype_entity_shadow",new Surface().color().texture().clamped().fog(Fog.BLEND));
        add("rendertype_item_entity_translucent_cull",new Surface().color().lamps().light(Light.LEVEL).texture().cut(Cut.ALL,GAMES).fog(Fog.BLEND));
        add("rendertype_leash",new Surface().color().flat().light(Light.LEVEL).fog(Fog.BLEND));
        add("rendertype_outline",(c,d)->new Surface().color().texture().vertex(c),(c,d)->outline(c));
        add("glint",(c,d)->new Surface().texture().moved().fog(Fog.BLEND).vertex(c),(c,d)->glint(c));
        // Text and GUI.
        Surface text=new Surface().color().light(Light.LEVEL).texture().cut(Cut.ALL,GAMES).fog(Fog.BLEND);
        add("rendertype_text",text);
        add("rendertype_text_intensity",text.intensity());
        add("rendertype_text_background",new Surface().color().light(Light.LEVEL).cut(Cut.ALL,GAMES).fog(Fog.BLEND));
        add("rendertype_text_see_through",new Surface().color().texture().cut(Cut.TINTED,GAMES));
        add("rendertype_text_intensity_see_through",new Surface().color().texture().intensity().cut(Cut.TINTED,GAMES));
        add("rendertype_text_background_see_through",new Surface().color().cut(Cut.TINTED,GAMES));
        Surface colored=new Surface().color().cut(Cut.TINTED,0);
        add("gui",colored);
        add("position_color",colored);
        add("position_tex_color",new Surface().color().texture().cut(Cut.TINTED,0));
        add("position_tex",new Surface().texture().cut(Cut.TINTED,0));
        add("panorama",(c,d)->{V p=c.in("Position",Kind.FLOAT3);c.position(clip(c,p));c.out("direction",p);},(c,d)->c.color(c.sample("Sampler0",c.from("direction"))));
        // Particles, weather, sky, light.
        add("particle",text);
        add("position",new Surface().fog(Fog.BLEND));
        add("sky",new Surface().fog(Fog.SKY));
        add("stars",new Surface());
        add("rendertype_water_mask",new Surface());
        add("rendertype_lightning",new Surface().color().fog(Fog.FADE));
        add("rendertype_beacon_beam",new Surface().color().texture().fog(Fog.DEPTH));
        add("rendertype_world_border",new Surface().texture().moved().offset().cut(Cut.TINTED,0));
        add("rendertype_end_portal","rendertype_end_portal",Set.of("PORTAL_LAYERS"),(c,d)->portal(c),GpuShaders::portal);
        add("rendertype_clouds",(c,d)->cloudVertex(c),(c,d)->{
            V color=c.from("color");
            V left=c.sub(c.f(1),strength(c,c.get(c.from("distance"),0),c.f(0),c.uniform(FOG,"FogCloudsEnd")));
            c.color(c.join(c.rgb(color),c.mul(c.alpha(color),left)));
        });
        // Lines and points.
        add("rendertype_lines",(c,d)->line(c),(c,d)->new Surface().color().fog(Fog.BLEND).fragment(c));
        add("debug_point","position_color",Set.of(),(c,d)->{colored.vertex(c);c.pointSize(c.in("LineWidth",Kind.FLOAT1));},(c,d)->colored.fragment(c));
        // Whole textures: animated sprites, the light texture, showing one texture in another.
        add("animate_sprite","animate_sprite_blit",Set.of(),(c,d)->sprite(c),(c,d)->c.color(frame(c,"Sprite")));
        add("animate_sprite","animate_sprite_interpolate",Set.of(),(c,d)->sprite(c),(c,d)->c.color(c.mix(frame(c,"CurrentSprite"),frame(c,"NextSprite"),c.from("progress"))));
        add("screenquad","blit_screen",Set.of(),(c,d)->wholeTarget(c),(c,d)->c.color(c.sample("InSampler",c.from("place"))));
        add("screenquad","lightmap",Set.of(),(c,d)->wholeTarget(c),(c,d)->lightTexture(c));
        // Post effects: menu blur, glowing outlines, Fabulous graphics, and seeing as a creeper, spider or enderman.
        post("blit",c->c.color(c.mul(input(c),c.uniform(BLIT,"ColorModulate"))));
        post("invert",c->{
            V color=c.rgb(input(c));
            c.color(c.join(c.mix(color,c.sub(c.f(1),color),c.uniform(INVERT,"InverseAmount")),c.f(1)));
        });
        post("box_blur",GpuShaders::blur);
        post("entity_outline_box_blur",GpuShaders::outlineBlur);
        post("entity_sobel",GpuShaders::edges);
        post("color_convolve",GpuShaders::convolve);
        post("bits",GpuShaders::bits);
        post("transparency",GpuShaders::layers);
        add("post/rotscale","post/spiderclip",Set.of(),(c,d)->turned(c),(c,d)->spider(c));
    }

    /** The names of every pair of shaders there is, "vertex fragment". */
    static Set<String> names(){return new TreeSet<>(RECIPES.keySet());}
    /** The defines a pair can be made with. */
    static Set<String> defines(String pair){return RECIPES.get(pair).defines();}

    /** Why there is no Vulkan version of these shaders; null = there is one. */
    static String problem(String vertex,String fragment,Defines d){
        String unknown=unknown(vertex,fragment,d);
        if(unknown!=null)return unknown;
        try{
            program(vertex,fragment,d,GameNumbers.INSTALLED);
            return null;
        }catch(GpuContext.Refused e){
            return e.getMessage();
        }
    }
    private static String unknown(String vertex,String fragment,Defines d){
        Recipe r=RECIPES.get(vertex+" "+fragment);
        if(r==null)return "no Vulkan version of the shaders "+vertex+" and "+fragment;
        Set<String> unknown=new TreeSet<>(d.values().keySet());
        unknown.addAll(d.flags());
        unknown.removeAll(r.defines());
        if(!unknown.isEmpty())return "the Vulkan version of "+fragment+" does not know "+unknown;
        for(var v:d.values().entrySet())try{
            if(!Float.isFinite(Float.parseFloat(v.getValue())))throw new NumberFormatException();
        }catch(NumberFormatException e){return v.getKey()+" is not a number: "+v.getValue();}
        return null;
    }
    /** Null when there is no Vulkan version; the same object every time for the same names and defines. */
    static Program find(String vertex,String fragment,Defines d){
        return problem(vertex,fragment,d)!=null?null:program(vertex,fragment,d,GameNumbers.INSTALLED);
    }
    /** With the numbers of this game; throws Refused with the reason when there is no Vulkan version. */
    static Program program(String vertex,String fragment,Defines d,GameNumbers game){
        String unknown=unknown(vertex,fragment,d);
        if(unknown!=null)throw new GpuContext.Refused(unknown);
        String pair=vertex+" "+fragment, key=pair+" "+new java.util.TreeMap<>(d.values())+new TreeSet<>(d.flags());
        synchronized(game.programs){
            Program p=game.programs.get(key);
            if(p==null)game.programs.put(key,p=make(key,RECIPES.get(pair),d,new Link(game,fragment.substring(fragment.indexOf(':')+1)+".fsh")));
            return p;
        }
    }
    private static Program make(String name,Recipe r,Defines d,Link link){
        ShaderCode v=new ShaderCode(link,false), f=new ShaderCode(link,true);
        r.vertex().write(v,d);
        r.fragment().write(f,d);
        return new Program(name,v.words(),f.words(),List.copyOf(link.blocks.values()),List.copyOf(link.textures.values()),List.copyOf(link.attributes.values()),link.flat,link.points);
    }

    // ---------------------------------------------------------------- shared parts

    /** Where a point is on screen, in OpenGL's clip space. */
    private static V clip(ShaderCode c,V position){
        return c.mul(c.uniform(PROJECTION,"ProjMat"),c.uniform(TRANSFORMS,"ModelViewMat"),c.join(position,c.f(1)));
    }
    /** The two distances fog goes by: straight, and the larger of horizontal and vertical. */
    private static V distances(ShaderCode c,V position){
        return c.join(c.length(position),c.max(c.length(c.get(position,0,2)),c.abs(c.get(position,1))));
    }
    /** 0 up to start (decided first), 1 from end on, linear between. */
    private static V strength(ShaderCode c,V distance,V start,V end){
        V part=c.div(c.sub(distance,start),c.sub(end,start));
        return c.choose(c.atMost(distance,start),c.f(0),c.choose(c.atLeast(distance,end),c.f(1),part));
    }
    /** The stronger of the two fogs of the world. */
    private static V strength(ShaderCode c,V distances){
        return c.max(strength(c,c.get(distances,0),c.uniform(FOG,"FogEnvironmentalStart"),c.uniform(FOG,"FogEnvironmentalEnd")),
                strength(c,c.get(distances,1),c.uniform(FOG,"FogRenderDistanceStart"),c.uniform(FOG,"FogRenderDistanceEnd")));
    }
    /** Colours turn to the fog's; its alpha is how much at most. Alpha stays. */
    private static V fogged(ShaderCode c,V color,V strength){
        V fog=c.uniform(FOG,"FogColor");
        return c.join(c.mix(c.rgb(color),c.rgb(fog),c.mul(strength,c.alpha(fog))),c.alpha(color));
    }
    private static V fogged(ShaderCode c,V color){return fogged(c,color,strength(c,c.from("distance")));}
    /** Light coordinates count 16 for one of the light texture's 16 levels. */
    private static V levelLight(ShaderCode c){return c.texel("Sampler2",c.div(c.in("UV2",Kind.SHORT2),c.i(16)));}
    private static V smoothLight(ShaderCode c){
        V at=c.add(c.div(c.real(c.in("UV2",Kind.SHORT2)),c.f(256)),c.f(0.5/16));
        return c.sample("Sampler2",c.clamp(at,0.5/16,15.5/16));
    }
    /** How directly each of the two lamps shines on a surface. */
    private static V facing(ShaderCode c){
        V normal=c.in("Normal",Kind.NORMAL);
        return c.join(c.dot(c.uniform(LIGHTING,"Light0_Direction"),normal),c.dot(c.uniform(LIGHTING,"Light1_Direction"),normal));
    }
    /** Some light comes from everywhere, the rest from the lamps in front. */
    private static V lit(ShaderCode c,V facing,V color){
        V lamps=c.max(facing,c.f(0)), power=c.f(c.link.game.defined(LIGHT,"MINECRAFT_LIGHT_POWER")), around=c.f(c.link.game.defined(LIGHT,"MINECRAFT_AMBIENT_LIGHT"));
        V all=c.min(c.f(1),c.add(c.mul(c.add(c.get(lamps,0),c.get(lamps,1)),power),around));
        return c.join(c.mul(c.rgb(color),all),c.alpha(color));
    }
    private static V movedUv(ShaderCode c){return c.get(c.mul(c.uniform(TRANSFORMS,"TextureMat"),c.join(c.in("UV0",Kind.FLOAT2),c.f(0),c.f(1))),0,1);}
    private static void below(ShaderCode c,V alpha,double limit){c.discard(c.less(alpha,c.f(limit)));}
    /** By the limit in the game's own shader. */
    private static void below(ShaderCode c,V alpha){below(c,alpha,c.link.game.cutoff(c.link.fragment));}

    // ---------------------------------------------------------------- the common shader

    private enum Light{NONE,/** One level's texel. */LEVEL,/** Between levels. */SMOOTH}
    /** What is compared with the limit: texture and vertex colour, or those and the modulator. A limit of 0 means exactly 0, GAMES the one in the game's shader. */
    private enum Cut{TINTED,ALL}
    private enum Fog{NONE,BLEND,/** By the sky's own distance. */SKY,/** Everything gets fainter. */FADE,/** By the distance that depth tells. */DEPTH}

    /**
     * Position, [vertex colour, [lamps], [light texture]], [texture, [only its red]], [nothing where alpha is low], colour
     * modulator, [fog]. Immutable: each call returns a changed copy.
     */
    private record Surface(boolean hasColor,boolean isFlat,boolean hasLamps,Light level,boolean hasTexture,boolean onlyRed,boolean isMoved,boolean isClamped,boolean hasOffset,
                           Cut what,float limit,Fog kind){
        Surface(){this(false,false,false,Light.NONE,false,false,false,false,false,Cut.TINTED,Float.NaN,Fog.NONE);}
        Surface color(){return new Surface(true,isFlat,hasLamps,level,hasTexture,onlyRed,isMoved,isClamped,hasOffset,what,limit,kind);}
        Surface flat(){return new Surface(hasColor,true,hasLamps,level,hasTexture,onlyRed,isMoved,isClamped,hasOffset,what,limit,kind);}
        Surface lamps(){return new Surface(hasColor,isFlat,true,level,hasTexture,onlyRed,isMoved,isClamped,hasOffset,what,limit,kind);}
        Surface light(Light l){return new Surface(hasColor,isFlat,hasLamps,l,hasTexture,onlyRed,isMoved,isClamped,hasOffset,what,limit,kind);}
        Surface texture(){return new Surface(hasColor,isFlat,hasLamps,level,true,onlyRed,isMoved,isClamped,hasOffset,what,limit,kind);}
        Surface intensity(){return new Surface(hasColor,isFlat,hasLamps,level,hasTexture,true,isMoved,isClamped,hasOffset,what,limit,kind);}
        /** Texture positions go through the texture matrix. */
        Surface moved(){return new Surface(hasColor,isFlat,hasLamps,level,hasTexture,onlyRed,true,isClamped,hasOffset,what,limit,kind);}
        /** Texture positions end at the texture's edge. */
        Surface clamped(){return new Surface(hasColor,isFlat,hasLamps,level,hasTexture,onlyRed,isMoved,true,hasOffset,what,limit,kind);}
        /** Positions are moved by the model offset. */
        Surface offset(){return new Surface(hasColor,isFlat,hasLamps,level,hasTexture,onlyRed,isMoved,isClamped,true,what,limit,kind);}
        /** NaN: nothing is cut. */
        Surface cut(Cut c,float below){return new Surface(hasColor,isFlat,hasLamps,level,hasTexture,onlyRed,isMoved,isClamped,hasOffset,c,below,kind);}
        Surface fog(Fog f){return new Surface(hasColor,isFlat,hasLamps,level,hasTexture,onlyRed,isMoved,isClamped,hasOffset,what,limit,f);}

        void vertex(ShaderCode c){
            V at=c.in("Position",Kind.FLOAT3);
            if(hasOffset)at=c.add(at,c.uniform(TRANSFORMS,"ModelOffset"));
            c.position(clip(c,at));
            if(hasColor){
                V color=c.in("Color",Kind.COLOR);
                if(hasLamps)color=lit(c,facing(c),color);
                if(level!=Light.NONE)color=c.mul(color,level==Light.LEVEL?levelLight(c):smoothLight(c));
                c.out("color",color,isFlat);
            }
            if(hasTexture)c.out("uv",isMoved?movedUv(c):c.in("UV0",Kind.FLOAT2));
            if(kind==Fog.BLEND||kind==Fog.SKY||kind==Fog.FADE)c.out("distance",distances(c,at));
        }
        void fragment(ShaderCode c){
            V color=null;
            if(hasTexture){
                V uv=c.from("uv");
                color=c.sample("Sampler0",isClamped?c.clamp(uv,0,1):uv);
                if(onlyRed)color=c.get(color,0,0,0,0);
            }
            if(hasColor)color=color==null?c.from("color"):c.mul(color,c.from("color"));
            if(what==Cut.TINTED)cut(c,color);
            V modulator=c.uniform(TRANSFORMS,"ColorModulator");
            color=color==null?modulator:c.mul(color,modulator);
            if(what==Cut.ALL)cut(c,color);
            c.color(switch(kind){
                case NONE->color;
                case BLEND->fogged(c,color);
                case FADE->c.mul(color,c.sub(c.f(1),strength(c,c.from("distance"))));
                case SKY->{
                    // Straight distance from 0 to the sky's end; from there on also the other one, which matters where that is larger.
                    V d=c.from("distance"), end=c.uniform(FOG,"FogSkyEnd");
                    yield fogged(c,color,c.max(strength(c,c.get(d,0),c.f(0),end),strength(c,c.get(d,1),end,end)));
                }
                case DEPTH->{
                    // Turns the perspective's depth back into the distance from the camera's plane.
                    V p=c.uniform(PROJECTION,"ProjMat"), z=c.sub(c.mul(c.get(c.fragCoord(),2),c.f(2)),c.f(1));
                    V away=c.div(c.cell(p,3,2),c.add(z,c.cell(p,2,2)));
                    yield fogged(c,color,strength(c,c.join(away,away)));
                }
            });
        }
        private void cut(ShaderCode c,V color){
            if(Float.isNaN(limit))return;
            if(limit==0)c.discard(c.equal(c.alpha(color),c.f(0)));
            else if(limit==GAMES)below(c,c.alpha(color));
            else below(c,c.alpha(color),limit);
        }
    }

    // ---------------------------------------------------------------- terrain

    private static void terrain(ShaderCode c){
        V blocks=c.sub(c.uniform(SECTION,"ChunkPosition"),c.uniform(GLOBALS,"CameraBlockPos"));
        V at=c.add(c.add(c.in("Position",Kind.FLOAT3),c.real(blocks)),c.uniform(GLOBALS,"CameraOffset"));
        c.position(c.mul(c.uniform(PROJECTION,"ProjMat"),c.uniform(SECTION,"ModelViewMat"),c.join(at,c.f(1))));
        c.out("distance",distances(c,at));
        c.out("color",c.mul(c.in("Color",Kind.COLOR),smoothLight(c)));
        c.out("uv",c.in("UV0",Kind.FLOAT2));
    }
    /** Smooth texel edges, or four samples a pixel, as Spirv.terrainFragment explains; fading in from the fog's colour; fog. */
    private static void terrain(ShaderCode c,float cutoff){
        V uv=c.from("uv"), unit=c.div(c.f(1),c.real(c.uniform(SECTION,"TextureSize"))), du=c.across(uv), dv=c.down(uv);
        V perPixel=c.sqrt(c.add(c.mul(du,du),c.mul(dv,dv)));
        V texels=c.div(uv,unit), middle=c.sub(c.round(texels),c.f(0.5));
        V step=c.add(c.div(c.mul(c.sub(c.sub(texels,middle),c.f(0.5)),unit),perPixel),c.f(0.5));
        V sharp=c.sample("Sampler0",c.mul(c.add(middle,c.clamp(step,0,1)),unit),du,dv);
        V texel=c.branch(c.equal(c.uniform(GLOBALS,"UseRgss"),c.i(1)),()->{
            V small=c.min(c.get(unit,0),c.get(unit,1));
            V share=c.smoothstep(small,c.mul(small,c.f(2)),c.max(c.get(perPixel,0),c.get(perPixel,1)));
            V level=c.max(c.f(0),c.log2(c.div(c.sqrt(c.mul(c.length(du),c.length(dv))),small))), low=c.floor(level), high=c.add(low,c.f(1));
            V[] sums=new V[2];
            for(double[] p:new double[][]{{0.125,0.375},{-0.125,-0.375},{0.375,-0.125},{-0.375,0.125}}){
                V at=c.add(uv,c.mul(c.constant(p),unit));
                for(int l=0;l<2;l++){
                    V s=c.sample("Sampler0",at,l==0?low:high);
                    sums[l]=sums[l]==null?s:c.add(sums[l],s);
                }
            }
            V smooth=c.mix(c.mul(sums[0],c.f(0.25)),c.mul(sums[1],c.f(0.25)),c.sub(level,low));
            return c.mix(sharp,smooth,share);
        },()->sharp);
        V color=c.mul(texel,c.from("color")), fog=c.uniform(FOG,"FogColor");
        color=c.mix(c.join(c.rgb(fog),c.mul(c.alpha(fog),c.alpha(color))),color,c.uniform(SECTION,"ChunkVisibility"));
        if(!Float.isNaN(cutoff))below(c,c.alpha(color),cutoff);
        c.color(fogged(c,color));
    }

    // ---------------------------------------------------------------- entities

    private static void entityVertex(ShaderCode c,Defines d){
        V at=c.in("Position",Kind.FLOAT3), color=c.in("Color",Kind.COLOR);
        c.position(clip(c,at));
        c.out("distance",distances(c,at));
        if(d.has("PER_FACE_LIGHTING")){
            V facing=facing(c);
            c.out("front",lit(c,facing,color));
            c.out("back",lit(c,c.minus(facing),color));
        }else c.out("color",d.has("NO_CARDINAL_LIGHTING")?color:lit(c,facing(c),color));
        if(!d.has("EMISSIVE"))c.out("light",levelLight(c));
        if(!d.has("NO_OVERLAY"))c.out("overlay",c.texel("Sampler1",c.in("UV1",Kind.SHORT2)));
        c.out("uv",d.has("APPLY_TEXTURE_MATRIX")?movedUv(c):c.in("UV0",Kind.FLOAT2));
    }
    private static void entityFragment(ShaderCode c,Defines d){
        V color=c.sample("Sampler0",c.from("uv"));
        float cutoff=d.number(CUTOFF);
        if(!Float.isNaN(cutoff))below(c,c.alpha(color),cutoff);
        V tint=d.has("PER_FACE_LIGHTING")?c.choose(c.frontFacing(),c.from("front"),c.from("back")):c.from("color");
        color=c.mul(color,tint,c.uniform(TRANSFORMS,"ColorModulator"));
        if(!d.has("NO_OVERLAY"))color=overlaid(c,color);
        if(!d.has("EMISSIVE"))color=c.mul(color,c.from("light"));
        c.color(fogged(c,color));
    }
    /** Hurt entities turn red: the overlay's alpha is how much of the entity stays. */
    private static V overlaid(ShaderCode c,V color){
        V over=c.from("overlay");
        return c.join(c.mix(c.rgb(over),c.rgb(color),c.alpha(over)),c.alpha(color));
    }

    private static void decalVertex(ShaderCode c,Defines d){
        new Surface().color().lamps().light(Light.LEVEL).texture().fog(Fog.BLEND).vertex(c);
        c.out("overlay",c.texel("Sampler1",c.in("UV1",Kind.SHORT2)));
    }
    private static void decalFragment(ShaderCode c,Defines d){
        V color=c.sample("Sampler0",c.from("uv"));
        below(c,c.alpha(color));
        c.color(fogged(c,c.mul(overlaid(c,color),c.from("color"),c.uniform(TRANSFORMS,"ColorModulator"))));
    }
    /** The dying dragon: the texture where its alpha reaches the vertex colour's. */
    private static void alphaMask(ShaderCode c){
        V color=c.sample("Sampler0",c.from("uv"));
        c.discard(c.less(c.alpha(color),c.alpha(c.from("color"))));
        c.color(color);
    }
    /** One colour wherever the texture is not empty. */
    private static void outline(ShaderCode c){
        c.discard(c.equal(c.alpha(c.sample("Sampler0",c.from("uv"))),c.f(0)));
        V modulator=c.uniform(TRANSFORMS,"ColorModulator");
        c.color(c.join(c.mul(c.rgb(modulator),c.rgb(c.from("color"))),c.alpha(modulator)));
    }
    private static void glint(ShaderCode c){
        V color=c.mul(c.sample("Sampler0",c.from("uv")),c.uniform(TRANSFORMS,"ColorModulator"));
        below(c,c.alpha(color));
        V visible=c.mul(c.sub(c.f(1),strength(c,c.from("distance"))),c.uniform(GLOBALS,"GlintAlpha"));
        c.color(c.join(c.mul(c.rgb(color),visible),c.alpha(color)));
    }

    // ---------------------------------------------------------------- the sky and the End

    /**
     * No vertices: three bytes of the list describe a face, the vertex number says which face and corner. Byte 1 and 2 are
     * half the cell's place; byte 3 holds the side (bits 0-2), whether it is seen from inside (4), whether it is as
     * bright as the top (5) and the odd halves of the place (6: along z, 7: along x).
     */
    private static void cloudVertex(ShaderCode c){
        V id=c.vertexIndex(), corner=c.rest(id,c.i(4)), entry=c.mul(c.div(id,c.i(4)),c.i(3));
        V x=c.number("CloudFaces",entry), z=c.number("CloudFaces",c.add(entry,c.i(1))), flags=c.number("CloudFaces",c.add(entry,c.i(2)));
        V side=c.and(flags,c.i(7)), inside=c.equal(c.and(flags,c.i(16)),c.i(16)), bright=c.equal(c.and(flags,c.i(32)),c.i(32));
        x=c.or(c.left(x,c.i(1)),c.and(c.right(flags,c.i(7)),c.i(1)));
        z=c.or(c.left(z,c.i(1)),c.and(c.right(flags,c.i(6)),c.i(1)));
        // Four corners a side, three bits each, the first lowest: 1 = east, 2 = top, 4 = south.
        V corners=c.pick(side,c.i(01<<0|05<<3|04<<6|00<<9),c.i(02<<0|06<<3|07<<6|03<<9),c.i(00<<0|02<<3|03<<6|01<<9),
                c.i(05<<0|07<<3|06<<6|04<<9),c.i(04<<0|06<<3|02<<6|00<<9),c.i(01<<0|03<<3|07<<6|05<<9),c.i(0),c.i(0));
        V bits=c.right(corners,c.mul(c.choose(inside,c.sub(c.i(3),corner),corner),c.i(3)));
        V unit=c.join(c.and(bits,c.i(1)),c.and(c.right(bits,c.i(1)),c.i(1)),c.and(c.right(bits,c.i(2)),c.i(1)));
        V size=c.uniform(CLOUDS,"CellSize"), cell=c.real(c.join(x,c.i(0),z));
        V at=c.add(c.add(c.mul(c.real(unit),size),c.mul(cell,size)),c.uniform(CLOUDS,"CloudOffset"));
        c.position(clip(c,at));
        c.out("distance",distances(c,at));
        // Six sides with a shade each; there are no sides 6 and 7.
        double[] colors=c.link.game.named(CLOUD,"faceColors",6*4);
        V[] shades=new V[8];
        for(int i=0;i<8;i++)shades[i]=i<6?c.constant(Arrays.copyOfRange(colors,4*i,4*i+4)):c.constant(0,0,0,0);
        c.out("color",c.mul(c.choose(bright,shades[1],c.pick(side,shades)),c.uniform(CLOUDS,"CloudColor")));
    }

    private static void portal(ShaderCode c){
        V at=c.in("Position",Kind.FLOAT3), clip=clip(c,at), half=c.mul(c.get(clip,3),c.f(0.5));
        c.position(clip);
        // The place on screen from 0 to 1, still times w.
        c.out("screen",c.join(c.add(c.mul(c.get(clip,0),c.f(0.5)),half),c.add(c.mul(c.get(clip,1),c.f(0.5)),half),c.get(clip,3)));
        c.out("distance",distances(c,at));
    }
    /**
     * The screen seen through layers of stars, each with its own colour (the back uses the first one too), turned by its own angle,
     * larger towards the front, and moving.
     */
    private static void portal(ShaderCode c,Defines d){
        GameNumbers game=c.link.game;
        double[] colors=game.named(PORTAL,"COLORS",16*3);
        // How fast a layer turns; its size; matrices, of which only the last row and the stretch are not 0 or 1.
        float[] turn=floats(game.assigned(PORTAL,"rotate",1,3)), size=floats(game.assigned(PORTAL,"scale",1,3)), move=floats(game.assigned(PORTAL,"translate",1,18)),
                fit=floats(game.named(PORTAL,"SCALE_TRANSLATE",16));
        V screen=c.from("screen"), x=c.get(screen,0), y=c.get(screen,1), w=c.get(screen,2), time=c.mul(c.uniform(GLOBALS,"GameTime"),c.f(move[9]));
        V color=c.mul(c.rgb(c.sample("Sampler0",c.join(c.div(x,w),c.div(y,w)))),c.constant(Arrays.copyOf(colors,3)));
        int layers=(int)d.number("PORTAL_LAYERS");
        if(layers<0||layers>colors.length/3)throw new GpuContext.Refused(layers+" portal layers");
        for(int i=0;i<layers;i++){
            float n=i+1, angle=(n*n*turn[0]+n*turn[1])*turn[2]*(float)(Math.PI/180);
            V scale=c.f((size[0]-n/size[1])*size[2]), cos=c.mul(c.cos(c.f(angle)),scale), sin=c.mul(c.sin(c.f(angle)),scale);
            V u=c.add(c.sub(c.mul(x,cos),c.mul(y,sin)),c.mul(w,c.f(move[3]/n)));
            V v=c.add(c.add(c.mul(x,sin),c.mul(y,cos)),c.mul(w,c.mul(c.f(move[7]+n/move[8]),time)));
            V at=c.join(c.div(c.add(c.mul(u,c.f(fit[0])),c.mul(w,c.f(fit[3]))),w),c.div(c.add(c.mul(v,c.f(fit[5])),c.mul(w,c.f(fit[7]))),w));
            color=c.add(color,c.mul(c.rgb(c.sample("Sampler1",at)),c.constant(Arrays.copyOfRange(colors,3*i,3*i+3))));
        }
        c.color(fogged(c,c.join(color,c.f(1))));
    }
    private static float[] floats(double[] v){
        float[] out=new float[v.length];
        for(int i=0;i<v.length;i++)out[i]=(float)v[i];
        return out;
    }

    // ---------------------------------------------------------------- lines, whole textures

    /**
     * A line is a strip two vertices wide; the normal is its direction, and odd vertices go to the other side. The game packs these
     * vertices into 23 bytes, so their real numbers are read as bytes.
     */
    private static void line(ShaderCode c){
        V at=c.inBytes("Position",Kind.BYTES_OF_3), screen=c.uniform(GLOBALS,"ScreenSize");
        // Drawn a little nearer to the camera than what they lie on: a - b/c.
        double[] shrink=c.link.game.named(LINES,"VIEW_SHRINK",3);
        double near=shrink[0]-shrink[1]/shrink[2];
        V all=c.mul(c.uniform(PROJECTION,"ProjMat"),c.constant(near,0,0,0, 0,near,0,0, 0,0,near,0, 0,0,0,1),c.uniform(TRANSFORMS,"ModelViewMat"));
        V start=c.mul(all,c.join(at,c.f(1))), end=c.mul(all,c.join(c.add(at,c.in("Normal",Kind.NORMAL)),c.f(1)));
        V w=c.get(start,3), from=c.div(c.rgb(start),w), to=c.div(c.rgb(end),c.get(end,3));
        V along=c.normalize(c.mul(c.sub(c.get(to,0,1),c.get(from,0,1)),screen));
        V aside=c.div(c.mul(c.join(c.minus(c.get(along,1)),c.get(along,0)),c.inBytes("LineWidth",Kind.BYTES_OF_1)),screen);
        aside=c.choose(c.less(c.get(aside,0),c.f(0)),c.minus(aside),aside);
        aside=c.choose(c.equal(c.rest(c.vertexIndex(),c.i(2)),c.i(0)),aside,c.minus(aside));
        c.position(c.join(c.mul(c.add(from,c.join(aside,c.f(0))),w),w));
        c.out("distance",distances(c,at));
        c.out("color",c.in("Color",Kind.COLOR));
    }

    /** One triangle over the whole target. */
    private static void wholeTarget(ShaderCode c){
        V id=c.vertexIndex(), at=c.real(c.join(c.and(c.left(id,c.i(1)),c.i(2)),c.and(id,c.i(2))));
        c.position(c.join(c.sub(c.mul(at,c.f(2)),c.f(1)),c.f(0),c.f(1)));
        c.out("place",at);
    }

    /** Two triangles over the sprite's place in the atlas; the upper bits of the vertex number tell thousandths of the way to the next frame. */
    private static void sprite(ShaderCode c){
        V id=c.vertexIndex(), corner=c.and(id,c.i(7));
        // Corners 1, 4 and 5 are right; 2, 3 and 5 are up.
        V at=c.real(c.join(c.and(c.right(c.i(0b110010),corner),c.i(1)),c.and(c.right(c.i(0b101100),corner),c.i(1))));
        c.position(c.mul(c.uniform(SPRITE,"ProjectionMatrix"),c.uniform(SPRITE,"SpriteMatrix"),c.join(at,c.f(0),c.f(1))));
        V beyond=c.join(c.uniform(SPRITE,"UPadding"),c.uniform(SPRITE,"VPadding"));
        c.out("uv",c.add(at,c.mul(beyond,c.sub(c.mul(at,c.f(2)),c.f(1)))));
        c.out("progress",c.div(c.real(c.right(id,c.i(3))),c.f(1000)));
    }
    private static V frame(ShaderCode c,String texture){return c.sample(texture,c.from("uv"),c.real(c.uniform(SPRITE,"MipMapLevel")));}

    /** The colour of every pair of block light (across) and sky light (up), 16 levels each. */
    private static void lightTexture(ShaderCode c){
        GameNumbers game=c.link.game;
        double[] bend=game.named(LIGHTS,"get_brightness",2), torch=game.assigned(LIGHTS,"color",1,6), night=game.assigned(LIGHTS,"darkened_color",1,3);
        V place=c.from("place"), level=c.div(c.floor(c.mul(place,c.f(16))),c.f(15)), curve=c.div(level,c.sub(c.f(bend[0]),c.mul(level,c.f(bend[1]))));
        V block=c.mul(c.get(curve,0),c.uniform(LIGHTMAP,"BlockFactor")), sky=c.mul(c.get(curve,1),c.uniform(LIGHTMAP,"SkyFactor"));
        V ambient=c.uniform(LIGHTMAP,"AmbientLightFactor"), overworld=c.equal(ambient,c.f(0));
        // Torches: red follows the curve, green falls behind in the middle, blue more so.
        V green=c.add(c.mul(c.add(c.mul(block,c.f(torch[0])),c.f(torch[1])),c.f(torch[2])),c.f(torch[3])), blue=c.add(c.mul(c.mul(block,block),c.f(torch[4])),c.f(torch[5]));
        V color=c.join(block,c.mul(block,green),c.mul(block,blue));
        color=c.mix(color,c.uniform(LIGHTMAP,"AmbientColor"),ambient);
        color=c.add(color,c.mul(c.uniform(LIGHTMAP,"SkyLightColor"),sky));
        color=grey(c,color,3);
        // A boss that darkens the sky.
        V dark=c.mix(color,c.mul(color,c.constant(night)),c.uniform(LIGHTMAP,"DarkenWorldFactor"));
        color=c.choose(overworld,dark,color);
        // Night vision: up to where the strongest colour is full.
        V vision=c.uniform(LIGHTMAP,"NightVisionFactor"), most=largest(c,color);
        V seen=c.choose(c.less(most,c.f(1)),c.mix(color,c.div(color,most),vision),color);
        color=c.choose(c.less(c.f(0),vision),seen,color);
        color=c.choose(overworld,c.sub(color,c.uniform(LIGHTMAP,"DarknessScale")),color);
        color=c.clamp(color,0,1);
        // The brightness option.
        V strongest=largest(c,color), missing=c.sub(c.f(1),strongest), square=c.mul(missing,missing);
        V raised=c.mul(color,c.div(c.sub(c.f(1),c.mul(square,square)),strongest));
        color=grey(c,c.mix(color,raised,c.uniform(LIGHTMAP,"BrightnessFactor")),9);
        c.color(c.join(color,c.f(1)));
    }
    /** A little of one grey, by the game's nth assignment to the colour. */
    private static V grey(ShaderCode c,V color,int nth){
        double[] g=c.link.game.assigned(LIGHTS,"color",nth,2);
        return c.mix(color,c.constant(g[0],g[0],g[0]),c.f(g[1]));
    }
    private static V largest(ShaderCode c,V color){return c.max(c.get(color,0),c.max(c.get(color,1),c.get(color,2)));}

    // ---------------------------------------------------------------- post effects

    private static V input(ShaderCode c,V at){return c.sample("InSampler",at);}
    private static V input(ShaderCode c){return input(c,c.from("place"));}
    /** From one texel of the input to the next. */
    private static V texel(ShaderCode c){return c.div(c.f(1),c.uniform(SIZES,"InSize"));}

    /** The largest blur in texels; the game's own go up to 10. A pack's effect file can ask for any number, and the GPU would hang. */
    static final int MOST_BLUR=64;

    /**
     * The mean of the texels up to `radius` away along one axis. Two at a time, read between them with a linear sampler; the
     * last one alone, with half its weight because the sampler gives it whole.
     */
    private static void blur(ShaderCode c){
        V wanted=c.uniform(BLUR,"Radius"), step=c.mul(texel(c),c.uniform(BLUR,"BlurDir")), place=c.from("place");
        // Without a radius of its own it is the player's menu blur option. Either is known only when the shader runs: limited here.
        V radius=c.clamp(c.choose(c.atLeast(wanted,c.f(0.5)),c.round(wanted),c.real(c.uniform(GLOBALS,"MenuBlurRadius"))),0,MOST_BLUR);
        V pairs=c.sum(c.add(c.minus(radius),c.f(0.5)),radius,c.f(2),at->input(c,c.add(place,c.mul(step,at))));
        V all=c.add(pairs,c.mul(input(c,c.add(place,c.mul(step,radius))),c.f(0.5)));
        c.color(c.div(all,c.add(radius,c.f(0.5))));
    }
    /** The same with a radius the shader has itself. Alpha is the sum, not the mean: outlines stay solid. */
    private static void outlineBlur(ShaderCode c){
        double radius=c.link.game.assigned(c.link.fragment,"radius",1,1)[0];
        if(!(radius>=1&&radius<=MOST_BLUR))throw new GpuContext.Refused("an outline blur over "+radius+" texels");
        V step=c.mul(texel(c),c.uniform(BLUR,"BlurDir")), place=c.from("place"), all=c.mul(input(c,c.add(place,c.mul(step,c.f(radius)))),c.f(0.5));
        for(double at=-radius+0.5;at<=radius;at+=2)all=c.add(all,input(c,c.add(place,c.mul(step,c.f(at)))));
        c.color(c.join(c.div(c.rgb(all),c.f(radius+0.5)),c.alpha(all)));
    }
    /** Where alpha differs from the four texels beside, in the colour of what is there. */
    private static void edges(ShaderCode c){
        double weight=c.link.game.assigned(c.link.fragment,"fragColor",1,1)[0];
        V place=c.from("place"), size=texel(c), middle=input(c,place), change=c.f(0), color=c.mul(c.rgb(middle),c.alpha(middle));
        V x=c.join(c.get(size,0),c.f(0)), y=c.join(c.f(0),c.get(size,1));
        for(V at:new V[]{c.sub(place,x),c.add(place,x),c.sub(place,y),c.add(place,y)}){
            V beside=input(c,at);
            change=c.add(change,c.abs(c.sub(c.alpha(middle),c.alpha(beside))));
            color=c.add(color,c.mul(c.rgb(beside),c.alpha(beside)));
        }
        c.color(c.join(c.mul(color,c.f(weight)),c.clamp(change,0,1)));
    }
    /** Colours further from grey (above 1) or closer to it. */
    private static V saturated(ShaderCode c,V color,double[] grey,double by){
        V luma=c.repeat(c.dot(color,c.constant(grey)),3);
        return c.add(luma,c.mul(c.sub(color,luma),c.f(by)));
    }
    /** Each colour a mixture of all three. */
    private static void convolve(ShaderCode c){
        GameNumbers game=c.link.game;
        V in=c.rgb(input(c)), out=c.join(c.dot(in,c.uniform(CONVOLVE,"RedMatrix")),c.dot(in,c.uniform(CONVOLVE,"GreenMatrix")),c.dot(in,c.uniform(CONVOLVE,"BlueMatrix")));
        c.color(c.join(saturated(c,out,game.named(c.link.fragment,"Gray",3),game.named(c.link.fragment,"Saturation",1)[0]),c.f(1)));
    }
    /** Large pixels of few colours. */
    private static void bits(ShaderCode c){
        GameNumbers game=c.link.game;
        V place=c.from("place"), blocks=c.div(c.uniform(SIZES,"InSize"),c.uniform(BITS,"MosaicSize")), levels=c.uniform(BITS,"Resolution");
        V color=c.rgb(input(c,c.sub(place,c.div(c.fract(c.mul(place,blocks)),blocks))));
        color=c.sub(color,c.div(c.fract(c.mul(color,levels)),levels));
        c.color(c.join(saturated(c,color,game.named(c.link.fragment,"luma",3),game.named(c.link.fragment,"Saturation",1)[0]),c.f(1)));
    }
    /** wholeTarget, and the place turned by an angle, scaled and moved. */
    private static void turned(ShaderCode c){
        wholeTarget(c);
        V id=c.vertexIndex(), x=c.real(c.and(c.left(id,c.i(1)),c.i(2))), y=c.real(c.and(id,c.i(2)));
        V angle=c.mul(c.uniform(ROTSCALE,"InRotation"),c.f(Math.PI/180)), cos=c.cos(angle), sin=c.sin(angle);
        V turned=c.join(c.sub(c.mul(x,cos),c.mul(y,sin)),c.add(c.mul(y,cos),c.mul(x,sin)));
        c.out("turned",c.add(c.mul(turned,c.uniform(ROTSCALE,"InScale")),c.uniform(ROTSCALE,"InOffset")));
    }
    /** One of a spider's eyes: a turned picture inside a rectangle, fading at its edges into the picture so far. */
    private static void spider(ShaderCode c){
        V at=c.from("turned"), behind=c.sample("BlurSampler",c.from("place")), color=input(c,at), frame=c.uniform(SPIDER,"Scissor"), fade=c.uniform(SPIDER,"Vignette");
        // Left, bottom, right, top: beyond an edge is below the first two and above the others.
        for(int e=0;e<4;e++)color=c.choose(beyond(c,at,frame,e),behind,color);
        for(int e=0;e<4;e++){
            V edge=c.get(frame,e), share=c.div(c.sub(edge,c.get(at,e%2)),c.sub(edge,c.get(fade,e)));
            color=c.choose(beyond(c,at,fade,e),c.mix(behind,color,share),color);
        }
        c.color(c.join(c.rgb(color),c.f(1)));
    }
    private static V beyond(ShaderCode c,V at,V edges,int e){
        V place=c.get(at,e%2), edge=c.get(edges,e);
        return e<2?c.less(place,edge):c.less(edge,place);
    }
    /**
     * Fabulous graphics: what is drawn apart (water, items, particles, weather, clouds) put over the world by depth, the farthest first.
     * The game leaves out a layer that is empty at a pixel; here it is sorted too, as a layer that changes nothing. Of layers at the
     * same depth the one named first is behind. What is behind the world disappears, because the world is solid.
     */
    private static void layers(ShaderCode c){
        V place=c.from("place");
        List<String> names=List.of("Main","Translucent","ItemEntity","Particles","Weather","Clouds");
        V[] colors=new V[names.size()], depths=new V[names.size()];
        for(int n=0;n<colors.length;n++){
            V color=c.sample(names.get(n)+"Sampler",place), depth=c.get(c.sample(names.get(n)+"DepthSampler",place),0);
            colors[n]=n==0?c.join(c.rgb(color),c.f(1)):c.choose(c.equal(c.alpha(color),c.f(0)),c.constant(0,0,0,0),color);
            depths[n]=depth;
            for(int k=n;k>0;k--){
                V farther=c.less(depths[k-1],depths[k]), nearColor=colors[k-1], nearDepth=depths[k-1];
                colors[k-1]=c.choose(farther,colors[k],nearColor);
                depths[k-1]=c.choose(farther,depths[k],nearDepth);
                colors[k]=c.choose(farther,nearColor,colors[k]);
                depths[k]=c.choose(farther,nearDepth,depths[k]);
            }
        }
        V all=c.rgb(colors[0]);
        for(int n=1;n<colors.length;n++)all=c.add(c.mul(all,c.sub(c.f(1),c.alpha(colors[n]))),c.rgb(colors[n]));
        c.color(c.join(all,c.f(1)));
    }
}
