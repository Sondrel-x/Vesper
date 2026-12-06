package vesper.cosmetics;

import java.io.*;
import java.util.*;
import net.minecraft.*;

final class SolidMesh {
    private static final Map<String,SolidMesh> cache=new HashMap<>();
    private static final class_1921 layer=class_12249.method_75994(class_2960.method_60655("vesper","textures/wear/solid.png"));
    private final int[] colors;
    private final float[] vertices;
    private final float lowestY;

    private SolidMesh(DataInputStream input) throws IOException{
        int count=input.readUnsignedShort();
        colors=new int[count];vertices=new float[count*15];
        float bottom=Float.NEGATIVE_INFINITY;
        for(int face=0;face<count;face++){
            colors[face]=input.readInt();
            for(int k=0;k<15;k++)vertices[face*15+k]=input.readFloat();
            for(int k=4;k<15;k+=3)bottom=Math.max(bottom,vertices[face*15+k]);
        }
        lowestY=bottom;
    }
    private static SolidMesh read(String id){
        try(var in=new DataInputStream(new BufferedInputStream(Objects.requireNonNull(
                SolidMesh.class.getResourceAsStream("/assets/vesper/models/solid/"+id+".bin"))))){
            return new SolidMesh(in);
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    static void draw(String id,class_4587 matrices,class_11659 queue,int light,boolean onHelmet){
        var mesh=cache.computeIfAbsent(id,SolidMesh::read);
        // Y increases down. Seat the lowest vertex just above the vanilla helmet crown.
        if(onHelmet) matrices.method_22904(0,-Math.max(0,mesh.lowestY+9.125f/16),0);
        queue.method_73483(matrices,layer,(pose,out)->mesh.emit(pose,out,light));
    }
    private void emit(class_4587.class_4665 pose,class_4588 out,int light){
        for(int face=0;face<colors.length;face++){
            int base=face*15;
            for(int k=base+3;k<base+15;k+=3){
                out.method_56824(pose,vertices[k],vertices[k+1],vertices[k+2]).method_39415(colors[face])
                    .method_22913(.5f,.5f).method_22922(class_4608.field_21444).method_60803(light)
                    .method_60831(pose,vertices[base],vertices[base+1],vertices[base+2]);
            }
        }
    }
}
