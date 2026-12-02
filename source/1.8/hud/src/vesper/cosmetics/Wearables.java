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

    private static Piece sculpted(DataInputStream stream,class_2960 texture) throws IOException {
        if(stream.readUnsignedByte()!=1)throw new IOException("Unknown wardrobe mesh version");
        int count=stream.readUnsignedShort();
        var data=new class_5609();
        for(int i=0;i<count;i++){
            int palette=stream.readUnsignedByte();
            float x=stream.readFloat(), y=stream.readFloat(), z=stream.readFloat();
            float w=stream.readFloat(), h=stream.readFloat(), d=stream.readFloat();
            float pitch=stream.readFloat(), yaw=stream.readFloat(), roll=stream.readFloat();
            var shape=class_5606.method_32108().method_32101(0,palette*8)
                    .method_32097(-w/2,-h/2,-d/2,w,h,d);
            data.method_32111().method_32117("piece"+i,shape,class_5603.method_32091(x,y,z,pitch,yaw,roll));
        }
        return new Piece(class_5607.method_32110(data,128,256).method_32109(),texture,0);
    }

    private static List<Piece> load(String id) {
        var result = new ArrayList<Piece>();
        var texture = class_2960.method_60655("vesper","textures/wear/"+id+".png");
        if(Closet.byId.get(id).group().equals("Capes")) return List.of(new Piece(capeMesh,texture,0));
        if(Closet.byId.get(id).group().equals("Wings")) return List.of(new Piece(wingMesh,texture,-1),new Piece(wingMesh,texture,1));
        try (var stream = new DataInputStream(new BufferedInputStream(
                Objects.requireNonNull(Wearables.class.getResourceAsStream("/assets/vesper/models/wear/"+id+".bin"))))) {
            int groups = stream.readUnsignedByte();
            if(groups==0)return List.of(sculpted(stream,texture));
            for (int group=0; group<groups; group++) {
                int side=stream.readByte();
                var data=new class_5609();
                var boxes=class_5606.method_32108();
                int count=stream.readUnsignedShort();
                for (int row=0; row<count; row++) {
                    int palette=stream.readUnsignedByte();
                    float x=stream.readFloat(), y=stream.readFloat(), z=stream.readFloat();
                    boxes.method_32101(0,palette*8).method_32097(x,y,z,stream.readFloat(),stream.readFloat(),stream.readFloat());
                }
                data.method_32111().method_32117("cloth",boxes,class_5603.field_27701);
                result.add(new Piece(class_5607.method_32110(data,128,256).method_32109(),texture,side));
            }
        } catch (IOException ex) {throw new UncheckedIOException(ex);}
        return result;
    }

    // Capture footsteps during player rendering so this effect also works when dust particles are culled.
    private record Step(double x,double y,double z,float age) {}
    private static final class Footsteps {
        String style="";
        final ArrayDeque<Step> path=new ArrayDeque<>(6);
    }
    private static final Map<class_1297,Footsteps> footsteps=new WeakHashMap<>();
    private static final Map<String,class_2960> trailTextures=new HashMap<>();
    private static final class_630 trailSprite=makeTrailSprite();

    private static class_630 makeTrailSprite(){
        var data=new class_5609();
        var face=class_5606.method_32108().method_32101(0,0)
            .method_49304(0,0,0,32,32,0,Set.of(class_2350.field_11043));
        for(int side=0;side<4;side++){
            float angle=(float)(side*Math.PI/2);
            data.method_32111().method_32117("spark"+side,face,class_5603.method_32091(
                -16*(float)Math.cos(angle),-16,16*(float)Math.sin(angle),0,angle,0));
        }
        return class_5607.method_32110(data,32,32).method_32109();
    }

    private static void drawTrail(class_4587 matrices,class_11659 queue,class_10055 state,
            class_1297 entity,String id){
        var track=footsteps.computeIfAbsent(entity,key->new Footsteps());
        double x=entity.method_23317(), y=entity.method_23318(), z=entity.method_23321();
        float age=state.field_53328;
        var last=track.path.peekLast();
        if(!id.equals(track.style) || (last!=null && (age<last.age || age-last.age>20
                || Math.abs(x-last.x)+Math.abs(y-last.y)+Math.abs(z-last.z)>4))){
            track.path.clear();
            track.style=id;
            last=null;
        }
        if(last==null || age-last.age>=2){
            if(track.path.size()==6)track.path.removeFirst();
            track.path.addLast(new Step(x,y,z,age));
        }
        var texture=trailTextures.computeIfAbsent(id,key->class_2960.method_60655("vesper","textures/gui/sprites/wardrobe/"+key+".png"));
        double yaw=Math.toRadians(state.field_53446),c=Math.cos(yaw),s=Math.sin(yaw);
        for(var step:track.path){
            double dx=step.x-x,dz=step.z-z,t=step.age*.68;
            double size=.20+.012*Math.max(0,10-(age-step.age));
            matrices.method_22903();
            matrices.method_22904(c*dx+s*dz+.39*Math.cos(t),1.22+y-step.y-.10*Math.sin(t),
                s*dx-c*dz+.25+.26*Math.sin(t));
            matrices.method_22905((float)size,(float)size,(float)size);
            queue.method_73491(trailSprite,matrices,class_12249.method_75994(texture),0xf000f0,class_4608.field_21444,null);
            matrices.method_22909();
        }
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
            if (item.group().equals("Trails")) {
                if (!(mc.field_1755 instanceof WardrobeScreen) && mc.field_1724!=null
                        && !entity.method_5715() && mc.field_1724.method_5858(entity)<=144
                        && (entity==mc.field_1724 || mc.field_1724.method_6057(entity)))
                    drawTrail(matrices,queue,state,entity,id);
                continue;
            }
            matrices.method_22903();
            model.method_63512().method_22703(matrices);
            ((item.group().equals("Headwear") || item.group().equals("Halos"))?model.field_3398:model.field_3391).method_22703(matrices);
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
