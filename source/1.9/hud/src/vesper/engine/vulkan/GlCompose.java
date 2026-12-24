package vesper.engine.vulkan;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

/**
 * Draws a shared colour and depth image into the game's own colour and depth textures (OpenGL 3.3 core, as the game).
 * Only pixels Vulkan drew something on are written, and only where nothing nearer is there already, so whatever OpenGL
 * draws later is sorted against Vulkan's terrain as if OpenGL had drawn it.
 *
 * Vulkan's row 0 is the top, OpenGL's the bottom. Pixels are fetched one to one, never filtered: blended depth would be
 * the depth of nothing. Vulkan's depth equals OpenGL's window depth because TerrainPlan.vulkanClip maps [-w,w] to [0,w].
 *
 * The game still draws the same terrain itself afterwards. Both agree only up to rounding, so without help the two would
 * fight pixel by pixel. BIAS lets Vulkan's win: a few steps of a 24 bit depth buffer. It is meant to stay below the offset
 * the game gives block outlines, cracks and shadows on a block's face; that has not been looked at in the game yet.
 *
 * Every piece of state touched is put back, so the game's own state cache stays true. Render thread only.
 */
final class GlCompose{
    static final float BIAS=4f/(1<<24);
    private static final String VERTEX="""
            #version 330 core
            void main(){
                gl_Position=vec4(gl_VertexID==1?3.0:-1.0,gl_VertexID==2?3.0:-1.0,0.0,1.0);
            }
            """;
    private static final String FRAGMENT="""
            #version 330 core
            uniform sampler2D terrain;
            uniform sampler2D terrainDepth;
            out vec4 color;
            void main(){
                ivec2 p=ivec2(gl_FragCoord.xy);
                p.y=textureSize(terrainDepth,0).y-1-p.y;
                float d=texelFetch(terrainDepth,p,0).r;
                if(d>=1.0)discard;
                gl_FragDepth=max(0.0,d-%s);
                color=vec4(texelFetch(terrain,p,0).rgb,1.0);
            }
            """.formatted(Float.toString(BIAS));
    /** Without blending: that and the colour mask exist once per draw buffer. Only buffer 0 is drawn into, so only its are touched. */
    private static final int[] CAPS={GL11C.GL_DEPTH_TEST,GL11C.GL_CULL_FACE,GL11C.GL_SCISSOR_TEST,GL11C.GL_STENCIL_TEST,
            GL11C.GL_COLOR_LOGIC_OP};

    private int program, vertexArray, framebuffer;
    private int width, height, color, depth;
    private final boolean[] enabled=new boolean[CAPS.length];
    private final int[] viewport=new int[4], colorMask=new int[4], polygon=new int[2], textures=new int[2], samplers=new int[2];

