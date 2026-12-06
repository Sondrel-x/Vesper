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

    private static List<Piece> load(String id) {
        var texture=class_2960.method_60655("vesper","textures/wear/"+id+".png");
        return switch(Closet.byId.get(id).group()){
            case "Capes" -> List.of(new Piece(capeMesh,texture,0));
            case "Wings" -> List.of(new Piece(wingMesh,texture,-1),new Piece(wingMesh,texture,1));
            default -> throw new IllegalArgumentException(id);
        };
    }

    private record Outfit(String style,List<Closet.Item> items){}
    private static final Map<class_1297,Outfit> outfits=new WeakHashMap<>();
    private static void drawCompanion(String id,class_4587 matrices,class_11659 queue,int light,class_10055 state){
        matrices.method_22904(.46,-.035,0);
        float age=state.field_53328;
        SolidMesh.draw(id,matrices,queue,light);
        // Only the articulated detail moves. Its pivot is local to the shoulder.
        switch(id){
            case "v509" -> matrices.method_22907(class_7833.field_40716.rotationDegrees((age*1.8f)%360));
            case "v504","v514","v518" -> matrices.method_22904(0,Math.sin(age*.10)*.015,0);
            case "v500","v505","v507","v508","v510","v512","v519" ->
                matrices.method_22907(class_7833.field_40714.rotationDegrees((float)Math.sin(age*.15)*7));
            default -> matrices.method_22907(class_7833.field_40716.rotationDegrees((float)Math.sin(age*.09)*8));
        }
        SolidMesh.draw(id+"_detail",matrices,queue,light);
    }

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
            if(item.group().equals("Companions")){
                drawCompanion(id,matrices,queue,light,state);
                matrices.method_22909();
                continue;
            }
            if(!item.group().equals("Wings") && !item.group().equals("Capes")){
                SolidMesh.draw(id,matrices,queue,light);
                matrices.method_22909();
                continue;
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
