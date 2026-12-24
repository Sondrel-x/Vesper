import java.io.IOException;
import java.util.*;
import com.google.gson.JsonObject;

enum RenderBackend {
    OPENGL, VULKAN;

    static RenderBackend read(Engine.Profile p)throws IOException{
        if(!p.hud()||p.kind().equals("Custom"))return OPENGL;
        var props=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties"));
        return "vulkan".equals(props.getProperty("renderBackend"))?VULKAN:OPENGL;
    }
    static void write(Engine.Profile p,RenderBackend backend)throws IOException{
        if(!p.hud()||p.kind().equals("Custom"))return;
        Engine.checkSettings(p);
        var file=ProfileUpgrade.settings(p.dir(),"vesper.properties");
        var props=Engine.read(file);
        props.setProperty("renderBackend",backend.name().toLowerCase(Locale.ROOT));
        Engine.save(file,props);
    }
    private static boolean breaks(JsonObject meta,String id){
        return meta!=null&&meta.has("breaks")&&meta.getAsJsonObject("breaks").has(id);
    }
    static Map<String,String> reasons(List<Engine.Mod> catalog){
        var out=new LinkedHashMap<String,String>();
        var blocked=new HashMap<String,String>();
        var vk=PresetMetadata.data.getAsJsonObject("vulkanmod");
        for(var m:catalog){
            var meta=PresetMetadata.data.getAsJsonObject(m.slug());
            String id=meta==null?m.slug():meta.get("id").getAsString();
            if(Set.of("sodium","iris","distanthorizons","voxy","nvidium").contains(id)
                    // Whole groups only where every member is OpenGL-side; "voxy-extra" also files shared libraries
                    // (Cloth Config, needed by MoreCulling and FastQuit), so only Voxy Extra itself is blocked there.
                    ||Set.of("iris","terrain").contains(m.group())||m.slug().equals("voxy-extra")
                    ||breaks(meta,"vulkanmod")||breaks(vk,id)){
                out.put(m.slug(),id.equals("sodium")?"replaced by VulkanMod":"OpenGL only");
                blocked.put(m.id(),id.equals("sodium")?"needs Sodium":"needs "+m.slug());
            }
        }
        boolean changed;
        do{
            changed=false;
            for(var m:catalog)if(!blocked.containsKey(m.id()))for(String dep:m.deps()){
                if(!blocked.containsKey(dep))continue;
                out.put(m.slug(),blocked.get(dep));blocked.put(m.id(),blocked.get(dep));
                changed=true;break;
            }
        }while(changed);
        return out;
    }
    static List<Engine.Mod> apply(List<Engine.Mod> chosen,List<Engine.Mod> catalog,RenderBackend backend){
        if(backend==OPENGL)return chosen;
        var off=reasons(catalog);
        var result=new ArrayList<Engine.Mod>();
        for(var m:chosen)if(!off.containsKey(m.slug())&&!m.slug().equals("vulkanmod"))result.add(m);
        result.add(catalog.stream().filter(m->m.slug().equals("vulkanmod")).findFirst().orElseThrow());
        return result;
    }
    // Performance additions can also be installed separately. Preserve explicit Content switches.
    static boolean sync(Properties state,List<Engine.Mod> catalog,RenderBackend backend){
        boolean changed=state.values().removeIf("backend-off"::equals);
        if(backend==VULKAN){
            var off=reasons(catalog);
            for(var m:catalog)if(off.containsKey(m.slug())){
                state.putIfAbsent("mods/"+m.file(),"backend-off");
                state.putIfAbsent("mods/"+state.getProperty("file/mr/"+m.id(),m.file()),"backend-off");
                changed=true;
            }
        }
        return changed;
    }
}