    /**
     * Throws, with nothing drawn, when the driver refuses the program or the target. `fresh` = first use of these shared
     * images: any OpenGL error up to the draw call counts as a refusal too.
     */
    void draw(int terrain,int terrainDepth,int targetColor,int targetDepth,int w,int h,boolean fresh,SharedSync errors){
        int oldFramebuffer=GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING), oldProgram=GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM),
                oldArray=GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING), oldActive=GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE),
                oldFunc=GL11C.glGetInteger(GL11C.GL_DEPTH_FUNC);
        boolean oldDepthMask=GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK), oldBlend=GL30C.glIsEnabledi(GL11C.GL_BLEND,0);
        GL11C.glGetIntegerv(GL11C.GL_VIEWPORT,viewport);
        GL30C.glGetIntegeri_v(GL11C.GL_COLOR_WRITEMASK,0,colorMask);
        GL11C.glGetIntegerv(GL11C.GL_POLYGON_MODE,polygon);
        for(int i=0;i<CAPS.length;i++)enabled[i]=GL11C.glIsEnabled(CAPS[i]);
        for(int unit=0;unit<2;unit++){
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0+unit);
            textures[unit]=GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            samplers[unit]=GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
        }
        try{
            if(program==0)create();
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER,framebuffer);
            // Every time: after a resize the game's new textures can have the old names.
            GL30C.glFramebufferTexture2D(GL30C.GL_DRAW_FRAMEBUFFER,GL30C.GL_COLOR_ATTACHMENT0,GL11C.GL_TEXTURE_2D,targetColor,0);
            GL30C.glFramebufferTexture2D(GL30C.GL_DRAW_FRAMEBUFFER,GL30C.GL_DEPTH_ATTACHMENT,GL11C.GL_TEXTURE_2D,targetDepth,0);
            if(fresh||w!=width||h!=height||targetColor!=color||targetDepth!=depth){
                int status=GL30C.glCheckFramebufferStatus(GL30C.GL_DRAW_FRAMEBUFFER);
                if(status!=GL30C.GL_FRAMEBUFFER_COMPLETE)
                    throw new IllegalStateException("the game's frame cannot be drawn into (framebuffer status 0x"+Integer.toHexString(status)+")");
                width=w;
                height=h;
                color=targetColor;
                depth=targetDepth;
            }
            GL20C.glUseProgram(program);
            GL30C.glBindVertexArray(vertexArray);
            for(int unit=0;unit<2;unit++){
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0+unit);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,unit==0?terrain:terrainDepth);
                GL33C.glBindSampler(unit,0);
            }
            for(int cap:CAPS)GL11C.glDisable(cap);
            GL30C.glDisablei(GL11C.GL_BLEND,0);
            GL11C.glEnable(GL11C.GL_DEPTH_TEST);
            GL11C.glDepthFunc(GL11C.GL_LEQUAL);
            GL11C.glDepthMask(true);
            GL30C.glColorMaski(0,true,true,true,true);
            GL11C.glPolygonMode(GL11C.GL_FRONT_AND_BACK,GL11C.GL_FILL);
            GL11C.glViewport(0,0,w,h);
            if(fresh)errors.requireNoError("preparing to draw into the game's frame");
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES,0,3);
        }finally{
            GL11C.glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            GL11C.glPolygonMode(GL11C.GL_FRONT_AND_BACK,polygon[0]);
            GL30C.glColorMaski(0,colorMask[0]!=0,colorMask[1]!=0,colorMask[2]!=0,colorMask[3]!=0);
            GL11C.glDepthMask(oldDepthMask);
            GL11C.glDepthFunc(oldFunc);
            for(int i=0;i<CAPS.length;i++)if(enabled[i])GL11C.glEnable(CAPS[i]);else GL11C.glDisable(CAPS[i]);
            if(oldBlend)GL30C.glEnablei(GL11C.GL_BLEND,0);else GL30C.glDisablei(GL11C.GL_BLEND,0);
            for(int unit=0;unit<2;unit++){
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0+unit);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D,textures[unit]);
                GL33C.glBindSampler(unit,samplers[unit]);
            }
            GL13C.glActiveTexture(oldActive);
            GL30C.glBindVertexArray(oldArray);
            GL20C.glUseProgram(oldProgram);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER,oldFramebuffer);
        }
    }

    private void create(){
        int vertex=0, fragment=0, linked=0;
        try{
            vertex=shader(GL20C.GL_VERTEX_SHADER,VERTEX);
            fragment=shader(GL20C.GL_FRAGMENT_SHADER,FRAGMENT);
            linked=GL20C.glCreateProgram();
            GL20C.glAttachShader(linked,vertex);
            GL20C.glAttachShader(linked,fragment);
            GL20C.glLinkProgram(linked);
            if(GL20C.glGetProgrami(linked,GL20C.GL_LINK_STATUS)==0)
                throw new IllegalStateException("the program that draws Vulkan's terrain does not link: "+GL20C.glGetProgramInfoLog(linked));
            GL20C.glUseProgram(linked);
            GL20C.glUniform1i(GL20C.glGetUniformLocation(linked,"terrain"),0);
            GL20C.glUniform1i(GL20C.glGetUniformLocation(linked,"terrainDepth"),1);
            vertexArray=GL30C.glGenVertexArrays();
            framebuffer=GL30C.glGenFramebuffers();
            program=linked;
        }finally{
            if(vertex!=0)GL20C.glDeleteShader(vertex);
            if(fragment!=0)GL20C.glDeleteShader(fragment);
            if(program==0&&linked!=0)GL20C.glDeleteProgram(linked);
        }
    }
    private static int shader(int type,String source){
        int s=GL20C.glCreateShader(type);
        GL20C.glShaderSource(s,source);
        GL20C.glCompileShader(s);
        if(GL20C.glGetShaderi(s,GL20C.GL_COMPILE_STATUS)!=0)return s;
        String log=GL20C.glGetShaderInfoLog(s);
        GL20C.glDeleteShader(s);
        throw new IllegalStateException("a shader that draws Vulkan's terrain does not compile: "+log);
    }

    void close(){
        if(program!=0)GL20C.glDeleteProgram(program);
        if(vertexArray!=0)GL30C.glDeleteVertexArrays(vertexArray);
        if(framebuffer!=0)GL30C.glDeleteFramebuffers(framebuffer);
        program=vertexArray=framebuffer=0;
    }
}
