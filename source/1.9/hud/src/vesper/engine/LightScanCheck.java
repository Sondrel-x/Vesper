package vesper.engine;

import com.google.gson.JsonObject;
import java.util.BitSet;
import java.util.Map;

public final class LightScanCheck {
    private static void compare(int height,BitSet data,BitSet empty){
        int actual=LightScan.next(0,height,data,empty);
        for(int i=0;i<height;i++){
            if(!data.get(i)&&!empty.get(i))continue;
            if(actual!=i)throw new AssertionError(actual+" != "+i);
            actual=LightScan.next(actual+1,height,data,empty);
        }
        if(actual!=height)throw new AssertionError("past lighting height");
    }

    static void run(){
        for(int a=0;a<64;a++)for(int b=0;b<64;b++)
            compare(6,BitSet.valueOf(new long[]{a}),BitSet.valueOf(new long[]{b}));
        for(int height:new int[]{0,26,64,130}){
            BitSet data=new BitSet(),empty=new BitSet();
            data.set(1); data.set(64); empty.set(63); empty.set(height);
            compare(height,data,empty);
            data.set(0,height);
            compare(height,data,empty);
            empty.set(0,height);
            compare(height,new BitSet(),empty);
        }
        checkReport("off",0,0,0,false);
        BitSet data=new BitSet();
        data.set(2);
        LightScan.advance(0,6,data,new BitSet(),true);
        checkReport("on",1,1,2,false);
        LightScan.advance(0,6,null,new BitSet(),true);
        checkReport("off",1,1,2,true);
    }

    private static void checkReport(String state,int chunks,int visited,int skipped,boolean failed){
        JsonObject entry=EngineReport.json(Map.of("lightscan",new Modules.State(true,"enabled")))
                .getAsJsonObject("modules").getAsJsonObject("lightscan");
        if(!state.equals(entry.get("state").getAsString())
                ||entry.get("chunksHandled").getAsLong()!=chunks
                ||entry.get("sectionsVisited").getAsLong()!=visited
                ||entry.get("sectionsSkipped").getAsLong()!=skipped
                ||entry.get("failed").getAsBoolean()!=failed)
            throw new AssertionError(entry);
    }

    public static void main(String[] args){run();}
}
