package vesper.cosmetics;

import java.util.*;
import java.io.*;

public class FitCheck {
    record Bounds(float top, float bottom, float contact){}
    static Bounds measure(String id)throws IOException{
        try(var in=new DataInputStream(new BufferedInputStream(FitCheck.class.getResourceAsStream("/assets/vesper/models/solid/"+id+".bin")))){
            float top=-100,bottom=100,contact=100;
            in.mark(8);boolean smooth=in.readInt()==SolidMesh.MAGIC;if(!smooth)in.reset();
            int count=smooth?in.readInt():in.readUnsignedShort();
            for(int i=0;i<count;i++){
                boolean flat=!smooth||(in.readByte()&4)!=0;
                if(flat)in.skipNBytes(16);
                for(int j=0;j<4;j++){
                    float x=in.readFloat()*16,h=-in.readFloat()*16,z=in.readFloat()*16;
                    if(!flat)in.skipNBytes(16);
                    top=Math.max(top,h);bottom=Math.min(bottom,h);
                    if(Math.max(Math.abs(x),Math.abs(z))<=4)contact=Math.min(contact,h);
                }
            }
            return new Bounds(top,bottom,contact);
        }
    }
    public static void main(String[] args)throws Exception{
        var hats=new ArrayList<Bounds>();var halos=new ArrayList<Bounds>();
        for(var item:Closet.items){
            if(item.group().equals("Headwear")) hats.add(measure(item.id()));
            if(item.group().equals("Halos")) halos.add(measure(item.id()));
        }
        var pets=new ArrayList<String>(List.of(""));
        try(var in=new BufferedReader(new InputStreamReader(FitCheck.class.getResourceAsStream("/assets/vesper/animals.tsv")))){
            in.lines().forEach(line->pets.add(line.split("\\t")[1].split("/")[0]));
        }
        if(hats.size()!=24 || halos.size()!=20 || pets.size()!=21)throw new AssertionError();
        hats.add(null);
        int checks=0;
        for(boolean helmet:new boolean[]{false,true}){
            float surface=helmet?9:8;
            if(WardrobeFit.crown(helmet)!=surface || WardrobeFit.shoulder(helmet)!=(helmet?1:0))throw new AssertionError();
            for(var hat:hats){
                float headTop=0;
                if(hat!=null){
                    float contact=helmet?hat.bottom:hat.contact;
                    float lift=WardrobeFit.headLift(hat.bottom,hat.contact,helmet);
                    if(contact>30 || Math.abs(contact+lift-surface)>.03f)throw new AssertionError(hat);
                    headTop=hat.top+lift;
                }
                for(var ring:halos)for(String kind:pets){
                    float pet=WardrobeFit.petHeight(kind);
                    float clearance=ring.bottom+WardrobeFit.haloLift(ring.bottom,headTop,pet,helmet)-Math.max(headTop,surface+pet);
                    if(clearance<1.24f)throw new AssertionError(kind+" "+clearance);
                    checks++;
                }
            }
        }
        System.out.println("Verified "+checks+" headwear, halo, pet and helmet combinations");
    }
}
