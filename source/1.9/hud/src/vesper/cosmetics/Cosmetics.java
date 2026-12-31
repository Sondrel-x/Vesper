package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;

/**
 * The cosmetic renderer. Design rules, all measured against the 2.1 renderer it replaces:
 * <ul>
 * <li>Geometry is baked once per piece at three levels of detail and shared. Only you and players a
 *     few blocks away use the full mesh; everyone else gets a lighter one, and a crowd shares a
 *     budget of faces per frame.</li>
 * <li>Each vertex is transformed once, then written straight to the buffer for the faces around it.</li>
 * <li>One draw submission per piece (more with glow or glass), using vanilla entity render layers so Sodium,
 *     Iris shader packs, ImmediatelyFast batching and Entity Culling all treat it like armour.</li>
 * <li>Only bone rotations are animated. Distant players update animation at a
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
    private static int drawn,faces;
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
        frameStart=now;spent=0;drawn=0;faces=0;frame++;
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
        int lod=av.local?quality.preset==Quality.Preset.PERFORMANCE?1:0:dist<=bands.full()?0:dist<=bands.simple()?1:2;
        if(!av.local&&lod<2&&faces>bands.faces())lod=2;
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
                    if(state==null||lod==2&&Math.sqrt(state.field_53332)>bands.cull()*.6)continue;
                    matrices.method_22903();
                    if(model!=null)model.method_63512().method_22703(matrices);
                    boolean shoulder=Companions.shoulder(item.extra());
                    if(model!=null)(shoulder?model.field_3391:model.field_3398).method_22703(matrices);
                    fitPet(matrices,piece,shoulder,state);
                    Companions.draw(item.extra(),matrices,queue,light,state,!av.ground);
                    matrices.method_22909();
                    continue;
                }
                default -> {}
            }
            var vm=Models.get(item.model());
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
            final var mesh=vm.level(lod);
            final int hide=piece.fit().parts(),lit=piece.fit().glow()==0||!quality.emissive?light:0xF000F0;
            // Your own outfit always keeps its detail, so its cost must not simplify other players.
            final boolean count=!av.local&&av!=WardrobePreview.avatar;
            if(count)faces+=mesh.quads;
            queue.method_73483(matrices,layers.base(),(pose,out)->emit(vm,mesh,1<<VcmModel.BASE|1<<VcmModel.LIT,hide,bones,pose,out,light,lit,count));
            if(layers.clear()!=null)
                queue.method_73483(matrices,layers.clear(),(pose,out)->emit(vm,mesh,1<<VcmModel.CLEAR,hide,bones,pose,out,light,lit,count));
            // The lit faces are already bright. This second layer is what shader packs turn into bloom.
            if(layers.glow()!=null&&quality.emissive&&lod==0)
                queue.method_73483(matrices,layers.glow(),(pose,out)->emit(vm,mesh,1<<VcmModel.LIT,hide,bones,pose,out,light,lit,count));
            matrices.method_22909();
        }
    }

    /** Size and position of an animal, around the spot it sits on. */
    private static void fitPet(class_4587 m,Look.Piece piece,boolean shoulder,class_10055 state){
        var f=piece.fit();
        float x=(shoulder?6:0)/16f,y=-(shoulder?WardrobeFit.shoulder(!state.field_53418.method_7960()):WardrobeFit.crown(!state.field_55309.method_7960()))/16;
        float s=piece.scale()/100f;
        m.method_46416(x+f.x()/16f,y-piece.offset()/16f,-f.z()/16f);
        m.method_22905(s,s,s);
        m.method_46416(-x,-y,0);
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
                if(pet!=null&&!pet.hidden())lift=Math.max(lift,pet.item().height());
                m.method_46416(0,-lift/16f,0);
            }else if(av.helmet){
                // Helmets are inflated by one pixel: grow head pieces to sit on the helmet surface.
                m.method_46416(0,-4/16f,0);m.method_22905(1.125f,1.125f,1.125f);m.method_46416(0,4/16f,0);
            }
        }else if(vm.attach==1&&av.chest&&(slot.equals("wings")||slot.equals("back")||slot.equals("cape")||slot.equals("tail"))){
            m.method_46416(0,0,1/16f);
        }
        var f=piece.fit();
        if(piece.offset()!=0||f.x()!=0||f.z()!=0)m.method_46416(f.x()/16f,-piece.offset()/16f,-f.z()/16f);
        if(f.tilt()!=0){
            m.method_46416(vm.pivot[0],vm.pivot[1],vm.pivot[2]);
            m.method_22907(class_7833.field_40718.rotationDegrees(f.tilt()));
            m.method_46416(-vm.pivot[0],-vm.pivot[1],-vm.pivot[2]);
        }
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

    // Scratch space for one emit call. The queue is flushed on the render thread only.
    private static float[] placed=new float[0];
    private static int[] tint=new int[0];
    private static final float[] mats=new float[32*18], origin=new float[32*3];
    private static final org.joml.Matrix4f m4=new org.joml.Matrix4f();
    private static final org.joml.Matrix3f m3=new org.joml.Matrix3f();
    private static final int STRIDE=8;                       // x y z u v nx ny nz
    // An interface scales the player by its size on screen; the largest player in a world is 16 times normal.
    private static final float INTERFACE_SCALE=17;

    static void emit(VcmModel vm,VcmModel.Level mesh,int passes,int hide,float[] bones,class_4587.class_4665 pose,
                     class_4588 out,int light,int lit,boolean count){
        long t0=count?System.nanoTime():0;
        m4.set(pose.method_23761());m3.set(pose.method_23762());
        boolean flat=m4.m00()*m4.m00()+m4.m01()*m4.m01()+m4.m02()*m4.m02()>INTERFACE_SCALE*INTERFACE_SCALE;
        // One matrix per bone, from stored vertices straight to the buffer's space.
        for(int b=0;b<vm.parent.length;b++){
            int o=b*12,q=b*18;
            float cx=vm.bind[b*3],cy=vm.bind[b*3+1],cz=vm.bind[b*3+2];
            for(int c=0;c<3;c++){
                float x=bones[o+c],y=bones[o+4+c],z=bones[o+8+c];
                mats[q+c]=m4.m00()*x+m4.m10()*y+m4.m20()*z;
                mats[q+3+c]=m4.m01()*x+m4.m11()*y+m4.m21()*z;
                mats[q+6+c]=m4.m02()*x+m4.m12()*y+m4.m22()*z;
                mats[q+9+c]=m3.m00()*x+m3.m10()*y+m3.m20()*z;
                mats[q+12+c]=m3.m01()*x+m3.m11()*y+m3.m21()*z;
                mats[q+15+c]=m3.m02()*x+m3.m12()*y+m3.m22()*z;
            }
            float x=bones[o+3],y=bones[o+7],z=bones[o+11];
            origin[b*3]=m4.m00()*x+m4.m10()*y+m4.m20()*z+m4.m30()-(mats[q]*cx+mats[q+1]*cy+mats[q+2]*cz);
            origin[b*3+1]=m4.m01()*x+m4.m11()*y+m4.m21()*z+m4.m31()-(mats[q+3]*cx+mats[q+4]*cy+mats[q+5]*cz);
            origin[b*3+2]=m4.m02()*x+m4.m12()*y+m4.m22()*z+m4.m32()-(mats[q+6]*cx+mats[q+7]*cy+mats[q+8]*cz);
        }
        if(placed.length<mesh.verts*STRIDE){placed=new float[mesh.verts*STRIDE];tint=new int[mesh.verts];}
        final float[] p=placed;
        final int overlay=class_4608.field_21444;
        final float tiles=Math.max(1,vm.channel.length),up=flat?-1:1;
        for(int r=0;r<mesh.pass.length;r++){
            int pass=mesh.pass[r],part=mesh.part[r];
            if((passes>>pass&1)==0||part>0&&(hide>>part-1&1)!=0)continue;
            boolean glowing=pass==VcmModel.LIT&&lit!=light;
            for(int i=mesh.firstVert[r];i<mesh.firstVert[r+1];i++){
                float x=mesh.pos[i*3],y=mesh.pos[i*3+1],z=mesh.pos[i*3+2];
                float a=mesh.normal[i*3],b=mesh.normal[i*3+1],c=mesh.normal[i*3+2];
                int k=mesh.boneA[i],q=k*18;
                float px=mats[q]*x+mats[q+1]*y+mats[q+2]*z+origin[k*3];
                float py=mats[q+3]*x+mats[q+4]*y+mats[q+5]*z+origin[k*3+1];
                float pz=mats[q+6]*x+mats[q+7]*y+mats[q+8]*z+origin[k*3+2];
                float nx=mats[q+9]*a+mats[q+10]*b+mats[q+11]*c;
                float ny=mats[q+12]*a+mats[q+13]*b+mats[q+14]*c;
                float nz=mats[q+15]*a+mats[q+16]*b+mats[q+17]*c;
                float w=mesh.weight[i];
                if(w<1){
                    k=mesh.boneB[i];q=k*18;
                    float v=1-w;
                    px=px*w+v*(mats[q]*x+mats[q+1]*y+mats[q+2]*z+origin[k*3]);
                    py=py*w+v*(mats[q+3]*x+mats[q+4]*y+mats[q+5]*z+origin[k*3+1]);
                    pz=pz*w+v*(mats[q+6]*x+mats[q+7]*y+mats[q+8]*z+origin[k*3+2]);
                    nx=nx*w+v*(mats[q+9]*a+mats[q+10]*b+mats[q+11]*c);
                    ny=ny*w+v*(mats[q+12]*a+mats[q+13]*b+mats[q+14]*c);
                    nz=nz*w+v*(mats[q+15]*a+mats[q+16]*b+mats[q+17]*c);
                }
                float lean=.5f*up,len=1/(float)Math.sqrt(nx*nx+ny*ny+nz*nz+1e-12f);
                nx*=len;ny*=len;nz*=len;
                int o=i*STRIDE;
                p[o]=px;p[o+1]=py;p[o+2]=pz;
                tint[i]=mesh.shade[i];
                if(vm.painted){p[o+3]=mesh.uv[i*2];p[o+4]=mesh.uv[i*2+1];}
                else{
                    // World positions are relative to the camera, so they are also the view direction.
                    float facing=flat?nz:-(nx*px+ny*py+nz*pz)/(float)Math.sqrt(px*px+py*py+pz*pz+1e-12f);
                    float high=ny*up*.5f+.5f;
                    // The inside of an open shape is lit as the surface you see, not the one behind it.
                    if(facing<0){high=1-high;lean=-lean;}
                    p[o+3]=(mesh.material[i]+Math.clamp(Math.abs(facing),.01f,.99f))/tiles;
                    p[o+4]=Math.clamp(high,.01f,.99f);
                }
                // Vanilla's diffuse light on top of the shade tile would be too dark underneath: lean the normal up.
                if(glowing){nx=nz=0;ny=up;}
                else{ny+=lean;len=1/(float)Math.sqrt(nx*nx+ny*ny+nz*nz+1e-6f);nx*=len;ny*=len;nz*=len;}
                p[o+5]=nx;p[o+6]=ny;p[o+7]=nz;
            }
            int bright=pass==VcmModel.LIT?lit:light;
            for(int i=mesh.firstQuad[r]*4,end=mesh.firstQuad[r+1]*4;i<end;i++){
                int v=mesh.index[i],o=v*STRIDE;
                out.method_23919(p[o],p[o+1],p[o+2],tint[v],p[o+3],p[o+4],overlay,bright,p[o+5],p[o+6],p[o+7]);
            }
        }
        if(count)spent+=System.nanoTime()-t0;
    }

    static int visibleAvatars(){return avatars.size();}
    static Avatar avatar(int id){return avatars.get(id);}
    static double costMicros(){return quality.costMicros();}
}

