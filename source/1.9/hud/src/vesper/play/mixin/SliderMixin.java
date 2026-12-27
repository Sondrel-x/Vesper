package vesper.play.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import vesper.play.MenuLook;

/** The slider draws two pictures: first its track, then its handle. */
@Mixin(class_357.class)
abstract class SliderMixin {
    @WrapOperation(method="method_48579",at=@At(value="INVOKE",ordinal=0,target="Lnet/minecraft/class_332;method_52707(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/class_2960;IIIII)V"))
    private void vesperTrack(class_332 g,RenderPipeline p,class_2960 sprite,int x,int y,int w,int h,int color,Operation<Void> original){
        if(!MenuLook.slider(g,(class_339)(Object)this,x,y,w,h,false))original.call(g,p,sprite,x,y,w,h,color);
    }
    @WrapOperation(method="method_48579",at=@At(value="INVOKE",ordinal=1,target="Lnet/minecraft/class_332;method_52707(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/class_2960;IIIII)V"))
    private void vesperHandle(class_332 g,RenderPipeline p,class_2960 sprite,int x,int y,int w,int h,int color,Operation<Void> original){
        if(!MenuLook.slider(g,(class_339)(Object)this,x,y,w,h,true))original.call(g,p,sprite,x,y,w,h,color);
    }
}
