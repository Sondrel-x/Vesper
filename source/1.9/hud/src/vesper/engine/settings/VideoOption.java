package vesper.engine.settings;

import java.util.Arrays;
import java.util.List;

/**
 * Game options on Vesper's screen. All are Minecraft's own options (saved in the profile's options.txt), so a change
 * goes through Minecraft's option callbacks to whichever renderer is loaded.
 */
enum VideoOption {
    RENDER_DISTANCE("renderDistance","Render Distance",0),
    SIMULATION_DISTANCE("simulationDistance","Simulation Distance",0),
    BRIGHTNESS("gamma","Brightness",0),
    MAX_FPS("maxFps","Max Framerate",0),
    VSYNC("enableVsync","VSync",0),
    CLOUDS("renderClouds","Clouds",1),
    SMOOTH_LIGHTING("ao","Smooth Lighting",1),
    ENTITY_SHADOWS("entityShadows","Entity Shadows",1),
    BIOME_BLEND("biomeBlendRadius","Biome Blend",1),
    ENTITY_DISTANCE("entityDistanceScaling","Entity Distance",2),
    PARTICLES("particles","Particles",2),
    INACTIVITY_LIMIT("inactivityFpsLimit","Reduce FPS When",2),
    CHUNK_UPDATES("prioritizeChunkUpdates","Chunk Builder",3);

    /** options.txt key. */
    final String key;
    final String label;
    final int tab;
    VideoOption(String key,String label,int tab){this.key=key;this.label=label;this.tab=tab;}

    static List<VideoOption> onTab(int tab){return Arrays.stream(values()).filter(o->o.tab==tab).toList();}

    /** editable=false: shown disabled, with the note saying where the setting lives. note may be null. */
    record Support(boolean editable,String note){}
    private static final Support PLAIN=new Support(true,null);

    Support on(VideoBackend backend){
        return switch(backend){
            case STANDALONE,NATIVE_VULKAN -> PLAIN;
            case SODIUM -> new Support(false,"Set this in Sodium's Video Settings.");
            case VULKANMOD -> switch(this){
                // vulkanmod_settings.json has its own ambientOcclusion; VideoStore carries the choice between them.
                case SMOOTH_LIGHTING -> new Support(false,"VulkanMod keeps its own value. Use VulkanMod settings below.");
                case CHUNK_UPDATES -> new Support(true,"Not confirmed to have an effect with VulkanMod.");
                default -> PLAIN;
            };
        };
    }
}
