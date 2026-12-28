package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;

/**
 * The cosmetic renderer. Design rules, all measured against the 2.1 renderer it replaces:
 * <ul>
 * <li>Geometry is baked once per piece and shared; nothing is rebuilt per frame. A full outfit is a
 *     few dozen textured quads (2.1 meshes were 400 to 1,700 smoothed quads each).</li>
 * <li>One draw submission per piece (two with glow), using vanilla entity render layers so Sodium,
 *     Iris shader packs, ImmediatelyFast batching and Entity Culling all treat it like armour.</li>
 * <li>Only bone rotations are animated. Distant players drop detail bones, update animation at a
 *     lower rate and are culled past the quality distance; Automatic tunes those distances from the
 *     measured per-frame cost.</li>
 * <li>Movement state is derived locally from interpolated positions. Purely visual: hitboxes,
 *     movement and combat are untouched.</li>
 * </ul>
 */
public final class Cosmetics {
    public static final Quality quality=new Quality();

    static final class Inst {
        float[] bones=new float[0], spare=new float[0], anim=new float[0];
        long animAt;
        String textureKey;
    }
    static final class Avatar {
        final int id;final Motion motion;Look look=Look.EMPTY;Inst[] inst=new Inst[0];
        boolean local,elytra,helmet,chest,ground=true;long frame;
        Avatar(int id){this.id=id;motion=new Motion(id);}
    }
    private static final Map<Integer,Avatar> avatars=new HashMap<>();
    private static final IdentityHashMap<class_1792,Boolean> elytraItems=new IdentityHashMap<>();
    private static long frame, frameStart, spent;
    private static int drawn;
    /** Wardrobe animation preview for the local player (-1 = live movement). */
    public static int previewState=-1;

    private Cosmetics(){}

    // ------------------------------------------------------------ render-state extraction

    /** PlayerEntityRenderer.updateRenderState: resolve the outfit and advance movement signals. */
    public static void extract(class_11890 entity,class_10055 state){
        var uuid=entity.method_5667();
        var look=Wardrobe.lookFor(uuid);
        if(look==null||look.isEmpty()){avatars.remove(state.field_53528);return;}
        var av=avatars.computeIfAbsent(state.field_53528,Avatar::new);
        if(!look.equals(av.look)){av.look=look;av.inst=new Inst[look.pieces.size()];}
        av.local=Wardrobe.local(uuid);
        av.frame=frame;
        av.ground=entity.method_24828();
        av.helmet=!state.field_55309.method_7960();
        av.chest=!state.field_53418.method_7960();
        av.elytra=av.chest&&elytraItems.computeIfAbsent(state.field_53418.method_7909(),
            item->class_7923.field_41178.method_10221(item).method_12832().contains("elytra"));
        av.motion.forced=av.local?previewState:-1;
        av.motion.update(state.field_53325,state.field_53326,state.field_53327,state.field_53446,av.ground,
            state.field_53410,state.field_53412,state.field_53411,false,System.nanoTime(),1f);
        var cape=look.in("cape");
        if(cape!=null&&!cape.hidden()&&quality.enabled&&(av.local?quality.own:quality.others))state.field_53532=false;
    }

    /** Called once per world frame (end of the world pass). */
    public static void endFrame(){
        long now=System.nanoTime();
        long frameNanos=frameStart==0?16_666_666L:now-frameStart;
        quality.frame(spent,frameNanos,drawn,now);
        Bench.frame(frameNanos,now);
        frameStart=now;spent=0;drawn=0;frame++;
        if((frame&255)==0)avatars.values().removeIf(a->frame-a.frame>600);
    }

    // ------------------------------------------------------------ drawing

    private static final String[] PARTS={"head","body","rightArm","leftArm","rightLeg","leftLeg"};
    // Vanilla part pivots in pixels, used when no posed model is available (benchmark copies).
    private static final float[][] PIVOTS={{0,0,0},{0,0,0},{-5,2,0},{5,2,0},{-1.9f,12,0},{1.9f,12,0}};

    private static class_630 part(class_591 model,int attach){
        return switch(attach){
            case 0 -> model.field_3398;
            case 2 -> model.field_3401;
            case 3 -> model.field_27433;
            case 4 -> model.field_3392;
            case 5 -> model.field_3397;
            default -> model.field_3391;
        };
    }

