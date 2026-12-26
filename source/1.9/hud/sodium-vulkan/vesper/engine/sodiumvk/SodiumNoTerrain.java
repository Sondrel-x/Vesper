package vesper.engine.sodiumvk;

import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.minecraft.class_12137;

/** Takes the place of SodiumTerrain where that cannot draw rightly, or with a test property (SodiumDevice.chunkRenderer): draws nothing. */
final class SodiumNoTerrain implements ChunkRenderer{
    @Override public void render(ChunkRenderMatrices matrices,CommandList commands,ChunkRenderListIterable lists,TerrainRenderPass pass,CameraTransform camera,
                                 FogParameters fog,boolean sorted,class_12137 sampler){}
    @Override public void delete(CommandList commands){}
}
