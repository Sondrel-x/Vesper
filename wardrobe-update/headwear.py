"""Compile the render hook against the exact intermediary mappings shipped for 1.21.11."""
from pathlib import Path
import sys
rows = {}
for line in Path('yarn.tiny').read_text().splitlines():
    c=line.split('\t')
    if c[0]=='c':
        owner=c[2].split('/')[-1]
        rows[owner]=c[1].replace('/','.')
    elif c[0]=='' and c[1] in ('m','f'):
        rows[owner+'.'+c[-1]]=c[-2]
src="""package vesper.cosmetics.mixin;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(@PlayerEntityRenderer@.class)
class HeadwearMixin {
 @Inject(method="method_62604(Lnet/minecraft/class_11890;Lnet/minecraft/class_10055;F)V",at=@At("TAIL"))
 private void vesperHeadwear(@PlayerLikeEntity@ player,@PlayerEntityRenderState@ state,float tick,CallbackInfo ci){
     if(player.@Entity.isInvisible@() || player.@Entity.isSpectator@() ||
        !player.@LivingEntity.getEquippedStack@(@EquipmentSlot@.@EquipmentSlot.HEAD@).@ItemStack.isEmpty@())return;
     String outfit=vesper.cosmetics.Wardrobe.styleFor(player.method_5667());
     String id=vesper.cosmetics.Closet.slot(outfit,"Headwear");
     if(!id.isEmpty())vesper.render.Models.draw(id,player,state);
 }
}
"""
models="""package vesper.render;
import java.util.*;
import net.minecraft.*;
public final class Models {
 private static final Map<String,@ItemStack@> items = new HashMap<>();
 public static void draw(String id,@PlayerLikeEntity@ player,@PlayerEntityRenderState@ state){
     if(!Set.of("aurora","ember","corona","binary").contains(id))return;
     var stack=items.computeIfAbsent(id,k->{
       var item=new @ItemStack@(@Items@.@Items.STICK@);
       item.@ItemStack.set@(@DataComponentTypes@.@DataComponentTypes.ITEM_MODEL@,
                 @Identifier@.method_60655("vesper","wear_"+k));
       return item;
     });
     @MinecraftClient@.method_1551().@MinecraftClient.getItemModelManager@().@ItemModelManager.updateForLivingEntity@(
         state.@LivingEntityRenderState.headItemRenderState@,stack,@ItemDisplayContext@.@ItemDisplayContext.HEAD@,player);
 }
}
"""
import re
for name,data in [('HeadwearMixin',src),('Models',models)]:
    Path(name+'.java').write_text(re.sub('@([A-Za-z0-9_.]+)@', lambda m: rows[m[1]],data))
