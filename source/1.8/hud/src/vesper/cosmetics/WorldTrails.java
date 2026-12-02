package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;

/** Short, world-anchored marks. The world pass runs even when the local avatar is hidden in first person. */
public final class WorldTrails {
    private record Mark(UUID owner,String id,double x,double y,double z,int tick){}
    private static final ArrayDeque<Mark> marks=new ArrayDeque<>();
    private static final Map<String,class_1921> layers=new HashMap<>();
    private static int now;
    static void clear(){marks.clear();}
    static void advance(int tick){
        now=tick;
        while(!marks.isEmpty() && tick-marks.peekFirst().tick>=24)marks.removeFirst();
    }
    static void add(UUID owner,String id,double x,double y,double z,int tick){
        if(marks.size()>=160)marks.removeFirst();
        marks.addLast(new Mark(owner,id,x,y,z,tick));
    }
    public static void draw(class_4587 matrices,class_11658 world,class_11659 queue){
        if(marks.isEmpty() || !Wardrobe.enabled())return;
        var camera=world.field_63082;
        var pos=camera.field_63078;
        var mc=class_310.method_1551();
        if(pos==null || mc.field_1687==null)return;
        var visible=new HashMap<UUID,String>();
        for(var mark:marks){
            String equipped=visible.computeIfAbsent(mark.owner,id->{
                var player=mc.field_1687.method_18470(id);
                if(player==null || player.method_5767() || player.method_5715() || player.method_7325())return "";
                return Closet.slot(Wardrobe.styleFor(id),"Trails");
            });
            if(!mark.id.equals(equipped))continue;
            var layer=layers.computeIfAbsent(mark.id,id->class_12249.method_75994(
                class_2960.method_60655("vesper","textures/gui/sprites/wardrobe/"+id+".png")));
            float size=.16f*(1-(now-mark.tick)/27f);
            matrices.method_22903();
            matrices.method_22904(mark.x-pos.field_1352,mark.y-pos.field_1351,mark.z-pos.field_1350);
            matrices.method_22907(camera.field_63081);
            queue.method_73483(matrices,layer,(pose,out)->{
                point(pose,out,-size,-size,0,1);point(pose,out,size,-size,1,1);
                point(pose,out,size,size,1,0);point(pose,out,-size,size,0,0);
            });
            matrices.method_22909();
        }
    }
    private static void point(class_4587.class_4665 pose,class_4588 out,float x,float y,float u,float v){
        out.method_56824(pose,x,y,0).method_39415(-1).method_22913(u,v)
            .method_22922(class_4608.field_21444).method_60803(0xf000f0).method_60831(pose,0,0,1);
    }
}