    public static void draw(class_4587 matrices,class_11659 queue,int light,class_10055 state,class_591 model){
        if(state.field_53528==WardrobePreview.ID){
            var preview=WardrobePreview.avatar;
            if(!preview.look.isEmpty())try{drawOutfit(preview,matrices,queue,light,state,model,0,quality.bands(),System.nanoTime());}
            catch(RuntimeException|LinkageError e){WardrobePreview.failed(e);}
            return;
        }
        var av=avatars.get(state.field_53528);
        if(av==null||av.look.isEmpty()||!quality.enabled||state.field_53333)return;
        if(av.local?!quality.own:!quality.others)return;
        long t0=System.nanoTime();
        var bands=quality.bands();
        float dist=(float)Math.sqrt(state.field_53332);
        if(dist>bands.cull()&&!av.local)return;
        int lod=av.local||dist<=bands.full()?0:dist<=bands.simple()?1:2;
        drawOutfit(av,matrices,queue,light,state,model,lod,bands,t0);
        spent+=System.nanoTime()-t0;drawn++;
    }

    static void drawOutfit(Avatar av,class_4587 matrices,class_11659 queue,int light,class_10055 state,class_591 model,
                           int lod,Quality.Bands bands,long now){
        var look=av.look;
        for(int i=0;i<look.pieces.size();i++){
            var piece=look.pieces.get(i);
            if(piece.hidden())continue;
            var item=piece.item();
            String slot=item.slot();
            if(av.elytra&&(slot.equals("wings")||slot.equals("cape")||slot.equals("back")))continue;
            switch(item.kind()){
                case "aura" -> {continue;}
                case "pet" -> {
                    if(lod==2||state==null)continue;
                    matrices.method_22903();
                    if(model!=null)model.method_63512().method_22703(matrices);
                    boolean shoulder=item.extra().startsWith("parrot");
                    if(model!=null)(shoulder?model.field_3391:model.field_3398).method_22703(matrices);
                    Companions.draw(item.extra(),matrices,queue,light,state,!av.ground);
                    matrices.method_22909();
                    continue;
                }
                default -> {}
            }
            var vm=Models.get(item.kind().equals("cape")?"cape":item.id());
            if(vm==null)continue;
            if(av.inst.length<=i)continue;
            var inst=av.inst[i];
            if(inst==null)inst=av.inst[i]=new Inst();
            int hz=lod==0?0:lod==1?bands.midHz():bands.farHz();
            if(inst.bones.length!=vm.boneNames.length*12||hz==0||now-inst.animAt>=1_000_000_000L/hz){
                pose(vm,item,piece,av,state,inst);
                inst.animAt=now;
            }
            var layers=Skins.of(piece,vm,inst,now);
            matrices.method_22903();
            if(model!=null){
                model.method_63512().method_22703(matrices);
                part(model,vm.attach).method_22703(matrices);
            }else{
                float[] p=PIVOTS[vm.attach];
                matrices.method_46416(p[0]/16,p[1]/16,p[2]/16);
            }
            fit(matrices,vm,item,piece,av,look);
            final float[] bones=inst.bones;
            final boolean simple=lod>0&&vm.hasDetail;
            queue.method_73483(matrices,layers.base(),(pose,out)->emit(vm,bones,simple,pose,out,light));
            if(layers.glow()!=null&&quality.emissive&&lod<2)
                queue.method_73483(matrices,layers.glow(),(pose,out)->emit(vm,bones,simple,pose,out,0xF000F0));
            matrices.method_22909();
        }
    }

    /** Armour clearance, user offset and size, around the piece's root pivot. */
    private static void fit(class_4587 m,VcmModel vm,Catalog.Item item,Look.Piece piece,Avatar av,Look look){
        String slot=item.slot();
        if(vm.attach==0){
            if(slot.equals("halo")){
                int lift=av.helmet?1:0;
                var hat=look.in("head");
                if(hat!=null&&!hat.hidden())lift=Math.max(lift,hat.item().height());
                var pet=look.in("companion");
                if(pet!=null&&!pet.hidden()&&!pet.item().extra().startsWith("parrot"))lift=Math.max(lift,7);
                m.method_46416(0,-lift/16f,0);
            }else if(av.helmet){
                // Helmets are inflated by one pixel: grow head pieces to sit on the helmet surface.
                m.method_46416(0,-4/16f,0);m.method_22905(1.125f,1.125f,1.125f);m.method_46416(0,4/16f,0);
            }
        }else if(vm.attach==1&&av.chest&&(slot.equals("wings")||slot.equals("back")||slot.equals("cape")||slot.equals("tail"))){
            m.method_46416(0,0,1/16f);
        }
        if(piece.offset()!=0)m.method_46416(0,-piece.offset()/16f,0);
        if(piece.scale()!=100&&vm.boneNames.length>0){
            float s=piece.scale()/100f;
            float px=vm.pivot[0],py=vm.pivot[1],pz=vm.pivot[2];
            m.method_46416(px,py,pz);m.method_22905(s,s,s);m.method_46416(-px,-py,-pz);
        }
    }

