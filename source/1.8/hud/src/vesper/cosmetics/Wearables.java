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
    private record Animal(String kind,class_2960 skin) {}
    private static final Map<String,Animal> animals=loadAnimals();
    private static Map<String,Animal> loadAnimals(){
        var result=new HashMap<String,Animal>();
        try(var input=Wearables.class.getResourceAsStream("/assets/vesper/animals.tsv");
            var reader=new BufferedReader(new InputStreamReader(Objects.requireNonNull(input),java.nio.charset.StandardCharsets.UTF_8))){
            for(var line:reader.lines().toList()){
                var fields=line.split("\t");
                var path=fields[1];
                result.put(fields[0],new Animal(path.substring(0,path.indexOf('/')),
                    class_2960.method_60655("minecraft","textures/entity/"+path+".png")));
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
        return Map.copyOf(result);
    }
    // Bake each vanilla skeleton once. Each submission owns its pose until the queue flushes.
    private static final class PetModels {
        static final class_3680 cat=new class_3680(class_5607.method_32110(
            class_582.method_32021(class_5605.field_27715),64,32).method_32109());
        static final class_4041 fox=new class_4041(class_4041.method_31999().method_32109());
        static final class_584 parrot=new class_584(class_584.method_32023().method_32109());
        static final class_596 rabbit=new class_596(class_596.method_32034(false).method_32109());
    }
    private static void drawCompanion(Animal pet,class_4587 matrices,class_11659 queue,int light,class_10055 player){
        boolean shoulder=pet.kind.equals("parrot");
        float scale=shoulder?.52f:.44f;
        matrices.method_22904(shoulder?.39:0,shoulder?0:-.53,0);
        matrices.method_22905(scale,scale,scale);
        matrices.method_22904(0,-1.5,0); // Vanilla mob feet are at model Y=24.
        var layer=class_12249.method_75994(pet.skin);
        int overlay=class_4608.field_21444;
        float age=player.field_53328;
        float glance=(float)Math.sin((age+player.field_53528)*.045)*10;
        switch(pet.kind){
            case "cat" -> {
                var pose=new class_10008();
                pose.field_53363=true;
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.cat,pose,matrices,layer,light,overlay,0,null);
            }
            case "fox" -> {
                var pose=new class_10027();
                pose.field_53375=true;
                pose.field_53371=glance*.009f;
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.fox,pose,matrices,layer,light,overlay,0,null);
            }
            case "rabbit" -> {
                var pose=new class_10059();
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.rabbit,pose,matrices,layer,light,overlay,0,null);
            }
            case "parrot" -> {
                var pose=new class_10051();
                pose.field_53512=class_584.class_585.field_3464;
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.parrot,pose,matrices,layer,light,overlay,0,null);
            }
        }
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
            var pet=animals.get(id);
            boolean onHead=pet!=null && !pet.kind.equals("parrot");
            ((onHead || item.group().equals("Headwear") || item.group().equals("Halos"))?model.field_3398:model.field_3391).method_22703(matrices);
            if(pet!=null){
                drawCompanion(pet,matrices,queue,light,state);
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
