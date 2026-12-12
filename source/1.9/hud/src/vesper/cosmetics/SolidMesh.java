package vesper.cosmetics;

import java.io.*;
import java.util.*;
import net.minecraft.*;

final class SolidMesh {
    private static final Map<String,SolidMesh> cache=new HashMap<>();
    private static final class_1921 solidLayer=class_12249.method_75994(class_2960.method_60655("vesper","textures/wear/solid.png"));
    private final class_1921 layer;
    private final float[] wingUV;
    private final int[] colors;
    private final float[] vertices;
    private final float lowestY,highestY,bareContact;

    private SolidMesh(DataInputStream input,String wingSkin) throws IOException{
        int count=input.readUnsignedShort();
        layer=wingSkin==null?solidLayer:class_12249.method_75994(class_2960.method_60655("vesper","textures/wear/"+wingSkin+".png"));
        wingUV=wingSkin==null?null:new float[count*8];
        colors=new int[count];vertices=new float[count*15];
        float bottom=Float.NEGATIVE_INFINITY,top=Float.POSITIVE_INFINITY,contact=Float.NEGATIVE_INFINITY;
        for(int face=0;face<count;face++){
            colors[face]=input.readInt();
            for(int k=0;k<15;k++)vertices[face*15+k]=input.readFloat();
            if(wingUV!=null){
                for(int v=0;v<4;v++){
                    int pos=face*15+3+v*3,uv=face*8+v*2;
                    boolean painted=colors[face]==-1;
                    wingUV[uv]=painted?Math.abs(vertices[pos])*.5f:63.5f/64;
                    wingUV[uv+1]=painted?vertices[pos+1]*.5f+18f/64:63.5f/64;
                }
            }
            for(int k=4;k<15;k+=3){
                float y=vertices[face*15+k];
                bottom=Math.max(bottom,y);top=Math.min(top,y);
                if(Math.max(Math.abs(vertices[face*15+k-1]),Math.abs(vertices[face*15+k+1]))<=4f/16)
                    contact=Math.max(contact,y);
            }
        }
        lowestY=bottom;highestY=top;bareContact=Float.isFinite(contact)?contact:bottom;
    }
    private static SolidMesh read(String id,String wingSkin){
        try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SolidMesh.class.getResourceAsStream("/assets/vesper/models/solid/"+id+".bin"))))){
            return new SolidMesh(in,wingSkin);
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    private float lift(boolean helmet){
        // The band touches the bare head. Dangling gems outside it must clear the wider helmet.
        return WardrobeFit.headLift(-lowestY*16,-bareContact*16,helmet)/16;
    }
    static float haloClearance(String head,String halo,boolean helmet,float petHeight){
        float headTop=0;
        if(!head.isEmpty()){
            var hat=cache.computeIfAbsent(head,key->read(key,null));
            headTop=16*(hat.lift(helmet)-hat.highestY);
        }
        var ring=cache.computeIfAbsent(halo,key->read(key,null));
        return WardrobeFit.haloLift(-16*ring.lowestY,headTop,petHeight,helmet)/16;
    }
    static void draw(String id,class_4587 matrices,class_11659 queue,int light,boolean headwear,boolean helmet){
        var mesh=cache.computeIfAbsent(id,key->read(key,null));
        if(headwear) matrices.method_22904(0,-mesh.lift(helmet),0);
        queue.method_73483(matrices,mesh.layer,(pose,out)->mesh.emit(pose,out,light));
    }
    static void drawWing(String meshId,String skin,class_4587 matrices,class_11659 queue,int light){
        var wing=cache.computeIfAbsent(meshId,key->read(key,skin));
        queue.method_73483(matrices,wing.layer,(pose,out)->wing.emit(pose,out,light));
    }
    private void emit(class_4587.class_4665 pose,class_4588 out,int light){
        for(int face=0;face<colors.length;face++){
            int base=face*15;
            for(int v=0;v<4;v++){
                int k=base+3+v*3,uv=face*8+v*2;
                out.method_56824(pose,vertices[k],vertices[k+1],vertices[k+2]).method_39415(colors[face])
                    .method_22913(wingUV==null?.5f:wingUV[uv],wingUV==null?.5f:wingUV[uv+1]).method_22922(class_4608.field_21444).method_60803(light)
                    .method_60831(pose,vertices[base],vertices[base+1],vertices[base+2]);
            }
        }
    }
}
