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

    private record Outfit(String style,List<Closet.Item> items,float haloLift) {}
    // Extra clearance above the default halo in model pixels, including rabbit ears at peak hop.
    private static float haloLift(String style){
        var companion=animals.get(Closet.slot(style,"Companions"));
        if(companion==null) return 0;
        return switch(companion.kind){
            case "cat" -> 8f;
            case "fox" -> 8f;
            case "rabbit" -> 15f;
            default -> 0f; // Shoulder pets sit outside the head stack.
        };
    }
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
                    path.equals("cat/all_black") ? class_2960.method_60655("vesper","textures/wear/midnight_kitten.png")
                        : class_2960.method_60655("minecraft","textures/entity/"+path+(path.startsWith("fox/")?"_sleep":"")+".png")));
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
        return Map.copyOf(result);
    }
    // Bake each vanilla skeleton once. Each submission owns its pose until the queue flushes.
    private static final class PetModels {
        static final class_4041 fox=new class_4041(class_4041.method_31999().method_32109());
        static final class_584 parrot=new ShoulderParrot();
        static final class_596 rabbit=new RestingRabbit();
    }
    // Model parts can be nested. Resolve them once when the vanilla rig is baked.
    private static class_630 joint(class_630 root,String name){
        for(var node:root.method_32088()){
            if(node.method_41919(name)) return node.method_32086(name);
        }
        return null;
    }
    private static void addPitch(class_630 joint,float angle){
        if(joint!=null) joint.field_3654+=angle;
    }
    private static final class RestingRabbit extends class_596 {
        private final class_630 foreLeft,foreRight,earLeft,earRight;
        RestingRabbit(){
            super(class_596.method_32034(false).method_32109());
            var root=method_63512();
            foreLeft=joint(root,"left_front_leg"); foreRight=joint(root,"right_front_leg");
            earLeft=joint(root,"left_ear"); earRight=joint(root,"right_ear");
        }
        @Override public void method_17117(class_10059 pose){
            super.method_17117(pose);
            float tuck=1-(float)Math.sin(Math.PI*pose.field_53552);
            float twitch=gesture(pose.field_53328,83,16);
            addPitch(foreLeft,.87f*tuck);
            addPitch(foreRight,.87f*tuck);
            addPitch(earLeft,-.93f*tuck+.55f*twitch);
            addPitch(earRight,-.8f*tuck+.45f*gesture(pose.field_53328+11,83,16));
        }
    }
    private static final class ShoulderParrot extends class_584 {
        private final class_630 head,body,leftFoot,rightFoot,tail;
        ShoulderParrot(){
            super(class_584.method_32023().method_32109());
            var root=method_63512();
            head=joint(root,"head"); body=joint(root,"body"); tail=joint(root,"tail");
            leftFoot=joint(root,"left_leg"); rightFoot=joint(root,"right_leg");
        }
        @Override public void method_17112(class_10051 pose){
            super.method_17112(pose);
            if(pose.field_53512!=class_584.class_585.field_3464) return;
            float nuzzle=gesture(pose.field_53328,98,47);
            addPitch(body,.20f);
            addPitch(tail,.35f);
            addPitch(leftFoot,-.30f);
            addPitch(rightFoot,-.30f);
            if(head!=null){
                head.field_3656+=1.1f;
                head.field_3675+=.62f*nuzzle;
                head.field_3674+=.28f*nuzzle;
            }
        }
    }
    // Local pixel coordinates use the helmet crown as Y=0 and its front brim as Z=-4.5.
    // The torso rests on the crown and the forepaws extend past the brim.
    private static final class PerchedCat {
        private static class_5606 box(int u,int v,float x,float y,float z,int w,int h,int d){
            return class_5606.method_32108().method_32101(u,v).method_32097(x,y,z,w,h,d);
        }
        private static class_630 bakePart(class_5606 shape){
            var data=new class_5609();
            data.method_32111().method_32117("part",shape,class_5603.field_27701);
            return class_5607.method_32110(data,64,32).method_32109();
        }
        static final class_630 head=bakePart(box(0,0,-2.5f,-3.5f,-3,5,4,5)
            .method_32101(0,24).method_32097(-1.5f,-1.46f,-3.7f,3,2,2)
            .method_32101(0,10).method_32097(-2.4f,-4.5f,-.9f,1,1,2)
            .method_32101(6,10).method_32097(1.4f,-4.5f,-.9f,1,1,2));
        static final class_630 body;
        static {
            var data=new class_5609();
            var root=data.method_32111();
            root.method_32117("back",box(20,0,-2,-3,-3,4,9,5),
                class_5603.method_32091(0,-2,-1,(float)Math.PI/2,0,0));
            root.method_32117("chest",box(20,3,-3,-2.5f,-5,6,2,3),class_5603.field_27701);
            for(int side:new int[]{-1,1}){
                root.method_32117("haunch"+side,box(8,13,-1,-2,-1,2,2,3),
                    class_5603.method_32091(side*2,0,2.1f,0,0,0));
            }
            body=class_5607.method_32110(data,64,32).method_32109();
        }
        static final class_630 paw=bakePart(box(40,0,-1,0,-1,2,3,2));
        static final class_630 tail=bakePart(box(0,15,-.5f,0,-.5f,1,7,1));
        static void draw(class_4587 m,class_11659 q,int light,class_2960 skin,float clock,
                         float glance,float dip,float step){
            var layer=class_12249.method_75994(skin);
            int overlay=class_4608.field_21444;
            m.method_22904(0,-9.1/16,0);
            q.method_73491(body,m,layer,light,overlay,null);
            for(int side=-1;side<=1;side+=2){
                float stretch=gesture(clock+(side==1?31:0),78,25);
                m.method_22903();
                m.method_22904(side*3.0/16,(-1-stretch*.4)/16,-4.9/16);
                m.method_22907(class_7833.field_40714.rotationDegrees(-7-stretch*57));
                m.method_22907(class_7833.field_40718.rotationDegrees(side*(5+stretch*9)));
                q.method_73491(paw,m,layer,light,overlay,null);
                m.method_22909();
            }
            m.method_22903();
            m.method_22904(0,(-1.8+dip*.4)/16,-3.75/16);
            m.method_22907(class_7833.field_40716.rotationDegrees(glance*.82f));
            m.method_22907(class_7833.field_40714.rotationDegrees(dip*10+step*2));
            m.method_22905(1.16f,1.1f,1.05f);
            q.method_73491(head,m,layer,light,overlay,null);
            m.method_22909();
            m.method_22904(0,-1.3/16,5.2/16);
            m.method_22907(class_7833.field_40718.rotationDegrees((float)Math.sin(clock*.09)*22));
            m.method_22907(class_7833.field_40714.rotationDegrees(19));
            q.method_73491(tail,m,layer,light,overlay,null);
        }
    }
    // A short ease-in/ease-out clip followed by a still interval, measured in game ticks.
    private static float gesture(float clock,int period,int duration){
        float phase=(clock%period)/duration;
        if(phase>=1) return 0;
        float wave=(float)Math.sin(Math.PI*phase);
        return wave*wave;
    }

    private static final long animationStart=System.nanoTime();
    private static float animationAge(){
        return (System.nanoTime()-animationStart)/50_000_000f;
    }

    private static void drawCompanion(Animal pet,class_4587 matrices,class_11659 queue,int light,class_10055 player,boolean airborne){
        boolean shoulder=pet.kind.equals("parrot");
        float scale=switch(pet.kind){
            case "parrot" -> .70f;
            case "rabbit" -> .76f;
            case "fox" -> .58f;
            default -> .64f;
        };
        // A render-state age may be fixed by a preview or a renderer optimization.
        // Cosmetic playback advances independently while the game or fitting room is visible.
        float age=animationAge();
        // Offset idle clips by player so a row of pets does not move in unison.
        float clock=age+Math.floorMod(player.field_53528*37,200);
        float stride=Math.clamp(player.field_53451,0f,1f);
        boolean crouched=player.field_53410;
        float idle=1-stride;
        float look=gesture(clock,92,43);
        float sniff=gesture(clock+45,92,28);
        float glance=(float)Math.sin(clock*.045)*7 + look*24 - sniff*16;
        float step=(float)Math.sin(player.field_53450*.8f)*stride;
        if(pet.kind.equals("cat")){
            PerchedCat.draw(matrices,queue,light,pet.skin,clock,glance,crouched?.9f:sniff*idle,step);
            return;
        }
        float hop=pet.kind.equals("rabbit") && !crouched
            ? Math.max(gesture(clock+22,64,21)*idle,Math.max(0,step)*.62f) : 0;
        boolean rabbit=pet.kind.equals("rabbit");
        float perchY=shoulder?-.045f:-.57f;
        matrices.method_22904(shoulder?.48:0,perchY-hop*.16f,rabbit?-.07:0);
        // Flatten around the contact plane so the feet stay on the helmet during the tuck.
        if(rabbit) matrices.method_22905(1,.76f+.24f*hop,1);
        if(shoulder) matrices.method_22907(class_7833.field_40716.rotationDegrees(17));
        matrices.method_22907(class_7833.field_40714.rotationDegrees(
            crouched?4f:step*3f));
        matrices.method_22905(scale,scale,scale);
        matrices.method_22904(0,-1.5,0); // Vanilla mob feet are at model Y=24.
        var layer=class_12249.method_75994(pet.skin);
        int overlay=class_4608.field_21444;
        switch(pet.kind){
            case "fox" -> {
                var pose=new class_10027();
                pose.field_53374=true; // Vanilla curled sleeping pose, including its wrapped tail.
                pose.field_53371=(look*.43f-sniff*.25f)*idle;
                pose.field_53448=crouched?16:sniff*17-step*5;
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.fox,pose,matrices,layer,light,overlay,0,null);
            }
            case "rabbit" -> {
                var pose=new class_10059();
                // Vanilla interprets jumpProgress as a half-sine over [0,1].
                pose.field_53552=(float)Math.asin(hop)/((float)Math.PI);
                pose.field_53448=sniff*12-hop*14;
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.rabbit,pose,matrices,layer,light,overlay,0,null);
            }
            case "parrot" -> {
                var pose=new class_10051();
                float flutter=gesture(clock+11,72,30)*idle;
                boolean spread=airborne || (!crouched && (stride>.62f || flutter>.04f));
                pose.field_53512=spread?class_584.class_585.field_3462:class_584.class_585.field_3464;
                float wingBeat=(1+(float)Math.sin(clock*.93f))*.5f;
                pose.field_53511=wingBeat*(airborne?1:Math.max(stride,flutter));
                pose.field_53448=crouched?14:sniff*18-step*4;
                pose.field_53447=glance;
                pose.field_53328=age;
                queue.method_73489(PetModels.parrot,pose,matrices,layer,light,overlay,0,null);
            }
        }
    }
    public static void draw(class_4587 matrices,class_11659 queue,int light,class_10055 state,class_591 model) {
        var mc=class_310.method_1551();
        if (mc.field_1687==null) return;
        var entity=mc.field_1687.method_8469(state.field_53528);
        if (entity==null || entity.method_7325()) return;
        var style=Wardrobe.styleFor(entity.method_5667());
        if (style==null || style.equals("badge")) return;
        var outfit=outfits.get(entity);
        if(outfit==null || !outfit.style.equals(style)){
            outfit=new Outfit(style,Arrays.stream(style.split(",")).map(Closet.byId::get).filter(Objects::nonNull).toList(),haloLift(style));
            outfits.put(entity,outfit);
        }
        for(var item:outfit.items){
            var id=item.id();
            var pet=animals.get(id);
            if (item.group().equals("Trails")) continue;
            matrices.method_22903();
            model.method_63512().method_22703(matrices);
            boolean onHead=pet!=null && !pet.kind.equals("parrot");
            ((onHead || item.group().equals("Headwear") || item.group().equals("Halos"))?model.field_3398:model.field_3391).method_22703(matrices);
            if(item.group().equals("Halos")) matrices.method_22904(0,-outfit.haloLift/16,0);
            if(pet!=null){
                drawCompanion(pet,matrices,queue,light,state,!entity.method_24828());
                matrices.method_22909();
                continue;
            }
            if(!item.group().equals("Wings") && !item.group().equals("Capes")){
                boolean onHelmet=item.group().equals("Headwear") && !state.field_55309.method_7960();
                SolidMesh.draw(id,matrices,queue,light,onHelmet);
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
