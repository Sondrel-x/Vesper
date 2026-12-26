package vesper.engine.settings;

import java.util.function.Predicate;

/** The renderer that draws this launch, as far as video settings are concerned. */
enum VideoBackend {
    STANDALONE("standalone","Vesper (OpenGL)"),
    SODIUM("sodium","Sodium"),
    VULKANMOD("vulkanmod","VulkanMod"),
    /** Reserved: Vesper's own Vulkan path only replays offscreen today, so detect() is never told it is drawing. */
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
        if(loaded.test("sodium"))return SODIUM;
        return nativeVulkanDrawing?NATIVE_VULKAN:STANDALONE;
    }
}
