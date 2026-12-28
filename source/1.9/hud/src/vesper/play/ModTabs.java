package vesper.play;

import net.minecraft.*;
import net.fabricmc.loader.api.FabricLoader;
import java.util.*;

final class ModTabs {
    static Map<String,Runnable> detect(class_437 parent){
        var loader=FabricLoader.getInstance();
        Map<String,Runnable> result=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if(!loader.isModLoaded("modmenu"))return result;
        try{
            var api=Class.forName("com.terraformersmc.modmenu.api.ModMenuApi");
            var create=Class.forName("com.terraformersmc.modmenu.api.ConfigScreenFactory").getMethod("create",class_437.class);
            var lookup=api.getMethod("getModConfigScreenFactory");
            for(var entry:loader.getEntrypointContainers("modmenu",api)){
                try{
                    var metadata=entry.getProvider().getMetadata();
                    var id=metadata.getId().toLowerCase(Locale.ROOT);
                    if(!(id.equals("sodium")||id.equals("iris")||id.equals("continuity")||id.contains("dynamiclight")||id.contains("dynamic_light")||id.contains("sodium-extra")||id.contains("cull")||id.equals("reeses-sodium-options")))continue;
                    var factory=lookup.invoke(entry.getEntrypoint());
                    if(factory==null||factory.getClass().getSimpleName().contains("NullScreenFactory"))continue;
                    result.put(metadata.getName(),()->{
                        try{
                            if(create.invoke(factory,parent) instanceof class_437 page){
                                VesperScreenRouter.show(id.equals("iris")?VesperScreenId.IRIS_SHADERS:id.equals("sodium")?VesperScreenId.SODIUM_VIDEO:VesperScreenId.MOD_CONFIG,parent,page);return;
                            }
                        }catch(ReflectiveOperationException|LinkageError|RuntimeException error){
                            System.err.println("Vesper config factory unavailable for "+id+": "+error);
                        }
                        if(parent instanceof SettingsHub hub)hub.unavailable();else class_310.method_1551().method_1507(ModsScreen.open(parent));
                    });
                }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
        return result;
    }
}
