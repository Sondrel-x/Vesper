package vesper.engine.mixin.entityocclusion;

import net.minecraft.class_1297;
import net.minecraft.class_238;
import net.minecraft.class_4604;
import net.minecraft.class_897;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vesper.engine.EntityOcclusion;
import vesper.engine.EntityOcclusionHook;

/**
 * EntityRenderer.shouldRender (base implementation: distance, canBeCulled, frustum, leash holder): when vanilla said
 * yes inside the entity pass, and every section the renderer's culling box touches was not reached by the section
 * graph, answer no. Renderers that override shouldRender and OR their own reasons onto super (guardian and end-crystal
 * beams) still draw; renderers that never call super are untouched. Only true -> false, only inside the pass window.
 */
@Mixin(class_897.class)
abstract class EntityRendererMixin {
    @Shadow protected float field_4673; // shadowRadius

    /** getBoundingBox(entity): the box vanilla frustum-tests (renderers may override it). */
    @Shadow protected abstract class_238 method_62358(class_1297 entity);

    /** canBeCulled(entity): false for ignoreCameraFrustum entities and renderers that opt out of culling. */
    @Shadow protected abstract boolean method_62406(class_1297 entity);

    /**
     * hasLabel(entity, squaredDistanceToCamera): the renderer's own name-tag decision (player names, visible custom names,
     * the targeted mob's name). Vanilla draws non-sneaking labels with the see-through text layer, i.e. through terrain,
     * so an entity whose label would be drawn is never culled. Subclass overrides (LivingEntityRenderer, MobEntityRenderer)
     * are reached by virtual dispatch.
     */
    @Shadow protected abstract boolean method_3921(class_1297 entity, double squaredDistanceToCamera);

    @Inject(method = "method_3933", at = @At("RETURN"), cancellable = true, require = 0, expect = 0)
    private void vesper$occlusion(class_1297 entity, class_4604 frustum, double x, double y, double z,
                                  CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !EntityOcclusion.active()) return;
        try {
            if (!method_62406(entity)) return;
            class_238 box = method_62358(entity);
            if (box == null) return;
            if (!EntityOcclusion.hidden(box.field_1323, box.field_1322, box.field_1321, box.field_1320, box.field_1325,
                    box.field_1324, EntityOcclusion.margin(field_4673), x, y, z)) return;
            // Same distance vanilla passes to hasLabel (camera position = the x/y/z given to shouldRender).
            boolean labelled = method_3921(entity, entity.method_5649(x, y, z));
            if (!EntityOcclusion.cull(labelled, !labelled && EntityOcclusionHook.exempt(entity))) return;
            cir.setReturnValue(false);
        } catch (RuntimeException | LinkageError e) {
            EntityOcclusion.fail("entity check failed: " + e);
        }
    }
}