    /** Bone matrices (3x4, row-major) for this frame: rest pose + blended animation + vanilla cape lean. */
    private static void pose(VcmModel vm,Catalog.Item item,Look.Piece piece,Avatar av,class_10055 state,Inst inst){
        int n=vm.boneNames.length;
        if(inst.spare.length!=n*12){inst.spare=new float[n*12];inst.bones=new float[n*12];inst.anim=new float[n*3];}
        var anim=Animation.get(item.anim());
        if(anim!=null){
            float amp=piece.anim()==0?.65f:piece.anim()==2?1.35f:1f;
            float speed=piece.anim()==0?.8f:piece.anim()==2?1.2f:1f;
            anim.sample(vm,av.motion,(av.motion.clock+av.motion.phase)*speed,amp,piece.pose(),inst.anim);
        }else java.util.Arrays.fill(inst.anim,0);
        if(item.kind().equals("cape")&&state!=null){
            float lean=Math.clamp(6f+state.field_53536+state.field_53537*.5f,4f,70f);
            inst.anim[0]+=(float)Math.toRadians(lean*.7f);
        }
        float[] out=inst.spare;
        for(int b=0;b<n;b++){
            float rx=vm.rest[b*3]+inst.anim[b*3],ry=vm.rest[b*3+1]+inst.anim[b*3+1],rz=vm.rest[b*3+2]+inst.anim[b*3+2];
            float cx=(float)Math.cos(rx),sx=(float)Math.sin(rx),cy=(float)Math.cos(ry),sy=(float)Math.sin(ry),cz=(float)Math.cos(rz),sz=(float)Math.sin(rz);
            float a00=cz*cy,a01=-sz*cx+cz*sy*sx,a02=sz*sx+cz*sy*cx;
            float a10=sz*cy,a11=cz*cx+sz*sy*sx,a12=-cz*sx+sz*sy*cx;
            float a20=-sy,a21=cy*sx,a22=cy*cx;
            float tx=vm.pivot[b*3],ty=vm.pivot[b*3+1],tz=vm.pivot[b*3+2];
            int o=b*12,p=vm.parent[b];
            if(p<0){
                out[o]=a00;out[o+1]=a01;out[o+2]=a02;out[o+3]=tx;
                out[o+4]=a10;out[o+5]=a11;out[o+6]=a12;out[o+7]=ty;
                out[o+8]=a20;out[o+9]=a21;out[o+10]=a22;out[o+11]=tz;
            }else{
                int q=p*12;
                for(int r=0;r<3;r++){
                    float m0=out[q+r*4],m1=out[q+r*4+1],m2=out[q+r*4+2],mt=out[q+r*4+3];
                    out[o+r*4]=m0*a00+m1*a10+m2*a20;
                    out[o+r*4+1]=m0*a01+m1*a11+m2*a21;
                    out[o+r*4+2]=m0*a02+m1*a12+m2*a22;
                    out[o+r*4+3]=m0*tx+m1*ty+m2*tz+mt;
                }
            }
        }
        // Swap so a submission still waiting for the queue to flush keeps the matrices it captured.
        inst.spare=inst.bones;inst.bones=out;
    }

    static void emit(VcmModel vm,float[] bones,boolean simple,class_4587.class_4665 pose,class_4588 out,int light){
        final float[] v=vm.quadVerts,nrm=vm.quadNormal;
        final int overlay=class_4608.field_21444;
        for(int q=0;q<vm.quads;q++){
            int b=vm.quadBone[q];
            if(simple&&vm.detail[b])continue;
            int o=b*12;
            float m00=bones[o],m01=bones[o+1],m02=bones[o+2],m03=bones[o+3];
            float m10=bones[o+4],m11=bones[o+5],m12=bones[o+6],m13=bones[o+7];
            float m20=bones[o+8],m21=bones[o+9],m22=bones[o+10],m23=bones[o+11];
            float nx=nrm[q*3],ny=nrm[q*3+1],nz=nrm[q*3+2];
            float wx=m00*nx+m01*ny+m02*nz,wy=m10*nx+m11*ny+m12*nz,wz=m20*nx+m21*ny+m22*nz;
            int base=q*20;
            for(int k=0;k<4;k++){
                int i=base+k*5;
                float x=v[i],y=v[i+1],z=v[i+2];
                out.method_56824(pose,m00*x+m01*y+m02*z+m03,m10*x+m11*y+m12*z+m13,m20*x+m21*y+m22*z+m23)
                    .method_39415(-1).method_22913(v[i+3],v[i+4]).method_22922(overlay).method_60803(light)
                    .method_60831(pose,wx,wy,wz);
            }
        }
    }

    static int visibleAvatars(){return avatars.size();}
    static Avatar avatar(int id){return avatars.get(id);}
    static long quadsLastFrame;
    static double costMicros(){return quality.costMicros();}
}

