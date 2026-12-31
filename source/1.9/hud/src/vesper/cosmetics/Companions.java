package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;

/** Companion pets: Minecraft's own animal rigs and skins (loaded from the game), posed at rest on the
 * head or shoulder with short idle gestures. Moved unchanged from the 2.1 wardrobe. */
final class Companions {
    private record Animal(String kind,class_2960 skin) {}
    private static final Map<String,Animal> animals=new HashMap<>();
    private static Animal animal(String path){
        return animals.computeIfAbsent(path,p->new Animal(p.substring(0,p.indexOf('/')),
            // Wolves are "wolf/<coat>" and pups "pup/<coat>", on the same coats.
            p.startsWith("pup/")||p.startsWith("wolf/") ? class_2960.method_60655("minecraft","textures/entity/wolf/"+p.substring(p.indexOf('/')+1)+"_tame.png") :
            p.equals("cat/all_black") ? class_2960.method_60655("vesper","textures/wear/midnight_kitten.png")
                : class_2960.method_60655("minecraft","textures/entity/"+p+(p.startsWith("fox/")?"_sleep":"")+".png")));
    }
    /** Parrots sit on the shoulder, every other animal on the head. */
    static boolean shoulder(String path){return path.startsWith("parrot/");}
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
    // Local pixel coordinates use the current head surface as Y=0 and its front brim as Z=-4.5.
    // The torso rests on the crown and the forepaws extend past the brim.
    private static final class PerchedCat {
        static class_5606 box(int u,int v,float x,float y,float z,int w,int h,int d){
            return class_5606.method_32108().method_32101(u,v).method_32097(x,y,z,w,h,d);
        }
        static class_630 bakePart(class_5606 shape){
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
    // The cat's resting pose on the vanilla wolf's own boxes and skin: belly on the crown, forepaws over the brim.
    // Units are wolf pixels with the crown at Y=0, scaled down afterwards.
    private static final class PerchedWolf {
        private static final class_2960 collarSkin=class_2960.method_60655("minecraft","textures/entity/wolf/wolf_collar.png");
        static final class_630 head=PerchedCat.bakePart(PerchedCat.box(0,0,-3,-3,-2,6,6,4)
            .method_32101(16,14).method_32097(-3,-5,0,2,2,1).method_32097(1,-5,0,2,2,1)
            .method_32101(0,10).method_32097(-1.5f,0,-5,3,3,4));
        static final class_630 mane=lying(PerchedCat.box(21,0,-4,-3,-3,8,6,7),-3,-2.5f);
        static final class_630 body;
        static {
            var data=new class_5609();
            var root=data.method_32111();
            root.method_32117("back",PerchedCat.box(18,14,-3,-2,-3,6,9,6),
                class_5603.method_32091(0,-2.9f,1,(float)Math.PI/2,0,0));
            // Hind legs tucked forward along the flanks.
            for(int side:new int[]{-1,1})root.method_32117("haunch"+side,PerchedCat.box(0,18,-1,0,-1,2,6,2),
                class_5603.method_32091(side*3.3f,-1,8,-(float)Math.PI/2,0,0));
            body=class_5607.method_32110(data,64,32).method_32109();
        }
        static final class_630 paw=PerchedCat.bakePart(PerchedCat.box(0,18,-1,0,-1,2,4,2));
        static final class_630 tail=PerchedCat.bakePart(PerchedCat.box(9,18,-1,0,-1,2,8,2));
        private static class_630 lying(class_5606 shape,float y,float z){
            var data=new class_5609();
            data.method_32111().method_32117("part",shape,class_5603.method_32091(0,y,z,(float)Math.PI/2,0,0));
            return class_5607.method_32110(data,64,32).method_32109();
        }
        static void draw(class_4587 m,class_11659 q,int light,class_2960 skin,boolean pup,int fur,int collar,
                         float clock,float glance,float dip,float step){
            var layer=class_12249.method_75994(skin);
            int overlay=class_4608.field_21444;
            float s=pup?.56f:.76f;
            // Keep the forepaws at the brim at either size.
            m.method_22904(0,0,(-5.1+7.3*s)/16);
            m.method_22905(s,s,s);
            q.method_73492(body,m,layer,light,overlay,null,fur,null);
            q.method_73492(mane,m,layer,light,overlay,null,fur,null);
            // Drawn after the fur, on the same faces.
            if(collar!=0)q.method_73529(1).method_73492(mane,m,class_12249.method_75994(collarSkin),light,overlay,null,collar,null);
            for(int side=-1;side<=1;side+=2){
                float stretch=gesture(clock+(side==1?31:0),78,25);
                m.method_22903();
                m.method_22904(side*3.4/16,(-1.4-stretch*.5)/16,-7.3/16);
                m.method_22907(class_7833.field_40714.rotationDegrees(-9-stretch*50));
                m.method_22907(class_7833.field_40718.rotationDegrees(side*(4+stretch*7)));
                q.method_73492(paw,m,layer,light,overlay,null,fur,null);
                m.method_22909();
            }
            m.method_22903();
            m.method_22904(0,(-3.4+dip*.6)/16,(pup?-8.1:-6.2)/16);
            m.method_22907(class_7833.field_40716.rotationDegrees(glance*.8f));
            m.method_22907(class_7833.field_40714.rotationDegrees(dip*9+step*2));
            if(pup)m.method_22905(1.3f,1.3f,1.3f); // Baby animals have a big head. It sits further forward to clear the collar.
            q.method_73492(head,m,layer,light,overlay,null,fur,null);
            m.method_22909();
            m.method_22904(0,-3.6/16,8.6/16);
            m.method_22907(class_7833.field_40718.rotationDegrees((float)Math.sin(clock*(pup?.5:.32))*26));
            m.method_22907(class_7833.field_40714.rotationDegrees(34));
            if(pup)m.method_22905(1,.75f,1);
            q.method_73492(tail,m,layer,light,overlay,null,fur,null);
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

    static void draw(Look.Piece piece,class_4587 matrices,class_11659 queue,int light,class_10055 player,boolean airborne){
        String path=piece.extra();
        var pet=animal(path);
        boolean shoulder=shoulder(path);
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
        if(!shoulder){
            // Head-local Y increases downward. Re-evaluate the supporting surface each frame.
            double crownPixels=WardrobeFit.crown(!player.field_55309.method_7960());
            matrices.method_22904(0,-crownPixels/16.0,0);
        }
        if(pet.kind.equals("cat")){
            PerchedCat.draw(matrices,queue,light,pet.skin,clock,glance,crouched?.9f:sniff*idle,step);
            return;
        }
        if(pet.kind.equals("wolf")||pet.kind.equals("pup")){
            int[] colors=piece.colors();
            PerchedWolf.draw(matrices,queue,light,pet.skin,pet.kind.equals("pup"),0xFF000000|colors[0],
                (piece.fit().parts()&1)!=0?0:0xFF000000|colors[1],clock,glance,crouched?.9f:sniff*idle,step);
            return;
        }
        float hop=pet.kind.equals("rabbit") && !crouched
            ? Math.max(gesture(clock+22,64,21)*idle,Math.max(0,step)*.62f) : 0;
        boolean rabbit=pet.kind.equals("rabbit");
        boolean fox=pet.kind.equals("fox");
        // Center the curled fox over the crown. Parrot feet rest on the top of the left arm.
        float perch=shoulder?WardrobeFit.shoulder(!player.field_53418.method_7960()):0;
        matrices.method_22904((shoulder?6.5:fox?-1.6:0)/16,-perch/16-hop*.16f,
            (rabbit?-1.1:fox?-1.35:shoulder?.8:0)/16);
        // Flatten around the contact plane so the feet stay on the helmet during the tuck.
        if(rabbit) matrices.method_22905(1,.76f+.24f*hop,1);
        if(shoulder) matrices.method_22907(class_7833.field_40716.rotationDegrees(17));
        // Animate the joints above the contact plane, never tilt the entire resting animal.
        if(rabbit && hop>0)matrices.method_22907(class_7833.field_40714.rotationDegrees(step*3f*hop));
        matrices.method_22905(scale,scale,scale);
        double contact=shoulder?24.05:rabbit?24.01:24;
        matrices.method_22904(0,-contact/16,0);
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
}
