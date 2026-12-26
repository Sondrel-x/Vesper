package vesper.engine.sodiumvk;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.class_12137;
import net.minecraft.class_12393;
import net.minecraft.class_276;
import net.minecraft.class_310;
import vesper.engine.vulkan.SodiumTerrainGpu;

/**
 * What SodiumTerrain needs from the running game and from Sodium's settings. Everything is asked anew for each layer: targets change with the
 * window's size, the atlas with the resource packs, and the options at any time. Fog is not here, because Sodium hands it over itself.
 *
 * Nothing in here is OpenGL or Vulkan, so the start probe can ask it on both and compare with what Sodium's own renderer is told
 * (GameTerrain).
 */
final class SodiumGame implements SodiumTerrain.Surroundings{
    /** Null, or why Sodium's layers cannot be drawn by SodiumTerrain as they are. Another mod can have changed them. */
    static String problem(){
        for(TerrainRenderPass pass:DefaultTerrainRenderPasses.ALL){
            RenderPipeline p=pass.getPipeline();
            String why=SodiumTerrainGpu.problem(p);
            if(why!=null)return "its layer "+p.getLocation()+" has "+why;
        }
        return null;
    }

    @Override public RenderPipeline state(TerrainRenderPass pass){return pass.getPipeline();}
    /** The game's main target; for water with Fabulous graphics the one apart for it. */
    @Override public SodiumTerrainGpu.Target target(TerrainRenderPass pass){
        class_276 t=pass.getTarget();
        return new SodiumTerrainGpu.Target(t.method_71639(),t.method_71640());
    }
    /** `sampler` is the one the game made for terrain, with its anisotropy. */
    @Override public SodiumTerrainGpu.Textures textures(TerrainRenderPass pass,class_12137 sampler){
        return new SodiumTerrainGpu.Textures(pass.getAtlas(),sampler,class_310.method_1551().field_1773.method_22974().method_71650(),RenderSystem.getSamplerCache().method_75294(FilterMode.LINEAR));
    }
    /** The game's option counts seconds. */
    @Override public float fadeMillis(){return (float)(class_310.method_1551().field_1690.method_76253().method_41753()*1000);}
    @Override public boolean supersample(){return class_310.method_1551().field_1690.method_76747().method_41753()==class_12393.field_64664;}
    @Override public boolean leaveOutHiddenSides(){return SodiumClientMod.options().performance.useBlockFaceCulling;}
    @Override public long now(){return System.currentTimeMillis();}
}
