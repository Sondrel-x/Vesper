package vesper.cosmetics;

import java.io.*;
import java.util.*;
import net.minecraft.*;

final class SolidMesh {
    private static final Map<String,SolidMesh> cache=new HashMap<>();
    private static final class_1921 solidLayer=class_12249.method_75994(class_2960.method_60655("vesper","textures/wear/solid.png"));
    private final class_1921 layer;
    // Per vertex: x y z nx ny nz (6 floats) and one ARGB colour. Per face: flags.
    private final float[] vertices;
    private final int[] colors;
    private final byte[] flags;
    private final float[] wingUV;
    private final float lowestY,highestY,bareContact;
    static final int MAGIC=0x56534D32; // "VSM2": smooth normals and per-vertex colour
    static final int GLOW=1, PAINTED=2, FLAT=4;
    private static final int FULL_BRIGHT=0xF000F0;

    private SolidMesh(DataInputStream input,String wingSkin) throws IOException{
        input.mark(8);
        boolean smooth=input.readInt()==MAGIC;
        if(!smooth)input.reset();
        int count=smooth?input.readInt():input.readUnsignedShort();
        layer=wingSkin==null?solidLayer:class_12249.method_75994(class_2960.method_60655("vesper","textures/wear/"+wingSkin+".png"));
        vertices=new float[count*24];colors=new int[count*4];flags=new byte[count];
        for(int face=0;face<count;face++){
            if(smooth&&((flags[face]=input.readByte())&FLAT)!=0){
                float nx=input.readFloat(),ny=input.readFloat(),nz=input.readFloat();int color=input.readInt();
                for(int v=0;v<4;v++){
                    int at=face*24+v*6;
                    vertices[at]=input.readFloat();vertices[at+1]=input.readFloat();vertices[at+2]=input.readFloat();
                    vertices[at+3]=nx;vertices[at+4]=ny;vertices[at+5]=nz;colors[face*4+v]=color;
                }
            }else if(smooth){
                for(int v=0;v<4;v++){
                    for(int k=0;k<6;k++)vertices[face*24+v*6+k]=input.readFloat();
                    colors[face*4+v]=input.readInt();
                }
            }else{
                // Version 1: one colour and one normal per face.
                int color=input.readInt();float nx=input.readFloat(),ny=input.readFloat(),nz=input.readFloat();
                if(color==-1)flags[face]=PAINTED;
                for(int v=0;v<4;v++){
                    int at=face*24+v*6;
                    vertices[at]=input.readFloat();vertices[at+1]=input.readFloat();vertices[at+2]=input.readFloat();
                    vertices[at+3]=nx;vertices[at+4]=ny;vertices[at+5]=nz;colors[face*4+v]=color;
                }
            }
        }
        wingUV=wingSkin==null?null:new float[count*8];
        float bottom=Float.NEGATIVE_INFINITY,top=Float.POSITIVE_INFINITY,contact=Float.NEGATIVE_INFINITY;
        for(int face=0;face<count;face++){
            for(int v=0;v<4;v++){
                int at=face*24+v*6;float x=vertices[at],y=vertices[at+1],z=vertices[at+2];
                if(wingUV!=null){
                    boolean painted=(flags[face]&PAINTED)!=0;int uv=face*8+v*2;
                    wingUV[uv]=painted?Math.abs(x)*.5f:63.5f/64;
                    wingUV[uv+1]=painted?y*.5f+18f/64:63.5f/64;
                }
                bottom=Math.max(bottom,y);top=Math.min(top,y);
                if(Math.max(Math.abs(x),Math.abs(z))<=4f/16)contact=Math.max(contact,y);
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
        for(int face=0;face<flags.length;face++){
            int faceLight=(flags[face]&GLOW)!=0?FULL_BRIGHT:light;
            for(int v=0;v<4;v++){
                int k=face*24+v*6,uv=face*8+v*2;
                out.method_56824(pose,vertices[k],vertices[k+1],vertices[k+2]).method_39415(colors[face*4+v])
                    .method_22913(wingUV==null?.5f:wingUV[uv],wingUV==null?.5f:wingUV[uv+1]).method_22922(class_4608.field_21444).method_60803(faceLight)
                    .method_60831(pose,vertices[k+3],vertices[k+4],vertices[k+5]);
            }
        }
    }
}
