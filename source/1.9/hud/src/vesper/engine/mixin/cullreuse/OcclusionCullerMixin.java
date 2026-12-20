package vesper.engine.mixin.cullreuse;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vesper.engine.CullReuse;
import vesper.engine.CullReuseHook;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller",remap=false)
abstract class OcclusionCullerMixin {
    @Unique private final CullReuse vesper$cullCache=new CullReuse();

    // findVisible(visitor, viewport, float searchDistance, boolean useOcclusionCulling, int frame):
    // the only boolean argument. Starts the traversal clock and applies the adaptive window's
    // frustum-only choice (Sodium's own option). Runs before init, so the whole call sees it.
    @ModifyVariable(method="findVisible",at=@At("HEAD"),argsOnly=true,ordinal=0,require=0,expect=0)
    private boolean vesper$occlusion(boolean occlusion) {
        return CullReuseHook.occlusion(occlusion);
    }

    // Leave init, the camera section, and the final addNearbySections to Sodium.
    @ModifyExpressionValue(method="findVisible",at=@At(value="INVOKE",
            target="Lnet/caffeinemc/mods/sodium/client/util/collections/DoubleBufferedQueue;flip()Z"),
            require=0,expect=0)
    private boolean vesper$layer(boolean more,@Coerce Object visitor,@Coerce Object viewport,
                                  float distance,boolean occlusion,int frame) {
        return CullReuseHook.layer(vesper$cullCache,this,more,visitor,viewport,distance,occlusion,frame);
    }

    @ModifyReturnValue(method="isSectionVisible",at=@At("RETURN"),require=0,expect=0)
    private static boolean vesper$candidate(boolean visible,@Coerce Object section,@Coerce Object viewport,float distance) {
        return CullReuseHook.candidate(visible,section,viewport,distance);
    }

    // Explore the margin on a capture frame without submitting its offscreen sections.
    @WrapWithCondition(method="processQueue",at=@At(value="INVOKE",
            target="Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/RenderSectionVisitor;visit(Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;)V"),
            require=0,expect=0)
    private static boolean vesper$submit(@Coerce Object visitor,@Coerce Object section) {
        return CullReuseHook.submit(visitor,section);
    }
}
