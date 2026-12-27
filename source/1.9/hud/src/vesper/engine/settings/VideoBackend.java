package vesper.engine.settings;

import java.util.function.Predicate;

/** The renderer that draws this launch, as far as video settings are concerned. */
enum VideoBackend {
    STANDALONE("standalone","Vesper (OpenGL)"),
    SODIUM("sodium","Sodium"),
    VULKANMOD("vulkanmod","VulkanMod"),
    NATIVE_VULKAN("native-vulkan","Vesper (Vulkan)");

    final String id, label;
    VideoBackend(String id,String label){this.id=id;this.label=label;}

    static VideoBackend of(String id){
        for(VideoBackend b:values())if(b.id.equals(id))return b;
        return null;
    }

    /** Both renderer mods are loaded: not a supported setup, and no settings file may be changed for it. */
    static boolean conflict(Predicate<String> loaded){return loaded.test("vulkanmod")&&loaded.test("sodium");}

    /**
     * VulkanMod replaces Sodium's chunk renderer, so it is the one drawing when both are loaded. The settings screen only
     * labels its options with that; VideoStore checks conflict() first.
     */
    static VideoBackend detect(Predicate<String> loaded,boolean nativeVulkanDrawing){
        if(loaded.test("vulkanmod"))return VULKANMOD;
        return nativeVulkanDrawing?NATIVE_VULKAN:provider(loaded);
    }

    static VideoBackend provider(Predicate<String> loaded){
        if(loaded.test("vulkanmod"))return VULKANMOD;
        return loaded.test("sodium")?SODIUM:STANDALONE;
    }
}
