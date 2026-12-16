package vesper.render;
import java.util.*;

/**
 * Decides whether Vesper Render may run, and which GPU path it would use.
 * Pure logic with no game or OpenGL classes, so it is tested on its own.
 * Written from the OpenGL 4.6 specification and the GL_NV_mesh_shader,
 * GL_ARB_indirect_parameters and GL_ARB_shader_draw_parameters extension specs.
 */
public final class RenderCheck{
    private RenderCheck(){}
    /** Oldest Sodium this was built against; any later 0.8.x (betas included) keeps the same public API. */
    public static final String SODIUM="0.8.12";
    /** True for Sodium 0.8.12 and later 0.8.x releases or betas. Sodium 0.9 (Minecraft 26.2, Vulkan) is a different API. */
    public static boolean sodiumOk(String v){
        if(v==null)return false;
        var m=java.util.regex.Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+)").matcher(v.strip());
        if(!m.find())return false;
        return Integer.parseInt(m.group(1))==0&&Integer.parseInt(m.group(2))==8&&Integer.parseInt(m.group(3))>=12;
    }
    /** What the driver and the loaded mods report. */
    public record Input(String renderer,String version,boolean compute,boolean multiDrawIndirect,boolean indirectParameters,
                        boolean drawParameters,boolean meshShaders,String sodium,boolean nvidium,boolean irisShaders){}
    /** status: active (the GPU path would run), inactive (Sodium renders; reason says why). */
    public record Result(String status,String path,String reason){
        public boolean active(){return status.equals("active");}
    }
    public static Result decide(Input in){
        if(in.sodium()==null)return off("Sodium is not installed");
        if(!sodiumOk(in.sodium()))return off("needs Sodium "+SODIUM+" or a later 0.8 release, found "+in.sodium());
        // Nvidium switches itself off without mesh shaders, so only a mesh-shader GPU makes it active.
        if(in.nvidium()&&in.meshShaders())return off("Nvidium is on and draws terrain itself");
        if(in.irisShaders())return off("a shader pack is on");
        var missing=new ArrayList<String>();
        if(!in.compute())missing.add("compute shaders");
        if(!in.multiDrawIndirect())missing.add("multi-draw indirect");
        if(!in.indirectParameters())missing.add("indirect parameters");
        if(!in.drawParameters())missing.add("shader draw parameters");
        if(!missing.isEmpty())return off("driver lacks "+String.join(", ",missing));
        String r=in.renderer()==null?"":in.renderer().toLowerCase(Locale.ROOT);
        if(r.contains("llvmpipe")||r.contains("softpipe")||r.contains("swiftshader")||r.contains("microsoft basic"))return off("software renderer, no real GPU");
        return new Result("active",in.meshShaders()?"mesh":"indirect","");
    }
    private static Result off(String why){return new Result("inactive","sodium",why);}
    /** The report the launcher reads, as JSON. */
    public static String json(Input in,Result r,String vendor){
        var o=new LinkedHashMap<String,Object>();
        o.put("milestone",1);o.put("status",r.status());o.put("path",r.path());o.put("reason",r.reason());
        o.put("vendor",vendor);o.put("renderer",in.renderer());o.put("version",in.version());
        o.put("compute",in.compute());o.put("multiDrawIndirect",in.multiDrawIndirect());o.put("indirectParameters",in.indirectParameters());
        o.put("drawParameters",in.drawParameters());o.put("meshShaders",in.meshShaders());o.put("sodium",in.sodium());
        o.put("nvidium",in.nvidium());o.put("irisShaders",in.irisShaders());
        var b=new StringBuilder("{");
        for(var e:o.entrySet()){
            if(b.length()>1)b.append(',');
            b.append('"').append(e.getKey()).append("\":");
            Object v=e.getValue();
            if(v instanceof String s)b.append('"').append(s.replace("\\","\\\\").replace("\"","\\\"").replaceAll("[\\x00-\\x1f]"," ")).append('"');
            else b.append(v==null?"null":v.toString());
        }
        return b.append('}').toString();
    }
}
