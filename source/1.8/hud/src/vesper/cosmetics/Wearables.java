package vesper.cosmetics;

import java.io.*;
import java.util.*;
import net.minecraft.*;

/** Armor-independent player feature. The row meshes are baked once, then posed with the avatar. */
public final class Wearables {
    private record Piece(class_630 mesh, class_2960 texture, int side) {}
    private static final Map<String,List<Piece>> meshes = new HashMap<>();

    private static final class_630 wingMesh = makeWings();
    private static final class_630 capeMesh = makeCape();

    private static class_630 makeCape() {
        var data = new class_5609();
        var cloth = class_5606.method_32108().method_32101(0,0).method_32097(-5,0,0,10,16,1);
        data.method_32111().method_32117("cape",cloth,class_5603.field_27701);
        return class_5607.method_32110(data,64,32).method_32109();
    }

    public static void applyCape(UUID owner,class_10055 state) {
        if (!Closet.slot(Wardrobe.styleFor(owner),"Capes").isEmpty()) state.field_53532=false;
    }

    private static class_630 makeWings() {
        var data=new class_5609();
        var parent=data.method_32111();
        float[] bends={-.24f,.46f,.25f};
        for(int i=0;i<bends.length;i++) {
            var face=class_5606.method_32108().method_32101(i*16,0)
                .method_49304(0,0,0,8,24,0,Set.of(class_2350.field_11035));
            parent=parent.method_32117("panel"+i,face,class_5603.method_32091(i==0?1:8,i==0?-8:0,i==0?6.3f:0,0,bends[i],0));
        }
        return class_5607.method_32110(data,48,24).method_32109();
    }

    private static final Set<class_2350> faces=Set.of(class_2350.field_11043,class_2350.field_11035);
    private static class_630 cutout(boolean curved){
        var data=new class_5609();
        int count=curved?4:1,width=16/count;
        for(int i=0;i<count;i++){
            float yaw=curved?(1.5f-i)*.27f:0;
            float x=curved?(i-1.5f)*3.88f:0;
            float z=curved?(Math.abs(i-1.5f)-.5f)*.98f:0;
            var plane=class_5606.method_32108().method_32101(2*i*width,0)
                .method_49304(-width/2f,-8,0,width,16,0,faces);
            data.method_32111().method_32117("panel"+i,plane,class_5603.method_32091(x,0,z,0,yaw,0));
        }
        return class_5607.method_32110(data,32,16).method_32109();
    }
    private static final class_630 headLayer=cutout(true), flatLayer=cutout(false);
    private static List<Piece> load(String id) {
        var texture=class_2960.method_60655("vesper","textures/wear/"+id+".png");
        return switch(Closet.byId.get(id).group()){
            case "Capes" -> List.of(new Piece(capeMesh,texture,0));
            case "Wings" -> List.of(new Piece(wingMesh,texture,-1),new Piece(wingMesh,texture,1));
            case "Headwear" -> List.of(new Piece(headLayer,texture,0));
            default -> List.of(new Piece(flatLayer,texture,0));
        };
    }

    private record Outfit(String style,List<Closet.Item> items){}
    private static final Map<class_1297,Outfit> outfits=new WeakHashMap<>();
    public static void draw(class_4587 matrices,class_11659 queue,int light,class_10055 state,class_591 model) {
        var mc=class_310.method_1551();
        if (state.field_53333 || mc.field_1687==null) return;
        var entity=mc.field_1687.method_8469(state.field_53528);
        if (entity==null || entity.method_7325()) return;
        var style=Wardrobe.styleFor(entity.method_5667());
        if (style==null || style.equals("badge")) return;
        var outfit=outfits.get(entity);
        if(outfit==null || !outfit.style.equals(style)){
            outfit=new Outfit(style,Arrays.stream(style.split(",")).map(Closet.byId::get).filter(Objects::nonNull).toList());
            outfits.put(entity,outfit);
        }
        for(var item:outfit.items){
            var id=item.id();
            if (item.group().equals("Trails"))continue;
            matrices.method_22903();
            model.method_63512().method_22703(matrices);
            ((item.group().equals("Headwear") || item.group().equals("Halos"))?model.field_3398:model.field_3391).method_22703(matrices);
            switch(item.group()){
                case "Headwear" -> matrices.method_22904(0,-.66,-.28);
                case "Halos" -> {
                    matrices.method_22904(0,-.85,0);
                    matrices.method_22907(class_7833.field_40714.rotationDegrees(76));
                    matrices.method_22905(.88f,.88f,.88f);
                }
                case "Companions" -> {
                    matrices.method_22904(.44,-.18,.015);
                    if(!(mc.field_1755 instanceof WardrobeScreen) && mc.field_1724!=null){
                        var camera=mc.field_1773.method_19418();
                        matrices.method_22907(class_7833.field_40716.rotationDegrees(state.field_53446-camera.method_19330()));
                    }
                    matrices.method_22905(.45f,.45f,.45f);
                }
            }
            if (item.group().equals("Capes")) {
                matrices.method_22904(0,0,.21);
                float lean = Math.clamp(7f+state.field_53536+state.field_53537*.5f,5f,75f);
                matrices.method_22907(class_7833.field_40714.rotationDegrees(lean));
            }
            for (var piece:meshes.computeIfAbsent(id,Wearables::load)) {
                matrices.method_22903();
                if (piece.side!=0) {
                    matrices.method_22905(piece.side,1,1);
                    matrices.method_22904(0,0,.38);
                    matrices.method_22907(class_7833.field_40716.rotationDegrees((float)(6+6*Math.sin(state.field_53328*.12))));
                    matrices.method_22904(0,0,-.38);
                }
                queue.method_73491(piece.mesh,matrices,class_12249.method_75994(piece.texture),light,class_4608.field_21444,null);
                matrices.method_22909();
            }
            matrices.method_22909();
        }
    }
}
